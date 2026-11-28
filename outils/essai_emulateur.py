#!/usr/bin/env python3
"""Essai de bout en bout de VeloGo sur un émulateur Android (lancé par la CI GitHub).

Le script installe l'APK « essai » (le même code minifié que la version publiée), simule une sortie en envoyant
des positions GPS à l'émulateur, pilote l'interface comme le ferait un doigt, vérifie quelques valeurs et prend des
captures d'écran. Il sort en erreur si l'appli plante ou si une vérification échoue.

Avec un second APK (la version destinée à Google Play), il l'installe à la fin par-dessus le premier et vérifie
qu'elle démarre, garde les sorties, calcule un itinéraire et ne propose aucune mise à jour hors du magasin. La CI
lui donne l'APK que l'outil de Google (bundletool) tire du fichier AAB, comme le fait le Play Store, et non un APK
construit directement : c'est ce chemin-là qui est essayé.

Usage : python3 outils/essai_emulateur.py chemin/vers/app-github.apk [chemin/vers/app-play.apk]
"""
import math
import os
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "fr.velogo.app.essai"
ACTIVITY = "fr.velogo.app.MainActivity"
OUT = "essai"
# Écrit quand l'émulateur n'a aucun réseau utilisable : la CI recommence alors l'essai sur un émulateur neuf.
NO_NETWORK = os.path.join(OUT, "sans_reseau.txt")
# Corte, au centre de la Corse : point de départ des sorties simulées. La Corse est la plus petite région de
# cartes hors ligne (80 Mo) : on peut la télécharger pendant l'essai.
START_LAT, START_LON = 42.3060, 9.1500
REGION = "Corse"
SPEED_MPS = 7.0
# Sur Android 12 et suivants, l'appli demande la position approchée du téléphone au fournisseur « fused ».
APPROXIMATE_PROVIDER = "fused"
APPROXIMATE_ACCURACY_M = 40
# Cartes de Mapbox. « JETON » : l'appli a été fabriquée avec le jeton public du compte Mapbox (la fabrication le
# contrôle dans l'APK) : ses fonds doivent alors être proposés, et l'accord demandé avant d'en afficher un.
# « AFFICHER » : l'essai va jusqu'à afficher une carte Mapbox (itinéraire, guidage, satellite). Seulement sur
# demande (« [essai mapbox] » dans le message du commit) : Mapbox compte chaque appareil qui affiche une de ses
# cartes dans le mois, et chaque émulateur neuf en est un de plus.
MAPBOX_TOKEN = os.environ.get("VELOGO_MAPBOX_JETON", "non") == "oui"
MAPBOX_SHOW = MAPBOX_TOKEN and os.environ.get("VELOGO_MAPBOX_AFFICHER", "non") == "oui"
# Le fond « Mapbox Satellite » n'est dans l'appli que si la fabrication l'a demandé : Mapbox n'envoie ses images
# satellite qu'aux comptes qui ont un moyen de paiement.
MAPBOX_SATELLITE = MAPBOX_TOKEN and os.environ.get("VELOGO_MAPBOX_SATELLITE", "non") == "oui"
MAPBOX_LOG_TAG = "VeloGoMapbox"

failures = []
step_no = [0]
# Les fenêtres d'erreur d'Android déjà rencontrées (pour ne les signaler qu'une fois chacune).
system_dialogs_seen = []
# L'écran d'accueil d'Android (« Pixel Launcher ») : sur l'émulateur de la CI, il lui arrive de se bloquer et de
# passer devant l'appli. « garde » : l'appli a été lancée, elle doit être à l'écran ; « retours » : combien de fois
# il a fallu l'y ramener.
LAUNCHERS = ("com.google.android.apps.nexuslauncher", "com.android.launcher3")
foreground = {"garde": False, "retours": 0}


def run(args, timeout=90, check=False):
    return subprocess.run(args, capture_output=True, timeout=timeout, check=check)


def adb(*args, timeout=90):
    return run(["adb", *args], timeout=timeout).stdout.decode("utf-8", "replace")


def shell(command, timeout=90):
    return adb("shell", command, timeout=timeout)


def log(message):
    print(f"[essai] {message}", flush=True)


def fail(message):
    log(f"ÉCHEC : {message}")
    failures.append(message)


def route_pixels(top=0.10, bottom=0.62):
    """Compte, là où l'on voit la carte, les points de la couleur de l'itinéraire choisi (bleu #1565C0)."""
    screen_pixels = pixels()
    if screen_pixels is None:
        return None
    width, height, data = screen_pixels
    count = 0
    for y in range(int(height * top), int(height * bottom), 2):
        row = y * width * 4
        for x in range(0, width, 2):
            r, g, b = data[row + x * 4], data[row + x * 4 + 1], data[row + x * 4 + 2]
            if abs(r - 0x15) < 26 and abs(g - 0x65) < 26 and abs(b - 0xC0) < 26:
                count += 1
    return count


def wait_route_drawn(when, timeout=25, needed=150):
    """Attend que le tracé de l'itinéraire choisi soit dessiné sur la carte, et dit en combien de temps.

    L'émulateur dessine la carte sans carte graphique, parfois une image par seconde : le tracé peut arriver
    quelques secondes après le panneau qui annonce les itinéraires. S'il n'arrive pas du tout, c'est un échec."""
    start = time.time()
    count = None
    while time.time() - start < timeout:
        count = route_pixels()
        if count is not None and count >= needed:
            log(f"tracé de l'itinéraire {when} : dessiné en {time.time() - start:.0f} s ({count} points bleus)")
            return True
        time.sleep(1)
    shot("itineraire_sans_trace")
    fail(f"le tracé de l'itinéraire n'est pas dessiné sur la carte {when} ({count} points bleus après {timeout} s)")
    return False


def shot(name):
    step_no[0] += 1
    path = os.path.join(OUT, f"{step_no[0]:02d}_{name}.png")
    data = run(["adb", "exec-out", "screencap", "-p"], timeout=60).stdout
    with open(path, "wb") as f:
        f.write(data)
    log(f"capture {path} ({len(data)} octets)")


def dump():
    """L'arbre des éléments affichés, tel quel, ou None si l'écran n'a pas pu être lu."""
    for _ in range(3):
        shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
        raw = run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], timeout=60).stdout.decode("utf-8", "replace")
        try:
            return ET.fromstring(raw)
        except ET.ParseError:
            time.sleep(1)
    return None


def system_dialog(root):
    """Une fenêtre d'Android posée devant tout le reste : « … isn't responding » ou « … keeps stopping ».

    Renvoie (son titre, le cadre du bouton qui la ferme), ou None. Sur l'émulateur de la CI, l'écran d'accueil
    (« Pixel Launcher ») met parfois si longtemps à démarrer qu'Android propose de le fermer : cette fenêtre
    reste alors devant l'appli, et plus rien de ce qu'on cherche n'est visible (fabrication n° 21)."""
    title = None
    buttons = {}
    for node in root.iter("node"):
        text = node.get("text", "")
        if re.search(r"isn't responding|keeps stopping|has stopped", text):
            title = text
        elif text in ("Wait", "Close app", "OK"):
            buttons[text] = bounds_of(node)
    if title is None:
        return None
    # On attend une appli qui rame ; on ferme la fenêtre d'une appli qui a planté.
    order = ("Wait", "OK", "Close app") if "responding" in title else ("Close app", "OK")
    for name in order:
        if buttons.get(name):
            return title, buttons[name]
    return title, None


def on_home_screen(root):
    """Vrai si ce qu'on lit à l'écran est l'écran d'accueil d'Android, et non une appli."""
    first = root.find(".//node")
    return first is not None and first.get("package", "") in LAUNCHERS


def bring_back():
    """Ramène l'appli devant si l'écran d'accueil d'Android est passé devant elle ; vrai si elle l'a été.

    Fabrication n° 40 : l'écran d'accueil de l'émulateur ne répondait plus, Android a affiché 110 fois « Pixel
    Launcher isn't responding » en dix-huit minutes, un appui destiné à l'appli s'est perdu dans cette fenêtre, et
    la touche Retour qui devait refermer une feuille jamais ouverte a renvoyé l'appli à l'arrière-plan : tout le
    reste de l'essai a cherché ses boutons sur l'écran d'accueil. Une appli arrêtée n'est jamais relancée ici :
    cela masquerait un plantage."""
    if not foreground["garde"] or foreground["retours"] >= 12 or not alive():
        return False
    top = shell("dumpsys activity activities | grep -m 1 -E 'topResumedActivity|mResumedActivity'")
    if PACKAGE in top or not any(name in top for name in LAUNCHERS):
        return False
    foreground["retours"] += 1
    log(f"constat : l'écran d'accueil d'Android était passé devant l'appli, elle est ramenée devant (fois n° {foreground['retours']})")
    shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
    time.sleep(2.5)
    return True


def screen():
    """L'arbre des éléments affichés, ou None si l'écran n'a pas pu être lu. Les fenêtres d'erreur d'Android
    (« … isn't responding ») sont écartées au passage : si c'est VeloGo qui ne répond plus, c'est un échec.
    Si l'écran d'accueil d'Android est passé devant l'appli, elle est ramenée devant (voir bring_back)."""
    root = None
    for _ in range(6):
        root = dump()
        if root is None:
            # Un écran d'accueil bloqué empêche parfois de lire l'écran : si c'est lui qui est devant, on y remédie.
            if bring_back():
                continue
            return None
        blocking = system_dialog(root)
        if blocking is None:
            if on_home_screen(root) and bring_back():
                continue
            return root
        title, button = blocking
        if title not in system_dialogs_seen:
            system_dialogs_seen.append(title)
            log(f"fenêtre d'Android écartée : « {title} »")
            if title.startswith("VeloGo"):
                fail(f"Android a affiché « {title} »")
        if button:
            shell(f"input tap {(button[0] + button[2]) // 2} {(button[1] + button[3]) // 2}")
        else:
            shell("input keyevent KEYCODE_BACK")
        time.sleep(1.5)
    return root


def bounds_of(node):
    match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    return tuple(int(v) for v in match.groups()) if match else None


def pixels():
    """L'écran, point par point : (largeur, hauteur, octets rouge-vert-bleu-opacité), ou None s'il n'a pas pu être lu.

    Sans l'option « -p », screencap renvoie les points tels quels, derrière un court en-tête : pas besoin de
    savoir lire une image PNG."""
    raw = run(["adb", "exec-out", "screencap"], timeout=60).stdout
    if len(raw) < 16:
        log(f"lecture de l'écran : {len(raw)} octets reçus")
        return None
    width, height = struct.unpack("<II", raw[:8])
    header = len(raw) - width * height * 4
    if width <= 0 or height <= 0 or header not in (12, 16):
        log(f"lecture de l'écran : {len(raw)} octets pour {width} × {height} points, format inattendu")
        return None
    return width, height, raw[header:]


def logo_colours(top=0.0, bottom=1.0):
    """Compte, dans une bande de l'écran, les points aux trois couleurs du logo : (vert foncé, vert vif, rose)."""
    screen_pixels = pixels()
    if screen_pixels is None:
        return None
    width, height, data = screen_pixels
    dark = bright = pink = 0
    for y in range(int(height * top), int(height * bottom), 2):
        row = y * width * 4
        for x in range(0, width, 2):
            r, g, b = data[row + x * 4], data[row + x * 4 + 1], data[row + x * 4 + 2]
            if r < 40 and 45 <= g <= 115 and 25 <= b <= 95:
                dark += 1
            elif r < 60 and g > 165 and 100 <= b <= 195:
                bright += 1
            elif r > 195 and g < 75 and 80 <= b <= 180:
                pink += 1
    return dark, bright, pink


