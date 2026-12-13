# Refonte de VeloGo : le guide pour Claude Code

Ce fichier a deux lecteurs.

- **Toi, l'auteur** : ce qu'il faut savoir avant de refaire l'appli avec Claude Code dans un terminal, et les
  messages à lui envoyer (partie 8).
- **Claude Code** : le cahier des charges de la refonte. Il se lit avec `CLAUDE.md` (architecture, décisions,
  pièges déjà rencontrés), qui reste la référence pour tout ce qui existe.

Écrit le 13/12/2026, à partir de la version 0.10.47. Ce qui est marqué « à vérifier » n'a pas été confirmé :
Claude Code le vérifie dans les sources officielles avant de s'en servir, et dit s'il n'a pas pu.

## Démarrage rapide

1. Prépare ton ordinateur et ton téléphone (partie 3).
2. Récupère le projet : `git clone https://github.com/ramphortpl/velo.git`, puis `cd velo`.
3. Lance `claude` dans ce dossier : il lit `CLAUDE.md` tout seul.
4. Envoie-lui le premier message (partie 8.1). Il répond par un plan et des questions : discute, choisis, puis
   dis-lui de commencer.
5. Avance jalon par jalon (partie 8.3) : à chaque jalon, regarde les captures, essaie sur ton téléphone, dis ce qui
   ne va pas, puis publie.

## 1. Refaire tout ce qui se voit, garder ce qui calcule

« Refaire l'appli » peut vouloir dire deux choses :

- **refaire tout ce qui se voit et ajouter des fonctions, en gardant le moteur** (conseillé) ;
- **tout recommencer dans un projet vide.**

Ce qui ne se voit pas représente l'essentiel du travail fait depuis la 0.5, et tout y est vérifié : la distance
(comparée à la référence GeographicLib), le GPS (position approchée en attendant les satellites, aide au GPS, puces
qui donnent une heure fausse), l'enregistrement qui survit à un arrêt forcé, les cartes hors ligne (fabriquées
chaque mois sur GitHub, lues sans réseau), les itinéraires calculés sur le téléphone (BRouter), le guidage vocal
qui baisse la musique sans la couper, la météo, les segments, la sauvegarde, les deux moteurs de carte, et la
fabrication automatique (567 tests, essai de chaque version sur un émulateur Android 15, publication signée).
Tout recommencer, c'est des semaines pour revenir au même point, et les mêmes pièges à redécouvrir : `CLAUDE.md`
en raconte des dizaines.

Garder le moteur n'empêche rien de ce que tu veux : chaque écran peut être refait de zéro, la navigation changée,
le style changé du tout au tout, des fonctions ajoutées. Pour toi, ce sera une nouvelle appli.

- **Peut être jeté sans regret** : tous les écrans (`app/src/main/java/fr/velogo/app/ui`), le thème, les
  composants, la navigation entre onglets.
- **Se garde**, et se retouche quand une fonction l'exige : les modules `core` (tous les calculs), `routing` et
  `brouter` (itinéraires) ; dans `app`, l'enregistrement (`recording`), la position (`location`), les cartes
  (`map`, `offline`), l'altitude (`elevation`), la base de données (`data`), les itinéraires et le guidage (`nav`),
  la recherche de lieux (`search`), la météo (`weather`), les mises à jour (`update`) ; la fabrication
  (`.github/workflows`, `outils/`) et celle des cartes hors ligne (`cartes/`).

Si tu tiens malgré tout à repartir d'un projet vide : lis d'abord la partie 2, puis envoie le message 8.2.

## 2. Ce qu'il ne faut jamais perdre

- **Le dépôt GitHub `ramphortpl/velo`.** Les applis déjà installées cherchent leurs mises à jour dans ses Releases
  et leurs cartes hors ligne dans sa Release `cartes`. Une version publiée dans un autre dépôt ne serait jamais
  proposée à ceux qui ont déjà l'appli.
- **La clé de signature** (`signing/velogo-release.p12`) **et son mot de passe** (secret GitHub
  `VELOGO_KEYSTORE_PASSWORD`). Android n'installe une mise à jour que si elle porte la même signature ; avec une
  autre clé, il faudrait désinstaller l'appli, et perdre les sorties. GitHub ne laisse pas relire un secret : garde
  ce mot de passe dans un gestionnaire de mots de passe. Claude Code n'en a pas besoin (les versions officielles
  sont signées par GitHub) : ne le colle jamais dans la conversation.
- **L'identifiant `fr.velogo.app`.** C'est le nom de l'appli pour Android et pour Google Play : le changer, c'est
  faire une autre appli.
- **Tes sorties.** Elles sont dans la base de données du téléphone. Toute nouvelle version doit ouvrir l'ancienne
  base telle quelle (on ajoute une version de la base, on ne modifie jamais un schéma publié : voir `CLAUDE.md`).
  Avant d'installer une version refaite : Réglages > Mes données > « Sauvegarder mes sorties », et range l'archive
  hors du téléphone.
- **Ne jamais désinstaller VeloGo pour essayer une version.** Les versions faites sur ton ordinateur s'installent
  à côté de la vraie (identifiant `fr.velogo.app.debug`). Elles s'appellent aussi « VeloGo » sur l'écran
  d'accueil : le jalon 0 leur donne un autre nom.
- **Le jeton Mapbox** (secret `MAPBOX_ACCESS_TOKEN`) : seulement dans le secret GitHub, jamais dans le code ni dans
  la conversation.
- **La politique de confidentialité** à son adresse actuelle (`docs/CONFIDENTIALITE.md` sur la branche `main`) :
  Google Play la demande.

## 3. Préparer ton ordinateur et ton téléphone

### L'ordinateur (une fois)

- **Claude Code.** Il faut un abonnement Claude payant (Pro, Max, Team ou Enterprise) ou un compte API ; l'offre
  gratuite ne le comprend pas. Installation, d'après `code.claude.com/docs/en/setup` (lu le 13/12/2026) :
  - Mac : `curl -fsSL https://claude.ai/install.sh | bash` (ou `brew install --cask claude-code`) ;
  - Windows, dans PowerShell, sans être administrateur : `irm https://claude.ai/install.ps1 | iex` (ou
    `winget install Anthropic.ClaudeCode`). WSL n'est pas nécessaire ; installe aussi Git pour Windows, dont
    Claude Code se sert pour lancer ses commandes ;
  - puis, dans un nouveau terminal : `claude --version`, et `claude` pour te connecter (une page s'ouvre dans le
    navigateur).
