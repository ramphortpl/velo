# Repartir de zéro : le prompt complet pour Claude Code

Tu as choisi de refaire VeloGo en repartant de zéro, avec Claude Code dans un terminal. Ce fichier contient le
message à lui donner. Il décrit tout ce que fait l'appli aujourd'hui, pour que la nouvelle n'oublie rien, et ce qu'il
ne faut jamais casser au passage : tes sorties, les mises à jour, la clé de signature.

Écrit le 16/12/2026 d'après le code de la version 0.10.47 : chaque fonction listée y a été vérifiée.

## Avant de coller le prompt

1. **Sauvegarde tes sorties.** Dans VeloGo : Réglages > Mes données > « Sauvegarder mes sorties », puis envoie-toi
   l'archive (mail, Drive) pour l'avoir hors du téléphone. La nouvelle appli doit reprendre d'elle-même tes sorties,
   tes trajets et tes segments ; l'archive est le filet de sécurité. Elle ne contient pas les trajets enregistrés :
   pour ceux que tu tiens à garder, Trajets > ⋮ > « Partager » > « Envoyer plutôt le fichier GPX ».
2. **Le mot de passe de la clé de signature** (je te l'ai donné le 21/11, dans notre conversation) : range-le dans un
   gestionnaire de mots de passe. Claude Code n'en a pas besoin ; ne le lui donne jamais.
3. **Prépare l'ordinateur et le téléphone** : Claude Code, Git, Android Studio, GitHub CLI, débogage USB. Tout est
   expliqué dans `docs/REFONTE.md`, partie 3.
4. **Si ton téléphone n'est plus le Galaxy A05s**, corrige la ligne « Téléphone de référence » du prompt (partie 3)
   avant de le coller.
5. **Récupère le projet et lance Claude Code dedans** :

   ```
   git clone https://github.com/ramphortpl/velo.git
   cd velo
   claude
   ```

6. **Copie le bloc « Le prompt »** ci-dessous (sur GitHub, le bouton de copie en haut à droite du bloc) et colle-le
   dans Claude Code. Si le terminal refuse un texte aussi long, écris à la place : « Lis docs/REPARTIR_DE_ZERO.md et
   suis le prompt qu'il contient. »
7. **Il répond par un plan et des questions, sans écrire de code.** Discute, choisis, puis dis-lui de commencer.
   Garde l'appli actuelle sur ton téléphone tant que la nouvelle ne sait pas tout faire.

**Pourquoi dans ce dossier, et pas dans un dossier vide** : les applis déjà installées cherchent leurs mises à jour
et leurs cartes hors ligne dans ce dépôt GitHub ; la clé de signature, la fabrique des cartes et le logo y sont ; et
l'ancien code reste consultable dans l'historique. La nouvelle appli s'écrit sur une branche à part : l'ancienne ne
bouge pas tant que la nouvelle ne l'a pas remplacée.

## Le prompt

````text
Bonjour. Je veux refaire mon appli Android de vélo, VeloGo, en repartant de zéro : nouveau code, nouvelle interface,
plus belle, plus simple et plus pro que Strava. La nouvelle appli doit d'abord savoir faire tout ce que fait
l'actuelle (version 0.10.47, décrite fonction par fonction dans la partie 4), puis aller plus loin (partie 6). Lis
tout ce message avant de répondre. Il est aussi dans docs/REPARTIR_DE_ZERO.md : c'est le cahier des charges, relis-en
la partie utile avant chaque étape.

# 0. Comment travailler avec moi

- Je ne suis pas développeur : explique en français simple, sans jargon, et dis-moi ce que je dois vérifier moi-même.
- N'invente rien. Si une bibliothèque, une API ou une source de données ne permet pas ce que je demande, dis-le et
  propose autre chose. Dis aussi ce que tu n'as pas pu vérifier.
- 100 % gratuit : aucune API payante. Préviens-moi avant tout compte ou toute clé.
- Ma musique (Spotify, Deezer, YouTube Music…) n'est jamais coupée ni baissée, sauf par le guidage vocal : désactivable,
  il la baisse le temps d'une phrase, sans l'arrêter. Aucune autre prise du focus audio.
- Ne me demande jamais un mot de passe ou un jeton dans la conversation.
- Ne désinstalle jamais VeloGo de mon téléphone et n'efface jamais ses données.
- Ne publie aucune version tant que je n'ai pas écrit « publie » (partie 1).
- Commence en mode plan : pas une ligne de code avant que j'aie validé le plan.

# 1. Ce qu'il ne faut jamais casser

L'appli actuelle est installée et sert tous les jours. La nouvelle doit la remplacer par une simple mise à jour, sans
rien perdre.

1. Le dépôt GitHub ramphortpl/velo (public), celui de ce dossier. Travaille sur une nouvelle branche ; l'ancienne
   appli reste sur main et sous l'étiquette v0.10.47 jusqu'à ce que la nouvelle la remplace. Les applis installées
   cherchent leurs mises à jour et leurs cartes hors ligne dans ce dépôt.
2. L'identifiant fr.velogo.app et la clé de signature : signing/velogo-release.p12 (PKCS12, alias « velogo »), mot de
   passe dans le secret GitHub VELOGO_KEYSTORE_PASSWORD. Certificat attendu : CN=VeloGo, empreinte SHA-256
   1e80bd8e20912aaae8f62310cff7fd004f58e605a265d6b193161fb29193768b. Android n'installe une mise à jour que si elle
   porte la même signature. Tu n'as pas besoin du mot de passe : seule la fabrication GitHub signe.
3. Les mises à jour. L'appli installée lit https://api.github.com/repos/ramphortpl/velo/releases?per_page=30, garde les
   Releases (brouillons exclus) dont l'étiquette est exactement vX.Y.Z et qui ont un fichier .apk, prend le plus grand
   Z, et le propose s'il dépasse son versionCode (47). Donc :
   - versionCode de la nouvelle appli supérieur à 47, toujours croissant ; étiquette vMAJEUR.MINEUR.<versionCode> ;
   - aucune Release de ce genre avant mon « publie », même marquée « pre-release » : elle serait proposée à tous ceux
     qui ont l'appli ;
   - la fabrication actuelle (.github/workflows/build.yml) publie une version à chaque envoi réussi sur une branche
     claude/… : remplace-la avant ton premier envoi sur GitHub.
4. Mes données. Installée par-dessus, la nouvelle appli trouve le dossier de l'ancienne ; elle doit tout reprendre au
   premier lancement :
   - la base Room « velogo.db », version 3 (schéma exporté : app/schemas/fr.velogo.app.data.db.VeloGoDatabase/3.json) :
     tables rides, track_points, saved_routes (tracé et consignes encodés par nav/RouteCodec.kt ; champ « decimales »,
     5 s'il manque), segments, segment_efforts, best_efforts. Sorties avec tous leurs points, trajets enregistrés,
     segments : rien ne se perd ;
   - les cartes hors ligne déjà téléchargées : dossier « cartes » de getExternalFilesDirs (mémoire du téléphone ou
     carte SD), une notice .json par fichier (empreinte SHA-256, taille), storageconfig.txt : relues sans rien
     retélécharger ;
   - les réglages (DataStore « reglages », clés dans data/SettingsRepository.kt) ; sinon, dis-moi lesquels repartent
     à zéro.
   À prouver avant que la nouvelle appli remplace l'ancienne sur mon téléphone : un test avec une base fabriquée
   d'après le schéma 3 et remplie ; et, sur l'émulateur de la fabrication, la 0.10.47 publiée avec une sortie et un
   trajet, puis la nouvelle installée par-dessus.
5. La sauvegarde de l'ancienne appli (Réglages > Mes données) : archive ZIP de fichiers GPX 1.1, un par sortie, un
   <trkseg> par morceau entre deux pauses, balise <src> pour l'origine de l'altitude. La nouvelle l'importe, ainsi
   qu'un GPX seul, sans doublon (même départ à une minute près).
6. La fabrique des cartes hors ligne (cartes/, .github/workflows/cartes.yml) n'est pas l'appli : garde-la. Elle publie
   chaque mois la Release « cartes » et son catalogue.json, que lisent aussi les applis déjà installées. N'y touche pas
   sans me le dire : un envoi qui modifie ces fichiers refait et republie toutes les cartes. Si le format du catalogue
   change, l'ancienne appli doit toujours pouvoir le lire.
7. Les secrets : VELOGO_KEYSTORE_PASSWORD, MAPBOX_ACCESS_TOKEN (jeton public « pk. » seulement, jamais un « sk. »).
   Jamais dans le code, le journal, les tests ni la conversation.
8. La politique de confidentialité reste à https://github.com/ramphortpl/velo/blob/main/docs/CONFIDENTIALITE.md
   (Google Play la demande) et dit toujours exactement ce qui sort du téléphone.
9. Sur mon téléphone, les versions d'essai s'installent à côté de la vraie : autre identifiant (fr.velogo.app.debug),
   autre nom (« VeloGo essai »). Au jalon 0, ajoute un hook de Claude Code qui refuse toute commande qui
   désinstallerait fr.velogo.app ou effacerait ses données.

# 2. Repartir de zéro, sauf pour ce qui n'est pas l'appli

Repartir de zéro veut dire : nouveau code pour l'appli, nouvelle architecture si tu la juges meilleure, nouveaux
écrans. L'ancien code reste lisible (branche main, étiquette v0.10.47) : c'est une référence, pas un modèle.

Le CLAUDE.md de ce dossier est la mémoire de l'ancienne appli : son architecture, ses décisions, les pièges rencontrés
en quarante-sept fabrications, les conditions des services relevées sur leurs pages. Lis le passage qui concerne une
fonction avant de la refaire. Au jalon 0, range-le dans docs/ancien/ et écris un CLAUDE.md court pour la nouvelle
appli (la documentation de Claude Code conseille moins de 200 lignes par fichier).

Se reprend tel quel, ou presque (dis-moi si tu veux faire autrement, et pourquoi) :
- BRouter 1.7.10, le moteur d'itinéraire (licence MIT, absent de Maven) : sources dans brouter/, avec les deux écarts
  décrits dans brouter/README.md ; profils et lookups.dat (version 11.2, celle des données de brouter.de) dans les
  ressources du module routing ;
- le logo : images d'origine dans docs/logo/, et outils/logo.py qui en tire l'icône adaptative, l'icône de
  notification, l'écran de démarrage et les images de la fiche Google Play ;
- les styles de carte (cartes/style : « Plan » et « Vélo hors ligne », clair et sombre, générés d'une même palette,
  avec aperçu et contrôle) : à reprendre ou à redessiner ;
- les données de test réelles : routing/src/test/resources/dalles (données BRouter autour de Corte),
  core/src/test/resources/tuiles (tuiles vectorielles de Corte), la tuile de relief des tests de l'appli ;
- docs/CONFIDENTIALITE.md, docs/PLAY_STORE.md (règles de Google Play relevées, avec leurs liens), docs/play/ (fiche
  et images), docs/NOUVEAUTES.md (notes de version : sa première section sert de texte à chaque Release) ;
- .github/workflows/cle-play.yml, l'envoi de la clé à Google Play. Ne le lance jamais : c'est moi qui décide.

Tu peux aussi reprendre un morceau de l'ancien code quand c'est le meilleur choix (les calculs du module core sont
testés, la distance est validée contre GeographicLib) : dis-moi lequel et pourquoi.

# 3. Le contexte

- Appli Android native, France uniquement (carte bornée à la France, adresses et altitudes de l'IGN), interface en
  français seulement, unités métriques, 100 % gratuite, sans compte, sans publicité, sans statistiques d'usage. Les
  sorties restent sur le téléphone. L'appli tutoie.
- Téléphone de référence : Samsung Galaxy A05s (Android 15, arm64, écran LCD 90 Hz peu lumineux, ni baromètre, ni
  boussole, ni gyroscope). Elle marche sur tous les Android depuis la version 8.0 (minSdk 26 : ne le relève pas sans
  me le dire), tablettes et pliables compris, et ses bibliothèques natives acceptent les pages mémoire de 16 Ko.
- Appli publique (Google Play et Releases GitHub) : tout ce qu'elle utilise doit être permis à une appli publique.
  Conditions relevées le 26/11/2026, à relire avant de s'y fier : OpenFreeMap (mention « © OpenMapTiles »), IGN
  Géoplateforme (sans clé ; limites par adresse IP : géocodage 50 par seconde, autocomplétion 10, altimétrie 5),
  Open-Meteo (gratuit pour une appli sans publicité ni abonnement ; 10 000 appels par jour ; une demande pour huit
  lieux compte huit), CyclOSM (appli gratuite sans but lucratif, User-Agent complet, trafic modéré), Mapterhorn et
  Protomaps (redistribution permise), Mapbox (partie 4.5). Si l'appli devenait payante ou avec publicité, Open-Meteo et
  CyclOSM ne seraient plus permis tels quels.
- Deux distributions, même identifiant, même clé, même code : « github » (APK des Releases ; cherche ses mises à jour ;
  demande directement à Android de ne pas la mettre en veille, autorisation REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) et
  « play » (AAB pour Google Play ; aucune recherche de mise à jour, Google l'interdit ; ouvre la fiche de l'appli pour
  la batterie, sans cette autorisation).
- Autorisations actuelles, à ne pas élargir sans me le dire : position précise et approximative, service de premier
  plan de type location, notifications, Internet, état du réseau, vibration, verrou de veille, commandes GPS
  supplémentaires (ACCESS_LOCATION_EXTRA_COMMANDS) ; REQUEST_IGNORE_BATTERY_OPTIMIZATIONS pour la version github
  seulement. Pas de sauvegarde dans le cloud d'Android (allowBackup=false) ; transfert d'appareil permis.

# 4. Tout ce que fait l'appli actuelle, à refaire en mieux

Chaque point a été vérifié dans le code de la 0.10.47. Les textes entre guillemets sont ceux de l'écran.

## 4.1 Organisation

- Quatre onglets en bas : « Rouler » (carte et enregistrement), « Trajets » (itinéraires enregistrés), « Historique »
  (sorties, statistiques, segments), « Réglages ».
- La carte reste en place sous les autres onglets : jamais recréée en changeant d'onglet, son rendu coupé quand elle
  est recouverte.
- « Rouler » : en haut, une bascule « Carte » / « Données » et la pastille du GPS ; en bas, les boutons de la sortie,
  ou le panneau d'itinéraire quand il est ouvert.
- À la fin d'une sortie, l'appli ouvre son détail dans « Historique ».
- Grands écrans (600 dp et plus) : toutes orientations, écran de données en paysage, ce qui est pensé pour un
  téléphone garde une largeur bornée, au milieu. Rien n'est perdu en tournant ou en dépliant l'écran.

## 4.2 Enregistrer une sortie

- Boutons larges, pour des gants : « Démarrer » ; pendant la sortie, « Pause » / « Reprendre » et « Terminer », à
  maintenir appuyé (un appui bref affiche « Maintiens « Terminer » appuyé pour arrêter la sortie. »).
- Service de premier plan (type location) et notification silencieuse : « Enregistrement en cours », « Sortie en
  pause » ou « À l'arrêt — reprise automatique », avec la distance et la durée, et un bouton Pause / Reprendre
  utilisable écran verrouillé. Verrou de veille pendant la sortie.
- Pause automatique (réglage, active par défaut) : à l'arrêt sous 3,6 km/h pendant 4 s, reprise au-dessus de 6 km/h.
  Même sans elle, la distance ne s'accumule pas à l'arrêt.
- Points : GPS seul, une fois par seconde ; ignorés s'ils sont moins précis que 35 m ou à plus de 120 km/h
  (parasites) ; positions vieilles de plus de 5 s écartées ; l'heure donnée par Android gardée si elle est plausible
  (certaines puces la donnent fausse), sinon l'heure de réception.
- Sauvegarde toutes les 8 s ou tous les 10 points. Une sortie coupée (appli tuée, téléphone redémarré) reprend toute
  seule au redémarrage du service ; à l'ouverture de l'appli, « Sortie interrompue » propose « Reprendre » ou
  « Terminer ».
- Moins de 5 points ou de 50 m : « Sortie trop courte : elle n'a pas été enregistrée. »
- Avant de démarrer : explication avant toute demande de position (à quoi elle sert, ce qui sort du téléphone, lien
  vers la politique de confidentialité) ; autorisation refusée (« Position nécessaire », vers les réglages) ;
  localisation coupée (« Localisation désactivée », « Activer ») ; GPS coupé par un mode économe (« GPS coupé »,
  « Démarrer quand même » : une détection fausse ne doit jamais bloquer) ; appareil sans GPS ; économie de batterie
  (« Enregistrer écran éteint ») ; autorisation des notifications (Android 13 et plus).
- Terminer la sortie arrête aussi le guidage ; arrêter le guidage laisse l'enregistrement continuer.

## 4.3 Écran « Données » (le guidon)

- La vitesse en très grand (« EN PAUSE », « À L'ARRÊT » à la place de l'unité) et huit tuiles : distance, durée en
  mouvement, vitesse moyenne, vitesse max, pente (colorée au-delà de ±4 %), dénivelé positif, altitude, heure.
  Toujours les mêmes aujourd'hui.
- En paysage : la vitesse à gauche, les tuiles à droite. La météo du moment en dessous.
- Sur la carte pendant une sortie : un rappel compact (vitesse, distance, durée).
- Réglages : thème « plein soleil » (noir sur blanc, tuiles cernées de noir, sans ombres), écran toujours allumé,
  luminosité au maximum.

## 4.4 Position et GPS

- Le LocationManager d'Android seul, sans bibliothèque Google. Appel historique requestLocationUpdates, le même sur
  toutes les versions ; écouteurs LocationListenerCompat (avant Android 11, un écouteur sans onProviderDisabled plante
  quand on coupe la localisation).
- Position approchée en attendant les satellites (fournisseur « fused » d'Android 12 et plus, sinon « network »), pour
  la carte seulement, jamais enregistrée : quatre secondes d'avance au GPS au début ; GPS muet après avoir répondu :
  relais au bout de 30 s, seulement à 200 m près ou mieux ; position grossière seulement si le GPS n'a jamais répondu
  ou se tait depuis 5 min. Un itinéraire « depuis ma position » s'en contente à 200 m près.
- Aide au GPS : après 20 s de recherche, au plus toutes les 10 min, sendExtraCommand force_time_injection,
  force_psds_injection et force_xtra_injection. « Réinitialiser le GPS » (delete_aiding_data) proposé après 90 s.
- Altitude ramenée au niveau de la mer (modèle du géoïde : 449,4 m à Corte pour 500 m « GPS »).
- Sens de la marche sans boussole : cap du GPS en roulant, sinon déduit du déplacement, à l'arrêt le dernier connu ;
  au départ d'un guidage, tant qu'on n'a pas roulé, la direction de l'itinéraire.
- Pastille en haut : « GPS ±8 m » (verte ; orange au-delà de 15 m ; rouge au-delà de 35 m, où plus rien ne
  s'enregistre), « Recherche GPS » après 6 s sans position (orange si une position approchée est affichée, sinon
  rouge), « Approximatif » (seule la position approximative est permise), « GPS coupé », « Pas de GPS ».
- Feuille « Signal GPS » (un appui sur la pastille) : ce qui se passe, en clair ; satellites captés et utilisés ;
  durée de la recherche ; « Relancer le GPS », « Réinitialiser le GPS », « Ouvrir les réglages de localisation »,
  « Autoriser la position exacte » si seule la position approximative est permise.

## 4.5 Carte

- Fonds, dans la feuille « Fond de carte » :
  - « Plan », par défaut : style dessiné pour l'appli sur les tuiles vectorielles d'OpenFreeMap, relief ombré de
    Mapterhorn, clair ou sombre, pistes cyclables en vert ;
  - « Mapbox » (outdoors-v12, dark-v11 en thème sombre) : seulement si l'appli est fabriquée avec le jeton, si
    l'appareil a OpenGL ES 3, et après l'accord de l'utilisateur ;
  - « Mapbox Satellite » : seulement si la variable du dépôt MAPBOX_SATELLITE vaut « oui » (Mapbox refuse ses images
    aux comptes sans moyen de paiement ; la variable n'existe pas aujourd'hui) ;
  - « CyclOSM » (serveurs d'OpenStreetMap France), « Plan IGN », « Photos aériennes » (IGN) : assombris en thème
    sombre ;
  - « Vélo hors ligne » : la carte des régions téléchargées, sans réseau (4.14).
  La feuille mène aussi aux cartes hors ligne. Chaque fond a sa mention des sources, toujours visible ; un appui sur
  elle ouvre la page de leurs droits.
- Position : un point tant que le sens de la marche est inconnu, puis une flèche, aux couleurs fixes (contour blanc) ;
  cercle de précision ; une position floue (plus de 150 m) cadre plus large, et la carte se resserre à la première
  position fine.
- Boutons : « Itinéraire », « Voir tout l'itinéraire » (quand un itinéraire est affiché), « Changer de fond de
  carte », « Nord en haut » / « Carte orientée dans le sens de la marche » (choix retenu), « Recentrer sur ma
  position ».
- Boussole dessinée par l'appli (celles des moteurs de carte sont coupées), rangée sous la pastille météo sans jamais
  la chevaucher : visible dès que la carte est tournée de plus de 1,5°, et tant qu'elle tourne avec la marche ; un
  appui remet le nord en haut (et l'orientation sur « Nord en haut ») ; en guidage, elle montre seulement.
- Trace de la sortie en rose, découpée en morceaux figés et une « queue » de 300 points : fluide après des heures.
- Pastille météo (4.13). Appui long, panneau d'itinéraire fermé : « Tracer un itinéraire jusqu'ici, depuis ta
  position ? », « Aller ici ».
- Sans autorisation de position : un encart « Où es-tu ? » (l'explication, « Autoriser la position »,
  « Confidentialité »).
- Itinéraires et traces glissés sous les noms du fond ; repères, étapes et flèche de manœuvre par-dessus.
- Tout ce qui est posé sur la carte arrête les appuis : toucher un panneau, le vide entre deux boutons ou un bouton
  grisé ne doit jamais poser un point d'itinéraire dessous.
- Mapbox, selon ses conditions (Product Terms du 20/10/2026, à relire) : ses cartes seulement dans son kit (Maps SDK
  for Android 11.35.2, variante ndk27 : un SDK de moins de douze mois est exigé), jamais dans MapLibre ; jamais le
  fond par défaut sans que je le demande (c'est le seul service de l'appli qui peut devenir payant : sans moyen de
  paiement, mon compte est limité à 100 appareils par mois) ; le kit ne démarre que quand un fond Mapbox va
  s'afficher ; avant la première carte, une fenêtre dit ce que Mapbox reçoit, avec l'interrupteur « Envoyer mes
  statistiques à Mapbox », éteint au départ et transmis au kit avant toute carte ; logo et bouton ⓘ de Mapbox
  toujours visibles ; la position est donnée au kit par l'appli ; carte à plat, noms en français ; un « fusible »
  repasse au plan après deux affichages interrompus ; si Mapbox refuse d'envoyer un fond (401, 403, 429), retour au
  plan avec un message ; jamais d'adresse de tuile dans le journal (elle peut porter le jeton). Question non
  tranchée, à poser à Mapbox : son § 1.2.2 (licence payante pour les applis « related to vehicle usage ») vise-t-il
  une appli de vélo ?

## 4.6 Créer un itinéraire au doigt

- Panneau posé sur la barre d'onglets : en titre la loupe « Chercher un lieu », le menu ⋮ et fermer ; puis les
  chiffres du tracé ou la consigne (« Touche la carte pour placer le départ. ») ; trois pastilles : le vélo (« Vélo de
  route », « VTC · Gravel », « VTT »), la préférence (« Le plus sûr », par défaut et retenu ; « Le plus rapide » ;
  « Peu de dénivelé ») et « Boucle » ; deux boutons : « Enregistrer », « Démarrer le guidage ».
- Un appui sur la carte pose un point ; le premier est le départ. Chaque point est relié au précédent par un tronçon
  calculé sur le téléphone par BRouter, dessiné dès qu'il est prêt (en ligne droite avant) ; les chiffres
  s'additionnent. Tronçons gardés en mémoire (240 au plus) : déplacer un point ne refait que les deux qui changent.
- Une fois le tracé resté tel quel 350 ms, l'itinéraire entier est calculé par les mêmes points (consignes, noms de
  rue, profil) : alors seulement « Enregistrer » et « Démarrer le guidage » s'allument. Tout changement annule le
  calcul en cours, et le moteur s'arrête vraiment. Mis bout à bout, les tronçons annoncent la même distance que
  l'itinéraire entier.
- Toucher un point : « Déplacer » / « Supprimer ». Toucher le tracé : « Touche l'endroit par où passer. » (une étape
  insérée là). Un appui long ajoute toujours un point au bout, même sur le tracé. 60 points au plus, annoncé à
  l'écran.
- « Annuler le dernier geste » et « Rétablir » : deux boutons posés sur la carte.
- Menu ⋮ : « Partir de ma position », « Inverser le sens », « Tout effacer » (qui s'annule), « Partager
  l'itinéraire », guidage vocal oui ou non, « Mes trajets », « Importer un fichier GPX ».
- Boucle (deux points au moins) : après le dernier point, l'itinéraire revient au départ ; les points sont numérotés
  sur la carte, dans l'ordre où l'itinéraire y passe (images dessinées par l'appli, de 1 à 59 : tous les fonds n'ont
  pas de police).
- Chiffres : distance, durée, dénivelé positif. La durée vient du modèle de BRouter avec la puissance de l'« Allure »
  (Tranquille 100 W, Normale 140 W, Sportive 190 W).
- « Détails » (ou la poignée) déplie : profil d'altitude, nature des voies (« Pistes cyclables », « Petites routes »,
  « Routes », « Grands axes », « Chemins », dont non revêtu), météo du trajet.
- Retour au départ : un itinéraire qui s'éloigne de plus de 500 m, repasse à moins de 200 m de son départ et continue
  encore au moins 1 km est signalé (« Repasse par le départ après 29 km, puis continue 11 km. »), avec « Arrêter au
  départ » : un tracé devient une boucle ; un trajet enregistré est coupé et remplace l'ancien après confirmation.
  Jamais pour une boucle. Origine : un trajet annoncé 40 km pour 31 roulés, dont les 11 derniers kilomètres étaient
  cachés sous le premier passage.
- Loupe : recherche d'adresses et de lieux de l'IGN (France seulement), avec un nouvel essai automatique et
  « Réessayer » ; le lieu touché devient le point suivant ; sur une carte vierge, l'itinéraire part de ma position.
- Un tracé posé au doigt ne fait pas bouger la carte ; elle ne se cadre d'elle-même que sur un trajet rouvert ou un
  lieu cherché.
- Fermer le panneau garde le tracé (et son historique) jusqu'à la fermeture de l'appli ; « Aller ici » repart d'une
  carte vierge (l'ancien tracé revient en annulant) ; un lieu cherché s'ajoute au bout du tracé en cours.
- Un fichier GPX importé se suit à la ligne, sans consignes de virage.
- Sans la carte hors ligne de la zone : « Il manque la carte hors ligne de cette zone. », avec le chemin vers les
  cartes hors ligne (BRouter lit les données d'itinéraire des régions téléchargées).
- Profils BRouter : route = fastbike, VTC et gravel = trekking, VTT = mtb ; « Le plus sûr » pousse l'évitement du
  trafic, « Peu de dénivelé » renchérit les montées ; paramètres injectés toujours numériques (1 ou 0).

## 4.7 Guidage

- « Démarrer le guidage » propose aussi d'enregistrer la sortie (« Enregistrer aussi la sortie ? » : sans
  enregistrement, le guidage s'arrête dès que l'appli n'est plus affichée).
- Vue de guidage : carte dans le sens de la marche, inclinée à 50°, rapprochée, position vers le bas de l'écran ; un
  gros « Recentrer » dès qu'on a déplacé la carte.
- Bandeau sous la barre du haut : flèche et distance de la prochaine manœuvre (arrondie à 10 m sous 95 m, à 50 m sous
  950 m, puis en kilomètres), nom de la rue (« À gauche · Rue de la Gare » ; au giratoire, « 2e sortie · … »), deux
  manœuvres enchaînées (« …, puis … »), distance et temps restants ; hors itinéraire : « Hors itinéraire »,
  « Rejoins le tracé (à 60 m) », « Je recalcule si tu continues », « Calcul d'un nouvel itinéraire… » ; l'arrivée ;
  la croix arrête le guidage (pas l'enregistrement).
- Voix (désactivée par défaut ; synthèse vocale d'Android ; la musique baisse le temps de la phrase) : « Dans
  150 mètres, tourne à gauche, rue de la Gare » ; « D 81 » se dit « départementale 81 » ; « Tu t'écartes de
  l'itinéraire. », « Nouvel itinéraire. », « Tu es à destination. ». Vibration à chaque consigne et en sortant de
  l'itinéraire (réglage, activée par défaut).
- Hors itinéraire à 40 m, puis recalcul vers l'arrivée. Un trajet enregistré ou un GPX importé n'est jamais
  recalculé (recalculer vers l'arrivée d'une boucle la réduirait à rien) : l'appli prévient seulement.
- Position posée sur le tracé à moins de 25 m (ou d'une fois et demie la précision du GPS, sans dépasser 40 m), dans
  la direction du tracé ; au-delà, la vraie position, pour que l'écart se voie. Rien n'est changé à ce qui est
  enregistré.
- Partie parcourue grisée (un second trait, envoyé par morceaux de 250 segments, et non un dégradé : MapLibre le
  dessine flou sur un long itinéraire) ; flèche de la prochaine manœuvre dessinée sur la carte.
- Noms de rue lus dans les tuiles de la carte hors ligne (couche roads, champs name et ref, zoom 15), pas dans
  BRouter, qui n'en a pas : sondes tous les 13 m sur les 90 m qui suivent la manœuvre (150 m après un giratoire) ;
  voie nommée la plus proche à moins de 14 m, dans la direction du tracé à 35° près ; nom retenu s'il rallie au moins
  un tiers des sondes ; quais de gare, escaliers, voies ferrées et bacs écartés ; sinon, pas de nom.

## 4.8 Onglet « Trajets »

- Les itinéraires enregistrés, les plus récents d'abord : vignette du tracé (allégé à 90 points et préparé en tâche
  de fond : la liste ne charge pas les tracés, qui pèsent des centaines de Ko), distance, durée, dénivelé, vélo, date.
  Liste vide : « Aucun trajet enregistré », « Créer un itinéraire ».
- Un appui rouvre le trajet sur la carte (si un guidage est en cours, une confirmation dit qu'il s'arrêtera ; une
  sortie en cours continue). Menu de chaque ligne : « Partager », « Renommer », « Supprimer » (confirmation).
- Enregistrés au dixième de mètre (six décimales) : relus, ils gardent leur longueur exacte, leurs consignes et leurs
  noms de rue. Un trajet illisible le dit et peut être supprimé.

## 4.9 Partager un itinéraire

- Une affiche de 1080 × 1350 dessinée par l'appli : fond de carte photographié hors écran (carte hors ligne comprise ;
  s'il n'arrive pas en 12 s, le tracé seul), tracé, profil d'altitude, distance, dénivelé, durée estimée, logo,
  « Itinéraire préparé avec VeloGo » ; titre et deuxième ligne modifiables (« Dimanche 9 h, devant la mairie ») ;
  envoyée en JPEG avec une légende par le partage d'Android ; ou « Envoyer plutôt le fichier GPX ». Depuis le
  panneau d'itinéraire et depuis « Trajets ». Fichiers partagés gardés un jour (l'appli qui les reçoit doit pouvoir
  les lire après coup).

## 4.10 Historique et détail d'une sortie

- « Mes sorties » : la semaine en cours (sorties, distance, durée, dénivelé), puis les sorties par mois (vignette,
  date, heure, distance, dénivelé) ; accès à « Statistiques » et à « Segments ».
- Détail : carte de la trace ; date, heures de départ et d'arrivée ; distance, durée en mouvement, temps total,
  vitesses moyenne et max, dénivelés positif et négatif, altitudes min et max ; l'origine de l'altitude (« recalée
  sur le relief IGN », « issue du relief hors ligne », « mesurée au GPS seul : dénivelé approximatif ») ; graphiques
  d'altitude et de vitesse, où le doigt glissé lit les valeurs et montre le point sur la carte ; « Records et
  segments » : « Ton meilleur temps sur 10 km » quand cette sortie détient le record d'une distance (s'il y avait
  quelque chose à battre), et chaque segment parcouru avec son rang (« 2e temps sur 7 passages », « Premier
  passage ») ; actions : partager la trace GPX, renommer, « Créer un segment… », « Enregistrer le GPX… », supprimer
  (confirmation).

## 4.11 Statistiques et records

- Semaine, mois, année, depuis le début : la distance par période en barres ; sorties, distance, durée, dénivelé,
  vitesse moyenne, plus longue sortie ; comparaison avec la période précédente (« 12 km de plus que la semaine
  précédente »).
- Records, chacun avec « Voir la sortie » : plus longue sortie, plus gros dénivelé, plus longtemps en selle, meilleure
  moyenne (sorties de 10 km et plus), vitesse la plus haute, point le plus haut.
- Meilleurs temps sur 5, 10, 20, 30, 50, 80 et 100 km, cherchés dans chaque sortie par fenêtre glissante : temps réel
  écoulé, arrêts compris (impossible à « améliorer » en s'arrêtant), avec la vitesse et la date.
- Calculés une fois par sortie terminée, en tâche de fond, et rangés en base ; chaque sortie retient la version du
  calcul : changer de version fait tout recalculer au lancement suivant.

## 4.12 Segments

- Un segment est un bout de route choisi sur le profil d'altitude d'une sortie (« Créer un segment… » : début et fin
  au doigt, des boutons pour ajuster, 200 m au moins, un nom proposé d'après la pente, « Côte de 3,5 km »,
  « Descente de 850 m » ou « Segment de 1,8 km », que je peux changer). Les chiffres annoncés pendant le choix sont
  ceux du segment créé (même calcul).
- Il est aussitôt cherché dans toutes les sorties dont l'emprise le contient, puis dans chaque nouvelle sortie :
  reconnu à 30 m près, dans le sens du tracé, en entier, avec au plus 80 m hors du tracé (tunnel, GPS qui décroche) ;
  heures d'entrée et de sortie interpolées ; temps réel écoulé.
- « Mes segments » : nom, distance, dénivelé et pente moyenne, record, nombre de passages. Détail : carte, profil,
  record, dernier passage, tous les passages classés (date, vitesse ; un appui ouvre la sortie), renommer, supprimer
  (les sorties ne sont pas touchées).

## 4.13 Météo

- Open-Meteo avec les modèles de Météo-France (models=meteofrance_seamless : AROME 1,5 km, puis ARPEGE) : gratuit,
  sans clé ni compte, licence CC BY 4.0 (mention et lien). L'API de Météo-France elle-même demande un compte :
  écartée. Position envoyée arrondie à deux décimales (environ un kilomètre).
- Pastille sur la carte (ciel, température, vent) et ligne sous les données. Feuille « Météo » : maintenant (ciel,
  température, ressenti, vent, rafales, direction, et vent « de face », « de dos » ou « de côté » selon ma direction) ;
  pluie des deux prochaines heures, par quart d'heure ; heure par heure sur 24 h (passage au lendemain marqué) ; et
  le long de l'itinéraire préparé ou suivi.
- Le long d'un itinéraire : départ « Maintenant » ou à l'une des heures rondes proposées ; au départ, à quelques
  points du parcours et à l'arrivée, avec l'heure de passage estimée d'après mon allure et le relief (pas au prorata
  de la distance) ; un résumé (« 11 à 14° · vent de face 15 km/h · pluie vers 15:30 (km 24) ») ; en guidage, « Sur la
  suite du trajet ». Demandée seulement quand on la regarde : pendant qu'on trace au doigt, l'itinéraire change à
  chaque point, et une demande par point épuiserait le quota.
- Mémoire : rien n'est redemandé avant 10 min ou 4 km ; sans réseau, les dernières prévisions servent tant qu'elles
  couvrent l'heure qu'il est (gardées sur le disque).
- La météo n'allume jamais le GPS : elle prend la dernière position connue.
- Alerte pluie (réglage) pendant une sortie ou un guidage : mise à jour toutes les 2 min (le réseau toutes les 10),
  alerte quand la pluie est à moins de 30 min, une seule fois par averse, jamais pour une averse déjà en cours au
  départ ; vibration et notification silencieuse, et la voix si le guidage vocal est activé. Jamais de son de
  notification.
- Piège : chez Open-Meteo, la pluie datée de 15 h est celle tombée entre 14 h et 15 h ; l'appli la ramène au début
  de la période.

## 4.14 Cartes hors ligne

- Écran « Cartes hors ligne » : la liste des régions (catalogue.json de la Release « cartes »), leur taille, la date
  des données OpenStreetMap ; télécharger, suivre l'avancement, annuler ; « Installée », « Mise à jour disponible »
  (avec sa taille), supprimer (confirmation) ; place occupée et place libre ; emplacement des prochains
  téléchargements (téléphone ou carte SD) ; « Wi-Fi uniquement » (activé par défaut) ; « Actualiser la liste ». Après
  le premier téléchargement : « La carte hors ligne est prête », « Utiliser la carte hors ligne ».
- Téléchargements confiés au DownloadManager d'Android (reprise après coupure, attente du Wi-Fi, notification), puis
  empreinte SHA-256 vérifiée. L'attente est expliquée avec sa raison, que les Android récents ne donnent pas : pas de
  réseau, itinérance, ou « En attente du Wi-Fi. Pour télécharger avec ton forfait, désactive « Wi-Fi uniquement » en
  bas de la page. »
  Changer « Wi-Fi uniquement » redemande les téléchargements pas encore commencés.
- Une région = fond Protomaps (zooms 0 à 15) + surcouche vélo (zooms 6 à 14 : itinéraires balisés, voies, points
  utiles) + relief Mapterhorn (zooms 0 à 12) + données d'itinéraire BRouter en carrés d'un degré, partagés entre
  régions voisines et supprimés quand plus aucune ne s'en sert. Plus une vue d'ensemble de la France. Les fichiers
  portent le début de leur empreinte dans leur nom : une régénération ne casse pas un téléchargement en cours.
- Affichage sans réseau : le style embarqué pointe vers une adresse fictive, à laquelle un intercepteur OkHttp répond
  depuis les fichiers PMTiles du téléphone (tuile absente = 404). Pas de pmtiles:// dans MapLibre : il ne sait pas
  réunir plusieurs régions dans une même source.
- Les mêmes fichiers servent à l'altitude sans réseau, aux noms de rue du guidage et au calcul des itinéraires.

## 4.15 Altitude et dénivelé

- Sans baromètre : altitude GPS ramenée au niveau de la mer et lissée (filtre de Kalman), seuil de dénivelé de 8 m.
  Dans une région téléchargée, l'affichage suit le relief hors ligne (seuil de 2 m) ; la trace enregistre toujours
  l'altitude GPS, qui sert au recalage.
- À la fin d'une sortie, l'altitude est remplacée par celle du relief : service d'altimétrie de l'IGN si le réseau
  répond (réglage, activé par défaut), sinon relief des cartes hors ligne, en gardant viaducs et tunnels grâce à
  l'altitude GPS ; sans réseau ni carte, l'altitude GPS est gardée et le recalage retenté aux lancements suivants.

## 4.16 Réglages, liste exacte

- En tête, dans la version github : « VeloGo x.y.z est disponible » et « Télécharger », quand une mise à jour existe.
- Pendant la sortie : « Pause automatique » (oui), « Écran toujours allumé » (oui), « Luminosité au maximum » (non),
  « Écran guidon « plein soleil » » (non).
- Cartes : « Cartes hors ligne ».
- Itinéraires et guidage : « Guidage vocal » (non), « Vibration » (oui), « Allure » (Tranquille, Normale, Sportive).
- Météo : « Afficher la météo » (oui), « Alerte pluie » (oui).
- Affichage : thème Automatique, Clair ou Sombre.
- Altitude et dénivelé : « Recaler sur le relief IGN en ligne » (oui).
- Mes données : « Sauvegarder mes sorties » (ZIP de GPX, rangé où je veux par le sélecteur de fichiers d'Android,
  sans autorisation de stockage) et « Importer des sorties » (ZIP de VeloGo ou GPX d'une autre appli ; bilan : sorties
  ajoutées, déjà présentes, illisibles ; meilleurs temps et segments recalculés pour les nouvelles).
- Fiabilité de l'enregistrement : économie de batterie (état et bouton), « Samsung : jamais en veille » (ouvre la
  liste de Samsung ; sur les Samsung seulement), notification (Android 13 et plus).
- VeloGo : la version ; « Vérifier » et « Vérifier automatiquement » (au lancement, au plus deux fois par jour) dans
  la version github, « Les mises à jour arrivent par Google Play. » dans l'autre ; « Confidentialité » ; « Sources et
  licences ».
- Retenus ailleurs : le fond de carte, l'accord pour Mapbox, l'orientation de la carte, le vélo et la préférence
  d'itinéraire, l'emplacement des cartes hors ligne et « Wi-Fi uniquement ».

## 4.17 Confidentialité et mentions

- docs/CONFIDENTIALITE.md est la seule source : recopié dans l'appli à la fabrication et affiché dans Réglages >
  Confidentialité (titres, paragraphes et listes seulement).
- Avant de demander la position, l'appli dit à quoi elle sert et ce qui sort du téléphone (vers Open-Meteo et l'IGN,
  sans nom ni identifiant), avec le lien vers la politique.
- « Sources et licences » : chaque carte, chaque donnée et chaque logiciel, avec sa licence et un lien ; la police des
  chiffres ; les icônes ; et l'avertissement « Sur la route » (les cartes et les itinéraires d'OpenStreetMap peuvent
  être incomplets ou dépassés ; sur place, la signalisation et le code de la route font foi ; ne pas manipuler le
  téléphone en roulant).
- Mentions des cartes cliquables (page des droits) ; lien vers Open-Meteo sous la météo.

## 4.18 Mises à jour

- Version github : recherche dans les Releases (règle de la partie 1), au lancement au plus deux fois par jour ou à
  la demande ; l'installation reste manuelle (le lien de l'APK, puis la confirmation d'Android). La Release « cartes »
  est ignorée. Version play : aucune recherche.

## 4.19 Identité (à redessiner, avec ces repères)

- Le logo vient de moi (docs/logo/) : vert foncé #014A38, vert vif #01CD95, rose #E70180 ; toujours posé sur une
  plaque claire (son vert foncé ne se lit pas sur fond sombre). Icône adaptative en deux couches (un décor de carte,
  et le logo tenu dans le rond que toutes les formes d'icône laissent voir), couche monochrome, écran de démarrage,
  icône de notification en silhouette.
- Couleurs de fonction : le rose pour la trace, « Terminer » et la pente qui monte ; le bleu #1565C0 pour
  l'itinéraire à suivre (la seule teinte qui tranche sur tous les fonds de carte) et pour la pluie ; l'ambre pour ce
  qui demande attention ; le rouge pour les erreurs et la pointe nord de la boussole.
- Ma dernière consigne de style : « qu'elle fasse moins application IA, je veux vraiment que ça reste pro » : ni
  verre, ni dégradés, ni reflets, ni pilules partout, ni textes d'aide bavards. Police du téléphone pour les textes,
  Barlow Condensed (OFL) pour les chiffres, icônes Material Symbols (Apache 2.0) ; polices et icônes sous licence
  libre seulement.
- Chiffres lisibles d'un coup d'œil au soleil sur un écran LCD peu lumineux ; cibles d'au moins 48 dp, bien plus
  grandes pendant la sortie.

## 4.20 Fabrication et vérifications (à refaire pour le nouveau code)

- À chaque envoi sur une branche de travail : tests ; lint des deux versions ; APK signé et AAB (même signature
  vérifiée, bibliothèques natives compatibles avec les pages de 16 Ko, jeton Mapbox présent quand il doit l'être et
  seulement alors) ; essai des deux versions sur un émulateur Android 15, la version play étant l'APK que l'outil de
  Google tire de l'AAB, comme le fait le Play Store (un itinéraire y est calculé : un AAB range à part les profils de
  BRouter) ; puis, seulement si tout a réussi, publication de la Release avec les notes de docs/NOUVEAUTES.md.
- Mentions dans le message du dernier commit envoyé : « [sans publication] » (tout tourne, rien n'est publié),
  « [skip ci] » (rien ne tourne), « [essai mapbox] » (l'émulateur affiche vraiment une carte Mapbox ; chaque émulateur
  compte comme un appareil sur les 100 du mois : seulement quand le moteur Mapbox change).
- Émulateur avec le moteur graphique ANGLE (-gpu swangle_indirect) : avec le rendu par défaut, les textes et la
  position des cartes MapLibre ne s'affichent pas.
- Le scénario d'essai (outils/essai_emulateur.py, à réécrire) déroule une sortie simulée à Corte, le GPS muet, la
  boussole, la pause automatique, les fonds de carte, le téléchargement d'une région, un itinéraire vers un lieu
  cherché, le guidage, les trajets, puis en mode avion la carte, l'altitude, le tracé au doigt et le guidage, la
  reprise après arrêt forcé, la première ouverture, la version play installée par-dessus. Captures d'écran et film du
  démarrage d'une sortie (Google Play demande une vidéo du service de premier plan) publiés avec la fabrication. Il
  retrouve les éléments par leur texte ou leur description, vérifie un itinéraire à l'écran (points bleus comptés),
  et écarte les pannes de l'émulateur (réseau absent, écran d'accueil bloqué) sans jamais masquer une panne de
  l'appli.
- Mémoire des téléchargements d'une fabrication à l'autre, écrite avant toute étape qui reçoit le mot de passe,
  jamais avec lui.
- Écrans vérifiables sans téléphone : chaque écran a une version « contenu », sans accès aux données, rendue en image
  au format du Galaxy A05s (clair, sombre, plein soleil, tablette) ; les calculs testés sur l'ordinateur ; les
  itinéraires calculés pour de vrai sur les données de Corte.
- Aujourd'hui : 567 tests (208 sur les calculs, 16 sur les itinéraires, 343 sur l'appli). La nouvelle appli fait au
  moins aussi bien.

# 5. Choix qui ont fait leurs preuves (garde-les, ou explique-moi pourquoi les changer)

- Appli native en Kotlin et Jetpack Compose ; tous les calculs dans un module en Kotlin pur, testé sans Android.
- MapLibre Native en variante OpenGL ES (la variante Vulkan recevait encore des correctifs de plantage pour le GPU
  Adreno 6xx de l'A05s). Dans MapLibre, les marges d'un cadrage restent attachées à la caméra : les remettre à chaque
  passage en suivi ; et jamais deux mises en suivi coup sur coup (l'annonce « mouvement annulé » de la première arrive
  après le début de la seconde, et la carte reste tournée).
- Carte dans sa propre surface (SurfaceView) et habillage en plaques pleines : rien à redessiner quand la carte
  glisse ; rien d'animé en continu pendant une sortie.
- BRouter embarqué : R8 garde btools.** (il crée des classes par leur nom) ; données en carrés d'un degré
  (dalle-<carré>.rd5).
- Room avec schémas exportés et migrations testées : on ajoute une version, on ne modifie jamais un schéma publié.
- Distance : somme des pas sur l'ellipsoïde WGS84, validée contre GeographicLib.
- Sauvegarde en GPX dans un ZIP plutôt qu'une copie de la base : lisible par toutes les applis et par les versions
  futures.
- Guidage vocal : focus audio AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK le temps de la phrase ; notification
  d'enregistrement et alerte pluie silencieuses.
- Verrou de veille gardé pendant la sortie : l'enlever sans essai sur le Samsung risquerait des enregistrements
  coupés.
- Écartés, à ne pas reproposer sans que je le demande : Google Maps (mon choix du 27/11/2026 : leurs règles de
  guidage sont impossibles à tenir avec des itinéraires OpenStreetMap, rien hors ligne, compte de facturation
  obligatoire) ; l'API de Strava (ses conditions interdisent les applis concurrentes) ; les cartes IGN TOP 25
  (interdites aux particuliers) ; le Navigation SDK de Mapbox (payant au-delà de 100 utilisateurs).
- Strava : reprendre ses gestes (le tracé au doigt vient de là), jamais son identité (nom, orange, icônes, noms de
  fonctions).
- Le détail de ces choix, et bien d'autres pièges, est dans l'ancien CLAUDE.md (partie « Décisions ») : relis le
  passage d'une fonction avant de la refaire.

# 6. Ensuite : meilleure que Strava

docs/REFONTE.md (13/12/2026) a été écrit pour une refonte qui gardait le moteur ; j'ai choisi de repartir de zéro.
Restent valables : sa partie 3 (préparer l'ordinateur et le téléphone), 4 (méthode), 5 (interface : principes,
structures A ou B, écrans, trois directions de style), 6 (toutes les fonctions nouvelles, avec leur faisabilité et
leur priorité), 7 (où l'on peut faire mieux que Strava, et où non), 9 (décisions qui me reviennent) et 10 (règles du
projet, à adapter à la nouvelle fabrication). Ce message remplace ses parties 1 et 8.

Prévois dès l'architecture les fonctions P1 de sa partie 6, qui touchent aux fondations : pages de données choisies
par moi, tours, plusieurs vélos rattachés aux sorties, boucles automatiques (le BRouter embarqué a un mode boucle,
BROUTER_ENGINEMODE_ROUNDTRIP), montées d'un itinéraire, objectifs, import de l'historique Strava, fichiers FIT et TCX,
détail d'une sortie refait, première ouverture en trois écrans au plus. Dis-moi lesquelles tu fais avant la 1.0 et
lesquelles juste après.

# 7. Méthode

- Au jalon 0, crée docs/PARITE.md à partir de la partie 4 : une case par fonction, cochée seulement avec sa preuve
  (test, capture, essai sur l'émulateur ou sur mon téléphone). La version 1.0 sort quand toutes sont cochées.
- Jalons proposés, à ajuster dans ton plan :
  0. Mise en route : ce qui manque sur l'ordinateur (dis-le avant de l'installer), mon téléphone vu par adb, le hook
     qui protège fr.velogo.app, les autorisations à te donner dans /permissions, l'ancien CLAUDE.md rangé dans
     docs/ancien/, un CLAUDE.md court pour la nouvelle appli, docs/PARITE.md, la nouvelle branche.
  1. Style : trois directions dessinées en images (accueil, sortie en cours, détail d'une sortie, création
     d'itinéraire ; en clair et en sombre). Je choisis ; tu figes le thème et les composants, avec une page qui les
     montre tous.
  2. Socle : nouveau projet, fabrication GitHub sans publication, version d'essai sur mon téléphone, reprise des
     données de l'ancienne appli prouvée (partie 1, point 4).
  3. Rouler : GPS, enregistrement, écran de données, notification, reprise après arrêt forcé.
  4. Carte : fonds, position, boussole, cartes hors ligne, relief, Mapbox.
  5. Activités : historique, détail, statistiques, records, segments, sauvegarde et import.
  6. Itinéraires : tracé au doigt, recherche, boucle, trajets enregistrés, affiche, GPX.
  7. Guidage : bandeau, voix, vibration, hors itinéraire, noms de rue.
  8. Le reste : météo, réglages, confidentialité, sources et licences, mises à jour, version Google Play.
  9. Parité : docs/PARITE.md entièrement coché ; sur l'émulateur, la 0.10.47 remplacée par la nouvelle sans perte ;
     essai sur mon téléphone ; version 1.0, publiée quand j'écris « publie ».
  Puis les fonctions nouvelles (partie 6), un jalon chacune, chacun publié.
- Fini veut dire : tests et lint au vert, avec la sortie des commandes ; captures de chaque écran touché (clair,
  sombre, plein soleil, tablette) ; scénario d'émulateur à jour ; version d'essai installée sur mon téléphone, avec
  la liste de ce que je dois essayer ; CLAUDE.md, docs/PARITE.md et docs/NOUVEAUTES.md à jour (et, s'il le faut, la
  politique de confidentialité, la fiche Google Play et les autorisations déclarées) ; envoyé, fabrication GitHub
  réussie.
- Un sujet par conversation ; le mode plan avant chaque gros morceau.

# 8. Ta première réponse

En mode plan, sans code :
1. ce que tu as compris de la partie 1, en dix lignes au plus ;
2. l'architecture que tu proposes, et ce que tu reprends tel quel ou de l'ancien code (partie 2), avec la raison ;
3. tes jalons, avec pour chacun ce que je verrai sur mon téléphone et ce que je risque ;
4. tes questions : le style, la structure A ou B, les fonctions P1 avant ou après la 1.0, et tout ce qui n'est pas
   clair.
````