def nodes():
    """Tous les éléments visibles : (texte, description, (x1, y1, x2, y2))."""
    root = screen()
    out = []
    if root is not None:
        for node in root.iter("node"):
            bounds = bounds_of(node)
            if bounds:
                out.append((node.get("text", ""), node.get("content-desc", ""), bounds))
    return out


def guidance_banner():
    """Ce que dit le bandeau de guidage (sa description, « Guidage : 200 m, À gauche · Rue de la Gare »), ou None."""
    for _, description, _ in nodes():
        if description.startswith("Guidage :"):
            return description
    return None


def note_guidance(when):
    """Relève le bandeau de guidage dans le journal. Un simple constat : selon l'endroit, la première consigne peut
    être double (« À gauche, puis à droite ») ou tomber sur une voie sans nom, et n'afficher aucun nom de rue."""
    banner = guidance_banner()
    if banner is None:
        log(f"bandeau de guidage {when} : absent")
    elif " · " in banner:
        log(f"bandeau de guidage {when} : « {banner} » (nom de rue affiché)")
    else:
        log(f"bandeau de guidage {when} : « {banner} » (sans nom de rue)")
    return banner


def overlap(a, b):
    """Vrai si les cadres [a] et [b] (x1, y1, x2, y2) se recouvrent."""
    return a[0] < b[2] and a[2] > b[0] and a[1] < b[3] and a[3] > b[1]


def compass_check(when):
    """La boussole de l'appli doit être à l'écran quand la carte tourne avec la marche, et rien ne doit la recouvrir.

    Celle des moteurs de carte se posait en haut à droite, là où se range la pastille météo, qui la cachait (signalé
    par l'auteur sur son téléphone, version 0.10.45). Vrai si elle est affichée."""
    compass = None
    weather = None
    banner = None
    for _, description, bounds in nodes():
        if description == "Boussole":
            compass = bounds
        elif description.startswith("Météo"):
            weather = bounds
        elif description.startswith("Guidage :"):
            banner = bounds
    if compass is None:
        shot("boussole_absente")
        fail(f"la boussole n'est pas affichée {when}")
        return False
    for name, other in (("la pastille météo", weather), ("le bandeau de guidage", banner)):
        if other is not None and overlap(compass, other):
            shot("boussole_recouverte")
            fail(f"{name} recouvre la boussole {when} (boussole {compass}, {name} {other})")
            return True
    if weather is None:
        log(f"boussole affichée {when} (pas de pastille météo à l'écran pour vérifier qu'elle ne la recouvre pas)")
    else:
        log(f"boussole affichée {when}, sous la pastille météo")
    return True


def compass_north_up(gps):
    """Hors guidage, carte « dans le sens de la marche » : la boussole s'affiche, et un appui dessus remet le nord en
    haut (le réglage d'orientation y revient aussi). La carte est affichée et suit la position, nord en haut."""
    log("boussole : carte dans le sens de la marche, puis nord en haut d'un appui")
    if find("Boussole"):
        fail("la boussole est affichée alors que la carte a le nord en haut")
    if not tap("Nord en haut", timeout=6, required=False):
        fail("le bouton d'orientation de la carte (« Nord en haut ») est introuvable")
        return
    gps.ride(5)
    shot("carte_boussole")
    if not compass_check("carte dans le sens de la marche"):
        tap("Carte orientée dans le sens de la marche", timeout=4, required=False)
        return
    tap("Boussole")
    time.sleep(2)
    gps.ride(3)
    if find("Boussole"):
        shot("boussole_restee")
        fail("après un appui sur la boussole, la carte n'a pas repris le nord en haut")
        tap("Carte orientée dans le sens de la marche", timeout=4, required=False)
    elif not find("Nord en haut"):
        fail("après un appui sur la boussole, le réglage d'orientation n'est pas revenu à « Nord en haut »")


def text_field():
    """Le champ de saisie affiché : (son contenu, son cadre), ou None s'il n'y en a pas."""
    root = screen()
    if root is not None:
        for node in root.iter("node"):
            bounds = bounds_of(node)
            if bounds and node.get("class") == "android.widget.EditText":
                return node.get("text", ""), bounds
    return None


def wait_keyboard(timeout=8):
    """Attend que le clavier soit affiché : les touches envoyées pendant qu'il démarre se perdent."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if "mInputShown=true" in shell("dumpsys input_method"):
            break
        time.sleep(0.5)
    time.sleep(1.5)


def type_text(text, attempts=6):
    """Écrit [text] dans le champ de saisie et vérifie que tout y est.

    Sur l'émulateur, une partie des touches peut se perdre (clavier qui démarre, machine chargée) : on relit donc
    le champ, on complète ce qui manque et on efface ce qui ne correspond pas, jusqu'à y lire le texte voulu.
    """
    wanted = text.lower()
    cleared = None
    for attempt in range(attempts):
        field = text_field()
        if field is None:
            time.sleep(1)
            continue
        current = field[0]
        if current.lower() == wanted:
            return True
        keep = len(current) if wanted.startswith(current.lower()) else 0
        if current and not keep and current != cleared:
            # Autre chose dans le champ (un ancien nom, une saisie abîmée) : on l'efface, puis on relit.
            shell("input keyevent KEYCODE_MOVE_END")
            shell("input keyevent " + " ".join(["KEYCODE_DEL"] * min(len(current) + 2, 80)))
            cleared = current
            time.sleep(1)
            continue
        if attempt and keep:
            log(f"saisie incomplète (« {current} ») : on complète")
        shell('input text "%s"' % text[keep:].replace(" ", "%s"))
        time.sleep(1.5)
    field = text_field()
    return field is not None and field[0].lower() == wanted


def find(label, exact=True):
    for text, description, bounds in nodes():
        for value in (text, description):
            if (value == label) if exact else (label in value):
                return bounds
    return None


def wait_for(label, timeout=20, exact=True):
    deadline = time.time() + timeout
    while time.time() < deadline:
        bounds = find(label, exact)
        if bounds:
            return bounds
        time.sleep(1)
    return None


def wait_for_pattern(pattern, timeout=20):
    """Attend un élément dont le texte ou la description correspond à l'expression régulière."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        for text, description, bounds in nodes():
            for value in (text, description):
                if re.fullmatch(pattern, value):
                    return value
        time.sleep(1)
    return None


def tap(label, timeout=20, exact=True, required=True):
    bounds = wait_for(label, timeout, exact)
    if not bounds:
        if required:
            fail(f"élément introuvable : « {label} »")
        return False
    x, y = (bounds[0] + bounds[2]) // 2, (bounds[1] + bounds[3]) // 2
    shell(f"input tap {x} {y}")
    time.sleep(1.2)
    return True


def above_tab_bar(bounds):
    """Vrai si l'élément de cadre [bounds] est assez haut pour être touché : son milieu est au-dessus de la barre
    d'onglets (ou il n'y a pas de barre d'onglets à l'écran)."""
    if not bounds:
        return False
    bar = find("Rouler")
    return bar is None or (bounds[1] + bounds[3]) // 2 < bar[1] - 12


def pick_layer(layer):
    """Ouvre la liste des fonds de carte et y choisit [layer], en la faisant défiler s'il n'est pas à l'écran.

    Si le fond n'y est pas, c'est un échec, et la liste est refermée pour que la suite de l'essai ne bute pas dessus."""
    if not tap("Changer de fond de carte"):
        return False
    return tap_in_layer_list(layer)


def tap_in_layer_list(layer):
    """La liste des fonds est ouverte : touche [layer], après l'avoir fait défiler si besoin."""
    for attempt in range(4):
        if tap(layer, timeout=5 if attempt == 0 else 2, required=False):
            return True
        # Un glissement vers le haut déplie la feuille, puis fait défiler la liste.
        shell("input swipe 540 1900 540 1000 350")
        time.sleep(1)
    shot("fond_introuvable")
    fail(f"fond de carte introuvable dans la liste : « {layer} »")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1.5)
    return False


def long_press(label, millis=1800):
    bounds = wait_for(label)
    if not bounds:
        fail(f"élément introuvable : « {label} »")
        return False
    x, y = (bounds[0] + bounds[2]) // 2, (bounds[1] + bounds[3]) // 2
    shell(f"input swipe {x} {y} {x} {y} {millis}")
    time.sleep(1.5)
    return True