- **Git** : `git-scm.com` (sur Windows, « Git for Windows »).
- **Android Studio** (`developer.android.com/studio`) : le SDK Android, l'émulateur et Java. Le projet demande la
  plateforme Android 37.1, les build-tools 37 et le JDK 21 : Claude Code vérifie ce qui manque et te demande avant
  de l'installer.
- **GitHub** : pour envoyer ton travail depuis l'ordinateur, il faut t'y connecter. Le plus simple : GitHub CLI
  (`cli.github.com`), puis `gh auth login` et `gh auth setup-git`. Claude Code s'en sert aussi pour lire les
  fabrications qui échouent.
- Facultatif : Node.js (styles de la carte, `cartes/style`) et Python 3 (outils du dossier `outils/`).

### Le téléphone (une fois)

C'est le grand avantage du terminal : Claude Code peut installer une version d'essai sur ton téléphone, lire ce que
l'appli écrit dans le journal d'Android pendant que tu t'en sers, et faire des captures de ton écran. Plus besoin
d'attendre une demi-heure de fabrication sur GitHub pour essayer un changement.

1. Fais apparaître les options pour développeurs (les noms varient un peu selon la version d'Android) :
   - Samsung : Paramètres > À propos du téléphone > Informations sur le logiciel, touche sept fois « Numéro de
     version » ; le menu « Options de développement » apparaît tout en bas des Paramètres ;
   - Xiaomi : Paramètres > À propos du téléphone, touche sept fois la version du système (MIUI ou HyperOS) ; le menu
     est dans Paramètres supplémentaires.
2. Dans ce menu, active « Débogage USB ». Sur un Xiaomi, active aussi « Installer via USB » (il demande d'être
   connecté à un compte Xiaomi).
3. Branche le téléphone et accepte l'ordinateur sur l'écran du téléphone.
4. Dis à Claude Code : « Vérifie que tu vois mon téléphone avec adb. »

Sans câble : « Débogage sans fil », dans le même menu ; Claude Code te guide pour l'appairage.

## 4. Travailler avec Claude Code

### 4.1 L'essentiel du terminal

D'après la documentation de Claude Code (`code.claude.com/docs`, lue le 13/12/2026) :

- `claude` démarre dans le dossier du projet ; `claude --continue` reprend la dernière conversation ;
  `claude --resume` (ou `/resume`) en propose la liste ; `/rename refonte-accueil` nomme une conversation pour la
  retrouver.
- **Maj+Tab** change de mode (Alt+M sur certains Windows) : manuel (il demande avant de modifier un fichier ou de
  lancer une commande), modifications acceptées, **plan** (il étudie et propose ; ses outils de modification sont
  bloqués jusqu'à ton accord) et, selon ton compte, le mode auto. `/plan` passe aussi en mode plan. Les versions
  récentes démarrent souvent en mode auto : il agit sans te demander, et un contrôle automatique écarte les actions
  risquées, sans garantie. Pour un gros morceau, passe d'abord en mode plan.
- **Échap** l'arrête au milieu d'une action. **Échap Échap** (ou `/rewind`) revient en arrière, sur ce que ses
  outils ont modifié ; pas sur ce qu'une commande a changé : c'est Git qui garde l'historique.
- **Images** : glisse une capture dans la fenêtre, colle-la (Ctrl+V sur Mac, Alt+V sur Windows) ou donne son
  chemin.
- `/clear` repart d'une conversation vide (entre deux sujets) ; `/compact` résume la conversation pour libérer de
  la place ; `/context` montre ce qui l'occupe.
- `/model` choisit le modèle (prends le plus capable pour la refonte) ; `/effort` règle combien il réfléchit
  (`high` pour les gros morceaux).
- `/usage` : ce que tu as consommé de ton abonnement. Une refonte complète demande beaucoup de conversations, et
  les limites dépendent de l'abonnement : surveille-le dès le premier jalon.
- `/permissions` : les commandes qu'il lance sans te demander. Autorise la fabrication et les tests (`./gradlew`)
  et la lecture du téléphone (`adb devices`, `adb logcat`, les captures) ; garde la confirmation pour `git push`
  et pour tout ce qui change ce qui est installé sur le téléphone.

### 4.2 La méthode qui marche

1. **Un sujet par conversation.** Va jusqu'au bout (essayé, publié), puis `/clear`.
2. **Le mode plan pour tout gros morceau** : il propose, tu corriges, tu valides ; ensuite seulement il écrit.
3. **Montre ce que tu veux** : une capture d'une appli que tu trouves belle, une photo de ton écran avec ce qui ne
   va pas entouré.
4. **Des preuves, pas des promesses** : le résultat des tests, les captures d'écran, l'appli sur ton téléphone. La
   documentation de Claude Code le recommande aussi : lui donner de quoi vérifier lui-même son travail.
5. **Petits pas** : un écran, vérifié, puis le suivant.
6. **S'il part de travers** : Échap, et redis-le autrement. Après deux corrections ratées, `/clear` et un message
   plus précis valent mieux qu'une troisième correction.
7. **Ne publie que ce qui est fini** : pendant la refonte, les envois portent `[sans publication]` (partie 10).
8. **`CLAUDE.md` est sa mémoire** d'une conversation à l'autre : à chaque jalon, il le met à jour.

### 4.3 Signaler un problème

Plus le message est précis, moins il y a d'allers-retours :

> Sur l'écran [Carte / Trajets / …], quand je [geste], je m'attendais à [ceci] et j'ai eu [cela]. Ça arrive
> [toujours / parfois / une fois]. Version : [Réglages > VeloGo]. Photo jointe.

Téléphone branché, ajoute : « Lis le journal du téléphone pendant que je refais le geste. »

## 5. L'interface

### 5.1 Ce que « meilleure » veut dire

Une appli de vélo se lit en roulant, au soleil, d'une main, parfois avec des gants. Pour chaque écran :

1. **Lisible d'un coup d'œil** : chiffres très grands, contraste fort, jamais de gris clair sur blanc. L'écran du
   Galaxy A05s est un LCD peu lumineux : c'est la contrainte principale. Sur un LCD, le thème sombre n'économise
   pas la batterie ; il sert la nuit.
2. **Utilisable d'une main et avec des gants** : cibles d'au moins 48 dp partout, bien plus pendant la sortie
   (Pause, Reprendre, Terminer) ; les commandes importantes en bas, sous le pouce.
3. **Une action principale par écran**, visible tout de suite.
4. **Peu de texte** : un chiffre, son unité, un mot. Les explications dans une feuille qu'on ouvre si on veut.
5. **Cohérence** : les mêmes composants partout, une seule grille d'espacements, peu de tailles de texte.
6. **Du mouvement utile** : transitions courtes, vibration sur les actions importantes, rien qui bouge sans raison
   pendant qu'on roule.
7. **Accessible** : contrastes suffisants (WCAG AA), taille de police du téléphone respectée, TalkBack.
8. **Fluide sur le téléphone de référence** : mesuré sur le Galaxy A05s, pas seulement sur l'ordinateur.

Les choix faits jusqu'ici restent valables tant que tu ne dis pas autre chose (`CLAUDE.md`, « Identité ») : une
appli « pro », pas « appli générée » (ni verre, ni dégradés, ni pilules partout), aux couleurs du logo (vert foncé
`#014A38`, vert vif `#01CD95`, rose `#E70180`), le bleu pour l'itinéraire à suivre.

### 5.2 La structure de l'appli : deux possibilités

Aujourd'hui : quatre onglets (Rouler, Trajets, Historique, Réglages), la carte et l'enregistrement dans le premier.

- **A. Quatre onglets, la carte au centre** : Carte (rouler, tracer un itinéraire), Trajets, Activités
  (historique, statistiques, segments), Profil (vélos, objectifs, réglages). Proche d'aujourd'hui, en plus clair.
- **B. Cinq onglets, avec un bouton « Enregistrer » au milieu**, comme dans la plupart des applis de sport :
  Accueil, Carte, Enregistrer, Activités, Profil. L'accueil résume ta semaine ; l'enregistrement devient un écran
  à part, plein écran.

Claude Code peut dessiner les deux avant que tu choisisses.

### 5.3 Les écrans

- **Accueil** (structure B) : ta semaine (distance, temps, dénivelé, objectif), la météo et le vent, la pluie dans
  l'heure, ta dernière sortie, des boucles proposées depuis chez toi, un rappel d'entretien, un grand bouton
  « Démarrer ».
- **Sortie en cours** : des pages qu'on fait glisser (données, carte, montée en cours, profil de l'itinéraire),
  des cases choisies par toi, un gros bouton Pause, un verrou contre les appuis involontaires, la pastille GPS, le
  guidage par-dessus.
- **Fin de sortie** : résumé (carte, chiffres, records battus, segments), titre proposé (« Sortie du dimanche
  matin »), vélo utilisé, ressenti, notes, photos ; « Enregistrer » ou « Supprimer ».
- **Détail d'une sortie** : trace colorée selon la vitesse, la pente ou le cardio ; graphiques (altitude, vitesse,
  cardio, puissance, cadence) avec un curseur qui avance aussi sur la carte ; découpage par kilomètre et par tour ;
  montées ; segments ; records ; météo pendant la sortie ; partage (affiche, GPX, FIT).
- **Activités** : liste avec filtres (vélo, période), recherche, calendrier du mois, statistiques.
- **Progrès** : semaine, mois, année ; objectifs et séries ; comparaison avec l'an dernier ; forme et fatigue ;
  records ; bilan de l'année.
- **Carte et création d'itinéraire** : le tracé au doigt actuel, plus les boucles automatiques ; le choix des
  couches (fonds, points vélo, ta carte de chaleur).
- **Trajets** : liste avec vignettes ; détail (profil, montées, nature des voies, météo et vent) ; guidage.
- **Guidage** : bandeau de la prochaine manœuvre, montée suivante, distance et heure d'arrivée.
- **Vélos et matériel** : tes vélos, leurs kilomètres, leurs pièces, les rappels d'entretien.
- **Capteurs** : recherche, appairage, état de la pile.
- **Cartes hors ligne**, **Réglages** (regroupés, plus courts), **Première ouverture** (trois écrans au plus :
  position, notifications, économie de batterie Samsung).

### 5.4 Choisir le style

1. Avant tout code d'écran, Claude Code dessine **trois directions** en images (captures de test au format du
   Galaxy A05s), sur les mêmes écrans : accueil, sortie en cours, détail d'une sortie, création d'itinéraire ; en
   clair et en sombre. Par exemple :
   - **sobre et sportive** : la 0.10 en mieux, fonds clairs neutres, vert foncé du logo, chiffres très grands ;
   - **sombre et contrastée** : noir profond et vert vif du logo, le thème « plein soleil » gardé pour le jour ;
   - **carte d'abord** : la carte en plein écran partout, des panneaux qui glissent, presque pas de cadre.
2. Tu choisis, ou tu mélanges (« la 2, avec les cartes de la 1 »).
3. Il fige ce choix dans `ui/theme` (couleurs, typographie, espacements, formes) et dans les composants, avec une
   page qui les montre tous ; tu la valides en images.
4. Ensuite seulement, les écrans, un par un.

Tu peux lui donner des captures d'applis que tu trouves belles : comme niveau de finition à atteindre, pas pour
reprendre leur identité (nom, couleurs, icônes, noms de fonctions). Polices et icônes : sous licence libre
seulement (OFL, Apache 2.0).

## 6. Toutes les fonctions

- **[existe]** : déjà dans VeloGo ; à garder, et à refaire à l'écran.
- **[nouveau]** : faisable gratuitement, sans compte ni serveur.
- **[sous condition]** : faisable, avec une condition à vérifier (licence, règle de Google Play, matériel).
- **[impossible]** : impossible sans serveur, sans comptes ou sans service payant.
- **P1** : avec la refonte (version 1.0) ; **P2** : les versions suivantes ; **P3** : plus tard, si tu le veux.