def start_video(name, seconds=45):
    """Commence à filmer l'écran (au plus [seconds] secondes). Simple confort : si l'émulateur ne sait pas filmer,
    l'essai continue sans vidéo."""
    try:
        process = subprocess.Popen(
            ["adb", "shell", "screenrecord", "--time-limit", str(seconds), "--bit-rate", "4000000", f"/sdcard/{name}.mp4"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
    except OSError:
        return None
    time.sleep(1.5)
    return name, process


def stop_video(video):
    """Arrête le film et le range avec les captures d'écran."""
    if video is None:
        return
    name, process = video
    # Interrompu poliment, l'enregistreur termine son fichier ; tué net, il le laisserait illisible.
    shell("pkill -INT screenrecord")
    try:
        process.wait(timeout=20)
    except subprocess.TimeoutExpired:
        process.kill()
    time.sleep(2)
    target = os.path.join(OUT, f"{name}.mp4")
    run(["adb", "pull", f"/sdcard/{name}.mp4", target], timeout=120)
    size = os.path.getsize(target) if os.path.exists(target) else 0
    if size > 20_000:
        log(f"vidéo enregistrée : {name}.mp4 ({size // 1024} Ko)")
    else:
        log("pas de vidéo : l'émulateur n'a pas su filmer l'écran")


def alive():
    return bool(shell(f"pidof {PACKAGE}").strip())


def check_alive(when):
    if not alive():
        fail(f"l'appli ne tourne plus ({when})")
        return False
    return True


class Gps:
    """Fait avancer une position simulée et l'envoie au téléphone.

    On passe par le « fournisseur de test » d'Android (cmd location) plutôt que par le GPS simulé de l'émulateur :
    ce dernier se bloque parfois au démarrage et entraîne tout le système avec lui. Limite : ces positions n'ont ni
    vitesse ni altitude ; l'appli déduit donc la vitesse du déplacement (l'altitude est couverte par les tests de calcul).
    """

    def __init__(self):
        self.lat, self.lon = START_LAT, START_LON
        self.distance = 0.0
        # L'endroit d'où un itinéraire vers un point touché sur la carte a été calculé (voir play_route).
        self.route_start = None
        # Le droit « position fictive » est donné au shell d'adb, sous ses différentes identités possibles.
        for cible in ("com.android.shell", "shell", "root"):
            shell(f"appops set {cible} android:mock_location allow")
        # Le GPS, et le fournisseur « fused » : c'est lui qui donne à l'appli la position approchée du téléphone
        # (Wi-Fi, réseau) tant que le GPS se tait. Simulé lui aussi, il ne dit que ce que l'essai lui fait dire.
        for commande in (
            "cmd location providers add-test-provider gps --requiresSatellite --supportsSpeed --supportsBearing --supportsAltitude --powerRequirement 1",
            "cmd location providers set-test-provider-enabled gps true",
            f"cmd location providers add-test-provider {APPROXIMATE_PROVIDER} --requiresNetwork --powerRequirement 1",
            f"cmd location providers set-test-provider-enabled {APPROXIMATE_PROVIDER} true",
        ):
            retour = shell(commande + " 2>&1").strip()
            if retour:
                log(f"{commande.split(' --')[0]} : {retour[:300]}")

    def send(self):
        shell(f"cmd location providers set-test-provider-location gps --location {self.lat:.6f},{self.lon:.6f} --accuracy 4")

    def wait_for(self, label, timeout=20, exact=True):
        """Attend un élément à l'écran en continuant d'envoyer la position : l'appli ne dit que le GPS fonctionne
        que tant qu'il parle (six secondes de silence, et elle annonce qu'il cherche)."""
        deadline = time.time() + timeout
        while time.time() < deadline:
            self.send()
            bounds = find(label, exact)
            if bounds:
                return bounds
        return None

    def send_approximate(self):
        """Une position approchée, comme le téléphone en déduit du Wi-Fi : à 150 m du vrai départ, à 40 m près."""
        shell(
            f"cmd location providers set-test-provider-location {APPROXIMATE_PROVIDER} "
            f"--location {self.lat + 0.00135:.6f},{self.lon:.6f} --accuracy {APPROXIMATE_ACCURACY_M}"
        )

    def ride(self, seconds, bearing_deg=40.0):
        bearing = math.radians(bearing_deg)
        for _ in range(seconds):
            debut = time.time()
            self.lat += SPEED_MPS * math.cos(bearing) / 111_320.0
            self.lon += SPEED_MPS * math.sin(bearing) / (111_320.0 * math.cos(math.radians(self.lat)))
            self.distance += SPEED_MPS
            self.send()
            time.sleep(max(0.0, 1.0 - (time.time() - debut)))

    def stand(self, seconds):
        for _ in range(seconds):
            debut = time.time()
            self.send()
            time.sleep(max(0.0, 1.0 - (time.time() - debut)))


def approximate_position(gps):
    """GPS muet (il cherche ses satellites) : l'appli doit montrer la position approchée du téléphone, le dire
    clairement, et ne rien casser quand on lui demande de relancer le GPS."""
    log("GPS muet : position approchée du téléphone")
    if not wait_for("Recherche GPS", 30):
        fail("la pastille « Recherche GPS » n'apparaît pas alors que le GPS n'a encore rien donné")
        shot("gps_pastille_absente")
        return
    # L'appli laisse d'abord quatre secondes au GPS ; ensuite la position approchée s'affiche.
    for _ in range(9):
        gps.send_approximate()
        time.sleep(1)
    shot("carte_position_approchee")
    if not tap("Recherche GPS"):
        return
    texte = None
    limite = time.time() + 12
    while time.time() < limite and texte is None:
        gps.send_approximate()
        for text, _, _ in nodes():
            if "position approchée" in text:
                texte = text
        time.sleep(1)
    shot("gps_feuille_position_approchee")
    if texte is None:
        fail("GPS muet : la feuille « Signal GPS » n'annonce pas de position approchée")
    elif str(APPROXIMATE_ACCURACY_M) not in texte:
        fail(f"position approchée : précision absente du texte (« {texte[:160]} »)")
    else:
        log(f"position approchée annoncée : « {texte[:110]}… »")
    # « Relancer le GPS » refait l'écoute et envoie des ordres au GPS du téléphone : rien ne doit planter.
    if tap("Relancer le GPS", required=False):
        time.sleep(3)
        check_alive("après « Relancer le GPS »")
        if not find("Le GPS cherche ses satellites"):
            fail("après « Relancer le GPS », la feuille ne dit plus que le GPS cherche")
    else:
        fail("bouton « Relancer le GPS » absent de la feuille")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1.5)
    if find("Le GPS cherche ses satellites"):
        fail("la feuille « Signal GPS » ne se referme pas")


def gps_sheet_when_fixed(gps):
    """Le GPS répond : la feuille le dit, sans rien proposer à corriger."""
    bounds = gps.wait_for("GPS ±", 10, exact=False)
    if not bounds:
        fail("la pastille du GPS n'affiche plus sa précision")
        return
    shell(f"input tap {(bounds[0] + bounds[2]) // 2} {(bounds[1] + bounds[3]) // 2}")
    if gps.wait_for("Le GPS fonctionne bien", 12):
        log("feuille « Signal GPS » : le GPS fonctionne bien")
    else:
        fail("la feuille « Signal GPS » ne dit pas que le GPS fonctionne")
    shot("gps_feuille_bon_signal")
    # La touche Retour ne part que si la feuille est ouverte : sur la carte, elle renverrait l'appli à l'arrière-plan.
    if find("Signal GPS"):
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1.5)


def app_icon():
    """La fiche de l'appli dans les réglages d'Android : l'icône y est découpée comme sur l'écran d'accueil.
    Elle doit montrer le logo, reconnu à ses trois couleurs."""
    log("icône de l'appli (fiche des réglages d'Android)")
    shell(f"am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{PACKAGE}")
    if not wait_for("VeloGo", 20, exact=False):
        shot("fiche_de_l_appli_absente")
        log("la fiche de l'appli ne s'est pas ouverte : icône non vérifiée")
        shell("am force-stop com.android.settings")
        return
    time.sleep(2)
    shot("icone_de_l_appli")
    colours = logo_colours(0.0, 0.6)
    if colours is None:
        # La lecture de l'écran échoue parfois sur l'émulateur : une seconde tentative, après un instant.
        time.sleep(3)
        colours = logo_colours(0.0, 0.6)
    if colours is None:
        log("écran illisible : icône non vérifiée")
    else:
        dark, bright, pink = colours
        log(f"couleurs du logo dans l'icône : vert foncé {dark}, vert vif {bright}, rose {pink} (un point sur quatre)")
        if dark < 40 or bright < 15 or pink < 8:
            fail("l'icône de l'appli ne montre pas le logo (ses trois couleurs sont absentes de la fiche de l'appli)")
    shell("am force-stop com.android.settings")
    time.sleep(1)


def read_km():
    """Lit la distance affichée (« 0,42 km ») sur l'écran guidon."""
    for text, description, _ in nodes():
        for value in (text, description):
            match = re.fullmatch(r"(\d+),(\d\d) km", value)
            if match:
                return int(match.group(1)) + int(match.group(2)) / 100.0
    return None


def read_altitude():
    """Lit l'altitude affichée sur l'écran guidon : la plus grande valeur en mètres (l'autre est le dénivelé)."""
    values = []
    for text, description, _ in nodes():
        for value in (text, description):
            match = re.fullmatch(r"(\d[\d\u202f ]*) m", value)
            if match:
                values.append(int(re.sub(r"\D", "", match.group(1))))
    return max(values) if values else None


def weather(gps):
    """Météo : la pastille de la carte, puis la feuille détaillée.

    Simple constat, jamais un échec : le service météo limite les demandes par adresse IP, et celles des machines
    de la CI sont partagées avec beaucoup d'autres. S'il refuse de répondre, l'appli n'affiche rien, comme prévu.
    """
    log("météo")
    chip = None
    deadline = time.time() + 25
    while time.time() < deadline and chip is None:
        for text, description, bounds in nodes():
            if description.startswith("Météo :"):
                chip = (description, bounds)
                break
        gps.ride(2)
    if chip is None:
        log("météo : rien d'affiché (service météo injoignable ou quota dépassé depuis la CI)")
        return
    log(f"météo affichée : {chip[0]}")
    x, y = (chip[1][0] + chip[1][2]) // 2, (chip[1][1] + chip[1][3]) // 2
    shell(f"input tap {x} {y}")
    time.sleep(2)
    if wait_for("Heure par heure", 8):
        shot("meteo")
    else:
        shot("meteo_incomplete")
        log("météo : la feuille détaillée ne montre pas les prévisions heure par heure")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1.5)
    check_alive("après la météo")


def segment_from_ride():
    """Depuis le détail de la sortie qu'on vient de faire : création d'un segment, qui doit s'y retrouver lui-même."""
    log("segment : création à partir de la sortie")
    if not tap("Plus d'actions", timeout=8, required=False):
        fail("le menu de la sortie est introuvable")
        return
    if not tap("Créer un segment…", timeout=8, required=False):
        fail("« Créer un segment » est absent du menu de la sortie")
        shell("input keyevent KEYCODE_BACK")
        return
    if not wait_for("Nouveau segment", 8):
        fail("l'écran de création d'un segment ne s'ouvre pas")
        return
    shot("segment_creation")
    # Le nom est proposé d'office : il n'y a qu'à valider le morceau choisi par défaut (le tiers central).
    # (Un glissement vers le haut d'abord, au cas où le bouton serait sous le bas de l'écran.)
    shell("input swipe 540 2150 540 1500 300")
    time.sleep(1)
    tap("Créer le segment")
    if not wait_for("PASSAGES", 15):
        shot("segment_non_cree")
        fail("le segment créé ne s'affiche pas")
        return
    # La recherche dans les sorties déjà enregistrées se fait en tâche de fond : on lui laisse le temps.
    deadline = time.time() + 30
    while time.time() < deadline and (find("Recherche de tes passages", exact=False) or find("Recherche dans les autres", exact=False)):
        time.sleep(1)
    shot("segment_detail")
    if find("Aucun passage", exact=False):
        fail("la sortie d'origine n'a pas été reconnue sur le segment qu'on vient d'en tirer")
    check_alive("après la création d'un segment")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(2)
    # De retour sur la sortie : elle affiche maintenant son passage sur le segment.
    if not wait_for("Premier passage", 10):
        shot("sortie_sans_segment")
        fail("le détail de la sortie ne montre pas son passage sur le segment")


def statistics():
    """Depuis l'historique : les statistiques, puis la liste des segments."""
    log("statistiques et segments")
    if not tap("Statistiques", timeout=8, required=False):
        fail("le bouton « Statistiques » est absent de l'historique")
        return
    if not wait_for("Depuis le début", 10):
        fail("l'écran des statistiques ne s'affiche pas")
    shot("statistiques")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1.5)
    if not tap("Segments", timeout=8, required=False):
        fail("le bouton « Segments » est absent de l'historique")
        return
    if not wait_for("Mes segments", 10) or not wait_for("RECORD", 10):
        fail("la liste des segments ne montre pas le segment créé, avec son record")
    shot("segments")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1.5)
    check_alive("après les statistiques")


def mapbox_log():
    """Ce que l'appli a écrit dans le journal du téléphone à propos des cartes de Mapbox."""
    return [line for line in adb("logcat", "-d", "-v", "brief", "-s", f"{MAPBOX_LOG_TAG}:V").splitlines() if MAPBOX_LOG_TAG in line]