### 6.1 Enregistrer une sortie

- **[existe]** GPS seul, sans services Google ; position approchée en attendant les satellites ; pastille et
  feuille « Signal GPS ».
- **[existe]** Pause automatique ; reprise après arrêt forcé ; notification avec Pause depuis l'écran verrouillé ;
  écran toujours allumé ; thème « plein soleil ».
- **[existe]** Altitude : GPS lissé ou relief des cartes hors ligne ; recalage sur le relief de l'IGN à la fin.
- **[existe]** Écran guidon : la vitesse en grand et sept données, toujours les mêmes.
- **[nouveau, P1] Écrans de données à ta façon** : plusieurs pages, nombre de cases, contenu de chaque case
  (vitesse, moyenne, max, distance, temps en mouvement, temps total, heure, altitude, pente, dénivelé, cardio et
  zone, puissance, cadence, prochaine manœuvre, distance restante, heure d'arrivée, montée en cours, température,
  pile du téléphone).
- **[nouveau, P1] Tours** : d'un appui, ou automatiques tous les X km ; résumé du tour à l'écran, et à la voix si
  le guidage vocal est activé.
- **[nouveau, P2] Annonces vocales** tous les X km (distance, temps, moyenne), avec la même règle de son que le
  guidage.
- **[nouveau, P2] Verrou de l'écran tactile** pendant la sortie (pluie, sacoche) ; **rappels** pour boire et
  manger.
- **[nouveau, P2] Course contre toi-même** : sur un trajet ou un segment, avance ou retard en direct sur ton
  meilleur passage ; annonce à l'approche d'un de tes segments.
- **[nouveau, P2] Démarrage rapide** : tuile des réglages rapides d'Android, widget, raccourci sur l'icône.

### 6.2 Capteurs Bluetooth

- **[nouveau, P2] Ceinture cardio, capteurs de vitesse et de cadence, capteur de puissance** : profils Bluetooth
  standard (« Heart Rate » 0x180D, « Cycling Speed and Cadence » 0x1816, « Cycling Power » 0x1818), publics, sans
  compte ni licence. Depuis Android 12 : autorisations `BLUETOOTH_SCAN` (avec `neverForLocation`) et
  `BLUETOOTH_CONNECT` ; le service d'enregistrement prend en plus le type `connectedDevice` (Android 14), à
  déclarer dans la Play Console (à vérifier au moment de coder).
- **[nouveau, P2] Zones** de cardio et de puissance : fréquences maximale et de repos, puissance de référence,
  saisies ou estimées.
- **[sous condition, P3] Home trainer connecté** (profil « Fitness Machine » 0x1826) pour rouler à l'intérieur :
  faisable, mais c'est un gros morceau.
- **[sous condition, P3] Montre Wear OS** (une appli compagnon). Les compteurs Garmin et Wahoo passent par les
  fichiers FIT (6.7).
- **[impossible pour l'instant]** Radar arrière (type Garmin Varia) : protocole propriétaire, sans description
  publique (à vérifier). ANT+ : absent de la plupart des téléphones (à vérifier pour l'A05s).

### 6.3 Itinéraires et guidage

- **[existe]** Tracé au doigt, boucle, annuler et rétablir, vélo (route, VTC · gravel, VTT), préférence (le plus
  sûr, le plus rapide, peu de dénivelé), lieu cherché (adresses de l'IGN), « Aller ici », trajets enregistrés,
  affiche à partager, GPX (importer, envoyer), météo du trajet ; guidage vocal avec le nom des rues, flèche de
  manœuvre, partie parcourue grisée, recalcul hors itinéraire. Tout fonctionne sans réseau dans une région
  téléchargée.
- **[nouveau, P1] Boucles automatiques** : « une boucle de 40 km depuis ici, plutôt vers le nord », en trois
  propositions de directions différentes. Le BRouter embarqué a un mode « boucle » (`BROUTER_ENGINEMODE_ROUNDTRIP`,
  paramètres `roundTripDistance`, `roundTripDirectionAdd`, `roundTripPoints`) : à essayer sur les données de
  Corte du module `routing`, et à régler (l'écart entre la longueur demandée et celle obtenue est à mesurer).
- **[nouveau, P1] Les montées** d'un itinéraire (longueur, pente moyenne et maximale, dénivelé) et, en guidage, la
  montée en cours (« 2,3 km, 140 m, 6 % »), d'après le relief des cartes hors ligne.
- **[nouveau, P2] Meilleure heure pour partir** : pluie et vent le long du trajet pour plusieurs heures de départ
  (Open-Meteo : chaque lieu compte dans le quota de 10 000 appels par jour, voir `CLAUDE.md`).
- **[nouveau, P2] Tracé à main levée** et **mode « ligne droite »**, ce qui manque par rapport au traceur de Strava.
- **[nouveau, P3] Le long du trajet** : points d'eau, ateliers, gares (déjà dans la surcouche vélo hors ligne).
- **[impossible]** Itinéraires d'après la fréquentation (là où les cyclistes roulent vraiment) : ces données sont
  celles des utilisateurs de Strava et ne sont pas publiques.

### 6.4 Cartes

- **[existe]** Plan VeloGo (OpenFreeMap), carte vélo hors ligne par région (fond, surcouche vélo, relief), Plan IGN,
  photos aériennes de l'IGN, CyclOSM, carte de Mapbox (facultative, après accord ; son fond satellite demande un
  moyen de paiement sur le compte Mapbox) ; relief ombré ; boussole.
- **[nouveau, P2] Ta carte de chaleur** : toutes tes traces, calculée sur le téléphone.
- **[nouveau, P2] Explorateur** : les carrés de 1 km déjà parcourus, la part de ta commune ou de ton département
  explorée ; un jeu qui n'a pas besoin de serveur.
- **[nouveau, P3] Cols franchis** : les cols d'OpenStreetMap (`mountain_pass=yes`) ajoutés à la surcouche vélo
  hors ligne (`cartes/SurcoucheVelo.java` : toutes les cartes sont alors refaites), et la liste de tes cols.
- **[impossible]** Carte de chaleur de tous les cyclistes : ce sont les données de Strava.

### 6.5 Analyse et progrès

- **[existe]** Totaux par semaine, mois et année ; records ; meilleurs temps de 5 à 100 km ; segments (créés sur
  tes sorties, retrouvés dans toutes).
- **[nouveau, P1] Détail d'une sortie refait** : graphiques liés à la carte, découpage par kilomètre et par tour,
  montées de la sortie.
- **[nouveau, P1] Objectifs** (distance, dénivelé ou temps, par semaine, mois ou année) et séries.
- **[nouveau, P2] Charge d'entraînement et forme** : méthode publique de Banister (moyennes sur 7 et 42 jours),
  avec le cardio ou la puissance. Les noms sont à choisir nous-mêmes : « Relative Effort » et « Fitness &
  Freshness » sont ceux de Strava ; « TSS », « Normalized Power » et « Intensity Factor » sont des marques de
  TrainingPeaks (à vérifier).
- **[nouveau, P2] Courbe de puissance** et estimation de la puissance de référence (avec un capteur).
- **[nouveau, P2] Comparer tes passages** sur un même parcours.
- **[nouveau, P2] Montées classées** par difficulté, avec une formule à nous.
- **[nouveau, P2] Bilan de l'année** en images à partager.
- **[nouveau, P3] Calories** : une estimation, présentée comme telle.

### 6.6 Vélos et matériel

- **[nouveau, P1] Plusieurs vélos** (route, gravel, VTT, électrique) : chaque sortie rattachée à un vélo,
  kilomètres par vélo ; le vélo choisi règle le profil d'itinéraire et l'allure.
- **[nouveau, P2] Pièces et entretien** : chaîne, pneus, plaquettes, cassette ; rappel à X km.

### 6.7 Fichiers, sauvegarde et autres applis

- **[existe]** Sauvegarde de toutes les sorties (archive ZIP de GPX) et import (archive ou GPX seul, sans doublon).
- **[nouveau, P1] Importer tout ton historique Strava** (sorties, et si possible itinéraires et vélos), à partir de
  l'archive gratuite que Strava envoie sur demande (partie 7 ; contenu à vérifier sur une vraie archive).
- **[nouveau, P1] Fichiers FIT et TCX** (compteurs Garmin, Wahoo…) en lecture et en écriture. Licence du kit FIT
  de Garmin à vérifier ; sinon, un lecteur écrit pour l'appli d'après la description publique du format.
- **[nouveau, P2] Sauvegarde automatique** dans un dossier que tu choisis (Drive, carte SD…), par le sélecteur de
  fichiers d'Android : l'appli ne se connecte à aucun compte.
- **[sous condition, P2] Health Connect** : tes sorties visibles par les applis santé du téléphone ; formulaire de
  déclaration dans la Play Console (à vérifier).
- **[impossible] Envoyer automatiquement une sortie à Strava** : les conditions de son API l'excluent pour une appli
  comme VeloGo (partie 7). À la main, toujours possible : le fichier GPX, TCX ou FIT, envoyé depuis le site de
  Strava.

### 6.8 Sécurité

- **[nouveau, P2] « Je pars rouler »** : au départ, envoyer d'un appui (SMS, WhatsApp…) le trajet prévu et l'heure
  de retour, par le partage d'Android.
- **[sous condition, P3] Détection de chute** par l'accéléromètre (à vérifier sur l'A05s) : alarme, compte à
  rebours, puis l'appli de messages s'ouvre avec ta position, prête à envoyer. L'envoi automatique de SMS est très
  encadré par Google Play (à vérifier).
- **[impossible sans serveur]** Suivi en direct par un proche : il faut un serveur qui reçoit ta position et la
  montre. Seulement si tu décides d'en héberger un (coût, données personnelles, RGPD).

### 6.9 Communauté

- **[existe]** Affiche à partager, fichiers GPX.
- **[impossible sans serveur]** Fil d'actualité, amis, « j'aime », clubs, classements des segments, défis à
  plusieurs : il faut des comptes et un serveur, donc un coût, de la modération et des obligations (RGPD). C'est un
  autre projet. Rien n'empêche d'envoyer aussi ses sorties sur Strava pour ses amis.

### 6.10 Confort

- **[existe]** Thème clair, sombre ou automatique ; mises à jour (GitHub ou Google Play) ; confidentialité ;
  sources et licences ; grands écrans.
- **[nouveau, P1] Première ouverture en trois écrans** au plus (position, notifications, batterie Samsung).
- **[nouveau, P2] Widgets** (ta semaine, la météo), tuile des réglages rapides, raccourcis.

## 7. Meilleure que Strava : où, et où pas

Relevé sur les pages d'aide et de presse de Strava le 13/12/2026 (sources à la fin de cette partie). Strava change
souvent : relire avant d'en faire un argument.

Strava est d'abord un réseau social de sportifs (250 millions de membres annoncés en décembre 2026). VeloGo est un
outil personnel : il peut faire mieux sur tout ce qui se passe entre toi, ton vélo et ton téléphone, pas sur ce
qui demande des millions d'utilisateurs.

**Ce que Strava fait payer**, et que VeloGo fait ou fera gratuitement. L'abonnement coûte en France environ 10 € par
mois ou 60 € par an d'après la fiche de l'App Store française (9,99 € et 59,99 € ; le site de Strava n'a pas
montré de prix en euros) :

- créer un itinéraire, sur le téléphone comme sur le site ; les itinéraires proposés ; l'itinéraire d'un point à
  un autre ;
- télécharger un itinéraire pour s'en servir sans réseau ;
- la carte de chaleur personnelle ; les couches de carte (pentes, points d'intérêt) ;
- l'analyse : forme et fatigue, effort relatif, carnet d'entraînement, zones de cardio et de puissance, analyse
  de la puissance, sorties comparées sur un même parcours, meilleurs efforts de l'onglet « Progrès », objectifs,
  statistiques du mois ;
- la météo d'une sortie, le bilan de l'année ;
- les classements complets des segments, et les comparaisons en direct sur un segment.

**Ce que Strava n'a pas**, ou que ses pages d'aide ne mentionnent pas :

- **le guidage vocal à vélo** : ses consignes à la voix existent pour la course et la randonnée, pas pour le vélo
  (« Not yet… planned for a future update »). VeloGo les a, avec le nom des rues, sans couper la musique ;
- **les capteurs de puissance et de cadence** dans l'appli du téléphone : seule la ceinture cardio Bluetooth y est
  prise en charge ;
- **le choix des données** affichées pendant la sortie, et **les tours** enregistrés sur le téléphone (annoncés
  « bientôt » en juillet 2025, jamais documentés depuis) ;
- **les rappels d'entretien du vélo** : seules les chaussures ont une alerte de kilométrage, et les pièces du vélo
  ne se gèrent que sur le site ;
- **des régions entières sans réseau**, calcul d'itinéraire compris : Strava télécharge un itinéraire à la fois
  (environ 10 Mo chacun), pour ses abonnés.

**Ce que VeloGo fait autrement** : pas de compte, pas de serveur, les sorties restent sur le téléphone ; une appli
faite pour la France (adresses et altitudes de l'IGN, météo AROME de Météo-France par Open-Meteo, cartes vélo
d'OpenStreetMap).

**Là où Strava restera devant** :

- la communauté, gratuite chez lui : « kudos », clubs, défis, sorties de groupe, messages, les dix meilleurs temps
  de chaque segment ;
- la carte de chaleur de tous ses membres (gratuite) et les itinéraires construits d'après leurs passages ;
- Beacon, la position partagée en direct avec trois proches, gratuit depuis le téléphone ;
- la synchronisation automatique des montres et compteurs (Garmin, Wahoo, Apple Watch, Wear OS…) ;
- l'intelligence artificielle (résumés « Athlete Intelligence », pour les abonnés).

**Ce qu'on ne fait pas** :

- se servir de l'API de Strava. Ses conditions, en vigueur depuis le 1er juin 2026, interdisent les applis qui lui
  font concurrence ou l'imitent, ne laissent montrer les données d'un utilisateur qu'à lui-même, demandent au
  développeur un abonnement Strava et limitent une nouvelle appli à 10 utilisateurs sans examen. Une sortie se met
  toujours sur Strava à la main : le fichier (GPX, TCX ou FIT), envoyé depuis le site de Strava ;
- reprendre l'identité de Strava (nom, orange, icônes, noms de fonctions) ou ses données ;
- écrire « meilleure que Strava » dans la fiche Google Play sans avoir vérifié ce que les règles de Google
  permettent de dire d'une autre appli.

**Importer son historique Strava** : l'export complet est gratuit, depuis le site de Strava (réglages du compte,
« Download your account » ; le lien arrive par e-mail en quelques heures). Strava n'en décrit pas le contenu.
D'après des descriptions tierces, à vérifier sur une vraie archive : `activities.csv`, un dossier `activities/`
avec les fichiers d'origine (souvent `.fit.gz`, aussi `.gpx` ou `.tcx`), `routes/` (GPX), `bikes.csv`,
`components.csv`… On pourrait donc reprendre les sorties, les itinéraires et les vélos.

Sources, lues le 13/12/2026 : sur `support.strava.com/en-us/articles/`, la liste des fonctions de l'abonnement
(15402044), le guidage vocal (18771431), les capteurs (15401744), le hors ligne (17699138), la création
d'itinéraire (15401660), les itinéraires proposés (15401756), les cartes de chaleur (16046277), les segments
(15401771, 15402065), Beacon (15401829), le matériel (15402143, 15401878), l'export (15401919) ; les prix
(`strava.com/pricing`, page du 1er juillet 2025, et la fiche de l'App Store française) ; les conditions de l'API
(`strava.com/legal/api`, `strava.com/legal/api_policy`, `developers.strava.com`) ; les annonces
(`press.strava.com`).

## 8. Les messages à copier

### 8.1 Le premier message

```text
Bonjour. Tu reprends VeloGo, mon appli Android de vélo : France uniquement, gratuite, sans compte, données sur
le téléphone. Lis d'abord CLAUDE.md (architecture, décisions, pièges déjà rencontrés), puis docs/REFONTE.md (ce
que je veux maintenant).

Le but : une interface entièrement refaite, plus belle, plus simple et plus pro que celle de Strava, puis les
fonctions de la partie 6 de docs/REFONTE.md, par ordre de priorité. On garde le moteur (modules core, routing,
brouter ; enregistrement, GPS, cartes, base de données, guidage), la clé de signature, l'identifiant
fr.velogo.app, le dépôt GitHub et la fabrication automatique.

Règles, tout le temps :
- Je ne suis pas développeur : explique-moi en français simple, et dis-moi ce que je dois vérifier moi-même.
- N'invente rien. Si une bibliothèque, une API ou une source de données ne permet pas ce que je demande, dis-le
  et propose autre chose.
- 100 % gratuit : aucune API payante. Préviens-moi avant tout compte ou toute clé.
- Ma musique n'est jamais coupée ; seul le guidage vocal la baisse un instant.
- Ne désinstalle jamais VeloGo de mon téléphone et n'efface jamais mes données sans me le demander.
- Ne me demande jamais un mot de passe ou un jeton dans la conversation.
- Avant chaque envoi : tests, lint, captures d'écran, scénario d'essai sur émulateur à jour, CLAUDE.md à jour.

Commence en mode plan, sans écrire de code. Propose-moi :
1. le découpage en jalons, à partir de la partie 8.3 de docs/REFONTE.md ;
2. les questions que tu dois me poser avant de commencer ;
3. ce que tu feras au jalon 0 (mise en route sur cet ordinateur et sur mon téléphone).
```

### 8.2 Si tu tiens à repartir de zéro

```text
Je veux refaire toute l'appli Android de VeloGo (module app) en repartant de zéro : nouvelle architecture si tu
la juges meilleure, nouveaux écrans, nouvelle navigation. Lis CLAUDE.md et docs/REFONTE.md avant tout.

Conditions non négociables :
- même dépôt GitHub (ramphortpl/velo), même identifiant fr.velogo.app, même clé de signature : la nouvelle appli
  se met à jour par-dessus l'actuelle ;
- mes sorties actuelles se retrouvent dans la nouvelle appli (même base de données, ou migration testée) ;
- les cartes hors ligne déjà téléchargées restent lisibles ;
- les modules core, routing et brouter sont réutilisés (ils sont testés), sauf raison précise que tu m'expliques ;
- la fabrication GitHub (tests, essai sur émulateur, publication signée) continue de fonctionner ;
- ce que dit CLAUDE.md dans « Décisions » reste vrai, sauf si je décide autrement.

Commence en mode plan : dis-moi ce que tu gardes, ce que tu refais, combien de jalons il faut, et ce que je
risque à chaque étape. Pas de code avant mon accord.
```

### 8.3 Un message par jalon

Chaque jalon se termine de la même façon. Ajoute ce paragraphe à la fin de chaque message de jalon (ou dis
simplement « et termine comme d'habitude » une fois qu'il le connaît) :

```text
Fini veut dire :
- tests et lint au vert, avec la sortie des commandes ;
- captures de chaque écran touché : clair, sombre, plein soleil, tablette ;
- scénario d'essai sur émulateur (outils/essai_emulateur.py) mis à jour pour ce qui a changé à l'écran ;
- version d'essai installée sur mon téléphone, avec la liste de ce que je dois essayer ;
- politique de confidentialité, fiche Google Play et autorisations déclarées à jour s'il le faut ;
- docs/NOUVEAUTES.md et CLAUDE.md à jour ;
- envoyé sur une branche claude/…, et fabrication GitHub réussie.
```

Jusqu'au jalon 6, les envois portent `[sans publication]` : la nouvelle interface sort d'un bloc, en version 1.0,
à la fin du jalon 6. Ensuite, chaque jalon publie sa version. L'ordre des jalons 7 à 12 est à
toi de le choisir.

**Jalon 0 — Mise en route**

```text
Jalon 0, mise en route.
1. Vérifie que le projet se construit et que tous les tests passent sur cet ordinateur. Dis-moi ce qui manque
   avant de l'installer.
2. Vérifie que tu vois mon téléphone avec adb. Donne à la version d'essai (githubDebug, identifiant
   fr.velogo.app.debug) un autre nom sur l'écran d'accueil, « VeloGo essai », puis installe-la à côté de la vraie,
   sans toucher à la vraie.
3. Protège la vraie appli : un « hook » de Claude Code qui refuse toute commande qui désinstallerait
   fr.velogo.app ou effacerait ses données.
4. CLAUDE.md fait 120 Ko. La documentation de Claude Code conseille moins de 200 lignes par fichier et avertit
   au-delà de 40 000 caractères. Propose une réorganisation : l'essentiel dans CLAUDE.md, le reste dans des
   fichiers de docs/ que tu liras quand il le faut. Rien ne doit se perdre. Montre-moi le plan avant.
5. Propose-moi les autorisations à te donner dans /permissions.
```

**Jalon 1 — Le style**

```text
Jalon 1, le style. Dessine trois directions visuelles (docs/REFONTE.md, partie 5.4), en images au format du
Galaxy A05s : accueil, sortie en cours, détail d'une sortie, création d'itinéraire, en clair et en sombre. Pas de
code d'écran avant mon choix.
```

Puis, quand tu as choisi :

```text
Je prends [la direction X, avec …]. Fige-la dans ui/theme et dans les composants (boutons, cartes, listes,
feuilles, onglets, champs, interrupteurs, graphiques), avec une page qui les montre tous. Montre-la-moi en images.
```

**Jalon 2 — La structure**

```text
Jalon 2. Mets en place la structure [A ou B] de la partie 5.2 de docs/REFONTE.md, avec l'accueil si c'est B. Les
écrans pas encore refaits restent accessibles tels quels. Envois en [sans publication] jusqu'à la 1.0.
```

**Jalon 3 — La sortie**

```text
Jalon 3, la sortie. Refais la sortie en cours (pages de données choisies par moi, tours, verrou de l'écran, gros
boutons) et l'écran de fin de sortie (résumé, titre, vélo, ressenti, notes, photos). Partie 6.1.
```

**Jalon 4 — Les activités**

```text
Jalon 4, les activités. Refais l'historique (filtres, recherche, calendrier) et le détail d'une sortie (graphiques
liés à la carte, découpage par kilomètre et par tour, montées, segments, records, partage). Ajoute les vélos
(partie 6.6, P1) : chaque sortie rattachée à un vélo.
```

**Jalon 5 — Les itinéraires**

```text
Jalon 5, les itinéraires. Refais le traceur, les trajets et le guidage dans le nouveau style, et ajoute les
boucles automatiques et les montées (partie 6.3).
```

**Jalon 6 — Le reste, et la version 1.0**

```text
Jalon 6. Refais les écrans restants (réglages, cartes hors ligne, confidentialité, première ouverture en trois
écrans au plus) et les objectifs (partie 6.5, P1). Vérifie qu'aucun écran n'a gardé l'ancien style. Passe la
version à 1.0. Quand je l'ai essayée sur mon téléphone et que je te dis « publie », envoie sans
[sans publication].
```

**Jalons 7 à 12 — Les fonctions en plus**, un message chacun, dans l'ordre que tu veux :

```text
Jalon 7, le progrès : charge et forme, courbe de puissance, comparaison des passages, montées classées, bilan de
l'année (partie 6.5).
```

```text
Jalon 8, l'import : historique Strava, fichiers FIT et TCX, sauvegarde automatique, Health Connect (partie 6.7).
Commence par vérifier sur une vraie archive Strava ce qu'elle contient : je t'en donnerai une.
```

```text
Jalon 9, les capteurs Bluetooth : cardio, vitesse, cadence, puissance, zones (partie 6.2). Dis-moi quel capteur je
dois avoir sous la main pour essayer.
```

```text
Jalon 10, le matériel : pièces, kilomètres, rappels d'entretien (partie 6.6).
```

```text
Jalon 11, la sécurité et le confort : « Je pars rouler », annonces vocales, course contre moi-même, verrou,
rappels, widgets, tuile des réglages rapides (parties 6.1, 6.8, 6.10).
```

```text
Jalon 12, la carte : ma carte de chaleur, l'explorateur, puis les cols franchis (partie 6.4).
```

### 8.4 Au quotidien

- « Installe la version d'essai sur mon téléphone et dis-moi quoi essayer. »
- « Le téléphone est branché : lis le journal pendant que je refais le geste, et dis-moi ce qui se passe. »
- « Montre-moi les captures de l'écran [X] en clair, en sombre et en plein soleil. »
- « Explique-moi en cinq lignes, sans jargon, ce que tu viens de changer. »
- « Relis ce que tu viens d'écrire et cherche les bugs avant d'envoyer. »
- « Qu'est-ce qui n'a pas été vérifié ? »
- « Publie : vérifie tout, envoie, attends la fin de la fabrication GitHub et dis-moi si la version est sortie. »
- « La fabrication GitHub a échoué : lis son journal et dis-moi si c'est l'appli ou l'essai. »
- « Mets CLAUDE.md à jour avec ce qu'on a appris aujourd'hui. »
- « Où en est-on du jalon ? Qu'est-ce qui reste ? »

## 9. Les décisions qui te reviennent

1. **Le style** (parmi les directions dessinées au jalon 1) ; garder ou non le logo et ses couleurs.
2. **La structure** : A (quatre onglets) ou B (cinq, avec « Enregistrer » au milieu).
3. **L'ordre des jalons 7 à 12.**
4. **Le tracé à main levée et le mode « ligne droite »** ; « Le plus sûr » comme préférence de départ.
5. **Mapbox** : fond de carte de départ (le plan de VeloGo aujourd'hui) ; moyen de paiement sur ton compte Mapbox
   (images satellite, plus de 100 appareils par mois) ; la question du § 1.2.2 de ses conditions à poser à Mapbox
   (`CLAUDE.md`).
6. **Un serveur ou pas** (suivi en direct, communauté). Sans décision de ta part : pas de serveur.
7. **Google Play** : compte développeur (25 $, pièce d'identité, test fermé à 12 testeurs pendant 14 jours), puis
   la copie de la clé pour Google (`cle-play.yml`, que toi seul lances) : `docs/PLAY_STORE.md`.
8. **Le nom « VeloGo »** : vérifier qu'il n'est pas une marque déjà déposée (INPI, EUIPO) avant une diffusion
   large.
9. **La licence du code** : le dépôt est public mais sans licence ; le code reste à toi, les autres peuvent le lire
   mais pas le réutiliser. Le laisser ainsi, ou choisir une licence.

## 10. Pour Claude Code : les règles du projet à ne pas oublier

`CLAUDE.md` fait foi pour tout ce qui existe. Si ce fichier et `CLAUDE.md` se contredisent, demande à l'auteur.

- **Fabrication** : `build.yml` ne part que des branches `claude/**`. Chaque fabrication réussie publie une
  version, proposée en mise à jour à tous ceux qui ont l'appli, sauf si le message du dernier commit envoyé
  contient `[sans publication]` (à mettre jusqu'à la 1.0). `[skip ci]` ne lance rien (notes, documentation).
  `[essai mapbox]` seulement quand le moteur Mapbox change : chaque émulateur compte comme un appareil, sur 100 par
  mois. Un envoi pendant une fabrication annule celle-ci : attendre la fin. `main` suit la branche de travail en
  avance rapide, jamais forcée, une fois la fabrication réussie.
- **Le scénario d'essai sur émulateur** (`outils/essai_emulateur.py`) retrouve les éléments par leur texte exact
  et leur description : chaque écran refait le met à jour dans le même envoi, sinon toutes les fabrications
  échouent. `python3 -m pyflakes outils/*.py` avant d'envoyer.
- **Écrans testables** : chaque écran a un composable « contenu » sans accès aux données, rendu en image par
  `ScreenshotTest` ; les textes en français, écrits dans les composables.
- **Base de données** : nouvelle version, migration, test dans `DatabaseMigrationTest`, schéma exporté. Jamais de
  modification d'un schéma publié.
- **Confidentialité** : tout ce qui sort du téléphone de nouveau va dans `docs/CONFIDENTIALITE.md` (seule source),
  dans la fiche « Sécurité des données » de Google Play et, avant la demande d'autorisation, dans l'explication à
  l'écran.
- **Autorisations nouvelles** (Bluetooth, Health Connect, notifications…) : les justifier, les déclarer dans
  `docs/PLAY_STORE.md`, n'en demander aucune avant d'en avoir besoin.
- **Son** : aucune prise du focus audio, sauf le guidage vocal (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, le temps de
  la phrase).
- **Position** : `LocationManager` seul, sans bibliothèque de Google.
- **Noms et identité** : ni les noms de fonctions de Strava, Garmin ou TrainingPeaks, ni leur style ; polices et
  icônes sous licence libre, notées dans « Sources et licences ».
- **Performance** : la carte n'est jamais recréée en changeant d'onglet ; rien d'animé en continu pendant une
  sortie ; mesurer sur le Galaxy A05s.
- **Jamais** : lancer `cle-play.yml` ; écrire un mot de passe ou un jeton dans le dépôt ; désinstaller l'appli du
  téléphone ou effacer ses données ; faire de Mapbox le fond par défaut, ajouter une API payante, un compte ou une
  clé sans que l'auteur le demande.

## Petit lexique

- **Jalon** : une étape qui se termine par une version essayée.
- **Commit** : un enregistrement des changements dans Git. **Envoyer** (« push ») : les mettre sur GitHub.
- **Branche** : une ligne de travail. `main` est celle qu'on voit sur la page du dépôt ; le travail se fait sur
  des branches `claude/…`.
- **Fabrication** : ce que GitHub fait à chaque envoi (tests, appli signée, essai sur émulateur, publication).
- **Release** : une version publiée sur GitHub, avec l'APK à installer.
- **APK, AAB** : l'appli à installer ; le fichier à donner à Google Play.
- **Émulateur** : un téléphone Android simulé sur un ordinateur.
- **adb** : l'outil qui parle à un téléphone Android branché à l'ordinateur.
- **Capture de test** : l'image d'un écran fabriquée par les tests, sans téléphone (commande
  `./gradlew :app:recordRoborazziGithubDebug`).