def mapbox_offer():
    """Les fonds de Mapbox sont proposés si l'appli a son jeton, et seulement alors ; l'accord est demandé avant
    d'en afficher un. On s'arrête là (« Annuler ») : aucune carte Mapbox n'est affichée ici."""
    log("cartes de Mapbox : proposées ou non, accord demandé")
    if not tap("Changer de fond de carte"):
        return
    time.sleep(1.5)
    shot("fonds_de_carte")
    offered = find("Mapbox") is not None
    if not MAPBOX_TOKEN:
        if offered:
            fail("un fond « Mapbox » est proposé alors que l'appli a été fabriquée sans jeton Mapbox")
        else:
            log("constat : appli fabriquée sans jeton Mapbox, aucun fond Mapbox proposé (c'est ce qui est attendu)")
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
        return
    if not offered:
        # Le jeton est bien dans l'APK (la fabrication le contrôle) : reste l'appareil, qui doit annoncer OpenGL ES 3.
        said = [line for line in mapbox_log() if "Cartes Mapbox" in line]
        fail(f"l'appli a son jeton Mapbox mais ne propose pas ses fonds ({said[-1] if said else 'rien dans le journal'})")
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
        return
    satellite = find("Mapbox Satellite") is not None
    if MAPBOX_SATELLITE and not satellite:
        fail("le fond « Mapbox Satellite » n'est pas proposé alors que la fabrication l'a demandé")
    elif satellite and not MAPBOX_SATELLITE:
        fail("le fond « Mapbox Satellite » est proposé alors que la fabrication ne l'a pas demandé")
    elif not satellite:
        log("constat : « Mapbox Satellite » n'est pas proposé (c'est ce qui est attendu sans la variable MAPBOX_SATELLITE)")
    # Tous les fonds doivent se voir d'un coup sur cet écran : la liste s'ouvre en entier.
    if not find("Vélo hors ligne"):
        log("constat : le dernier fond de la liste (« Vélo hors ligne ») n'est pas à l'écran sans la faire défiler")
    if not tap_in_layer_list("Mapbox"):
        return
    if not wait_for("La carte Mapbox", 10):
        shot("mapbox_sans_accord")
        fail("l'accord n'est pas demandé avant d'afficher une carte Mapbox pour la première fois")
        return
    shot("accord_mapbox")
    for text in ("Envoyer mes statistiques à Mapbox", "Afficher Mapbox", "Annuler"):
        if not find(text):
            fail(f"la fenêtre d'accord pour Mapbox ne montre pas « {text} »")
    if not find("Mapbox reçoit", exact=False):
        fail("la fenêtre d'accord ne dit pas ce que Mapbox reçoit")
    tap("Annuler")
    time.sleep(1.5)
    if find("La carte Mapbox"):
        fail("la fenêtre d'accord pour Mapbox ne se ferme pas avec « Annuler »")
    check_alive("après le refus de la carte Mapbox")
    if not MAPBOX_SHOW:
        log("constat : aucune carte Mapbox affichée pendant cet essai (il faut « [essai mapbox] » dans le message du commit)")


def mapbox_display(gps, restore):
    """Une carte Mapbox, pour de bon : affichée par-dessus un trajet ouvert (le tracé doit s'y redessiner), puis
    guidage, carte déplacée et recentrée, images satellite, et retour au fond [restore].

    Le panneau d'itinéraire est ouvert sur un trajet, replié. À la fin, le guidage est arrêté."""
    log("carte Mapbox : affichage, tracé, guidage, satellite")
    # Ce que l'appli avait déjà écrit sur Mapbox avant cette étape ne la concerne pas.
    already = len(mapbox_log())
    if not pick_layer("Mapbox"):
        return
    if not wait_for("La carte Mapbox", 10):
        fail("l'accord n'est pas demandé avant la première carte Mapbox")
        return
    # Les statistiques restent refusées (l'interrupteur n'est pas touché) : seul l'affichage est accepté.
    tap("Afficher Mapbox")
    # Démarrage du kit, puis chargement du fond et de ses tuiles, sur un émulateur sans carte graphique.
    time.sleep(20)
    if not check_alive("à l'affichage de la carte Mapbox"):
        shot("mapbox_arret")
        return
    gps.stand(6)
    shot("mapbox_trajet")
    # Le trajet ouvert a été confié aux deux moteurs de carte : celui de Mapbox doit l'avoir redessiné.
    wait_route_drawn("sur la carte Mapbox", timeout=45)
    said = mapbox_log()[already:]
    for line in said:
        log(f"journal : {line.strip()[:260]}")
    # Les erreurs de chargement sont notées en avertissement (« W/ ») ; les lignes d'information n'en sont pas.
    errors = [line for line in said if "Carte Mapbox :" in line and "W/" in line]
    # Le kit nomme ses erreurs « Style », « Tile », « Source »… (relevé à la fabrication n° 39).
    if any("carte mapbox : style" in line.lower() for line in errors):
        fail("le fond de carte Mapbox ne se charge pas (jeton refusé ? voir les lignes « journal » ci-dessus)")
    elif errors:
        log(f"constat : {len(errors)} élément(s) de la carte Mapbox non chargé(s) (tuiles, polices) : voir le journal")
    if any("refusée par Mapbox" in line for line in said) or find("Mapbox n'envoie pas", exact=False):
        fail("Mapbox refuse d'envoyer sa carte de plein air à l'appli (limite du compte atteinte ?) : la suite de l'essai Mapbox est abandonnée")
        shot("mapbox_refusee")
        pick_layer(restore)
        return
    # La mention des sources qu'écrit l'appli sur ses autres fonds commence toujours par « © » ; Mapbox pose la
    # sienne lui-même (son logo et son bouton d'information, qu'on vérifie sur les captures).
    if find("© OpenStreetMap", exact=False):
        fail("la mention de l'appli est affichée sur un fond Mapbox, qui doit montrer la sienne (logo et bouton ⓘ)")

    # Guidage sur la carte Mapbox : vue de guidage, carte déplacée puis recentrée.
    if tap("Démarrer le guidage", timeout=8, required=False):
        if wait_for("Pas maintenant", 6):
            tap("Pas maintenant")
        if not wait_for("Guidage :", 10, exact=False):
            fail("le bandeau de guidage n'apparaît pas sur la carte Mapbox")
        gps.stand(6)
        note_guidance("sur la carte Mapbox, au départ")
        shot("mapbox_guidage_au_depart")
        gps.ride(12, bearing_deg=200.0)
        shot("mapbox_guidage_en_roulant")
        check_alive("pendant le guidage sur la carte Mapbox")
        compass_check("en guidage sur la carte Mapbox")
        shell("input swipe 540 1100 300 800 400")
        time.sleep(1)
        if wait_for("Recentrer", 6):
            shot("mapbox_guidage_carte_deplacee")
            tap("Recentrer")
            gps.ride(5, bearing_deg=200.0)
            if find("Recentrer"):
                fail("sur la carte Mapbox, « Recentrer » reste affiché après avoir recentré")
            shot("mapbox_guidage_recentre")
        else:
            shot("mapbox_guidage_sans_recentrer")
            fail("sur la carte Mapbox, « Recentrer » n'apparaît pas quand on déplace la carte pendant le guidage")
        tap("Arrêter le guidage")
        time.sleep(2)
    else:
        fail("le trajet n'est plus prêt à être suivi après le passage à la carte Mapbox")
    check_alive("après le guidage sur la carte Mapbox")

    # L'appli arrêtée puis rouverte alors que ce fond est choisi : elle doit revenir sur la carte de Mapbox.
    if not mapbox_cold_start(gps):
        return

    # La boussole sur la carte de Mapbox : son cap et sa remise au nord passent par un autre moteur.
    compass_north_up(gps)

    # Un itinéraire tracé au doigt sur la carte de Mapbox : ses appuis ne passent pas par le même moteur.
    mapbox_sketch(gps)

    # Les images satellite, quand l'appli les propose. Mapbox ne les envoie qu'aux comptes qui ont un moyen de
    # paiement : s'il les refuse, l'appli doit le dire et revenir d'elle-même à son plan, pas rester sur une carte noire.
    if MAPBOX_SATELLITE:
        mapbox_satellite(gps)
    # Retour au fond d'avant : la suite de l'essai se fait sans Mapbox.
    if pick_layer(restore):
        time.sleep(8)
        gps.stand(3)
        shot("retour_apres_mapbox")
        if not check_alive(f"au retour sur le fond {restore}"):
            return
        if not find("© OpenStreetMap", exact=False):
            fail(f"de retour sur le fond {restore}, la mention des sources de la carte n'est plus affichée")
    for line in mapbox_log()[already + len(said):]:
        log(f"journal : {line.strip()[:260]}")


def mapbox_sketch(gps):
    """Sur la carte de Mapbox, rouverte sur une carte vierge : on part de sa position, un appui pose l'arrivée,
    l'itinéraire se trace. À la fin, le panneau d'itinéraire est fermé."""
    log("carte Mapbox : itinéraire tracé d'un appui sur la carte")
    if not open_planner():
        return
    time.sleep(2)
    if tap("Partir de ma position", timeout=6, required=False) and gps.wait_for("Touche la carte pour tracer l'itinéraire.", 20):
        tap_map()
        found = wait_route_ready(gps)
        if found:
            wait_route_drawn("tracé au doigt sur la carte Mapbox", timeout=45)
            log(f"tracé au doigt sur la carte Mapbox : {found}")
        else:
            fail("sur la carte Mapbox, un appui sur la carte n'a pas tracé d'itinéraire")
        shot("mapbox_itineraire_trace")
        # Un appui sur le point posé doit le reconnaître, là aussi.
        tap_map()
        if wait_for("Déplacer", 8):
            tap("Ne rien changer", timeout=4, required=False)
        else:
            fail("sur la carte Mapbox, un appui sur un point du tracé ne le reconnaît pas")
    else:
        shot("mapbox_trace_sans_depart")
        fail("sur la carte Mapbox, la position n'a pas été prise comme départ de l'itinéraire")
    # On repart d'une carte vierge pour la suite.
    if tap("Plus d'options", timeout=6, required=False):
        if not tap("Tout effacer", timeout=4, required=False):
            shell("input keyevent KEYCODE_BACK")
    tap("Fermer l'itinéraire", timeout=6, required=False)
    time.sleep(1.5)
    check_alive("après un tracé au doigt sur la carte Mapbox")


def mapbox_cold_start(gps):
    """Arrêt complet de l'appli puis réouverture, le fond « Mapbox » étant choisi : c'est ce que fait un téléphone à
    chaque ouverture une fois ce fond adopté, et la carte de Mapbox est alors la première créée (plus de passage
    par l'autre moteur). Elle doit s'afficher d'elle-même, sans redemander l'accord. Faux si l'appli ne tient pas."""
    log("carte Mapbox : arrêt de l'appli et réouverture sur ce fond")
    before = len(mapbox_log())
    shell(f"am force-stop {PACKAGE}")
    time.sleep(2)
    shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
    gps.stand(18)
    if not check_alive("à la réouverture sur un fond Mapbox"):
        shot("mapbox_reouverture_arret")
        return False
    shot("mapbox_reouverture")
    said = mapbox_log()[before:]
    for line in said[:12]:
        log(f"journal : {line.strip()[:260]}")
    if find("La carte Mapbox"):
        fail("l'accord pour Mapbox est redemandé à la réouverture alors qu'il a déjà été donné")
        tap("Annuler")
        return True
    # L'appli n'écrit sa mention des sources que sur ses autres fonds : affichée, c'est qu'elle a quitté Mapbox.
    if find("© OpenStreetMap", exact=False):
        fail("à la réouverture, l'appli n'est pas revenue sur le fond Mapbox choisi (elle affiche un autre fond)")
    else:
        log("constat : rouverte sur le fond Mapbox, l'appli affiche sa carte sans redemander l'accord")
    # Simple constat : rouverte, la carte peut se contenter de ce que le kit avait gardé en mémoire.
    if not any("arrivent" in line for line in said):
        log("constat : à la réouverture, aucune demande de tuile aboutie n'a été notée dans le journal")
    if any("refusée par Mapbox" in line for line in said):
        fail("à la réouverture, Mapbox refuse d'envoyer sa carte de plein air")
    return True


def mapbox_satellite(gps):
    """Le fond « Mapbox Satellite » : ou bien Mapbox envoie ses images, ou bien il les refuse (compte sans moyen de
    paiement) et l'appli doit alors le dire et revenir à son plan. Les deux issues sont bonnes ; une carte laissée
    noire ne l'est pas."""
    before = len(mapbox_log())
    if not pick_layer("Mapbox Satellite"):
        return
    # Le message de l'appli ne reste qu'une dizaine de secondes : on le guette dès maintenant.
    told = wait_for("Mapbox n'envoie pas", 30, exact=False)
    shot("mapbox_satellite")
    said = mapbox_log()[before:]
    refusals = [line for line in said if "status code 4" in line]
    gave_up = any("refusée par Mapbox" in line for line in said)
    for line in said[:6] + [line for line in said[6:] if "refusée par Mapbox" in line]:
        log(f"journal : {line.strip()[:260]}")
    if not check_alive("avec le fond Mapbox Satellite"):
        return
    if told or gave_up:
        log(f"constat : Mapbox refuse ses images satellite à ce compte ({len(refusals)} refus dans le journal) ; l'appli l'a dit et a quitté ce fond")
        if not told:
            log("constat : le message « Mapbox n'envoie pas cette carte » n'a pas été vu à l'écran (il ne reste que dix secondes)")
        if not gave_up:
            fail("l'appli annonce le refus de Mapbox sans l'avoir noté dans son journal")
        time.sleep(4)
        gps.stand(3)
        shot("mapbox_satellite_refuse")
        # Revenue à son plan, l'appli écrit de nouveau la mention des sources de la carte.
        if not find("© OpenMapTiles", exact=False):
            fail("après le refus de Mapbox, l'appli n'est pas revenue à son plan (mention « © OpenMapTiles » absente)")
    elif len(refusals) >= 4:
        fail(f"Mapbox refuse les images satellite ({len(refusals)} refus dans le journal) et l'appli reste sur ce fond sans rien dire")
    else:
        time.sleep(8)
        gps.stand(3)
        shot("mapbox_satellite_images")
        log("constat : Mapbox envoie ses images satellite à ce compte, le fond s'affiche")


def tap_map(x=540, y=640):
    """Un appui sur la carte. Par défaut quelques centaines de mètres au nord de la position, que la carte suit."""
    shell(f"input tap {x} {y}")
    time.sleep(1.5)


def planner_figures():
    """Ce qu'annonce le panneau d'itinéraire (« 2,4 km, 12 min, 45 m de dénivelé »), ou None s'il n'annonce rien."""
    for _, description, _ in nodes():
        if description.endswith(" de dénivelé"):
            return description
    return None


def wait_route_ready(gps=None, previous=None, timeout=60):
    """Attend qu'un itinéraire soit prêt à être suivi : le panneau propose alors ses « Détails ».

    Avec [previous] (ce qu'annonçait l'itinéraire d'avant), attend aussi que les chiffres aient changé : c'est la
    preuve que l'itinéraire a été refait après une retouche du tracé. Renvoie les chiffres annoncés, ou None."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if gps is not None:
            gps.send()
        if find("Détails"):
            figures = planner_figures()
            if figures and figures != previous:
                return figures
        time.sleep(1)
    return None


def open_planner():
    """Ouvre la création d'itinéraire depuis la carte. Faux si le panneau ne s'ouvre pas."""
    if not tap("Itinéraire", timeout=10, required=False):
        shot("itineraire_bouton_absent")
        fail("le bouton « Itinéraire » est introuvable sur la carte")
        return False
    if not wait_for("Nouvel itinéraire", 10):
        shot("itineraire_panneau_absent")
        fail("le panneau d'itinéraire ne s'ouvre pas")
        return False
    return True


def route_by_address(gps):
    """Itinéraire vers un lieu cherché en ligne, calculé sur le téléphone : réglages du tracé, détail,
    enregistrement, affiche à partager, puis guidage."""
    log("itinéraire : recherche d'un lieu, tracé, enregistrement, affiche, guidage")
    if not open_planner():
        return
    shot("itineraire_vide")
    # Une carte vierge : le panneau dit comment commencer.
    if not find("Touche la carte pour placer le départ."):
        fail("le panneau d'itinéraire ne dit pas comment commencer (toucher la carte)")
    tap("Chercher un lieu")
    wait_keyboard()
    if not type_text("gare de corte"):
        log("la saisie de l'adresse n'est pas arrivée entière dans le champ de recherche")
    found_place = wait_for("Gare de Corte", 25)
    # Le service d'adresses ne répond pas toujours du premier coup aux machines de la CI (fabrication n° 28) :
    # l'appli propose alors de réessayer, et on le fait comme le ferait quelqu'un, deux fois au plus.
    for _ in range(2):
        if found_place or not find("Réessayer"):
            break
        log("le service d'adresses n'a pas répondu : nouvel essai")
        time.sleep(4)
        tap("Réessayer", required=False)
        found_place = wait_for("Gare de Corte", 25)
    if not found_place:
        shot("itineraire_recherche_sans_resultat")
        fail("la recherche d'adresse ne propose pas la gare de Corte")
        shell("input keyevent KEYCODE_BACK")
        shell("input keyevent KEYCODE_BACK")
        tap("Fermer l'itinéraire", required=False)
        return
    shot("itineraire_recherche")
    # Le lieu choisi devient l'arrivée ; sur une carte vierge, l'itinéraire part de la position. Rien d'autre à
    # toucher : il se calcule seul, et la carte se cadre dessus.
    tap("Gare de Corte")
    figures = wait_route_ready(gps)
    time.sleep(3)
    if figures:
        wait_route_drawn("vers la gare de Corte")
    # Cette capture sert aux images du dépôt et de la fiche Google Play : le GPS y est montré tel qu'il est en vrai,
    # en train de parler (sans position depuis six secondes, la pastille dirait « Recherche GPS »).
    gps.stand(3)
    shot("itineraire_trace")
    if not figures:
        fail("aucun itinéraire calculé vers la gare de Corte")
        tap("Fermer l'itinéraire", required=False)
        return
    log(f"itinéraire vers la gare de Corte : {figures}")

    # Ce qu'on privilégie se choisit dans une pastille ; l'itinéraire est refait aussitôt.
    if tap("Itinéraire : Le plus sûr", timeout=6, required=False):
        if tap("Le plus rapide", timeout=6, required=False):
            if not wait_for("Itinéraire : Le plus rapide", 8):
                fail("la pastille ne montre pas « Le plus rapide » après l'avoir choisi")
            fast = wait_route_ready(gps)
            log(f"le même, au plus rapide : {fast}")
            if not fast:
                fail("aucun itinéraire après avoir choisi « Le plus rapide »")
            # On revient au choix de départ, pour la suite de l'essai.
            if tap("Itinéraire : Le plus rapide", timeout=6, required=False) and tap("Le plus sûr", timeout=6, required=False):
                if not wait_route_ready(gps):
                    fail("aucun itinéraire après être revenu à « Le plus sûr »")
            else:
                fail("impossible de revenir à « Le plus sûr »")
        else:
            fail("la liste des préférences d'itinéraire ne propose pas « Le plus rapide »")
            shell("input keyevent KEYCODE_BACK")
    else:
        fail("la pastille « Le plus sûr » est absente du panneau d'itinéraire")

    # Le détail se déplie (profil, nature des voies), puis se replie.
    if tap("Détails", timeout=6, required=False):
        if not wait_for("Voir la carte", 6):
            fail("le détail de l'itinéraire ne se déplie pas")
        time.sleep(2)
        shot("itineraire_details")
        tap("Voir la carte", timeout=6, required=False)
        if not wait_for("Détails", 6):
            fail("le panneau d'itinéraire ne se replie pas")
        time.sleep(2)
    else:
        fail("le bouton « Détails » du panneau d'itinéraire est absent")

    save_route()
    route_poster()

    tap("Démarrer le guidage")
    if wait_for("Pas maintenant", 6):
        tap("Pas maintenant")
    if not wait_for("Guidage :", 10, exact=False):
        fail("le bandeau de guidage n'apparaît pas")
    # À l'arrêt (le GPS continue d'envoyer la même position) : la flèche montre déjà où part l'itinéraire.
    gps.stand(5)
    note_guidance("au départ")
    shot("guidage_au_depart")
    # En roulant : la carte suit dans le sens de la marche, inclinée, la flèche vers le bas de l'écran.
    gps.ride(12, bearing_deg=200.0)
    note_guidance("en roulant")
    shot("guidage_sur_la_carte")
    compass_check("en guidage")
    # On déplace la carte : le bouton « Recentrer » doit apparaître, et ramener à la vue de guidage.
    shell("input swipe 540 1100 300 800 400")
    time.sleep(1)
    if wait_for("Recentrer", 6):
        shot("guidage_carte_deplacee")
        tap("Recentrer")
        gps.ride(4, bearing_deg=200.0)
        if find("Recentrer"):
            fail("le bouton « Recentrer » reste affiché après avoir recentré la carte")
    else:
        shot("guidage_sans_recentrer")
        fail("le bouton « Recentrer » n'apparaît pas quand on déplace la carte pendant le guidage")
    tap("Arrêter le guidage")
    time.sleep(2)
    shot("carte_apres_guidage")
    check_alive("après le guidage")
    saved_routes(gps)


def sketch_route(gps):
    """Un itinéraire tracé au doigt, sans réseau : on part de sa position, un appui sur la carte pose l'arrivée,
    le point se déplace, l'itinéraire se referme en boucle, puis on annule et on efface tout.

    Le panneau d'itinéraire est ouvert sur une carte vierge ; il l'est encore à la fin."""
    log("itinéraire : tracé au doigt (point posé, déplacé, boucle, annuler, tout effacer)")
    if not wait_for("Touche la carte pour placer le départ.", 8):
        shot("trace_sans_consigne")
        fail("sur une carte vierge, le panneau ne dit pas de toucher la carte pour placer le départ")
    if not tap("Partir de ma position", timeout=6, required=False):
        fail("« Partir de ma position » est absent du panneau d'itinéraire")
        return
    if not gps.wait_for("Touche la carte pour tracer l'itinéraire.", 20):
        shot("trace_sans_depart")
        fail("la position n'a pas été prise comme départ de l'itinéraire")
        return
    # Un appui sur la carte : l'arrivée. Le tracé suit les routes, et l'itinéraire se prépare tout seul.
    tap_map()
    first = wait_route_ready(gps)
    if not first:
        shot("trace_sans_itineraire")
        fail("un appui sur la carte n'a pas tracé d'itinéraire depuis la position")
        return
    wait_route_drawn("tracé au doigt")
    shot("itineraire_trace_au_doigt")
    log(f"tracé au doigt : {first}")

    # Un appui sur le point posé : on peut le déplacer ou le supprimer.
    tap_map()
    if wait_for("Déplacer", 8) and find("Supprimer"):
        shot("itineraire_point_choisi")
        tap("Déplacer")
        if not wait_for("Touche l'endroit où le mettre.", 6):
            fail("après « Déplacer », le panneau ne dit pas de toucher le nouvel endroit")
        tap_map(760, 820)
        moved = wait_route_ready(gps, previous=first)
        shot("itineraire_point_deplace")
        if not moved:
            fail("l'itinéraire n'a pas été refait après le déplacement d'un point")
            return
        log(f"point déplacé : {moved}")
    else:
        shot("trace_point_non_reconnu")
        fail("un appui sur un point du tracé ne propose pas de le déplacer ni de le supprimer")
        tap("Ne rien changer", timeout=3, required=False)
        moved = first

    # Boucle : l'itinéraire revient à son départ.
    if not tap("Boucle", timeout=8, required=False):
        shot("boucle_bouton_absent")
        fail("la pastille « Boucle » est absente du panneau d'itinéraire")
        return
    loop = wait_route_ready(gps, previous=moved)
    time.sleep(2)
    shot("itineraire_boucle")
    if not loop:
        fail("aucune boucle calculée")
        return
    log(f"boucle : {loop}")
    # Une boucle qui s'arrête à son retour n'est pas un trajet « qui repasse par son départ puis continue ».
    if find("Repasse par le départ", exact=False):
        fail("une simple boucle est annoncée comme repassant par son départ")
    check_alive("après le calcul d'une boucle")

    # Annuler : la boucle redevient un aller simple.
    if tap("Annuler le dernier geste", timeout=6, required=False):
        undone = wait_route_ready(gps, previous=loop)
        if not undone:
            shot("annuler_sans_effet")
            fail("« Annuler » n'a pas défait la boucle")
        else:
            log(f"boucle annulée : {undone}")
    else:
        fail("le bouton « Annuler le dernier geste » est absent de la carte pendant le tracé")

    # Tout effacer, depuis le menu : la carte redevient vierge.
    if tap("Plus d'options", timeout=6, required=False) and tap("Tout effacer", timeout=6, required=False):
        if not wait_for("Touche la carte pour placer le départ.", 8):
            shot("effacer_sans_effet")
            fail("« Tout effacer » ne rend pas une carte vierge")
    else:
        fail("le menu du panneau d'itinéraire ne propose pas « Tout effacer »")
        shell("input keyevent KEYCODE_BACK")
    check_alive("après le tracé au doigt")


def save_route():
    """« Enregistrer », en bas du panneau : l'itinéraire se retrouvera dans l'onglet « Trajets »."""
    if not tap("Enregistrer", timeout=6, required=False):
        shot("itineraire_sans_bouton_enregistrer")
        fail("le bouton « Enregistrer » est introuvable en bas du panneau d'itinéraire")
        return
    if not wait_for("Enregistrer l'itinéraire", 6):
        fail("la fenêtre d'enregistrement de l'itinéraire ne s'ouvre pas")
        return
    tap("Enregistrer")
    if not wait_for("Itinéraire enregistré", 8, exact=False):
        log("pas de message de confirmation après l'enregistrement de l'itinéraire")
    # Enregistré tel quel, il n'y a plus à proposer de l'enregistrer encore.
    if not wait_for("Enregistré", 6):
        fail("après l'enregistrement, le bouton ne dit pas « Enregistré »")
    check_alive("après l'enregistrement d'un itinéraire")


def saved_routes(gps):
    """L'onglet « Trajets » : l'itinéraire enregistré s'y retrouve, se renomme et se rouvre sur la carte."""
    log("onglet « Trajets » : retrouver, renommer et rouvrir l'itinéraire enregistré")
    if not tap("Trajets", timeout=8, required=False):
        fail("l'onglet « Trajets » est absent de la barre du bas")
        return
    if not wait_for("Mes trajets", 10):
        shot("trajets_absent")
        fail("l'écran des trajets enregistrés ne s'affiche pas")
        tap("Rouler", required=False)
        return
    if not wait_for("Enregistré aujourd'hui", 10, exact=False):
        shot("trajets_vide")
        fail("l'itinéraire enregistré n'apparaît pas dans l'onglet « Trajets »")
        tap("Rouler", required=False)
        return
    time.sleep(2)
    shot("trajets")
    # La distance annoncée par la liste : le trajet rouvert devra afficher exactement la même.
    distance = wait_for_pattern(r"\d+(,\d)? k?m", 4)

    # Renommer, depuis le menu de la ligne.
    name = "Boucle essai"
    if tap("Actions pour", timeout=6, exact=False, required=False) and tap("Renommer", timeout=6, required=False):
        if wait_for("Renommer le trajet", 6):
            field = text_field()
            if field:
                x, y = (field[1][0] + field[1][2]) // 2, (field[1][1] + field[1][3]) // 2
                shell(f"input tap {x} {y}")
                wait_keyboard()
            if not type_text(name):
                log("le nouveau nom n'est pas arrivé entier dans le champ")
            tap("Enregistrer")
            if wait_for(name, 8):
                shot("trajets_renomme")
            else:
                shot("trajets_non_renomme")
                fail("le trajet renommé ne porte pas son nouveau nom dans la liste")
                name = None
        else:
            fail("la fenêtre « Renommer le trajet » ne s'ouvre pas")
            name = None
    else:
        fail("le menu d'un trajet enregistré (renommer, partager, supprimer) est introuvable")
        name = None
    check_alive("après le renommage d'un trajet")

    # Un appui rouvre le trajet sur la carte, prêt à être suivi.
    opened = tap(name) if name else tap("Enregistré aujourd'hui", exact=False)
    if opened and wait_for("Démarrer le guidage", 15):
        time.sleep(3)
        wait_route_drawn("du trajet rouvert")
        shot("trajet_rouvert")
        if name and not find(name):
            fail("le trajet rouvert n'affiche pas son nom dans le panneau d'itinéraire")
        if not distance:
            fail("la liste des trajets n'affiche pas la distance du trajet")
        else:
            figures = planner_figures()
            if not figures or not figures.startswith(distance + ","):
                fail(f"le trajet rouvert n'annonce pas la distance de la liste ({distance}) : il annonce « {figures} »")
        # Le trajet est ouvert, la carte hors ligne affichée : c'est le moment d'essayer une carte de Mapbox.
        if MAPBOX_SHOW:
            mapbox_display(gps, restore="Vélo hors ligne")
    else:
        shot("trajet_non_rouvert")
        fail("un appui sur un trajet enregistré ne le rouvre pas sur la carte")
    tap("Fermer l'itinéraire", timeout=6, required=False)
    time.sleep(1)
    if find("Mes trajets"):
        tap("Rouler", required=False)
    check_alive("après la réouverture d'un trajet")


def route_poster():
    """La feuille de partage : l'affiche de l'itinéraire doit se dessiner, avec son fond de carte."""
    log("itinéraire : affiche à partager")
    if not (tap("Plus d'options", timeout=8, required=False) and tap("Partager l'itinéraire", timeout=6, required=False)):
        fail("le menu du panneau d'itinéraire ne propose pas « Partager l'itinéraire »")
        shell("input keyevent KEYCODE_BACK")
        return
    if not wait_for("Partager l'affiche", 10):
        shot("partage_absent")
        fail("la feuille de partage de l'itinéraire ne s'ouvre pas")
        return
    ready = wait_for("Aperçu de l'affiche", 15)
    # Le fond de carte arrive ensuite (quelques secondes avec du réseau).
    with_map = wait_for("Voilà ce que tes amis recevront.", 25)
    shot("itineraire_affiche")
    if not ready:
        fail("l'affiche de l'itinéraire n'a pas été dessinée")
    elif not with_map:
        # Pas un échec : sans réseau (ou serveur de tuiles lent), l'affiche montre le tracé seul.
        log("affiche dessinée sans fond de carte (réseau lent ou absent)")
    else:
        log("affiche dessinée avec son fond de carte")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1)
    if find("Partager l'affiche"):
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
    check_alive("après la préparation de l'affiche")


def ride_end_stops_guidance(gps):
    """La sortie vient d'être terminée alors qu'un guidage était en cours, et la carte est revenue à l'écran : le
    bandeau de guidage et le tracé doivent avoir disparu avec elle (signalé par l'auteur, version 0.10.45 : « quand
    je termine, on a encore l'itinéraire et la fenêtre verte en haut »)."""
    gps.stand(4)
    shot("carte_apres_terminer")
    if not wait_for("Démarrer", 10):
        fail("après « Terminer », la carte n'est pas revenue avec son bouton « Démarrer »")
        return
    banner = guidance_banner()
    if banner is not None:
        fail(f"après « Terminer », le bandeau de guidage est encore affiché (« {banner} »)")
        tap("Arrêter le guidage", timeout=3, required=False)
        return
    drawn = route_pixels()
    if drawn is not None and drawn >= 150:
        fail(f"après « Terminer », l'itinéraire est encore dessiné sur la carte ({drawn} points bleus)")
    else:
        log(f"après « Terminer » : plus de bandeau de guidage, plus de tracé sur la carte ({drawn} points bleus)")


def online():
    """Vrai si le téléphone atteint Internet : Android a validé un de ses réseaux ou, à défaut, un nom se résout."""
    for line in shell("dumpsys connectivity", timeout=60).splitlines():
        if "NetworkAgentInfo" not in line:
            continue
        for capabilities in re.findall(r"Capabilities: ([A-Z0-9_&]+)", line):
            names = capabilities.split("&")
            if "VALIDATED" in names and "INTERNET" in names:
                return True
    # Second signe, indépendant du premier : le nom d'un serveur se résout. Les réponses au ping sont filtrées sur
    # les machines de GitHub ; seule compte la première ligne, qui donne l'adresse trouvée.
    return "PING github.com (" in shell("ping -c 1 -W 2 github.com 2>&1", timeout=30)


def wait_online(timeout):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if online():
            return True
        time.sleep(3)
    return False


def network_or_give_up():
    """L'émulateur de la CI démarre parfois sans réseau utilisable : son Wi-Fi ne résout aucun nom, et le réseau
    mobile n'est pas toujours là pour prendre le relais (fabrications n° 30 et 31). Sans réseau, ni fond de carte,
    ni cartes hors ligne, ni recherche d'adresse : l'essai ne dirait rien de l'appli.

    On attend le réseau, on le relance par le mode avion, et s'il ne vient toujours pas on le note dans un
    fichier : la CI recommence alors une fois, sur un émulateur neuf."""
    if os.path.exists(NO_NETWORK):
        os.remove(NO_NETWORK)
    if wait_online(45):
        return True
    log("pas de réseau sur l'émulateur : on le relance par le mode avion")
    shell("cmd connectivity airplane-mode enable")
    time.sleep(6)
    shell("cmd connectivity airplane-mode disable")
    if wait_online(75):
        log("réseau rétabli après le mode avion")
        return True
    with open(NO_NETWORK, "w", encoding="utf-8") as f:
        f.write("Émulateur sans réseau utilisable : aucun réseau validé par Android, aucun nom résolu.\n")
    return False


def waiting_announcement():
    """Ce que l'écran dit d'un téléchargement qu'Android retient : « wifi » (il attend le Wi-Fi), « reseau » (il
    attend un réseau), « muet » (l'ancien défaut : « va démarrer… », sans explication), ou None s'il est parti."""
    if find("En attente du Wi-Fi", exact=False):
        return "wifi"
    if find("En attente du réseau", exact=False):
        return "reseau"
    if find("Le téléchargement va démarrer…"):
        return "muet"
    return None


def allow_mobile_data():
    """Désactive « Wi-Fi uniquement », tout en bas de l'écran des cartes hors ligne, puis remonte en haut de page."""
    row = None
    for _ in range(10):
        row = find("épargner ton forfait", exact=False)
        # Assez haut dans l'écran pour être touché franchement (pas sous la barre du bas).
        if row and (row[1] + row[3]) // 2 < 2000:
            break
        shell("input swipe 540 1800 540 800 300")
        time.sleep(0.7)
    if not row or not tap("épargner ton forfait", timeout=5, exact=False, required=False):
        fail("le réglage « Wi-Fi uniquement » est introuvable sur l'écran des cartes hors ligne")
    for _ in range(8):
        shell("input swipe 540 700 540 2000 250")
        time.sleep(0.5)


def wait_gone(label, timeout=20):
    """Attend qu'un texte ait disparu de l'écran."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if not find(label, exact=False):
            return True
        time.sleep(1)
    return False


def offline_maps(gps):
    """Télécharge la carte d'une région (d'abord sans Wi-Fi : elle doit dire qu'elle l'attend), l'affiche, puis
    vérifie que tout marche en mode avion."""
    log("cartes hors ligne : téléchargement d'une région")
    tap("Réglages")
    time.sleep(1)
    # L'écran des réglages a pu rester défilé vers le bas : on remonte en haut de page.
    for _ in range(3):
        shell("input swipe 540 700 540 2000 250")
        time.sleep(0.6)
    tap("Ouvrir")
    if not wait_for("Cartes hors ligne", 10):
        fail("l'écran des cartes hors ligne ne s'ouvre pas")
        return
    if not wait_for(f"Télécharger {REGION}", 40):
        shot("cartes_liste_indisponible")
        fail("la liste des cartes hors ligne ne s'affiche pas (catalogue introuvable ?)")
        shell("input keyevent KEYCODE_BACK")
        return
    shot("cartes_hors_ligne_liste")
    # D'abord sans Wi-Fi. Le réglage « Wi-Fi uniquement » est actif : Android garde le téléchargement en attente,
    # et l'appli doit le dire, au lieu de rester sur « Le téléchargement va démarrer… ».
    shell("svc wifi disable")
    time.sleep(5)
    tap(f"Télécharger {REGION}")
    wait_for("En attente du", 30, exact=False)
    shot("cartes_hors_ligne_attente_du_wifi")
    said = waiting_announcement()
    if said == "wifi":
        log("sans Wi-Fi : l'appli annonce qu'elle attend le Wi-Fi")
    elif said == "reseau":
        # Le réseau mobile de l'émulateur ne donne pas toujours accès à Internet (fabrication n° 32) : sans
        # Wi-Fi, le téléphone n'a alors plus de réseau du tout, et c'est ce que l'appli doit dire.
        log("sans Wi-Fi, et sans Internet par le réseau mobile : l'appli annonce qu'elle attend le réseau")
    elif said == "muet":
        fail("sans Wi-Fi, l'appli reste sur « Le téléchargement va démarrer… » sans dire ce qu'elle attend")
    else:
        # Android n'a pas compté le réseau mobile de l'émulateur comme un forfait : il n'y avait rien à attendre.
        log("constat : sans Wi-Fi, le téléchargement est parti quand même (attente du Wi-Fi non vérifiée)")
    # Le Wi-Fi revient : le téléchargement doit partir tout seul.
    shell("svc wifi enable")
    wifi_back = time.time()
    time.sleep(5)
    shot("cartes_hors_ligne_telechargement")
    installed = False
    forced = False
    deadline = time.time() + 480
    while time.time() < deadline:
        if find(f"Supprimer {REGION}"):
            installed = True
            break
        if find("Réessayer"):
            break
        if not forced and time.time() - wifi_back > 75 and find("En attente du Wi-Fi", exact=False):
            # Le Wi-Fi de l'émulateur ne revient pas toujours (fabrication n° 30 : il n'en a jamais eu, et la
            # carte ne s'est pas téléchargée). On autorise alors le forfait dans l'appli, qui doit relancer
            # d'elle-même ce qui attendait.
            forced = True
            log("le Wi-Fi de l'émulateur ne revient pas : « Wi-Fi uniquement » désactivé dans l'appli")
            allow_mobile_data()
            if not wait_gone("En attente du Wi-Fi", 40):
                shot("cartes_hors_ligne_forfait_sans_effet")
                fail("« Wi-Fi uniquement » désactivé, le téléchargement attend toujours le Wi-Fi")
        time.sleep(4)
    shot("cartes_hors_ligne_installee")
    if not installed:
        fail("la carte hors ligne n'a pas été installée (téléchargement trop long ou en échec)")
        shell("input keyevent KEYCODE_BACK")
        return
    log("carte hors ligne installée")
    if not tap("Utiliser la carte hors ligne", timeout=10):
        return
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1)
    tap("Rouler")
    gps.stand(10)
    shot("carte_velo_hors_ligne")
    check_alive("avec la carte hors ligne")

    route_by_address(gps)

    log("mode avion : la carte et l'altitude doivent fonctionner sans réseau")
    shell("cmd connectivity airplane-mode enable")
    try:
        time.sleep(3)
        shell(f"am force-stop {PACKAGE}")
        time.sleep(2)
        shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
        gps.stand(12)
        shot("mode_avion_carte")
        if not check_alive("au redémarrage en mode avion"):
            return

        log("mode avion : itinéraire tracé au doigt, puis « Aller ici » et guidage avec enregistrement")
        guided = False
        gps.route_start = (gps.lat, gps.lon)
        if open_planner():
            time.sleep(2)
            sketch_route(gps)
            tap("Fermer l'itinéraire", timeout=6, required=False)
            time.sleep(1.5)
            # Panneau fermé, un appui long sur la carte (quelques centaines de mètres au nord de la position)
            # propose d'y aller : l'itinéraire part de la position.
            shell("input swipe 540 640 540 640 1400")
            time.sleep(1)
            if wait_for("Aller ici", 8):
                tap("Aller ici")
                found = wait_route_ready(gps)
                if found:
                    wait_route_drawn("calculé en mode avion")
                shot("mode_avion_itineraire")
                if found:
                    log(f"itinéraire hors ligne : {found}")
                    tap("Démarrer le guidage")
                    # Le guidage propose d'enregistrer la sortie : on accepte, c'est elle qui sert à la suite.
                    if wait_for("Enregistrer aussi la sortie ?", 6):
                        tap("Enregistrer")
                        guided = True
                else:
                    fail("aucun itinéraire calculé hors ligne")
                    tap("Fermer l'itinéraire", required=False)
            else:
                shot("mode_avion_sans_aller_ici")
                fail("un appui long sur la carte ne propose pas « Aller ici »")
                shell("input keyevent KEYCODE_BACK")
        if not guided:
            tap("Démarrer")
        if wait_for("Plus tard", 4):
            tap("Plus tard")
        if not wait_for("Pause", 15):
            fail("la sortie en mode avion ne démarre pas")
            return
        if guided and not wait_for("Guidage :", 10, exact=False):
            fail("le guidage hors ligne n'est pas affiché pendant la sortie")
        if guided:
            note_guidance("hors ligne")
        gps.ride(45, bearing_deg=200.0)
        altitude = read_altitude()
        log(f"altitude affichée en mode avion : {altitude} m")
        shot("mode_avion_guidon")
        # Le GPS simulé ne donne aucune altitude : si un nombre s'affiche, il vient du relief hors ligne.
        if altitude is None or not (300 <= altitude <= 800):
            fail(f"altitude hors ligne absente ou invraisemblable à Corte : {altitude}")
        tap("Carte")
        gps.ride(6, bearing_deg=200.0)
        shot("mode_avion_carte_en_roulant")
        if guided:
            compass_check("en guidage hors ligne")
        # Le guidage n'est pas arrêté à la main : « Terminer » doit l'arrêter avec la sortie.
        tap("Données")
        long_press("Terminer")
        time.sleep(8)
        shot("mode_avion_detail_de_la_sortie")
        if not wait_for("Altitude issue du relief hors ligne", 15):
            fail("la sortie n'a pas été recalée sur le relief hors ligne")
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
        tap("Rouler")
        if guided:
            ride_end_stops_guidance(gps)
    finally:
        shell("cmd connectivity airplane-mode disable")
        time.sleep(8)


def main():
    apk = sys.argv[1]
    os.makedirs(OUT, exist_ok=True)
    if not network_or_give_up():
        fail("l'émulateur n'a aucun réseau utilisable : essai impossible (ce n'est pas l'appli)")
        return
    gps = Gps()

    log("installation")
    result = run(["adb", "install", "-r", "-g", apk], timeout=240)
    log(result.stdout.decode("utf-8", "replace").strip()[-200:])
    if b"Success" not in result.stdout:
        fail("installation de l'APK refusée")
        return
    adb("logcat", "-c")
    gps.send()
    # Plus de fenêtres « … isn't responding » ni « … keeps stopping » : Android arrête alors lui-même une appli qui
    # ne répond plus, au lieu de demander quoi faire. L'écran d'accueil de l'émulateur, quand il se bloque, cesse
    # ainsi de se poser devant l'appli toutes les cinq secondes (fabrication n° 40). VeloGo est logé à la même
    # enseigne : s'il ne répondait plus, il serait arrêté, et l'essai le verrait (appli arrêtée, puis finish).
    shell("settings put global hide_error_dialogs 1")
    # L'émulateur vient de démarrer : on laisse l'écran d'accueil finir de s'installer, et on écarte la fenêtre
    # « Pixel Launcher isn't responding » si elle est déjà là.
    time.sleep(8)
    screen()

    log("démarrage de l'appli")
    shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
    foreground["garde"] = True
    time.sleep(10)
    if not check_alive("après le démarrage"):
        shot("carte_au_demarrage")
        return
    # Une sortie restée « en cours » (redémarrage imprévu de l'émulateur) : on la termine pour repartir d'un état connu.
    if find("Sortie interrompue"):
        log("une sortie interrompue traînait : on la termine")
        tap("Terminer")
        time.sleep(4)
        tap("Rouler", required=False)
    if not wait_for("Démarrer", 30):
        fail("le bouton « Démarrer » n'apparaît pas")
    # Le GPS n'a encore rien envoyé : c'est le moment de vérifier ce que l'appli fait en l'attendant.
    approximate_position(gps)
    gps.stand(4)
    shot("carte_au_demarrage")
    if not gps.wait_for("GPS ±", 25, exact=False):
        fail("aucune position GPS reçue par l'appli")
    else:
        gps_sheet_when_fixed(gps)

    log("démarrage d'une sortie")
    # Filmé : Google Play demande une courte vidéo de ce que fait le service d'enregistrement.
    video = start_video("enregistrement_d_une_sortie")
    tap("Démarrer")
    # Première fois : explication sur l'économie de batterie.
    if wait_for("Plus tard", 6):
        shot("explication_batterie")
        tap("Plus tard")
    if not wait_for("Pause", 20):
        fail("l'enregistrement ne démarre pas (bouton « Pause » absent)")
    check_alive("après « Démarrer »")
    gps.ride(6)
    # La notification d'enregistrement, telle qu'on la voit en tirant le volet du haut de l'écran.
    shell("cmd statusbar expand-notifications")
    time.sleep(3)
    shot("notification_d_enregistrement")
    shell("cmd statusbar collapse")
    time.sleep(1.5)
    stop_video(video)

    gps.ride(60)
    shot("guidon_en_roulant")
    gps.ride(40)
    km = read_km()
    expected = gps.distance / 1000.0
    log(f"distance affichée : {km} km ; distance simulée : {expected:.2f} km")
    if km is None:
        fail("distance illisible sur l'écran guidon")
    elif not (expected * 0.85 <= km <= expected * 1.1):
        fail(f"distance affichée {km} km trop loin des {expected:.2f} km simulés")

    log("carte pendant la sortie")
    tap("Carte")
    gps.ride(8)
    shot("carte_avec_trace")
    check_alive("sur la carte")
    weather(gps)
    compass_north_up(gps)

    log("pause automatique à l'arrêt")
    tap("Données")
    gps.stand(12)
    shot("guidon_a_l_arret")
    if not find("À L'ARRÊT"):
        fail("la pause automatique ne s'affiche pas à l'arrêt")
    gps.ride(15)

    log("pause manuelle puis reprise")
    tap("Pause")
    if not wait_for("Reprendre", 10):
        fail("le bouton « Reprendre » n'apparaît pas après « Pause »")
    shot("guidon_en_pause")
    tap("Reprendre")
    gps.ride(10)

    log("fin de la sortie")
    long_press("Terminer")
    time.sleep(6)
    shot("detail_de_la_sortie")
    check_alive("après « Terminer »")
    if not wait_for("DISTANCE", 15):
        fail("l'écran de détail de la sortie ne s'affiche pas")
    time.sleep(8)
    shot("detail_apres_recalage_altitude")
    segment_from_ride()

    log("historique")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(2)
    shot("historique")
    if not wait_for("Mes sorties", 10):
        fail("l'historique ne s'affiche pas")
    statistics()

    log("mise en arrière-plan puis retour (sauvegarde de l'état de l'interface)")
    shell("input keyevent KEYCODE_HOME")
    time.sleep(4)
    shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
    time.sleep(3)
    check_alive("au retour d'arrière-plan")

    log("réglages")
    tap("Réglages")
    time.sleep(1)
    shot("reglages")
    # La page s'allonge au fil des jalons : on la fait défiler jusqu'à ce que le bouton soit à l'écran, où qu'il soit.
    # « À l'écran » : au-dessus de la barre d'onglets. La liste défile sous elle, et un élément qui s'y trouve est
    # encore annoncé comme affiché alors qu'on ne peut pas le toucher (fabrication n° 44 : l'appui destiné à « Voir »
    # est tombé sur la barre, rien ne s'est ouvert, et la touche Retour a quitté les réglages).
    for _ in range(12):
        if above_tab_bar(find("Voir")):
            break
        shell("input swipe 540 1700 540 900 300")
        time.sleep(0.7)
    shot("reglages_bas_de_page")
    if tap("Voir", timeout=5, required=False):
        time.sleep(1)
        shot("sources_et_licences")
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
    else:
        fail("le bouton « Voir » des sources et licences est introuvable")
    if tap("Lire", timeout=5, required=False):
        if not wait_for("Politique de confidentialité de VeloGo", 10):
            fail("la politique de confidentialité ne s'affiche pas")
        shot("confidentialite")
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
    else:
        fail("le bouton « Lire » de la confidentialité est introuvable dans les réglages")

    log("fonds de carte")
    tap("Rouler")
    time.sleep(2)
    for layer, name in (("CyclOSM", "cyclosm"), ("Plan IGN", "plan_ign"), ("Photos aériennes", "photos_aeriennes"), ("Plan", "plan")):
        if pick_layer(layer):
            time.sleep(9)
            shot(f"fond_{name}")
            check_alive(f"avec le fond {layer}")
    mapbox_offer()

    offline_maps(gps)

    log("sortie interrompue (appli tuée pendant l'enregistrement)")
    tap("Rouler", required=False)
    tap("Démarrer")
    if wait_for("Plus tard", 4):
        tap("Plus tard")
    if wait_for("Pause", 15):
        gps.ride(30)
        shell(f"am force-stop {PACKAGE}")
        time.sleep(2)
        shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
        time.sleep(6)
        shot("sortie_interrompue")
        if wait_for("Sortie interrompue", 10):
            tap("Terminer")
            time.sleep(5)
            shot("sortie_interrompue_enregistree")
        else:
            fail("la sortie interrompue n'est pas proposée au redémarrage")
    else:
        fail("la seconde sortie ne démarre pas")
    check_alive("à la fin")
    app_icon()
    first_opening()
    if len(sys.argv) > 2:
        play_version(sys.argv[2], gps)


def first_opening():
    """Première ouverture : tant que la position n'est pas autorisée, l'appli dit ce qu'elle en fera avant de la
    demander, et donne accès à sa politique de confidentialité. On retire donc l'autorisation (Android arrête
    alors l'appli), on rouvre, on regarde, puis on la rend."""
    log("explication avant la demande de position")
    # Arrêt complet d'abord : retirer une autorisation à une appli ouverte la fait redémarrer là où elle en était
    # (ici, sur le détail de la dernière sortie), alors qu'une première ouverture commence sur la carte.
    shell(f"am force-stop {PACKAGE}")
    time.sleep(1)
    for permission in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"):
        shell(f"pm revoke {PACKAGE} android.permission.{permission}")
    time.sleep(2)
    shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
    time.sleep(8)
    shot("explication_position")
    if not wait_for("Où es-tu ?", 20):
        fail("sans autorisation de position, l'explication n'est pas affichée sur la carte")
    else:
        if not find("Autoriser la position"):
            fail("l'explication sur la position n'a pas son bouton « Autoriser la position »")
        if not find("Open-Meteo", exact=False):
            fail("l'explication ne dit pas ce qui sort du téléphone (Open-Meteo, IGN)")
        if tap("Confidentialité", timeout=5, required=False):
            if not wait_for("Politique de confidentialité de VeloGo", 10):
                fail("la politique de confidentialité ne s'ouvre pas depuis l'explication sur la position")
            shot("confidentialite_depuis_l_explication")
            shell("input keyevent KEYCODE_BACK")
            time.sleep(1)
        else:
            fail("le lien « Confidentialité » manque sous l'explication sur la position")
    check_alive("sans autorisation de position")
    for permission in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"):
        shell(f"pm grant {PACKAGE} android.permission.{permission}")
    shell(f"am force-stop {PACKAGE}")
    time.sleep(1)


def play_version(apk, gps):
    """La version destinée à Google Play. Elle s'installe par-dessus l'autre sans rien effacer (même clé, même
    identifiant), démarre, garde les sorties, calcule un itinéraire, ne propose aucune mise à jour hors du magasin
    et ne déclare pas la demande directe d'exemption de batterie."""
    log("version Google Play : installation par-dessus la version GitHub")
    result = run(["adb", "install", "-r", "-g", apk], timeout=240)
    log(result.stdout.decode("utf-8", "replace").strip()[-200:])
    if b"Success" not in result.stdout:
        fail("la version Play ne s'installe pas par-dessus la version GitHub")
        return
    declared = shell(f"dumpsys package {PACKAGE}")
    if "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in declared:
        fail("la version Play déclare encore la demande directe d'exemption de batterie")
    if "ACCESS_BACKGROUND_LOCATION" in declared:
        fail("la version Play demande la position en arrière-plan")
    shell(f"am start -W -n {PACKAGE}/{ACTIVITY}", timeout=120)
    time.sleep(10)
    if not check_alive("version Play, au démarrage"):
        shot("play_demarrage")
        return
    if not wait_for("Démarrer", 30):
        fail("version Play : le bouton « Démarrer » n'apparaît pas")
    shot("play_carte")
    tap("Historique")
    if not wait_for("Mes sorties", 10):
        fail("version Play : l'historique ne s'affiche pas")
    elif not find("Statistiques"):
        fail("version Play : les sorties enregistrées avec l'autre version ont disparu")
    shot("play_historique")
    tap("Réglages")
    time.sleep(1)
    updates = "Les mises à jour arrivent par Google Play."
    for _ in range(14):
        if find(updates):
            break
        shell("input swipe 540 1900 540 700 300")
        time.sleep(0.7)
    shot("play_reglages")
    if not find(updates):
        fail("version Play : la mention des mises à jour par Google Play est absente des réglages")
    if find("Vérifier") or find("Vérifier automatiquement"):
        fail("version Play : la recherche de mises à jour hors du magasin est encore proposée")
    tap("Rouler", required=False)
    play_route(gps)
    check_alive("version Play, à la fin")


def play_route(gps):
    """Un itinéraire calculé par la version Play. Dans un fichier AAB, les profils et les tables du moteur
    d'itinéraire sont rangés à part du code : s'ils manquaient dans l'APK que l'outil de Google en tire, la carte
    s'afficherait encore, mais plus aucun itinéraire ne se calculerait.

    On repart de l'endroit d'où le calcul sans réseau a déjà réussi, vers le même point touché sur la carte : la
    seule chose qui change est l'APK."""
    if not gps.route_start:
        # Pas de carte hors ligne (son téléchargement a échoué plus haut, et c'est déjà compté) : rien à calculer.
        log("version Google Play : itinéraire non essayé, faute de carte hors ligne")
        return
    log("version Google Play : itinéraire tracé d'un appui sur la carte")
    gps.lat, gps.lon = gps.route_start
    gps.stand(12)
    if not open_planner():
        return
    time.sleep(2)
    if tap("Partir de ma position", timeout=6, required=False) and gps.wait_for("Touche la carte pour tracer l'itinéraire.", 20):
        # Un appui sur la carte, quelques centaines de mètres au nord de la position.
        tap_map()
        found = wait_route_ready(gps)
        time.sleep(3)
        if found:
            wait_route_drawn("de la version Play")
        shot("play_itineraire")
        if found:
            log(f"version Play : {found}")
        else:
            fail("version Play : aucun itinéraire calculé")
    else:
        shot("play_itineraire_sans_depart")
        fail("version Play : la position n'a pas été prise comme départ de l'itinéraire")
    tap("Fermer l'itinéraire", timeout=5, required=False)


def finish():
    crash = adb("logcat", "-d", "-b", "crash", timeout=60)
    with open(os.path.join(OUT, "logcat.txt"), "w", encoding="utf-8") as f:
        f.write(adb("logcat", "-d", "-v", "time", timeout=120))
    with open(os.path.join(OUT, "plantages.txt"), "w", encoding="utf-8") as f:
        f.write(crash)
    if PACKAGE in crash or "fr.velogo" in crash:
        fail("l'appli a planté : voir essai/plantages.txt")
        print(crash[-6000:])
    # Les fenêtres « … isn't responding » sont masquées pendant l'essai : une appli qui ne répond plus est arrêtée
    # par Android sans rien afficher. Le journal des événements, lui, le note toujours.
    stuck = [line for line in adb("logcat", "-d", "-b", "events", timeout=60).splitlines() if "am_anr" in line and "fr.velogo" in line]
    if stuck:
        fail(f"Android a constaté que l'appli ne répondait plus ({len(stuck)} fois) : {stuck[0].strip()[:240]}")
    if foreground["retours"]:
        log(f"constat : l'appli a dû être ramenée devant l'écran d'accueil d'Android {foreground['retours']} fois pendant l'essai")
    with open(os.path.join(OUT, "resultat.txt"), "w", encoding="utf-8") as f:
        f.write("OK\n" if not failures else "ÉCHECS :\n" + "\n".join(f"- {m}" for m in failures) + "\n")
    if failures:
        log(f"{len(failures)} vérification(s) en échec :")
        for message in failures:
            log(f"  - {message}")
        sys.exit(1)
    log("tout est bon")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:  # noqa: BLE001 - on veut toujours les journaux, quoi qu'il arrive
        fail(f"erreur du script : {error!r}")
    finish()
