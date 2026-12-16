# VeloGo — notes d'architecture

Appli Android native de vélo, **France uniquement**, 100 % gratuite, sans compte. D'abord faite pour le seul
usage de son auteur ; depuis le 26/11/2026, elle est **destinée au public** (Google Play et autres magasins,
`docs/PLAY_STORE.md`) : tout ce qu'elle utilise doit être permis à une appli publique, pas seulement à un particulier.
Interface en français, unités métriques. Téléphone cible : Samsung Galaxy A05s (Android 15, arm64,
**ni baromètre, ni boussole, ni gyroscope**, écran LCD 90 Hz peu lumineux).

Ce fichier résume l'architecture et les décisions. Il est tenu à jour à chaque jalon.

## Commandes

```bash
./gradlew test                 # tous les tests (core, routing, app en version « githubDebug »)
./gradlew :core:test           # calculs seuls : rapide, sans Android
./gradlew :routing:test        # itinéraires : vrais calculs BRouter sur un petit fichier de données réelles
./gradlew :app:lintGithubDebug :app:lintPlayRelease   # vérifications Android des deux versions (bloquant en CI)
./gradlew :app:assembleGithubDebug    # APK de test
./gradlew :app:assembleGithubRelease  # APK des Releases GitHub (signé seulement si VELOGO_KEYSTORE_PASSWORD est défini)
./gradlew :app:bundlePlayRelease      # fichier AAB pour Google Play (même clé, même condition)
./gradlew :app:recordRoborazziGithubDebug  # captures d'écran des écrans (PNG dans app/build/outputs/roborazzi/)
./gradlew :app:assembleGithubSmoke :app:packagePlaySmokeUniversalApk  # APK d'essai pour émulateur (code minifié, clé de test) ;
                               # celui de la version Play est tiré de son fichier AAB (app/build/outputs/apk_from_bundle/)
python3 outils/fiche_play.py   # longueurs des textes de la fiche Google Play (docs/play/fiche.md)
python3 outils/controle_apk.py pages <apk|aab>         # chaque bibliothèque native accepte-t-elle les pages de 16 Ko ?
python3 outils/controle_apk.py mapbox <apk|aab> <oui|non>  # le jeton Mapbox est-il dans l'appli quand il doit y être, et seulement alors ?
python3 -m pyflakes outils/*.py   # avant de pousser un script : une faute de nom n'y apparaît sinon que sur l'émulateur (pip install pyflakes)
cd cartes/style && npm install && npm run generer   # régénère les styles de la carte (assets/en-ligne, assets/hors-ligne)
cd cartes/style && npm run controler                # les contrôle : spécification MapLibre, et ce qu'Android ne sait pas lire
```

SDK requis : plateforme `android-37.1`, build-tools 37, JDK 21.

Ne pas lancer `./gradlew :app:tasks --all` : il configure une tâche d'aperçu Compose d'AGP qui échoue sur les
variantes sans tests unitaires (toutes sauf `githubDebug`). Les tâches utiles sont celles ci-dessus.

## Modules

| Module | Rôle |
|---|---|
| `core` | Kotlin pur, aucune dépendance Android : géodésie, moteur de sortie, altitude/pente/dénivelé, GPX, mise en forme, lecture des fichiers PMTiles, des tuiles vectorielles et du relief, suivi d'itinéraire et noms de rue, météo, statistiques, segments. Tout calcul y vit pour être testé sur JVM. |
| `brouter` | Sources Java du moteur d'itinéraire BRouter 1.7.10 (MIT), copiées telles quelles : il n'existe pas sur Maven. Deux écarts avec l'original, décrits dans `brouter/README.md`. |
| `routing` | Kotlin pur : habillage de BRouter (`BRouterPlanner`), choix des profils selon le vélo et la préférence (`RoutingProfiles`), classement des voies. Profils et `lookups.dat` en ressources. |
| `app` | Android : Compose, service d'enregistrement, carte MapLibre (et le kit de Mapbox pour ses propres fonds), base Room, réglages, itinéraires et guidage. |

Paquets de `app` (`fr.velogo.app`) : `ui/` (écrans Compose ; `ui/theme` : couleurs, plaques, formes ; `ui/components` :
cartes, sélecteur, interrupteur, boutons, barres à grand titre), `recording/` (service de premier plan,
enregistreur), `data/` (Room, DataStore, export GPX, analyse des sorties, sauvegarde), `map/` (MapLibre), `location/` (GPS), `elevation/`
(recalage d'altitude IGN, relief hors ligne), `offline/` (cartes hors ligne : catalogue, téléchargements, serveur
de tuiles local), `nav/` (itinéraires : tracé au doigt, calcul, guidage, voix, itinéraires enregistrés), `search/` (recherche
d'adresses IGN), `weather/` (météo Open-Meteo : client, mémoire, alerte pluie), `update/` (mises à jour via les
Releases GitHub).

Hors de l'appli : `cartes/` (fabrication des cartes hors ligne : profil Planetiler, contours des régions ; `cartes/style` : styles
des deux cartes, aperçu, contrôle),
`outils/` (essai sur émulateur, logo et images de la fiche Google Play, image d'aperçu du dépôt,
contrôle des textes de la fiche), `docs/` (nouveautés, politique de confidentialité, guide et fiche Google Play),
`.github/workflows/` (`build.yml` pour l'APK et le fichier Google Play, `cartes.yml` pour les cartes, `cle-play.yml`
pour l'envoi de la clé à Google, manuel).

## Architecture de l'appli

- **Injection à la main** : `AppContainer` crée les objets partagés à la demande ; les écrans y accèdent par
  `LocalContainer` et `veloViewModel { ... }`. Pas de Hilt ni de Koin.
- **Enregistrement** : `RecordingService` (service de premier plan de type `location`) alimente `RideRecorder`,
  qui fait tourner `RideEngine` (module `core`) sur un seul fil d'exécution, publie un `StateFlow<RideSnapshot>`
  pour l'écran et sauvegarde la trace toutes les 8 s ou 10 points. Les commandes (démarrer, pause, reprendre,
  terminer) passent par une file et sont traitées une par une. Une sortie restée « en cours » en base est
  reprise au redémarrage du service ou proposée à la reprise à l'ouverture de l'appli.
- **Position** : `GpsSource` (le `LocationManager` d'Android, sans bibliothèque Google), partagée ; tout s'éteint
  quand plus personne n'écoute. Deux flux : `fixes` = le GPS brut, 1 Hz, **seule source de l'enregistrement et du
  guidage** ; `positions` = les mêmes, plus une **position approchée** (`GpsFix.approximate` : fournisseur
  « fused » d'Android 12 et suivants, sinon « network ») tant que le GPS n'a pas trouvé ses satellites : c'est ce
  que montre la carte. `core/geo/PositionArbiter` décide quand s'en servir et quand aider le GPS ; `GpsSource.status`
  (`GpsStatus` : localisation ou GPS coupés, satellites captés et utilisés, recherche en cours) alimente la
  pastille du haut de l'écran et la feuille « Signal GPS » (`ui/ride/GpsSignal.kt` : `gpsChip`, `gpsSheet`,
  fonctions pures). Tout l'état d'une écoute (`GpsSource.Session`) vit sur le fil `velogo-gps`.
  Altitude convertie au niveau de la mer (`AltitudeConverterCompat`). Chaque position du GPS porte le **sens de
  la marche** (`GpsFix.courseDeg`, calculé par `core/geo/CourseEstimator`) : le cap du GPS quand on roule, sinon
  celui déduit du déplacement, et à l'arrêt le dernier connu ; une position approchée n'en a pas.
- **Carte** : `VeloMap` (MapView dans `AndroidView`, mode SurfaceView) pilotée par `VeloMapState`, qui garde ce
  qui doit être dessiné et le redessine après chaque changement de fond. La trace en direct est découpée en
  morceaux figés + une « queue » de 300 points pour rester fluide après des heures. La position est un point
  tant que le sens de la marche est inconnu, puis une flèche (`map_puck_dot`, `map_puck_arrow`). Pendant un
  guidage, `setNavigation(true)` met la carte en **vue de guidage** : suivi dans le sens de la marche
  (`CameraMode.TRACKING_GPS`), inclinée (50°), rapprochée, position descendue vers le bas de l'écran
  (`setNavigationInsets`). `fit` cadre une emprise vue de dessus ; `onUserMove` et `onTap` préviennent l'écran
  quand on déplace la carte ou qu'on la touche (`onTap` donne l'endroit et, en mètres, la largeur d'un doigt :
  `groundMeters`, `TAP_REACH_DP` ; c'est ainsi qu'on pose les points d'un itinéraire). Une position floue (plus de 150 m,
  donc une position approchée) cadre le suivi plus large, pour que son cercle d'incertitude tienne dans l'écran
  (`followZoom`) ; la carte se resserre à la première position fine. Itinéraires et traces sont glissés **sous
  les noms** du fond (`firstLabelLayerId`) ; repères, étapes et flèche de manœuvre restent par-dessus. Pendant un
  guidage : `setRouteProgress` grise ce qui est parcouru, `setManeuverArrow` dessine la prochaine manœuvre.
  **La boussole est celle de l'appli**, pas celle des moteurs de carte (coupée) : chaque pilote annonce son cap
  (`MapPilot.bearingDeg`, un état de Compose tenu à jour par les mouvements de la caméra) et sait remettre le nord
  en haut (`resetNorth`) ; l'écran dessine l'aiguille (`MapCompass`, `CompassPlate`) dans la colonne du haut, sous
  la pastille météo.
- **Deux moteurs de carte** (depuis la 0.9). `MapLayer.engine` dit qui dessine un fond : MapLibre (tous les fonds
  de toujours) ou le kit de Mapbox (`MapEngine.MAPBOX` : fonds « Mapbox » et « Mapbox Satellite », styles
  `mapbox://styles/mapbox/outdoors-v12`, `dark-v11` en thème sombre, `satellite-streets-v12`). Les conditions de
  Mapbox n'admettent ses cartes que dans son propre kit : il n'y a donc pas de tuiles Mapbox dans MapLibre.
  `MapPilot` est ce que l'écran « Rouler » demande à sa carte ; `VeloMapState` (MapLibre) et `MapboxMapState`
  (`map/MapboxMap.kt`) le remplissent tous deux, avec les mêmes noms de sources et de couches, les mêmes couleurs
  et les mêmes épaisseurs. `RideMapState` (`map/RideMap.kt`) les réunit : ce qu'il faut tracer et les réglages de
  la vue vont aux deux pilotes, qui les gardent en mémoire ; ce qui commande la caméra à un instant donné
  (`follow`, `fit`, `center`) ne va qu'à celui qui est affiché. Le composable `RideMap` crée la carte du moteur que
  demande le fond et, au changement, passe la vue et le suivi de l'un à l'autre (`camera()`, `adopt()`). Un seul
  moteur existe à la fois. `MapboxSupport` tient le kit à l'écart : il n'est pas démarré avec l'appli (ses deux
  « initializers » androidx.startup sont retirés du manifeste), seulement quand un fond Mapbox va s'afficher
  (`ensure`). Les fonds Mapbox ne sont proposés que si l'appli a été fabriquée avec le jeton public
  (`BuildConfig.MAPBOX_TOKEN`, donné par le secret `MAPBOX_ACCESS_TOKEN`) et que l'appareil annonce OpenGL ES 3
  (`isAvailable`) ; ils ne s'affichent qu'après l'accord de l'utilisateur (`Settings.mapboxConsent`,
  `MapboxConsentDialog`), et un fusible (`MapboxFuse`) les met de côté après deux affichages interrompus.
  « Mapbox Satellite » n'est proposé que si la fabrication l'a demandé (variable du dépôt `MAPBOX_SATELLITE`,
  `BuildConfig.MAPBOX_SATELLITE`, `MapboxSupport.satellite`, `MapLayers.offered` et `effective`) : Mapbox refuse ses
  images satellite aux comptes sans moyen de paiement. Quand Mapbox refuse d'envoyer un fond (`RefusalWatch`,
  `MapboxMapState.onRefused`, `RideMapState.onMapboxRefused`), l'écran revient au plan et le dit (`MAPBOX_REFUSED`).
  La vue passée d'un moteur à l'autre porte ses marges (`MapCamera.padding`) : un trajet cadré au-dessus du
  panneau d'itinéraire le reste.
  Le détail d'une sortie (`TrackMap`) et l'affiche (`RouteSnapshot`) restent dessinés par MapLibre : pour un fond
  Mapbox, `MapLayers.effective` leur rend le plan de VeloGo.
- **Styles de carte** : le fond « Plan » (en ligne) et le fond « Vélo hors ligne » sont deux styles MapLibre
  fabriqués par `cartes/style/generer.mjs` à partir d'une même palette (`THEMES`, clair et sombre) et embarqués
  dans l'appli (`assets/en-ligne/style-*.json`, `assets/hors-ligne/style-*.json`). En ligne : tuiles vectorielles
  d'OpenFreeMap (schéma OpenMapTiles, zooms 0 à 14), relief de Mapterhorn, polices d'OpenFreeMap, aucune planche
  d'icônes. Hors ligne : couches du fond Protomaps recolorées (`saveurProtomaps`, `retoucher`) + surcouche vélo.
  `apercu.mjs` les rend en image dans un navigateur sans écran, `controler.mjs` les valide.
- **Navigation** : l'écran « Rouler » (carte + enregistrement) reste composé en permanence sous les autres ;
  Trajets, Historique et Réglages se posent par-dessus via Navigation 3 (`AppRoot`). La carte n'est jamais
  recréée en changeant d'onglet ; son rendu est coupé dès qu'elle est recouverte.
- **Cartes hors ligne** : `OfflineMaps` réunit le catalogue (`catalogue.json` de la Release `cartes`), les
  fichiers installés (`OfflineStore`, dossier privé de l'appli sur le stockage partagé ou la carte SD, une notice
  `.json` par fichier vérifié) et les téléchargements (`PackDownloader`, qui s'appuie sur le `DownloadManager`
  d'Android puis vérifie le SHA-256). Le fond « Vélo hors ligne » charge un style embarqué
  (`assets/hors-ligne/style-*.json`) dont les tuiles, polices et icônes pointent vers l'adresse fictive
  `https://hors-ligne.velogo.invalid/…` : `OfflineTileInterceptor` (dans le client OkHttp de MapLibre) y répond
  depuis les PMTiles du téléphone via `OfflineRouter`, sans réseau. `ReliefSource` lit l'altitude du sol dans les
  packs de relief ; `RideRecorder` la joint à chaque position (`Fix.terrainAltitudeM`).
- **Itinéraires et guidage** : `NavigationController` (dans le conteneur, indépendant des écrans) tient
  l'itinéraire qu'on trace (`PlannerState`) et le guidage en cours (`GuidanceState`). Depuis la 0.10, **on trace au
  doigt, à la façon de Strava** : un appui sur la carte pose un point. `nav/RouteSketch.kt` (Kotlin pur, sans
  Android) : `Sketch` (les points dans l'ordre, le premier est le départ, et la boucle), `SketchHistory` (annuler,
  rétablir), `sketchHit` (ce qu'un appui désigne : un point posé, le tracé, ou la carte). Chaque point est relié au
  précédent par un **tronçon** que `RouteService.leg` calcule avec `BRouterPlanner` ; l'écran les dessine au fur et
  à mesure (`RouteDraft`, tout droit tant qu'un tronçon n'est pas calculé) et ils sont gardés en mémoire (240 au
  plus) : déplacer un point ne refait que les deux tronçons qui changent. Quand le tracé est complet et resté tel
  quel 350 ms, `RouteService.route` calcule l'**itinéraire entier** par les mêmes points (consignes, noms de rue,
  profil du relief hors ligne) : c'est lui qu'on enregistre et qu'on suit (`PlannerState.options`, un seul
  élément ; les trois propositions d'avant ont disparu, la préférence se choisit). Tout changement du tracé annule
  le calcul en cours (`PlanCancel`, qui arrête le moteur de BRouter). Le suivi lui-même est dans `core/nav` :
  `RouteFollower` (progression, sortie d'itinéraire, `snap` : la position ramenée sur le tracé),
  `GuidanceAnnouncer` et `GuidancePhrases` (quand parler, et quoi dire), `StreetNamer` (le nom des rues, lu dans
  les tuiles de la carte hors ligne par `core/tiles/VectorTile` : `RouteService` l'applique à chaque itinéraire
  calculé, `Instruction.street`). `VoiceGuide` est le seul endroit qui touche au son. Le guidage s'arrête avec la
  sortie (`NavigationController.endWith(recorder.events)`, branché dans `AppContainer.start`) ; l'inverse n'est
  pas vrai : la croix du bandeau arrête le guidage et laisse l'enregistrement continuer.
  L'écran « Rouler » affiche `PlannerPanel` en bas de la carte et `GuidanceBanner` sous la barre du haut. Le
  panneau est une feuille posée sur la barre d'onglets, sur toute la largeur (ses coins du bas descendent derrière
  la barre, qui est dessinée par-dessus : la hauteur qu'il annonce est celle qu'on voit) : un titre (loupe « Chercher un lieu », menu ⋮, fermer), les chiffres du tracé ou la consigne (« Touche
  la carte pour placer le départ. »), trois pastilles (vélo, préférence, « Boucle ») et deux boutons
  (« Enregistrer », « Démarrer le guidage »). Un itinéraire prêt se déplie (« Détails » ou la poignée : profil,
  nature des voies, météo). Annuler et rétablir sont deux boutons posés sur la carte (`SketchUndo`, dans
  `RideChrome`). Toucher un point propose « Déplacer » / « Supprimer », toucher le tracé « Touche l'endroit par où
  passer. » (`SketchPrompt`). Panneau fermé, un appui long propose « Aller ici » (`goTo` : depuis sa position).
  **Boucle** (`Sketch.loop`, il faut deux points) : après le dernier point, l'itinéraire revient au départ ; les
  points sont numérotés sur la carte (`sketchMarkers`). `core/nav/RouteShape` reconnaît un itinéraire qui repasse
  par son départ puis continue ; le panneau l'annonce (`StartReturnNotice`) et propose de l'y arrêter
  (`NavigationController.stopAtStart`, `Route.truncatedAt`).
- **Affiche à partager** : `RoutePoster` dessine l'affiche d'un itinéraire (1080 × 1350, `android.graphics`,
  sans passer par l'écran) ; `RouteSnapshot` photographie le fond de carte hors écran (`MapSnapshotter`, même
  client réseau que la carte, donc carte hors ligne comprise) et, s'il n'arrive pas en douze secondes, l'affiche
  montre le tracé seul ; `RouteShare` l'envoie en JPEG avec une légende. `ShareRouteContent` est la feuille
  d'aperçu (titre et deuxième ligne modifiables) ; `RouteShareSheet` l'habille (photo du fond, dessin, envoi) et
  sert aux deux endroits qui partagent un itinéraire : le panneau de la carte et l'onglet « Trajets ».
- **Onglet « Trajets »** (`ui/routes/SavedRoutesScreen`) : les itinéraires enregistrés (`SavedRouteRepository`,
  table `saved_routes`), les plus récents d'abord. La liste ne charge pas les tracés (plusieurs centaines de Ko
  chacun) : la vignette de chaque ligne vient de `SavedRouteRepository.preview` (tracé allégé à 90 points),
  préparée en tâche de fond. Un appui relit le trajet et le rend au `NavigationController` (`showSaved`), puis
  repasse sur la carte ; si un guidage est en cours, une confirmation prévient qu'il s'arrêtera. Le menu d'une
  ligne partage l'affiche, renomme ou supprime (avec confirmation). `savedRouteRows` met en forme les lignes.
- **Météo** : `WeatherController` (dans le conteneur) tient la météo du lieu (`WeatherState`) et celle de
  l'itinéraire préparé ou suivi (`RouteWeatherState`). `OpenMeteo` interroge l'API (une seule requête pour
  plusieurs lieux) et lit la réponse ; `WeatherRepository` garde les dernières prévisions du lieu en mémoire et
  sur disque (`cacheDir/meteo/ici.txt`) : rien n'est redemandé avant dix minutes ou quatre kilomètres, et sans
  réseau les dernières reçues servent tant qu'elles couvrent l'heure qu'il est. Les calculs sont dans
  `core/weather` : `RainForecast` et `RainAlerter` (pluie au quart d'heure, une alerte par averse), `Wind` (de
  face, de dos), `RouteWeather` (où regarder la météo le long d'un itinéraire, heures de passage selon le relief,
  résumé). La météo n'allume jamais le GPS : elle prend la dernière position connue (`GpsSource.lastKnown`).
  Hors sortie, c'est l'écran « Rouler » qui demande les mises à jour quand il est affiché ; pendant une sortie
  ou un guidage, le contrôleur se met à jour seul toutes les deux minutes (le réseau n'est sollicité que toutes
  les dix) pour prévenir de la pluie écran éteint (vibration, notification silencieuse, voix si elle est activée).
  La météo d'un itinéraire n'est demandée que lorsqu'on la regarde (détail du panneau déplié, ou feuille de météo
  ouverte : `requestRoute`) : pendant qu'on trace au doigt, l'itinéraire change à chaque point posé, et une
  demande par point aurait mangé ce qu'Open-Meteo permet à l'appli (10 000 appels par jour, une demande pour huit
  lieux en comptant huit).
- **Statistiques, records, segments** : les calculs sont dans `core/stats` (`RideStats` : totaux par semaine,
  mois, année et records ; `BestEfforts` : meilleurs temps sur 5 à 100 km par fenêtre glissante) et
  `core/segments` (`SegmentMatcher` : retrouve dans une trace les passages sur un segment, heures d'entrée et de
  sortie interpolées ; `SegmentCutter` : découpe un morceau de sortie entre deux distances et le mesure).
  `RideAnalysis` les applique une fois par sortie terminée, en tâche de fond, et range le
  résultat en base (`best_efforts`, `segment_efforts`) ; chaque sortie retient la version de l'analyse reçue
  (`analysisVersion`) : augmenter `RideAnalysis.VERSION` fait reprendre toutes les sorties au lancement suivant.
  Un segment (`SegmentRepository`) est un morceau de sortie choisi sur le profil d'altitude ; à sa création il
  est cherché dans toutes les sorties dont l'emprise le contient. L'écran de création et l'enregistrement du
  segment passent par le même `SegmentCutter` : les chiffres annoncés sont ceux du segment créé. Les écrans
  (`ui/stats`, `ui/segments`) ne font que mettre en forme (`buildStats`, `segmentRows`, `effortRows`).
- **Sauvegarde** : `RideArchive` écrit toutes les sorties dans une archive ZIP de fichiers GPX (la balise `<src>`
  note l'origine de l'altitude) et relit une archive ou un GPX seul (`TrackImport.prepare` recalcule les vitesses,
  absentes d'un GPX ; une sortie déjà présente, à une minute près, n'est pas ajoutée deux fois).
- **Deux distributions** (`productFlavors`, dimension `distribution`) : `github` (APK des Releases) et `play` (AAB
  pour Google Play), même identifiant `fr.velogo.app`, même clé, même code. Deux drapeaux `BuildConfig` font la
  différence : `SELF_UPDATE` (recherche de mise à jour dans les Releases : `AppContainer.start`,
  `SettingsContent`) et `DIRECT_BATTERY_EXEMPTION` (fenêtre d'Android « ne pas mettre en veille » contre fiche de
  l'appli : `batteryExemptionIntent`, `batteryHintText`). L'autorisation `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
  n'est déclarée que dans `src/github/AndroidManifest.xml`. Variantes : `githubDebug` (la seule à porter les
  tests), `githubRelease`, `githubSmoke`, `playRelease`, `playSmoke` ; `playDebug` est désactivée. Les écrans qui
  diffèrent prennent le drapeau en paramètre, pour être rendus dans les deux versions par les tests.
- **Confidentialité** : `docs/CONFIDENTIALITE.md` est la seule source ; la tâche Gradle `copyPrivacyPolicy` la
  recopie dans les ressources de l'appli (`confidentialite.md`), `parsePolicy` la lit (titres, paragraphes, listes :
  n'y mettre rien d'autre) et `PrivacyScreen` l'affiche (Réglages > Confidentialité). Avant de demander la position,
  l'appli dit ce qu'elle en fait (`LOCATION_DISCLOSURE` : carte sur la carte tant que l'autorisation manque,
  fenêtre quand on démarre une sortie sans elle).
- **Thème et plaques** (`ui/theme`, refait en 0.10) : des gris neutres (fond d'écran `#F4F5F7`, cartes blanches ;
  `#0F1215` et `#181C20` en thème sombre) et, pour couleur principale, le vert foncé du logo (son vert vif en
  thème sombre). `surface` = fond des écrans, `surfaceContainerLow` = cartes et feuilles,
  `surfaceContainerHighest` = ce qui est en creux sur une carte ou un panneau. `Glass.kt` a gardé ses noms
  (`GlassStyle`, les quatre styles `regular`, `panel`, `accent`, `deep` fournis par `LocalGlass`, `Modifier.glass`,
  `GlassBox`, `bounce`, `bleed`), mais ce sont des **plaques pleines** : fond uni et opaque, filet fin, ombre
  courte faite d'anneaux ; plus de translucide, de dégradé ni de reflet. `Shape.kt` : les rayons (`Corners` :
  12 dp pour une carte, 16 pour un panneau, 10 pour un bouton ou une commande) et les coins continus
  (`continuousRoundRect`, `ContinuousShape`). `Type.kt` : la police du téléphone pour les textes, Barlow Condensed
  pour les chiffres seulement (`NumberStyle`). Composants : `VeloCard` (carte à coins continus, sans rognage),
  `Segmented` (sélecteur à pastille glissante), `VeloSwitch`, `GlassIconButton`, `GlassControlStack`, `GlassPill`,
  `AccentButton`, `LargeTitleBar`, et `Buttons.kt` (`Button`, `FilledTonalButton`, `OutlinedButton` : ceux de
  Material, aux coins de 10 dp au lieu de la pilule ; les écrans importent ceux-là). La barre d'onglets
  (`AppTabBar`, dans `AppRoot`) est fixée en bas de l'écran, pleine largeur, opaque (`TAB_BAR_HEIGHT`).
- **Textes** : interface uniquement en français, textes écrits directement dans les composables (seuls ceux
  du service et des notifications sont dans `strings.xml`).
- **Écrans testables** : chaque écran a un composable « contenu » sans accès aux données (`RideChrome`,
  `HistoryContent`, `RideDetailBody`, `SettingsContent`, `OfflineMapsContent`, `PlannerPanel`, `PlaceSearchContent`,
  `SavedRoutesList`, `SavedRoutesContent`, `ShareRouteContent`, `WeatherContent`, `StatsContent`,
  `SegmentsContent`, `SegmentDetailBody`, `SegmentEditor`, `GpsSheetContent`, `PrivacyContent`, `MapLayersContent`,
  `MapboxConsentContent`) rendu en image par
  `ScreenshotTest`. L'habillage de la carte y est rendu sur un vrai morceau de carte (`fond_carte.jpg` et
  `fond_carte_sombre.jpg` : le style « Plan » rendu à Corte par `cartes/style/apercu.mjs`, `TAILLE=360x800`) avec la barre d'onglets, pour juger ce qui est posé sur la carte ; trois écrans le sont aux
  tailles d'une tablette. `RoutePosterTest` dessine l'affiche
  pour de bon et range ses images au même endroit (`affiche*.png`).
  Attention : une animation sans fin (barre de progression indéterminée) bloque la capture.
  `LogoTest` charge l'icône adaptative, l'icône de notification et le logo comme le fait Android, vérifie que
  le logo tient dans la zone toujours visible et range leurs images au même endroit (`icone_*.png`).
  `SavedRoutesContentTest` pilote l'onglet « Trajets » au doigt (`createComposeRule`). Limite constatée : une
  fenêtre (`AlertDialog`) qui contient un champ de saisie n'est jamais « au repos » pour cet outil sous
  Robolectric, même vide de tout code de l'appli ; ce genre de fenêtre se vérifie donc sur l'émulateur.

## Vérification sans téléphone

Il n'y a pas d'émulateur dans l'environnement de développement. Quatre niveaux de vérification :

1. `core` : tests unitaires des calculs (sorties simulées, références GeographicLib, tuiles PMTiles comparées à
   l'outil officiel `pmtiles`). `VectorTileTest` et `StreetNamerTest` lisent de vraies tuiles de Corte
   (`core/src/test/resources/tuiles` : quatre tuiles du zoom 15 réduites à leur couche `roads`, 28 Ko).
2. `app` : `ScreenshotTest` (Robolectric + Roborazzi) rend les écrans en PNG au format du Galaxy A05s ; tests du
   serveur de tuiles local, du catalogue et de `ReliefSource` (une vraie tuile de relief, altitudes comparées à
   celles du service de l'IGN) ; météo testée contre un faux serveur (intercepteur OkHttp, aucun réseau) ;
   segments, meilleurs temps et sauvegarde testés de bout en bout sur une vraie base Room en mémoire
   (`RideAnalysisTest`, `RideArchiveTest`), trajets enregistrés aussi (`SavedRouteRepositoryTest`) ;
   le tracé d'un itinéraire au doigt : `RouteSketchTest` (points ajoutés, insérés, déplacés, retirés, boucle, sens
   inversé, historique, ce qu'un appui désigne), `PlannerSketchTest` (les mêmes gestes à travers le
   `NavigationController`, sans données d'itinéraire : le tracé change aussitôt, avant tout calcul) et
   `PlannerRoutingTest`, de bout en bout avec le **vrai moteur d'itinéraire** : le morceau de Corse des essais du
   module `routing` y est installé comme une carte hors ligne (fichier `.rd5` et sa notice dans le dossier de
   l'`OfflineStore`, stockage « monté » par `ShadowEnvironment`), puis on pose des points et on attend ce que le
   panneau recevra (tracé, itinéraire prêt avec ses consignes, point déplacé, étape insérée, boucle, annuler et
   rétablir, préférence retenue, zone sans carte, guidage lancé). Les réglages survivent d'un essai à l'autre :
   chaque essai remet la préférence de départ ; `PlateTouchTest` vérifie que ce qui est posé sur la carte arrête
   les appuis ; `MapCompassTest`, que la boussole se montre quand la carte est tournée, se range sous la pastille
   météo (et sous le bandeau et le rappel des données en guidage) sans rien chevaucher, et ce que fait un appui ;
   `DesignTest` vérifie les briques du thème (parts de l'ombre des plaques, tracé des coins continus comparé à un
   rectangle arrondi classique, contrastes des couleurs du logo) ; `PrivacyPolicyTest`, que l'appli embarque bien
   le texte du dépôt et que son afficheur le lit sans reste de mise en forme ;
   `DatabaseMigrationTest` fabrique une base à l'ancien format d'après
   son schéma exporté, y range une sortie et l'ouvre avec l'appli d'aujourd'hui (à compléter à chaque nouvelle
   version de la base). Sur l'ordinateur, ces tests ouvrent la base avec le SQLite d'Android
   simulé par Robolectric (`AndroidSQLiteDriver`) : celui que l'appli embarque (`BundledSQLiteDriver`) n'a pas de
   bibliothèque native hors Android. `UpdateCheckerTest` lit des listes de Releases de la forme exacte de celles
   de GitHub (relevée sur la première version publiée). `GpsSourceTest` déroule la source de positions contre le
   `LocationManager` simulé de Robolectric sur **trois versions d'Android** (`@Config(sdk = [26, 30, 35])` : 8.0,
   la plus ancienne acceptée ; 11, la dernière sans fournisseur « fused » ; 15, celle du téléphone de référence) :
   les appels à Android diffèrent d'une version à l'autre, et c'est le seul moyen de les dérouler tous. Il
   vérifie aussi que le modèle de géoïde répond sur les trois (449,4 m à Corte pour 500 m « GPS »). Le temps y
   avance à la main (`shadowOf(gps.looper).idleFor`), les coroutines avec `UnconfinedTestDispatcher`.
3. `routing` : itinéraires calculés pour de vrai autour de Corte avec `src/test/resources/dalles` (80 Ko de
   données BRouter réelles) : profils, étapes, évitement des grands axes, consignes, données manquantes, boucle
   (départ et arrivée confondus), itinéraire qui repasse par son départ puis continue, et sa coupe ; noms de rue
   posés sur un vrai itinéraire gare → citadelle avec les tuiles réelles rangées dans `core` (« Avenue du
   9 Septembre » après le giratoire, « Route de Baliri », « Place d'Armes »). Pour le tracé au doigt : les
   tronçons calculés un à un, mis bout à bout, annoncent la même distance que l'itinéraire entier par les mêmes
   points ; un calcul annulé avant son tour ne tourne pas ; annulé en cours de route, il ne gêne pas le suivant.
   Pour reproduire un itinéraire d'une autre région (un écart signalé par l'utilisateur, par exemple) : les dalles
   `dalle-<carré>-<empreinte>.rd5` se téléchargent depuis la Release `cartes` (noms dans `catalogue.json`), se
   renomment `dalle-<carré>.rd5`, et un test temporaire du module `routing` les donne à `BRouterPlanner`. C'est
   ainsi que l'écart « 40 km annoncés, 31 roulés » a été expliqué (22/11/2026).
4. CI : le job « Essai sur émulateur » installe l'APK `smoke` sur un émulateur Android 15 et déroule
   `outils/essai_emulateur.py` : sortie simulée à Corte (positions envoyées par le fournisseur de test d'Android,
   plus fiable que le GPS simulé de l'émulateur), d'abord **GPS muet** (le fournisseur « fused », simulé lui aussi,
   annonce une position à 40 m près : la feuille « Signal GPS » doit le dire, « Relancer le GPS » ne rien casser),
   puis distance affichée, la **boussole** (`compass_north_up` : carte mise « dans le sens de la marche », la
   boussole doit s'afficher sans que la pastille météo la recouvre, un appui dessus remet le nord en haut ;
   `compass_check` la revérifie pendant chaque guidage), pause automatique, historique, fonds de carte,
   téléchargement de la carte de Corse, itinéraire vers un lieu cherché (`route_by_address` : la loupe, le lieu
   touché, l'itinéraire tracé depuis la position sans rien d'autre à toucher ; préférence changée dans sa pastille ;
   panneau déplié puis replié ; « Enregistrer », qui devient « Enregistré » ; affiche à partager depuis le menu ⋮),
   guidage (flèche au départ, vue de guidage en roulant, « Recentrer » après avoir déplacé la carte), onglet
   « Trajets » (le trajet enregistré s'y retrouve, se renomme, se rouvre sur la carte), puis en mode avion : carte,
   altitude, **itinéraire tracé au doigt** (`sketch_route` : « Partir de ma position », un appui sur la carte pose
   l'arrivée, un appui sur ce point propose « Déplacer », le point déplacé refait l'itinéraire, « Boucle », « Annuler
   le dernier geste », « Tout effacer »), puis, panneau fermé, appui long et « Aller ici », guidage avec
   enregistrement, et **« Terminer » sans avoir arrêté le guidage** (`ride_end_stops_guidance` : de retour sur la
   carte, plus de bandeau de guidage ni de tracé) ; reprise après arrêt forcé ; l'icône de l'appli sur sa fiche des réglages d'Android (le
   logo y est reconnu à ses trois couleurs) ; la **première ouverture** (autorisation de position retirée :
   l'explication « Où es-tu ? » doit s'afficher, citer ce qui sort du téléphone et ouvrir la politique de
   confidentialité) ; enfin la **version Play**, installée par-dessus l'autre (même clé de test, même
   identifiant) : elle doit démarrer, garder les sorties, **calculer un itinéraire** (`play_route` : tracé d'un
   appui sur la carte, depuis le point d'où le calcul sans réseau a déjà réussi), annoncer « Les mises à jour arrivent par Google Play. »
   et ne plus déclarer `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. Cet APK-là n'est pas construit directement : la
   tâche `:app:packagePlaySmokeUniversalApk` fabrique le fichier AAB de la variante d'essai, puis l'outil de
   Google (bundletool, embarqué par AGP) en tire un APK « universel », comme le Play Store tire les siens du
   fichier publié. L'itinéraire est là pour ça : dans un AAB, les profils et `lookups.dat` de BRouter sont
   rangés à part du code (`base/root/`), et leur absence ne se verrait ni au démarrage ni sur la carte.
   Le démarrage de la première sortie est filmé (`enregistrement_d_une_sortie.mp4`, avec la notification
   d'enregistrement) : Google Play demande une vidéo du service de premier plan. Simple confort : si l'émulateur
   ne sait pas filmer, l'essai continue.
   Après la première sortie : création d'un segment (la sortie doit s'y retrouver), statistiques, liste des segments.
   Deux pièges rencontrés en ajoutant la première ouverture (fabrication n° 25) : retirer une autorisation à une
   appli ouverte la fait redémarrer **là où elle en était** (ici, sur le détail de la dernière sortie), pas sur la
   carte : il faut l'arrêter complètement d'abord (`am force-stop`) ; et `adb exec-out screencap` renvoie parfois
   une image tronquée (43 Ko au lieu de 10 Mo) : la lecture de l'écran pour l'icône est retentée une fois.
   Le service d'adresses de l'IGN ne répond pas toujours aux machines de la CI : la fabrication n° 28 a échoué
   là-dessus (« Recherche impossible : il faut du réseau »), sans que l'appli y soit pour rien. Depuis, l'appli
   retente d'elle-même une recherche qui échoue (`searchWithRetry`) et propose « Réessayer » ; le scénario s'en
   sert, deux fois au plus, avant de conclure à l'échec.
   Les fenêtres d'erreur d'Android sont écartées à chaque lecture de l'écran (`system_dialog`) : l'écran d'accueil
   de l'émulateur met parfois si longtemps à démarrer qu'Android affiche « Pixel Launcher isn't responding »
   devant l'appli, et tout le début de l'essai échouait sans que l'appli y soit pour rien (fabrication n° 21).
   Si c'est VeloGo qui ne répond plus, c'est un échec.
   Fabrication n° 40 : cet écran d'accueil ne s'est jamais remis (110 fenêtres « Pixel Launcher isn't
   responding » en dix-huit minutes, une toutes les cinq secondes après chaque « Wait »). Un appui destiné à
   l'appli s'est perdu dans la fenêtre, la touche Retour qui devait refermer une feuille jamais ouverte a renvoyé
   l'appli à l'arrière-plan, et tout le reste a cherché ses boutons sur l'écran d'accueil : 24 échecs, aucun dû
   à l'appli. Trois parades depuis : le scénario masque les fenêtres d'erreur d'Android (`settings put global
   hide_error_dialogs 1` : Android arrête alors lui-même ce qui ne répond plus ; pour VeloGo, l'essai le verrait
   à l'appli arrêtée et au journal des événements, `am_anr`, relu dans `finish`) ; `bring_back` ramène l'appli
   devant quand l'écran d'accueil est passé devant elle (jamais une appli arrêtée : cela masquerait un plantage ;
   douze fois au plus, chacune notée dans le journal) ; et la touche Retour de la feuille « Signal GPS » ne part
   que si la feuille est ouverte.
   Le réseau de l'émulateur n'est pas garanti. Fabrication n° 30 : son Wi-Fi ne résolvait aucun nom (Android ne
   le « valide » pas et passe par le réseau mobile, « 3G » dans la barre d'état) ; la carte de Corse, réservée
   au Wi-Fi, n'est jamais partie et tout ce qui en dépend a été sauté. Fabrication n° 31 : même Wi-Fi muet, et
   pas de réseau mobile du tout : fonds de carte vides, catalogue des cartes introuvable. Rien de cela ne vient
   de l'appli (même image de machine, même émulateur que la n° 29, qui avait tout réussi deux heures plus tôt).
   Trois parades : avant de commencer, le scénario attend un réseau qu'Android a validé, ou à défaut un nom qui
   se résout (`online`), le relance par le mode avion, et s'il ne vient pas l'écrit dans `essai/sans_reseau.txt` ;
   le workflow recommence alors **une fois** sur un émulateur neuf (étape `essai2`, puis « Verdict de l'essai » :
   un échec de l'appli, lui, n'est jamais rejoué) ; enfin, pour la carte, le scénario coupe lui-même le Wi-Fi
   (l'appli doit annoncer « En attente du Wi-Fi »), le rallume, et s'il n'est pas revenu au bout de 75 secondes,
   désactive « Wi-Fi uniquement » dans l'appli, qui doit relancer le téléchargement par le réseau mobile
   (`allow_mobile_data`).
   Un élément annoncé « affiché » peut être sous la barre d'onglets : les listes défilent sous elle, et l'arbre des
   éléments ne sait pas qu'elle les cache. Fabrication n° 44 : dans les réglages, « Voir » a été trouvé sous la
   barre, l'appui est tombé sur elle (elle arrête les appuis depuis cette version, voir `solidToTouch`), rien ne
   s'est ouvert, la touche Retour a quitté les réglages et « Lire » est resté introuvable : un échec du scénario,
   pas de l'appli, mais la version n'a pas été publiée. Le scénario fait donc défiler jusqu'à ce que le bouton soit
   au-dessus de la barre (`above_tab_bar`). Jusque-là, cet appui ne marchait que par chance : il traversait la
   marge du bas de la barre.
   La saisie au clavier y est vérifiée (`type_text` relit le champ, complète ou efface) : envoyées pendant que le
   clavier démarre, les touches d'`adb shell input text` se perdent (fabrication n° 16 : « gare d » au lieu de
   « gare de corte », et tout l'essai de l'itinéraire en ligne sauté).
   Le tracé d'un itinéraire est **vérifié à l'écran** (`wait_route_drawn` : points de la couleur de l'itinéraire,
   bleu #1565C0, comptés dans la partie de l'écran où l'on voit la carte ; de 7 000 à 9 000 quand il est dessiné,
   zéro sinon) : l'émulateur dessine la carte sans carte graphique, parfois une image par seconde, et à la
   fabrication n° 35 une capture prise trois secondes après le calcul montrait la carte sans le tracé. Le scénario
   attend donc le tracé (25 s au plus) partout où un itinéraire s'affiche, et échoue s'il n'arrive pas.
   Un itinéraire est « prêt » quand le panneau propose « Détails » (`wait_route_ready`) ; après une retouche du
   tracé, le scénario attend aussi que les chiffres annoncés aient changé (`planner_figures` lit la description
   « 2,4 km, 12 min, 45 m de dénivelé ») : c'est la preuve que l'itinéraire a été refait.
   `note_guidance` relève dans le journal ce que dit le bandeau de guidage (avec ou sans nom de rue) : un constat.
   La pastille ne dit « GPS ± » que tant que le GPS parle : quand le scénario attend un élément lié au GPS, il
   continue d'envoyer la position (`Gps.wait_for`).
   Les captures d'écran sont publiées en artefact. La météo n'y est qu'un constat, jamais un échec : Open-Meteo
   limite les demandes par adresse IP, et celles des machines de la CI (comme celle de l'environnement de
   développement) sont partagées, donc souvent refusées (« Daily API request limit exceeded »).

L'émulateur de la CI doit tourner avec le moteur graphique ANGLE (`-gpu swangle_indirect`) : avec son rendu
logiciel par défaut (`swiftshader_indirect`), les textes et le repère de position des cartes MapLibre ne
s'affichent pas, alors que la même appli les affiche parfaitement avec ANGLE (vérifié le 20/11/2026).

Le comportement réel sur le Galaxy A05s (GPS, économie de batterie Samsung, lisibilité au soleil) ne peut être
validé que par l'utilisateur.

## Stack (versions vérifiées le 2026-11-20)

Kotlin 2.4.21 · AGP 9.5.1 (Kotlin intégré, pas de plugin `kotlin-android`) · Gradle 9.9.2 · Compose BOM 2026.11.01
(Material 3 1.5) · Navigation 3 · Room 3.0 (KSP, `androidx.room3`, pilote SQLite embarqué) · DataStore ·
MapLibre Native Android 13.7.1 **variante OpenGL ES** · Mapbox Maps SDK for Android 11.35.2, variante `ndk27`
(pages de 16 Ko ; relevée le 27/11/2026 sur son dépôt Maven `api.mapbox.com/downloads/v2/releases/maven`, lisible
sans identifiant) · OkHttp 4.12 (la version qu'embarque MapLibre) · minSdk 26, targetSdk 37, compileSdk 37.1
(exigé par Compose 1.13).

Les versions sont centralisées dans `gradle/libs.versions.toml`.

## Décisions

- **MapLibre en OpenGL ES** (`android-sdk-opengl`) : la variante Vulkan par défaut reçoit encore des correctifs de
  plantage pour les GPU Adreno 6xx (celui de l'A05s).
- **Altitude sans baromètre** : altitude GPS ramenée au niveau de la mer, lissée par filtre de Kalman
  (`core/ride/Altitude.kt`). Deux réglages (`AltitudeSource`) : `GNSS` (très lissé, seuil de dénivelé 8 m) et
  `TERRAIN` (modèle de relief, seuil 2 m). Les paramètres GNSS ont été réglés par balayage sur des sorties simulées.
- **Position approchée d'appoint, jamais enregistrée** : constat du 21/11/2026 sur un Xiaomi, localisation
  active : pastille « GPS… », carte restée sur la France entière, alors que la météo avait une position (la
  dernière connue du téléphone). L'appli n'écoutait que le GPS brut, muet en intérieur ou pendant un démarrage à
  froid. Règles de `PositionArbiter` : au début d'une écoute, quatre secondes d'avance au GPS (prêt, il répond
  tout de suite et la position approchée ne s'affiche jamais) ; GPS déjà reçu puis muet : relais après trente
  secondes, et seulement par une position à 200 m près ou mieux (une position déduite d'une antenne à un
  kilomètre ferait sauter la carte à chaque passage sous les arbres) ; position grossière acceptée seulement si
  le GPS n'a jamais répondu ou se tait depuis cinq minutes. Le fournisseur d'appoint n'est écouté que pendant
  que le GPS se tait. Le calcul d'un itinéraire « depuis ma position » s'en contente si elle est à 200 m près.
- **Demande de positions par l'appel historique d'Android** (`requestLocationUpdates(fournisseur, intervalle, 0,
  écouteur, looper)`) : le même sur toutes les versions (pour le GPS il vaut « précision maximale », pour les
  autres fournisseurs « précision moyenne »), sans l'appel par réflexion de méthodes cachées que fait
  `LocationManagerCompat` avant Android 12. Les écouteurs sont des `LocationListenerCompat` : avant Android 11,
  un écouteur sans `onProviderDisabled` plante quand on coupe la localisation.
- **Aide au GPS** : après vingt secondes de recherche, au plus toutes les dix minutes, `sendExtraCommand` demande
  au téléphone de redonner au GPS l'heure et la position prévue des satellites (`force_time_injection`,
  `force_psds_injection`, et `force_xtra_injection` son ancien nom ; celui qui n'est pas connu est ignoré).
  Autorisation ordinaire `ACCESS_LOCATION_EXTRA_COMMANDS`. `delete_aiding_data` (tout oublier) n'est envoyé que
  par le bouton « Réinitialiser le GPS », proposé après 90 s de recherche : il coûte une recherche à froid.
- **Instant des positions** : `Fix.monoMs` est celui qu'annonce Android (`elapsedRealtimeNanos`) s'il est
  plausible (de dix secondes avant la réception à une seconde après), sinon l'instant de réception. Certaines
  puces GPS l'annoncent faux, et `RecordingService` écarte les positions vieilles de plus de cinq secondes : sur
  un tel téléphone, rien ne se serait enregistré.
- **« GPS ± » seulement tant que le GPS parle** : après six secondes sans position (comme
  `RideEngine.SIGNAL_TIMEOUT_MS`), la pastille repasse à « Recherche GPS », sortie en cours ou non. Rouge au-delà
  de 35 m (`RideConfig.maxAccuracyM` : le moteur n'enregistre plus), orange au-delà de 15 m.
- **GPS coupé, localisation « active »** (modes économes d'avant Android 10) : `GpsSource.isGpsEnabled`. Au
  démarrage d'une sortie on prévient sans bloquer (« Démarrer quand même ») : une détection fausse sur un
  téléphone exotique ne doit pas rendre l'appli inutilisable.
- **Distance** : somme des pas GPS sur l'ellipsoïde WGS84 (`Geo.distanceM`), validée contre GeographicLib.
  La distance ne s'accumule pas à l'arrêt, même si la pause automatique est désactivée.
- **Musique** : l'appli ne demande jamais le focus audio ; la notification d'enregistrement est silencieuse.
- **Données** : tout est local (Room). Pas de sauvegarde cloud (`allowBackup=false`), transfert d'appareil autorisé.
- **France uniquement** : carte bornée à `Geo.FRANCE`, interface en français seulement (`localeFilters`).
- **Recalage d'altitude** : à la fin d'une sortie, l'altitude est remplacée par celle du relief
  (`ElevationCorrector`) : API altimétrie de la Géoplateforme IGN si le réseau répond, sinon relief des cartes
  hors ligne, en gommant viaducs et tunnels grâce à l'altitude GPS (`TerrainCorrection.fuse`). Sans réseau ni carte,
  la sortie garde son altitude GPS (source `GNSS`) et le recalage est retenté aux lancements suivants.
- **Altitude en direct** : dans une région téléchargée, l'affichage (altitude, pente, dénivelé) suit le relief
  hors ligne (réglage `TERRAIN`) ; ailleurs, le GPS. La trace enregistre toujours l'altitude GPS quand elle existe,
  car le recalage de fin de sortie s'en sert. Le relief hors ligne (zoom 12, ~13 m par pixel) s'écarte de moins
  d'un mètre du service de l'IGN sur les points vérifiés.
- **Cartes hors ligne : trois fichiers par région** dans la Release GitHub `cartes` : `fond-<région>.pmtiles`
  (extrait du basemap Protomaps, zooms 0 à 15), `velo-<région>.pmtiles` (surcouche vélo Planetiler, zooms 6 à 14,
  couches `itineraires`, `voies`, `points`), `relief-<région>.pmtiles` (Mapterhorn, terrarium WebP 512 px, zooms 0
  à 12), plus une vue d'ensemble de la France et les dalles BRouter `.rd5` pour le jalon 3. Les fichiers publiés
  portent le début de leur empreinte dans leur nom : une régénération ne casse jamais un téléchargement en cours.
- **Pas de `pmtiles://` dans MapLibre** : la prise en charge native est encore jeune et ne sait pas réunir
  plusieurs régions dans une seule source. Notre lecteur PMTiles (`core/tiles`) et l'intercepteur OkHttp font le
  même travail en restant sous notre contrôle (tuile absente = 404, plage de polices absente = réponse vide).
  Quand le fond hors ligne est affiché, `MapLibre.setConnected(true)` empêche MapLibre d'attendre le réseau.
- **BRouter embarqué en sources** (module `brouter`), R8 le garde entier (`-keep class btools.**`) car il crée
  des classes par leur nom. Version de `lookups.dat` (11.2) à garder identique à celle des données de brouter.de.
- **Données d'itinéraire par carrés d'un degré** : `cartes/outils/dalles.py` redécoupe les dalles de 5° de BRouter
  en fichiers `dalle-<carré>.rd5` au même format (un bloc par fichier) ; `NodesCache.fileForSegment` cherche ces
  noms-là. Une région liste ses carrés (`dalles` dans `cartes/regions.json`) et les télécharge avec ses cartes ;
  les carrés partagés entre régions voisines ne sont supprimés que quand plus aucune ne s'en sert.
- **Profils** : route = `fastbike`, VTC/gravel = `trekking`, VTT = `mtb` ; « sûr » pousse l'évitement du trafic,
  « peu de dénivelé » renchérit les montées (`RoutingProfiles.choose`). Les paramètres injectés sont toujours
  numériques (1/0). La durée vient du modèle cinématique de BRouter avec la puissance du réglage « Allure ».
- **Marges de la carte « collantes »** : dans MapLibre, les marges données à un cadrage (`fit`) restent
  attachées à la caméra. Sans remise à zéro, la position suivie se retrouvait dans le haut de l'écran après le
  calcul d'un itinéraire. Tout passage en suivi (`startTracking`) règle donc explicitement marges et inclinaison,
  une fois la transition finie (pendant une transition, la carte ignore ces réglages).
- **Sens de la marche sans boussole** : il vient du déplacement. À l'arrêt on garde le dernier cap (le bruit du
  GPS ferait tourner la flèche) ; au départ d'un guidage, tant qu'on n'a pas roulé, la flèche prend la direction
  de l'itinéraire (`Route.bearingAt`). Le fournisseur de positions de test de l'émulateur ne donne ni cap ni
  vitesse : c'est ce calcul qui y fait apparaître la flèche.
- **Repères de position aux couleurs fixées** : la teinte que MapLibre propose d'appliquer au repère effacerait
  le contour blanc de la flèche ; les deux dessins portent donc leurs couleurs.
- **Fichiers partagés gardés un jour** (`ShareFiles`) : l'appli qui les reçoit peut encore les lire après notre
  retour au premier plan ; les effacer à chaque nouveau partage cassait le précédent.
- **Guidage vocal** : synthèse vocale d'Android, focus audio `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` le temps de la
  phrase (la musique baisse, ne s'arrête pas), désactivé par défaut. Aucune autre demande de focus dans l'appli.
- **Noms de rue lus dans la carte, pas dans l'itinéraire** : les données BRouter n'en contiennent pas, mais le
  fond Protomaps du téléphone, si (couche `roads`, attributs `name` et `ref`, zoom 15). Or un itinéraire ne se
  calcule que là où une région est téléchargée : la carte est donc presque toujours là. Pour chaque consigne,
  `StreetNamer` sonde le tracé tous les 13 m sur les 90 m qui suivent la manœuvre (150 m après un giratoire, dont
  la consigne est à l'entrée de l'anneau) : voie nommée la plus proche à moins de 14 m, dans la direction du tracé
  à 35° près ; le nom retenu doit rallier au moins un tiers des sondes (une sonde isolée tombe sur la rue qu'on
  croise). Quais de gare, escaliers, voies ferrées et bacs sont écartés. Sans nom net, la consigne reste sans
  nom. Bandeau : « À gauche · Rue de la Gare » (un point médian plutôt qu'une préposition, qui changerait d'une
  voie à l'autre) ; au giratoire « 2e sortie · … » ; deux consignes enchaînées restent sans nom. Voix : « Dans
  150 mètres, tourne à gauche, rue de la Gare » ; « D 81 » se dit « départementale 81 » (`speakable`). Les
  trajets enregistrés gardent les noms (champ `r` des consignes) ; ceux d'avant la 0.8 les retrouvent à
  l'ouverture (`showSaved`).
- **Position ramenée sur l'itinéraire** (`RouteFollower.snap`, `NavigationController.snapToRoute`) : tant qu'on
  est à moins de 25 m du tracé (ou d'une fois et demie la précision du GPS, sans dépasser les 40 m du « hors
  itinéraire »), la carte montre la position **sur** le tracé, avec la direction du tracé. Au-delà, ou une fois
  hors itinéraire, elle la montre telle quelle : l'écart doit se voir. La recherche se fait autour du segment où
  en est le suivi, comme `update` : sur un aller-retour, la flèche regarde du bon côté. Rien n'est changé à ce
  qui est enregistré ni au suivi lui-même.
- **Partie parcourue en morceaux, pas en dégradé** : `line-gradient` aurait suffi (un seul tracé, une seule
  propriété à changer), mais MapLibre Native le dessine dans une texture de 256 points pour toute la ligne : sur
  un itinéraire de 100 km, la limite entre gris et bleu serait floue sur 400 m. Le tracé parcouru est donc un
  second trait gris posé sur l'itinéraire, envoyé à la carte par morceaux de 250 segments (les morceaux complets
  une fois pour toutes, le dernier à chaque position), comme la trace en direct.
- **Styles : ce que l'aperçu accepte et pas le téléphone.** L'aperçu tourne sur MapLibre GL JS, plus permissif
  que MapLibre Native : un pointillé (`line-dasharray`) qui dépend de l'objet dessiné s'y affiche, alors
  qu'Android ne le prend pas en charge (ticket maplibre-native n° 744). `controler.mjs` lit le tableau
  « sdk-support » de la spécification et refuse ces cas ; `MapStylesTest` vérifie le reste sans téléphone
  (sources, polices réellement disponibles, aucune adresse réseau dans le style hors ligne).
- **Itinéraires balisés sous les routes, en couleur pleine** : en surlignage translucide par-dessus, plusieurs
  itinéraires passant par la même rue s'empilaient en un trait épais et sombre (vu à Annecy). Une bande pâle et
  opaque glissée sous les routes dépasse de chaque côté et ne s'additionne pas.
- **Pas de planche d'icônes en ligne** : les points utiles (eau, atelier, abri…) sont des pastilles de couleur,
  comme sur la carte hors ligne ; une requête de moins, et rien qui dépende du jeu d'icônes d'OpenFreeMap.
- **Itinéraires enregistrés à six décimales** (`RouteCodec`, `Polyline.FINE`, dix centimètres) : à cinq décimales
  (un mètre), chaque point bougeait un peu et l'itinéraire relu n'avait plus tout à fait sa longueur (de −1 à
  +10 m mesurés sur des itinéraires de 1 à 6 km autour de Corte) ; vu sur l'émulateur, un trajet de « 2,4 km »
  dans la liste se rouvrait à « 2,5 km ». Le champ `decimales` du texte enregistré vaut 5 quand il est absent :
  les itinéraires des versions précédentes se relisent comme avant. Les vignettes restent à cinq décimales.
- **Un trajet enregistré se suit tel quel** : rouvert, il garde ses consignes de virage mais n'est jamais
  recalculé si on s'en écarte (comme une trace GPX importée) : recalculer vers l'arrivée d'une boucle la
  réduirait à rien.
- **Un itinéraire peut cacher des kilomètres sous son propre tracé** : constat du 22/11/2026, trajet
  « Entraînement 1 » annoncé 40,1 km (2 h 03) pour une sortie de 31,2 km. Les deux chiffres étaient justes :
  l'arrivée était restée à Bouffémont (premier point posé) et le retour à la maison avait été ajouté comme
  étape. L'itinéraire faisait la boucle (29 km), repassait par la maison, puis repartait vers Bouffémont par les
  routes du début (11 km), invisibles sur la carte sous le premier passage. Refait avec les dalles
  d'Île-de-France : boucle seule 28 à 31 km, boucle + retour vers Bouffémont 36 à 42 km selon le vélo.
  D'où trois réponses : la **boucle** (un bouton en 0.6 ; depuis la 0.10 la pastille « Boucle » du tracé au
  doigt : après le dernier point posé, l'itinéraire revient au départ) ; les **points numérotés** sur la carte
  (images dessinées par l'appli, `stepNumberImage`, de 1 à 59 : tous les fonds de carte n'apportent pas de
  police), dans l'ordre où l'itinéraire y passe ; l'**avertissement** « Repasse par le départ après X, puis
  continue Y ».
- **Retour au départ** (`RouteShape.returnToStart`) : l'itinéraire s'éloigne de plus de 500 m, repasse à moins
  de 200 m de son premier point et continue au moins 1 km. 200 m, parce que « ma position » et une étape
  « maison » posée au doigt ne s'accrochent pas forcément à la même rue. Jamais pour une boucle (un « huit » a
  le droit de repasser par son départ : vu sur le calcul réel gare de Corte → Restonica → sud → gare) ; s'il y
  a plusieurs passages, le dernier compte. « Arrêter au départ » : un tracé devient une boucle avec les points
  atteints avant ce retour, et se recalcule (cela s'annule comme le reste) ; un trajet enregistré est coupé tel quel
  (`Route.truncatedAt` : durée au prorata de la distance, dénivelé au prorata du profil gardé, répartition par
  nature de voie abandonnée plutôt qu'inventée) et remplace l'ancien après confirmation
  (`SavedRouteRepository.replace`, `PlannerState.savedId`).
- **Fermer un trajet enregistré le range** (`closePlanner`) : sans cela le bouton « Itinéraire » le rouvrait
  indéfiniment et il n'y avait plus moyen de préparer autre chose depuis la carte.
- **Création d'itinéraire « comme Strava » (0.10)**, à la demande de l'auteur : « identique à Strava, ultra
  simple et intuitif pour tout le monde ». Relevé sur la page d'aide de Strava en français (datée du 16/09/2026,
  lue le 28/11/2026 ; à relire avant de s'y fier) : Cartes > « Créer un itinéraire » ; on choisit son sport, un appui pose le départ ; on ajoute
  des points (appui long, icône « plus », ou crayon à main levée qui s'accroche aux routes) ; ils sont reliés
  tout seuls, « en se basant sur les emplacements où d'autres utilisateurs ont déjà enregistré » ; toucher le
  tracé propose « Ajouter un point », toucher un point « Déplacer le point » ou « Supprimer » ; une flèche
  annule ; le menu ⋮ a un mode manuel (lignes droites), inverser, supprimer ; « Enregistrer ». Il faut un
  abonnement Strava. Ce qui a été repris : les **gestes** (un appui = un point, tracé qui suit les routes,
  toucher un point ou le tracé pour le retoucher, annuler et rétablir, sport, enregistrer), pas l'habillage
  (ni le nom, ni l'orange, ni les icônes de Strava). Ce qui ne peut pas l'être : les itinéraires d'après la
  fréquentation, que seul Strava possède (ici : OpenStreetMap par BRouter, selon le vélo et la préférence).
  Ce qui n'a pas été fait : le crayon à main levée et le mode « ligne droite ». Choix propres à VeloGo :
  un seul itinéraire (la préférence se choisit dans une pastille, « Le plus sûr » par défaut, retenue dans les
  réglages : `Settings.routePreference`) au lieu de trois propositions à comparer ; « Partir de ma position » ;
  la loupe, qui fait d'un lieu cherché le point suivant (et, sur une carte vierge, trace depuis sa position) ;
  toucher le tracé puis un autre endroit y fait passer l'itinéraire, en deux appuis ; un appui long ajoute
  toujours un point au bout du tracé, même sur le tracé (un simple appui y serait pris pour une retouche) ;
  60 points au plus (`Sketch.MAX_POINTS`, annoncé à l'écran quand on l'atteint).
- **Tracé dessiné tronçon par tronçon, itinéraire entier ensuite** : poser un point doit se voir tout de suite.
  Le tronçon vers le nouveau point (quelques dixièmes de seconde) est dessiné dès qu'il est calculé, et les
  chiffres du panneau s'additionnent ; l'itinéraire entier, qui porte les consignes d'un bout à l'autre (une
  consigne peut tomber sur un point posé), n'est calculé qu'une fois le tracé resté tel quel 350 ms, et c'est
  seulement alors qu'« Enregistrer » et « Démarrer le guidage » s'allument. Mis bout à bout, les tronçons
  annoncent la même distance que l'itinéraire entier (vérifié sur les données de Corte). Un tracé posé au doigt ne
  fait pas bouger la carte (on regarde là où l'on touche) ; elle ne se cadre d'elle-même que sur un trajet
  rouvert ou un lieu cherché.
- **Fermer le panneau garde le tracé** : le bouton « Itinéraire » le rouvre tel qu'on l'a laissé, historique
  compris ; « Tout effacer » (menu ⋮) repart d'une carte vierge, et s'annule. Rien n'est gardé d'un lancement de
  l'appli à l'autre : un tracé à garder s'enregistre.
- **Ce qui est posé sur la carte est plein au toucher** (`Modifier.solidToTouch`, dans `GlassBox`, le sélecteur
  du haut et la barre d'onglets) : pour Compose, la carte est un élément placé sous tout l'habillage, et un élément
  sans réaction propre (le fond d'un panneau, le vide entre deux boutons, un bouton grisé) laisse passer les
  gestes jusqu'à elle. Sans conséquence tant qu'un appui sur la carte ne faisait rien ; depuis qu'il pose un point
  d'itinéraire, toucher « Rétablir » grisé ou le bord du panneau en posait un dessous, là où on ne le voyait pas.
  Trouvé à la relecture, avant tout essai sur téléphone ; `PlateTouchTest` le vérifie avec un fond qui compte les
  appuis reçus (et un témoin : un simple dessin, lui, laisse bien passer l'appui).
- **Boussole dessinée par l'appli, sous la météo** (0.10.46, signalé par l'auteur sur son téléphone : « la
  boussole est cachée par la météo »). Les deux moteurs posaient leur boussole en haut à droite, sous la barre du
  haut : exactement là où se range la pastille météo. Tant que la pastille était un « verre » translucide on la
  devinait dessous ; devenue pleine en 0.10, elle la cachait tout à fait. Déplacer celle des moteurs aurait
  demandé de recalculer en pixels, pour chacun, la hauteur de ce qui s'empile en haut (barre, bandeau de guidage,
  rappel des données, météo, taille de police) : l'écran dessine donc la sienne et la range dans la même colonne
  que la météo, dessous ; c'est la mise en page qui garantit qu'elles ne se chevauchent pas. Elle se montre dès
  que la carte est tournée de plus d'un degré et demi (`isTurned`), et reste affichée quand la carte tourne avec
  la marche (réglage « dans le sens de la marche », guidage) : sinon elle clignoterait à chaque passage au nord.
  Un appui remet le nord en haut et rend « Nord en haut » au réglage d'orientation ; en guidage elle ne commande
  rien (auparavant elle y était masquée : « la flèche dit tout »). Pointe nord en rouge, comme partout.
  **Un seul ordre à la carte par appui** (`MapPilot.resetNorth`, qui quitte lui-même « dans le sens de la marche ») :
  à la fabrication n° 46, l'appui changeait d'abord l'orientation puis remettait le nord, soit deux mises en suivi
  coup sur coup, et la carte de MapLibre restait tournée. MapLibre annonce « mouvement annulé » en différé : cette
  annonce de la première mise en suivi arrivait après le début de la seconde, qui se croyait finie, et la position
  suivante l'interrompait. Ne jamais lancer deux `startTracking` de suite sur MapLibre.
- **« Terminer » arrête aussi le guidage** (0.10.46, signalé par l'auteur : « quand je termine le guidage on a
  encore l'itinéraire et la fenêtre verte en haut » ; sa photo montrait le bandeau et le tracé au-dessus du bouton
  « Démarrer », donc sortie terminée et guidage encore en cours). Guidage et enregistrement étaient indépendants
  dans les deux sens. Ils ne le sont plus que dans un : terminer la sortie (enregistrée, ou trop courte) arrête
  le guidage ; arrêter le guidage laisse l'enregistrement tourner. L'itinéraire reste dans le traceur, fermé.
  Au passage, les mises à jour de l'état du guidage ne valent plus que pour l'itinéraire qu'on suivait
  (`updateAndGet` qui compare l'itinéraire) : écrire l'état lu un instant plus tôt pouvait, à une milliseconde
  près, faire revenir un guidage qu'on venait d'arrêter depuis un autre fil.
- **« Aller ici » repart d'une carte vierge** (`goTo(fresh = true)`) : l'appui long n'existe que panneau fermé, et
  la question posée est « Tracer un itinéraire jusqu'ici, depuis ta position ? ». Un ancien tracé resté en mémoire
  est donc remplacé (il revient en annulant), au lieu de recevoir un point de plus. Un lieu cherché à la loupe,
  lui, s'ajoute au bout du tracé en cours.
- **Météo par Open-Meteo, modèles Météo-France** (`models=meteofrance_seamless` : AROME 1,5 km puis ARPEGE) :
  gratuit, sans clé ni compte, CC BY 4.0. L'API de Météo-France elle-même demande un compte et une clé : écartée.
  La position est envoyée arrondie à deux décimales (environ un kilomètre).
- **Conventions de temps d'Open-Meteo** : la pluie datée de 15 h est celle tombée entre 14 h et 15 h (et celle
  datée de 10 h 15, entre 10 h et 10 h 15). `OpenMeteo.parse` la ramène au début de la période : dans
  `WeatherPoint` et `RainStep`, la pluie est toujours celle de la période qui **commence** à l'heure indiquée.
- **Alerte pluie silencieuse** : vibration faite par l'appli + notification sans son (canal `meteo`), jamais de
  son de notification, pour ne pas toucher à la musique. Elle n'est dite à voix haute que si le guidage vocal
  est activé (même baisse brève de la musique que les consignes). Une averse déjà en cours au départ n'est pas
  annoncée.
- **Heures de passage** le long d'un itinéraire : durée totale de BRouter répartie selon la pente (modèle de
  puissance constante dans `RouteWeather.passageTimes`), pas au prorata de la distance.
- **Base Room en version 3** : version 2 = table `saved_routes` (jalon 3) ; version 3 = tables `segments`,
  `segment_efforts`, `best_efforts` et colonne `rides.analysisVersion` (jalon 5). Migrations automatiques
  (`AutoMigration`), schémas exportés dans `app/schemas`. Ne jamais modifier un schéma déjà publié : ajouter une
  version.
- **Temps des segments et des meilleurs temps = temps réel écoulé**, arrêts compris (comme une course), et non
  temps en mouvement : plus simple à comprendre et impossible à « améliorer » en s'arrêtant.
- **Segments reconnus à 30 m près**, dans le sens du tracé, en entier ; au plus 80 m roulés hors du tracé
  (tunnel, GPS qui décroche). La recherche avance dans une fenêtre juste devant la position, pour ne pas sauter
  d'un lacet à l'autre.
- **Sauvegarde en GPX dans un ZIP** plutôt qu'une copie de la base : lisible par toutes les applis, et relisible
  par les versions futures quelle que soit l'évolution du schéma. Elle ne contient ni les segments ni les
  itinéraires enregistrés.
- **Téléchargements confiés au `DownloadManager` d'Android** plutôt qu'à WorkManager : reprise après coupure,
  attente du Wi-Fi et notification sont gérées par le système, sans service ni autorisation supplémentaires.
- **Un téléchargement « en attente » ne dit pas pourquoi** : tant que la condition demandée n'est pas remplie
  (Wi-Fi, pas d'itinérance), le `DownloadManager` des Android récents annonce `STATUS_PENDING`, pas
  `PAUSED_QUEUED_FOR_WIFI` ; l'écran restait sur « Le téléchargement va démarrer… » sans fin (vu sur l'émulateur
  de la fabrication n° 30, qui n'avait que le réseau mobile). `PackDownloader` regarde donc lui-même le réseau
  (`pendingReason` : pas de réseau, réseau compté comme un forfait avec « Wi-Fi uniquement », itinérance) et le
  dit. La règle d'un téléchargement déjà demandé ne se change pas : quand « Wi-Fi uniquement » change,
  `applyWifiOnly` redemande ceux qui n'ont encore rien reçu (l'ancien est retiré d'abord, car Android efface son
  fichier, qui porte le même nom) ; ceux qui ont commencé gardent leur règle, pour ne pas perdre ce qui est arrivé.
- **Appli publique : ce que permettent les services** (conditions relevées sur leurs pages le 26/11/2026, quand
  l'auteur a décidé de publier). OpenFreeMap : aucune limite, usage commercial admis, mention « © OpenMapTiles »
  obligatoire (« OpenFreeMap » facultatif). IGN Géoplateforme : les CGU visent les applis « à des fins commerciales
  ou non », sans clé ; limites par adresse IP et par seconde (géocodage 50, autocomplétion 10, altimétrie 5, tuiles
  sans limite). Open-Meteo : gratuit pour une appli **sans publicité ni abonnement** ; 10 000 appels par jour,
  comptés « by IP addresses and application », et leur dépôt demande d'écrire si « your application » les dépasse
  (une demande pour plusieurs lieux compte plusieurs appels). OSM France (CyclOSM) : applis gratuites, sans but
  lucratif, User-Agent complet, « trafic modéré » non chiffré, coupure possible sans préavis, mention avec un
  lien vers osm.org/copyright. GitHub : pas de limite de bande passante publiée pour les Releases, mais une clause
  contre l'usage « nettement excessif ». Protomaps et Mapterhorn : redistribution permise. Conséquences dans
  l'appli : `MapLayer.attributionUrl` (un appui sur la mention ouvre la page des droits), lien sous la météo,
  `ROAD_NOTICE` dans « Sources et licences ». Le tableau pour l'auteur est dans `docs/PLAY_STORE.md`. **Si
  l'appli devenait payante ou financée par la publicité, Open-Meteo et CyclOSM ne seraient plus permis tels quels.**
- **Mapbox : d'abord écarté, puis ajouté à la demande de l'auteur (27/11/2026).** Il avait demandé une carte
  « exactement comme Strava, les mêmes fournisseurs, donc OpenStreetMap et Mapbox » ; devant ce que cela impose,
  la 0.8 a d'abord redessiné la carte sur les mêmes données. Le même jour : « Je veux que tu ajoute mapbox j'ai
  créé un compte ». Mapbox est donc dans l'appli depuis la 0.9, **en plus** du reste et sans rien lui retirer.
  Faits relevés sur les pages de Strava et de Mapbox ce jour-là (le relevé, pages et PDF, n'est pas versionné : le
  refaire avant de s'y fier) :
  - Strava : « maps … are provided by Mapbox, with the data … sourced from OpenStreetMap », et ses itinéraires
    sont les siens (OpenStreetMap + ses données de fréquentation), pas ceux de Mapbox ;
  - compte Mapbox obligatoire, jeton public `pk.…` dans l'appli ; sans moyen de paiement, essai limité à 100
    utilisateurs actifs par mois (20 pour le guidage) ; avec carte bancaire, carte gratuite jusqu'à 25 000
    utilisateurs actifs par mois puis 4 $ les 1 000 ; Navigation SDK gratuit jusqu'à 100 utilisateurs puis 0,30 $
    par utilisateur et 0,08 $ par trajet au-delà de 1 000 : **le Navigation SDK n'est pas utilisé**, le guidage
    reste celui de VeloGo (BRouter) ;
  - Product Terms du 20/10/2026 : le SDK mobile de Mapbox est le **seul** accès permis depuis une appli mobile
    (§ 2.9.1 : pas de tuiles ni de styles Mapbox dans MapLibre ; § 2.11 : un style fait dans Studio ne s'affiche
    que sur une carte Mapbox), il envoie « location and usage data » à Mapbox et on ne doit pas l'en empêcher,
    sauf à mettre en œuvre le refus de l'utilisateur (§ 2.9.5 : recueillir son accord là où la loi l'exige et lui
    laisser refuser le partage de sa position) ; hors ligne limité aux tuiles hébergées par Mapbox, 750 paquets
    au plus ; logo Mapbox, « © Mapbox », « © OpenStreetMap » et « Improve this map » obligatoires ; interdit de
    multiplier les comptes pour rester gratuit ; SDK de moins de douze mois exigé (11.35.2 : à renouveler avant
    novembre 2027) ; un « MAU » est une installation qui utilise un SDK Mapbox dans le mois (§ 3.49) ;
  - **§ 1.2.2, non tranché** : une licence supplémentaire payante est exigée si l'appli est « related to vehicle
    usage » (« Vehicles include ground, aerial, manned and unmanned vehicles », « applications primarily
    intended for use within vehicles »). Le texte vise l'automobile, mais ne dit pas si une appli de vélo est
    concernée. L'auteur en est prévenu (guide `docs/PLAY_STORE.md`) : c'est à Mapbox de répondre.
  Ce que cela a décidé dans l'appli :
  - **fonds en plus, jamais par défaut** : le plan de VeloGo reste le fond de départ ; seuls les appareils qui
    affichent un fond Mapbox comptent dans le quota de l'auteur, et les cartes hors ligne ne dépendent pas de Mapbox.
    Ne pas faire de Mapbox le fond par défaut sans que l'auteur le demande : c'est le seul service de l'appli qui
    peut devenir payant ;
  - **jeton** : seulement dans le secret GitHub `MAPBOX_ACCESS_TOKEN`, lu à la fabrication (`app/build.gradle.kts`),
    jamais dans le dépôt ni dans les tests (`MapboxSupportTest` vérifie que `BuildConfig.MAPBOX_TOKEN` y est vide).
    Seul un jeton `pk.` est accepté ; un `sk.` collé par erreur est ignoré par Gradle, signalé par le workflow, et
    `outils/controle_apk.py mapbox` échoue s'il en trouve un dans un APK ;
  - **accord avant la première carte** (`MapboxConsentDialog`) : ce que Mapbox reçoit, et un interrupteur pour les
    statistiques d'utilisation, éteint au départ. Le choix est donné au kit **avant** qu'aucune carte ne soit
    créée (`MapboxSupport.setStatistics`), et l'accord n'est retenu qu'une fois ce choix relu dans le kit. Le
    réglage se change ensuite par le bouton d'information de Mapbox sur sa carte : le kit le garde lui-même ;
  - **ce que le kit envoie**, lu dans son code (`MapTelemetryImpl`, `MapLoadEvent`, `PhoneState`) : toujours, à
    la création d'une carte, un événement de décompte (« turnstile ») avec un identifiant d'installation tiré au
    hasard ; seulement si les statistiques sont acceptées, un événement « map load » (modèle, opérateur, type de
    réseau, batterie, branchement, Wi-Fi ou non, écran, taille de police) et les positions. `TelemetryUtils`
    est réservé aux bibliothèques de Mapbox (`@RestrictTo`, erreur de lint `RestrictedApi`) : l'appli passe par la
    brique publique `MapTelemetryImpl` (module `com.mapbox.module:maps-telemetry-ndk27`, nommé pour cela dans les
    dépendances), celle dont se sert le bouton d'information ;
  - **la carte de Mapbox reçoit sa position de l'appli** : `MapboxMapState.Provider` la lui donne
    (`setLocationProvider`), comme à MapLibre ; la carte n'écoute ni le GPS ni les services de localisation. La
    brique de statistiques du kit, elle, a sa propre écoute de la position, passive (elle ne demande rien au
    téléphone, elle reçoit ce que d'autres demandent) : le journal de l'émulateur la montre démarrée
    (`state == STARTED`), et, statistiques refusées, n'envoyant rien (« events dispatch disabled », « Failed to
    flush 0 event(s) ») ;
  - **logo et bouton d'information de Mapbox toujours affichés**, à la place de la mention que l'écran écrit pour
    les autres fonds (`MapPilot.setOrnamentInsets`, `RideChrome` reçoit alors une mention vide) ;
  - **tracés sous le bloc de noms final** (`MapboxMapState.labelsAnchor`) et non sous la première couche de texte :
    les fonds de Mapbox ont du texte au milieu des routes (flèches de sens unique, cotes des courbes de niveau) ;
  - **suivi** : un « état » de caméra (`FollowPuckViewportState`). Le zoom n'est imposé que pour arriver sur la
    position ; ensuite on zoome au doigt sans quitter le suivi (le point de zoom est la position :
    `gestures.focalPoint`), et faire glisser la carte l'arrête (`transitionsToIdleUponUserInteraction(false)`,
    `OnMoveListener`). Carte à plat (les fonds Mapbox s'ouvrent en globe vus de loin : projection Mercator
    forcée), noms en français (`localizeLabels`) ;
  - **compte d'essai** (page d'inscription de Mapbox, relevée le 28/11/2026 ; « subject to change ») : sans moyen
    de paiement, le compte de l'auteur est limité à 100 MAU par mois pour les kits mobiles, 20 000 demandes par
    mois à l'API des tuiles vectorielles (la page ne dit pas si celles du kit y comptent), des débits plus bas,
    **pas d'API des tuiles en images** (« Adding a payment method unlocks the Raster Tiles API »), un seul jeton
    qu'on ne peut ni créer ni supprimer, et une « fin de l'essai » sans durée annoncée. À l'ajout d'un moyen de
    paiement, Mapbox propose « Rotate token (Recommended) » (l'ancien jeton cesse de marcher : les applis déjà
    installées perdraient leurs cartes Mapbox) ou « Keep token » : l'auteur est prévenu de garder le jeton
    (`docs/PLAY_STORE.md`) ;
  - **satellite sur demande seulement** : à la fabrication n° 39, chaque tuile satellite a été refusée (« Failed
    to load tile: HTTP status code 429. Too Many Requests ») et la carte restait noire sous les noms. D'où la
    variable `MAPBOX_SATELLITE` : absente, le fond n'est pas proposé, et un réglage qui le désignait retombe sur
    la carte de plein air de Mapbox ;
  - **un refus de Mapbox ramène au plan** (`RefusalWatch`) : le fond lui-même refusé (401, 403, 429), tout de
    suite ; sinon, pour une même source, quatre refus d'affilée (tuiles, ou sa description : un seul suffit) puis
    2,5 s sans qu'aucune de ses tuiles n'arrive ; ou encore, en filet de sécurité, des refus qui durent (douze
    au moins, sur douze secondes ou plus : le kit redemande de lui-même les tuiles refusées après seize secondes
    environ). Le délai de 2,5 s protège d'une salve de refus passagère (les débits sont limités, les réponses
    arrivent dans le désordre). Les refus viennent de `subscribeMapLoadingError`, qui nomme la source
    (`mapbox-satellite`) ; la preuve qu'une tuile est arrivée vient de `subscribeResourceRequest` (demande de
    tuile aboutie, sans erreur ni annulation), rapprochée de la source par le nom du jeu de tuiles
    (`RefusalWatch.tileset` lit « mapbox.satellite » dans « mapbox://tiles/mapbox.satellite/17/… », et
    `tilesetOfSource` dans « mapbox://mapbox.satellite » ; de l'adresse on ne garde que ce nom, le reste peut
    porter le jeton). **Ne pas se fier à `subscribeSourceDataLoaded`** : à la fabrication n° 41, son annonce de
    type `TILE` est arrivée pour `mapbox-satellite` avant toute réponse du réseau, alors que toutes ses tuiles
    allaient être refusées ; prise pour une preuve, elle effaçait le compte et le fond refusé restait noir.
    Polices et icônes refusées sont ignorées : la carte reste lisible. Le réglage est remis sur le plan, pour
    que l'appli ne retente pas Mapbox à chaque ouverture ; l'utilisateur le rechoisit quand il veut. Les types
    d'erreur du kit s'écrivent « Style », « Tile », « Source » dans le journal, pas en majuscules ;
  - **fusible** (`MapboxFuse`) : le moteur de Mapbox est du code natif jamais essayé sur le téléphone de l'auteur.
    S'il plantait à l'affichage, l'appli se fermerait à chaque ouverture (elle rouvre le dernier fond) et il ne
    resterait qu'à effacer ses données, sorties comprises. On compte donc les affichages commencés et jamais
    terminés normalement ; au deuxième d'affilée, retour au plan (avec un message), jusqu'à ce qu'un fond Mapbox
    soit rechoisi. Une carte qui ne peut pas être créée le fait sauter tout de suite ;
  - **la carte attend les réglages** (`RideViewModel.storedSettings`, null tant qu'ils ne sont pas relus) : sinon
    une carte MapLibre serait créée puis détruite à chaque lancement pour qui a choisi un fond Mapbox ;
  - **APK des Releases aux bibliothèques compressées** (`useLegacyPackaging` pour la distribution `github`) : avec
    le moteur de Mapbox (23 Mo de bibliothèques) l'APK serait passé de 16 à 40 Mo ; compressé, il en fait 19.
    Android les déplie à l'installation. Le fichier de Google Play les garde telles quelles (le magasin compresse
    lui-même). `zipalign` ne contrôle plus les pages de 16 Ko d'une bibliothèque compressée : d'où
    `outils/controle_apk.py pages`, qui lit l'en-tête de chacune ;
  - **manifeste inchangé pour les magasins** : aucune autorisation nouvelle (`ACCESS_WIFI_STATE` était déjà
    demandée par MapLibre), et l'exigence d'OpenGL ES 3 que déclare le kit est retirée (`tools:node="remove"`) :
    elle aurait fermé le Play Store aux appareils sans lui. `MapboxSupport.isAvailable` le vérifie à l'exécution.
  - **ce que le kit apporte avec lui** : la bibliothèque cliente des services Google Play pour la localisation
    (`play-services-location`, d'où `GoogleApiActivity` dans le manifeste fusionné) et un récepteur
    `LocationUpdatesReceiver`. L'appli ne s'en sert pas : sa position vient toujours du `LocationManager`
    (`GpsSource`), et le kit reçoit la sienne de l'appli. Ne pas l'exclure sans pouvoir l'essayer : le kit y fait
    référence, et une classe manquante ne se verrait qu'à l'exécution ;
  **Écrit sans l'avoir vu tourner** (ni jeton ni émulateur dans l'environnement de développement) : d'après la
  lecture du kit (`javap`), la compilation, les tests et les images. Depuis, une carte Mapbox a tourné sur
  l'émulateur de la CI (fabrication n° 39, voir « Jalons ») ; sur un vrai téléphone, seul l'auteur peut le dire.
- **Relief en ligne par Mapterhorn** (`tiles.mapterhorn.com`, tuiles terrarium WebP de 512 points, de 45 à 180 Ko
  pièce ; le style s'arrête au zoom 11, où une tuile couvre quatorze kilomètres, pour ménager les forfaits) : leur FAQ ouvre le serveur à tous les usages (« for commercial and non-commercial purposes »),
  sans limite de débit annoncée, cache permis ; mention des sources demandée (pour la France : l'IGN), d'où
  « Mapterhorn » sur la carte et dans « Sources et licences ». C'est un tiers de plus qui voit la zone de carte
  affichée : la politique de confidentialité le dit. Projet bénévole : s'il fermait, le plan perdrait ses ombres.
- **Google Maps : écarté par l'auteur le 27/11/2026.** Il avait demandé « que la map utilisée soit celle de
  Google Maps » ; devant ce que cela impose (ci-dessous), entre quatre possibilités (fonds Google en plus, bouton
  vers l'appli Google Maps, tout remplacer, ne rien changer), il a choisi **de ne rien changer** : les cartes
  restent OpenStreetMap et IGN. Ne pas y revenir sans qu'il le redemande. Faits relevés sur les pages de Google
  le 26/11/2026 (conditions « EEA », celles d'un compte de facturation en France) :
  - afficher une carte Google par le Maps SDK for Android est gratuit et sans plafond tant qu'on n'utilise pas
    de « map ID » (SKU « Maps SDK » ; avec un map ID : 10 000 chargements gratuits par mois, puis 7 $ les 1 000) ;
    il faut tout de même un projet Google Cloud **avec facturation activée** (carte bancaire) et une clé ;
    Google Play services est requis sur le téléphone ;
  - **aucun usage hors ligne** : ni cache ni stockage des tuiles (« No Caching », « No Scraping ») ; le SDK n'a
    pas de couche vélo sur Android (elle n'existe qu'en JavaScript) et n'accepte que des tuiles en images en
    surcouche ;
  - **guidage** : les conditions EEA n'interdisent plus de « recréer » Google Maps, mais imposent des « Safety
    Requirements » à tout guidage en temps réel sur une carte Google avec un itinéraire qui ne vient pas de
    Google : tracé aligné à moins de 10 m des routes que dessine la carte Google, contrôle continu, consignes
    jamais contraires à ce que montre la carte, recalcul toutes les 15 s, mention « Routing provided by … ».
    Impossible à garantir avec des itinéraires OpenStreetMap (chemins que Google ne dessine pas, pas d'accès à
    sa géométrie) : **un guidage ne doit pas tourner sur un fond Google** ;
  - mentions : logo et copyright Google jamais masqués (marge de carte), et les conditions de l'appli doivent
    renvoyer aux « Google Maps End User Additional Terms » et à la politique de confidentialité de Google ;
    Google reçoit l'adresse IP, des données de l'appareil, un identifiant pseudonyme du SDK et des coordonnées :
    la politique de confidentialité et la fiche « Sécurité des données » seraient à refaire ;
  - Navigation SDK : réservé aux « commercial applications », remplace toute la carte, 1 000 destinations
    gratuites par mois puis 25 $ les 1 000, pas de hors ligne, itinéraire imposé par Google : écarté ;
  - Map Tiles API (tuiles Google dans MapLibre) : 100 000 tuiles gratuites par mois (2 500 à 10 000 écrans pour
    tous les utilisateurs réunis), puis 0,60 $ les 1 000 ; pas de satellite pour un compte EEA : payant dès
    que l'appli a du public, donc contraire à la règle « aucune API payante » ;
  - sans compte ni clé : passer la main à l'appli Google Maps (`google.navigation:q=…&mode=b`).
  Le relevé complet (148 citations, adresses et dates) n'est pas versionné : le refaire avant de s'y fier, les
  prix et les conditions de Google changent souvent.
- **Portrait sur téléphone, tout sens sur grand écran** : `screenOrientation="portrait"` reste déclaré, mais à
  partir d'Android 16 visé, Android n'en tient plus compte quand l'écran fait au moins 600 dp de large (tablettes,
  pliables), sans dérogation possible en visant Android 17. L'appli s'y adapte donc : l'écran guidon a sa
  disposition paysage, et ce qui est pensé pour un téléphone garde une largeur bornée, au milieu (`COMPACT_WIDTH`
  520 dp : barre d'onglets, commandes, bandeau de guidage, panneau d'itinéraire ; `READING_WIDTH` 720 dp : listes
  et fiches). L'activité gère elle-même les changements de taille (`configChanges`) : rien n'est perdu en tournant
  ou en dépliant l'écran. Vérifié en images seulement (`tablette_*.png`).
- **R8** : la release est minifiée. Les clés de navigation (`*Key`) sont gardées explicitement.
- **Une fenêtre plein écran a sa propre barre d'état** : la recherche d'adresse est un `Dialog`, donc une fenêtre à
  part ; ses icônes de barre d'état restaient blanches sur fond clair tant que le thème n'y était pas répété
  (`DialogWindowProvider`, `isAppearanceLightStatusBars`). Défaut ancien, vu sur les captures de l'émulateur.
- **Identité** : refaite deux fois à la demande de l'auteur. En 0.7 : « plus moderne, arrondis style iOS, un peu
  de Liquid Glass, ultra fluide, mêmes couleurs que le logo » (verre dessiné, pilules, barre d'onglets flottante,
  fond d'écran teinté de vert, Barlow Condensed jusque dans les titres). En 0.10 : « qu'elle fasse moins
  application IA, je veux vraiment que ça reste pro ». Ce qui faisait « appli générée » a été retiré : surfaces
  translucides, dégradés, reflets, grandes ombres, pilules partout, vert vif en aplat, police d'affichage pour
  tout, textes d'aide bavards. Ce qui reste : des **gris neutres**, le **vert foncé** `#014A38` pour les boutons
  pleins, ce qui est choisi (sélecteurs, onglet actif) et le bandeau de guidage ; le **vert vif** `#01CD95`
  seulement pour ce qui est en marche (interrupteurs, signal GPS bon) et, en thème sombre, comme couleur
  principale (le vert foncé n'y serait pas lisible ; le texte posé dessus est vert foncé) ; le **rose** `#E70180`
  pour la trace, « Terminer » et la pente qui monte. Trois couleurs de fonction restent hors logo parce qu'elles
  servent à lire : le **bleu** de l'itinéraire à suivre (la seule teinte qui tranche sur tous les fonds de carte)
  et de la pluie, l'**ambre** de ce qui demande attention (pause, signal moyen, hors itinéraire, soleil), le rouge
  des erreurs. Police du téléphone pour les textes ; Barlow Condensed (OFL) pour les chiffres seulement. Icônes
  Material Symbols (Apache 2.0). Thème « plein soleil » noir sur blanc pour l'écran guidon : tuiles blanches
  cernées de noir, plaques sans ombre (`SunlightGlass`). Ne pas revenir aux effets (verre, dégradés, pilules) sans
  que l'auteur le demande.
- **Des plaques pleines sur la carte** (0.10 ; avant, un « verre » dessiné, translucide) : un fond uni et opaque
  se lit mieux sur une carte que du translucide, et il n'y a plus rien à imiter. Le dessin reste fait de quelques
  rectangles arrondis (fond, filet, ombre) tracés une fois : la carte vit dans sa propre surface (`SurfaceView`,
  que Compose ne peut ni lire ni flouter), la faire glisser ne redessine rien de l'interface.
- **Ombre des plaques en anneaux** : Robolectric ne rend pas l'ombre d'élévation d'Android, et elle varie d'un
  téléphone à l'autre. `Modifier.glass` trace dix anneaux qui partent tous du bord et vont de plus en plus loin
  (opacité cumulée en carré de la distance restante, `glassShadowShares`), décalés vers le bas, et rognés à
  l'extérieur de la forme. Ce sont des contours de rectangles arrondis, que le processeur graphique trace sans
  calcul de géométrie ; ce que montrent les images de test est ce que dessine le téléphone. Aucun
  `BlurMaskFilter`, aucun `RenderEffect`, aucun calque hors écran. Depuis la 0.10 l'ombre est courte
  (`GlassDefaults.Reach` 9 dp, 6 pour les petites plaques) : elle détache de la carte, sans effet de flottement.
- **Coins continus pour dessiner, rectangles arrondis pour rogner** : les cartes des listes ont les coins des
  rectangles arrondis d'iOS (trois courbes de Bézier par coin, relevées point par point ; le rayon est borné au
  tiers du petit côté). Rogner selon un tracé quelconque coûte cher : `VeloCard` remplit son tracé sans rien
  rogner et fonce sous le doigt au lieu de montrer une onde. Tout ce qui a une ombre, rogne ou reçoit une onde
  (plaques, boutons, vignettes) reste un rectangle arrondi. Depuis la 0.10 les rayons sont petits (12 dp pour une
  carte) : la différence avec un rectangle arrondi ordinaire se voit à peine, mais le tracé est resté.
- **Un fondu rogne ce qui dépasse** : pendant un fondu, Android dessine l'élément dans une image à sa taille, et
  l'ombre d'une plaque, qui en déborde, disparaît puis revient d'un coup. La barre d'onglets entre donc en glissant,
  sans fondu, et les commandes de la sortie agrandissent leur zone animée (`Modifier.bleed`).
- **Habillage de la carte non dessiné quand il est recouvert** : l'écran « Rouler » reste composé sous les autres
  onglets ; son habillage serait retracé pour rien à chaque image d'une liste qui défile. `RideScreen` coupe son
  dessin (`drawWithContent`) 450 ms après le changement d'onglet, le temps du fondu.
- **Textes et descriptions de l'interface = contrat avec l'essai sur émulateur** : `outils/essai_emulateur.py`
  retrouve les éléments par leur texte exact ou leur description. Un bouton refait doit garder les deux (les
  composants maison réunissent le texte de leur contenu comme le faisait `Button`).
- **Logo** : fourni par l'auteur le 21/11/2026, en deux images gardées telles quelles dans `docs/logo/`
  (`logo-source.png` : le mot « VeloGo » dont « oGo » dessine un vélo, un repère de carte et un trait rose, sur
  fond blanc ; `icone-source.png` : le même sur un carré arrondi « verre » au décor de carte). Trois couleurs :
  vert foncé `#014A38`, vert vif `#01CD95`, rose `#E70180` (celui de la trace sur la carte). `outils/logo.py`
  fabrique tout ce qui le montre : logo détouré (`logo_velogo`, toujours posé sur une plaque blanche dans
  l'appli, car son vert foncé ne se lit pas sur fond sombre), icône adaptative, écran de démarrage, icône de
  notification, images pour GitHub. Ne jamais retoucher ces fichiers à la main : changer les images d'origine ou
  l'outil, puis relancer.
- **Icône adaptative en deux couches** plutôt que l'image de l'icône telle quelle : un téléphone découpe l'icône
  à sa forme (carré très arrondi chez Samsung, rond sur un Pixel), et le carré arrondi dessiné dans l'image
  aurait laissé des coins blancs. Le fond est le décor de carte, étendu à toute la couche et débarrassé du logo
  qui y était peint ; le premier plan est le logo net, tenu dans le rond de 66 dp que toutes les formes laissent
  voir (62 dp de large sur les 72 visibles). La couche monochrome (icônes « à thème » d'Android 13+) est sa
  silhouette. L'écran de démarrage montre le même premier plan en grand (`splash_logo`) sur fond clair, même
  en thème sombre.
- **Icône de notification** : le vélo du logo (roues, « G », cadre) en silhouette blanche ; Android n'en garde
  que l'opacité, le logo entier n'y serait qu'une tache.

## Signature et livraison

- Clé : `signing/velogo-release.p12` (PKCS12, RSA 4096, chiffrée AES-256 par un mot de passe aléatoire de
  40 caractères). **Le mot de passe n'est que dans le secret GitHub `VELOGO_KEYSTORE_PASSWORD`** ; ne jamais
  l'écrire dans le dépôt.
- Le workflow vérifie le secret dès le début (`keytool -list` sur la clé du dépôt) : absent, il prévient et
  continue sans publier ; présent mais faux, il le dit tout de suite (avec sa longueur) et fait échouer le job
  après les tests. Les espaces et retours à la ligne collés autour du mot de passe sont ignorés, dans le
  workflow comme dans `app/build.gradle.kts`.
- `.github/workflows/build.yml` : à chaque push sur une branche de travail (`claude/**`), tests + lint des deux versions, APK signé et fichier AAB pour
  Google Play (job `apk`, qui vérifie que les deux portent la même signature et que l'APK accepte les pages
  mémoire de 16 Ko), essai sur émulateur des deux versions (job `essai`), puis, **seulement si les deux ont
  réussi**, publication en Release par le job `publication` : `VeloGo-x.y.z.apk` et `VeloGo-x.y.z-play.aab`
  (`v<majeur>.<mineur>.<numéro de build>`), une vingtaine de minutes après le push : ce qui arrive sur le
  téléphone a tourné sur un vrai Android. `versionCode` = numéro de build GitHub, donc chaque APK s'installe
  par-dessus le précédent. Le mineur de `version.properties` suit les jalons.
- Les notes de version viennent de la première section de `docs/NOUVEAUTES.md`.
- **Jeton Mapbox** : secret GitHub `MAPBOX_ACCESS_TOKEN` (le jeton public du compte Mapbox de l'auteur). Le job
  `apk` dit s'il est là et s'il a la bonne forme, sans l'écrire ; il n'est donné à Gradle que pour la fabrication
  finale (après l'écriture de la mémoire des téléchargements, comme le mot de passe de la clé) et pour l'APK
  d'essai. Les tests tournent sans lui. Sans ce secret, tout se fabrique et se publie comme avant, sans les fonds
  Mapbox. `outils/controle_apk.py mapbox` vérifie dans l'APK et l'AAB que le jeton y est quand il doit y être, et
  seulement alors.
- **Variable `MAPBOX_SATELLITE`** (une *variable* du dépôt, pas un secret : Settings > Secrets and variables >
  Actions > Variables) : `oui` ajoute le fond « Mapbox Satellite » aux versions fabriquées. À ne créer que si le
  compte Mapbox de l'auteur a un moyen de paiement. Elle n'existe pas aujourd'hui.
- **`[essai mapbox]`** dans le message du dernier commit poussé : l'essai sur émulateur va jusqu'à afficher une
  carte Mapbox (tracé, guidage, satellite). Sans cela il vérifie seulement que les fonds sont proposés et que
  l'accord est demandé, puis annule : Mapbox compte chaque appareil qui affiche une de ses cartes dans le mois, et
  chaque émulateur neuf en est un de plus (100 par mois sans carte bancaire dans le compte). À ne mettre que
  quand le moteur Mapbox a changé. Avec cette mention, l'APK d'essai contient toujours le fond satellite, quelle
  que soit la variable `MAPBOX_SATELLITE` : tant que le compte n'y a pas droit, c'est le moyen de voir sur un vrai
  Android ce que fait l'appli quand Mapbox refuse une carte (message, retour au plan) ; les deux issues, images
  affichées ou refus annoncé, sont acceptées par le scénario, une carte laissée noire ne l'est pas. Ne jamais
  lancer un essai Mapbox par `workflow_dispatch` : le message du commit y est vide, l'essai n'afficherait pas de
  carte Mapbox et la version serait publiée.
- **`[sans publication]`** dans le message du dernier commit poussé : toute la fabrication est déroulée (tests,
  APK signé, essai sur émulateur) mais le job `publication` est sauté. Pour ce qui ne change pas l'appli (essai
  sur émulateur, outils, workflow) : une version identique à la précédente ne ferait que proposer une mise à
  jour pour rien. `[skip ci]`, lui, ne lance rien du tout (notes, README).
- Première version publiée : `v0.5.11` (21/11/2026). Pour contrôler un APK publié :
  `apksigner verify --print-certs` doit donner le certificat `CN=VeloGo` d'empreinte SHA-256
  `1e80bd8e20912aaae8f62310cff7fd004f58e605a265d6b193161fb29193768b` (signature v2 seule, normal avec minSdk 26).
- L'appli cherche ses mises à jour dans la liste des Releases (`UpdateChecker`) : étiquettes `v1.2.3` avec un
  fichier `.apk`, le plus grand numéro de build l'emporte ; la Release `cartes` est ignorée. La version Play ne
  cherche rien (`BuildConfig.SELF_UPDATE`) : le magasin interdit toute mise à jour qui ne passe pas par lui.
- **Google Play** : le guide est `docs/PLAY_STORE.md` (règles relevées sur les pages de Google le 26/11/2026,
  avec leurs liens), la fiche `docs/play/fiche.md`, les images `docs/play/` (fabriquées par `outils/logo.py`).
  Rien n'a été fait dans une Play Console : il faut le compte de l'auteur (25 $, pièce d'identité, test fermé à
  12 testeurs pendant 14 jours pour un compte personnel).
- **Même clé sur Google Play** : pour que l'appli du magasin et celle des Releases se remplacent sans
  désinstallation, la Play Console doit recevoir une copie de la clé du dépôt, chiffrée par l'outil PEPK de Google
  avec la clé publique qu'elle fournit. Le workflow manuel `cle-play.yml` le fait (confirmation à taper, empreinte
  de l'outil fixée, artefact gardé un jour). **Jamais exécuté** : il faut une vraie Play Console pour obtenir la
  clé publique, et l'outil n'a pas pu être lancé dans l'environnement de développement (ses options viennent de
  son fichier d'aide, lu sans l'exécuter). Ne jamais le lancer soi-même : c'est à l'auteur de décider.
- **Verrou de veille pendant une sortie** (`RecordingService`, « wake lock ») : gardé dans les deux versions.
  Google le compte dans les « wake locks excessifs » d'Android vitals (deux heures par jour chez plus de 5 % des
  utilisateurs) et sa documentation le dit superflu à côté d'un service de localisation ; mais l'enlever sans
  l'avoir vérifié sur le Samsung de l'auteur risquerait des enregistrements coupés, ce qui serait bien pire
  qu'une alerte dans la Play Console. À reconsidérer si l'alerte apparaît.
- **Mémoire des téléchargements** (`actions/cache`, clé = versions des outils et bibliothèques) : Gradle, ses
  extensions, les bibliothèques et l'image Android de Robolectric sont gardés d'une fabrication à l'autre. Sans
  elle, deux fabrications (n° 10 et n° 12, le 21/11/2026) ont échoué avant les tests sur « Plugin
  org.jetbrains.kotlin.jvm … was not found » : un dépôt de bibliothèques ne répondait pas à la machine de GitHub
  (Gradle ne dit pas lequel sans `--stacktrace`). Règle de sécurité : seul le job `apk` l'écrit, **avant** l'étape
  qui passe le mot de passe de la clé à Gradle, et sans le cache de compilation ; le job `essai` ne fait que la
  lire. Pour qu'elle soit complète, quand elle est à écrire, le job `apk` construit d'abord la version publiable
  **sans la signer** (les versions minifiées demandent des bibliothèques que les tests ne téléchargent pas,
  `compose-group-mapping` par exemple) : vérifié le 21/11/2026 sur une copie neuve avec un dossier Gradle vide,
  la version signée et la version d'essai se construisent ensuite avec `--offline`. Environ 1,3 Go compressés.
  Sur GitHub : la fabrication n° 14 l'a écrite, la n° 15 l'a relue en 14 secondes (Gradle n'a pas été
  retéléchargé, et son premier appel est passé de 45 s à 12 s).
  La mémoire de l'action `setup-gradle` est coupée (`cache-disabled`) : elle n'écrit que depuis `main`, et sa
  version par défaut est sous licence propriétaire (gratuite pour un dépôt public).
  Clé « v2 » depuis `GpsSourceTest` (images Android 8 et 11 de Robolectric, téléchargées par les tests). À
  défaut de la mémoire exacte, la plus récente « v2 » sert de point de départ (`restore-keys`). Changer le numéro quand les tests simulent une
  nouvelle version d'Android : la clé ne suit que les fichiers Gradle.
- `outils/ci_outils_de_construction.sh` : premier appel à Gradle, trois tentatives (30 s puis 90 s d'attente),
  la dernière avec la cause exacte de l'échec.

## Page d'accueil du dépôt

- **`main` contient tout le code depuis le 27/11/2026**, à la demande de l'auteur (« Oui, fusionne ») : la page
  d'accueil du dépôt est le vrai README, la politique de confidentialité a son adresse stable
  (`…/blob/main/docs/CONFIDENTIALITE.md`, celle que demande Google Play) et les cartes hors ligne sont refaites
  le 4 de chaque mois (un rendez-vous de GitHub ne tourne que sur la branche par défaut). Jusque-là, `main` ne
  portait qu'une copie du README, aux liens tournés vers la branche de travail.
- **`main` suit la branche de travail, il ne la précède jamais.** Le travail se fait sur la branche de la
  session (`claude/…`), où chaque envoi est fabriqué et essayé ; une fois la fabrication réussie, `main` est
  avancée au même commit (`git push origin <branche>:main`, avance rapide seulement, jamais forcée). C'est la
  suite de la décision de l'auteur : sans cela, la page d'accueil et la politique de confidentialité
  vieilliraient à la première modification. Si `main` a reçu autre chose entre-temps (une retouche faite sur
  GitHub), la fusionner d'abord dans la branche de travail.
- Aucun workflow ne part d'un envoi sur `main` (`branches: ["claude/**"]` dans `build.yml` et `cartes.yml`) :
  ces commits ont déjà été fabriqués, et les refaire publierait une seconde version identique sous un autre
  numéro. Sur `main` ne tournent que le rendez-vous mensuel des cartes et les lancements à la main.
- Le logo en tête du README est `docs/logo/icone.png` (coins transparents : lisible en thème clair comme en
  thème sombre de GitHub). `docs/logo/partage.png` (1280 × 640) est prévue pour l'aperçu de partage du dépôt,
  que seul le propriétaire peut déposer (Settings > General > Social preview).
- `docs/apercu.jpg` (neuf écrans) se refait avec `python3 outils/apercu_readme.py <captures> docs/apercu.jpg` à
  partir de l'artefact `essai-emulateur` d'une fabrication réussie : ce sont de vrais écrans, pas des maquettes.
  La capture de la météo manque dans bien des essais (quota d'Open-Meteo sur les machines de GitHub) : on donne
  alors un second dossier de captures, plus ancien, où elle existe. L'image actuelle et les captures de la fiche
  viennent de la fabrication n° 44 (28/11/2026, la première à la nouvelle interface et au tracé au doigt ; même
  appli que la 0.10.45 publiée). Sur celle de l'itinéraire, la pastille dit « Recherche GPS » : le scénario
  n'envoyait plus de position depuis six secondes. Il en envoie désormais juste avant cette capture.
- Les captures de la fiche Google Play (`docs/play/ecrans/`, huit écrans en JPEG) se refont de la même façon :
  `python3 outils/captures_play.py <captures>`.

## Fabrication des cartes hors ligne

`.github/workflows/cartes.yml` (manuel, le 4 de chaque mois, et à chaque envoi sur une branche de travail qui touche
`cartes/selection.txt`, le profil, les contours, `cartes/outils/catalogue.py`, `dalles.py` ou le workflow lui-même :
le 27/11/2026, une simple retouche du texte des notes dans `catalogue.py` a ainsi refait toutes les cartes, sans
dommage, en trois quarts d'heure) :

1. `preparation` : liste des régions (`cartes/selection.txt` : `toutes` ou des identifiants), dernier build Protomaps.
2. `surcouche` : Planetiler lit l'extrait OpenStreetMap de la France (Geofabrik, OSM France en secours) avec
   `cartes/SurcoucheVelo.java` et produit `velo-france.pmtiles`.
3. `region` (une tâche par région) : `pmtiles extract` découpe fond, surcouche vélo et relief selon
   `cartes/contours/<région>.geojson` (région + 12 km de marge), puis publie dans la Release `cartes`.
4. `france` : vue d'ensemble (fond zooms 0 à 8, relief 0 à 7) et données d'itinéraire BRouter, redécoupées en
   carrés d'un degré (seules les dalles qui ont changé sur brouter.de sont retéléchargées).
5. `catalogue` : assemble `catalogue.json` (`cartes/outils/catalogue.py`), le publie, puis supprime les anciennes
   versions des fichiers.

Tout est gratuit : calcul sur les runners GitHub Actions, hébergement dans les Releases d'un dépôt public
(moins de 2 Gio par fichier). Aucun téléchargement en masse de serveurs de tuiles : on lit des fichiers prévus
pour cela (basemap Protomaps, Mapterhorn, extraits OSM).

## Jalons

1. Carte en ligne + enregistrement + écran guidon + historique *(fait)*
2. Cartes hors ligne (packs régionaux : fond Protomaps, surcouche vélo Planetiler, relief Mapterhorn) *(fait)*
3. Itinéraires BRouter embarqué + guidage *(fait)*
4. Météo Open-Meteo (modèles Météo-France AROME) *(fait)*
5. Stats, records, segments, finitions *(fait)*
6. Itinéraire en grand, affiche à partager, guidage avec flèche de direction, onglet « Trajets » *(fait ; déroulé
   en entier sur l'émulateur par la fabrication n° 18 du 21/11/2026, première version publiée : `v0.6.18`)*

7. Nouveau design aux couleurs du logo (verre dessiné, barre d'onglets flottante, coins continus) et version
   pour Google Play (fichier AAB, politique de confidentialité, explication avant la demande de position, grands
   écrans) *(fait le 26/11/2026)*

8. Carte redessinée (styles « maison » en ligne et hors ligne, relief ombré partout) et guidage complété (noms
   de rue, flèche de manœuvre, position sur le tracé, partie parcourue grisée) *(fait le 27/11/2026)*

9. Cartes de Mapbox, en plus des autres : second moteur de carte, accord de l'utilisateur, fusible, retour au
   plan quand Mapbox refuse *(fait le 28/11/2026 : `v0.9.42`)*

10. Itinéraires tracés au doigt à la façon de Strava (un appui = un point, tracé qui suit les routes, annuler,
    boucle) et interface plus sobre (plaques pleines, gris neutres, barre d'onglets fixe, textes raccourcis)
    *(fait le 28/11/2026 : `v0.10.45`)*

**Prochaine étape : la refonte**, décrite dans `docs/REFONTE.md` (13/12/2026) : l'auteur veut refaire toute
l'interface avec Claude Code en terminal, et une appli « meilleure que Strava ». Ce fichier est le cahier des
charges (ce qu'il ne faut jamais perdre, toutes les fonctions et leur faisabilité, méthode, jalons 0 à 12). Le lire
avant de commencer quoi que ce soit de ce chantier. Le 16/12/2026, l'auteur a choisi de **repartir de zéro** : son
prompt est `docs/REPARTIR_DE_ZERO.md` (toutes les fonctions de la 0.10.47 vérifiées dans le code, ce qu'il ne faut
jamais casser : base `velogo.db`, cartes déjà téléchargées, règle des mises à jour, clé, fabrique des cartes ; jalons
0 à 9 jusqu'à la parité, puis les fonctions nouvelles). Il remplace les parties 1 et 8 de `docs/REFONTE.md`.

Mise à jour du 28/11/2026 au soir : **`v0.10.47` publiée** (fabrication n° 47), `main` avancée au même point.
Deux défauts signalés par l'auteur sur son téléphone, photo à l'appui (0.10.45, carte Mapbox, guidage en cours) :
« la boussole est cachée par la météo » et « quand je termine le guidage on a encore l'itinéraire et la fenêtre
verte en haut ». C'est le premier retour d'un vrai téléphone sur la 0.10 (un Xiaomi, d'après la photo).
- n° 46 (`[essai mapbox]`, à publier) : les deux corrections confirmées sur l'émulateur (« après « Terminer » :
  plus de bandeau de guidage, plus de tracé sur la carte (0 points bleus) » ; boussole sous la pastille météo en
  guidage, sur la carte hors ligne comme sur celle de Mapbox). Un échec dans le nouveau code, donc rien de publié :
  hors guidage, un appui sur la boussole rendait « Nord en haut » au réglage mais laissait la carte tournée (deux
  mises en suivi coup sur coup, voir la décision sur la boussole).
- **n° 47 (`[essai mapbox]`) : tout réussi, `v0.10.47` publiée.** La boussole y est essayée hors guidage sur les
  deux moteurs (carte mise dans le sens de la marche, boussole affichée sous la météo, un appui, carte revenue au
  nord et réglage revenu à « Nord en haut »), et revérifiée pendant chaque guidage.
Contrôlé sur les fichiers de la 0.10.47 après téléchargement : certificat habituel pour l'APK et l'AAB, pages de
16 Ko, jeton Mapbox présent dans les deux, autorisations identiques à celles de la 0.10.45, pas de
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dans la version Play, profils d'itinéraire à leur place dans l'AAB.
Six émulateurs ont affiché une carte Mapbox ce mois-ci (n° 39, 41, 42, 43, 46, 47) sur les 100 du compte d'essai.
Total des tests : 567 (208 `core`, 16 `routing`, 343 `app`).
Ce que la photo de l'auteur apprend d'autre : la carte de Mapbox, le bandeau, la météo et la barre d'onglets
s'affichent correctement sur son téléphone ; la pastille y disait « Recherche GPS » (en intérieur, le soir).
Non vérifié sur un vrai téléphone : les deux corrections elles-mêmes. Si le bandeau restait encore après
« Terminer », demander par quel geste le guidage a été arrêté (la croix du bandeau, « Terminer », ou l'arrivée).

Mise à jour du 28/11/2026, jalon 10 : **`v0.10.45` publiée** (fabrication n° 45), `main` avancée au même point.
Demande de l'auteur : « qu'on améliore l'interface, qu'elle fasse moins application IA, je veux vraiment que ça
reste pro, et pour la création d'itinéraire je veux que ça soit identique à Strava, que ça soit ultra simple et
intuitif pour tout le monde ». Fabrications :
- **n° 43** (`[sans publication] [essai mapbox]`) : tout réussi du premier coup, sur l'émulateur Android 15. Vu :
  un lieu cherché à la loupe et touché trace l'itinéraire depuis la position sans rien d'autre à toucher (3,3 km
  « au plus sûr », 2,4 km « au plus rapide » : la pastille change bien l'itinéraire), « Enregistré », affiche,
  guidage (« 100 m, À gauche · Route du Cimetière ») ; en mode avion, « Partir de ma position » puis un appui sur
  la carte (2,3 km), le point touché de nouveau puis déplacé (2,5 km), « Boucle » (5,1 km), annulée (2,5 km),
  « Tout effacer », appui long « Aller ici » ; **sur la carte de Mapbox**, un appui pose un point, le tracé s'y
  dessine, et un appui sur ce point le reconnaît ; version Play : itinéraire tracé d'un appui. Quatrième émulateur
  à afficher une carte Mapbox ce mois-ci (n° 39, 41, 42, 43) sur les 100 du compte d'essai.
- Relu entre la n° 43 et la n° 44, sans qu'aucun essai ne l'ait montré : les appuis qui traversaient les panneaux
  jusqu'à la carte (voir « plein au toucher ») et la météo du trajet redemandée à chaque point posé. Corrigés
  avant toute publication, avec le panneau d'itinéraire posé en feuille sur la barre d'onglets.
- n° 44 (à publier) : un seul échec, du scénario et non de l'appli (bouton « Voir » des réglages touché sous la
  barre d'onglets) : rien de publié. Ses captures montrent la feuille d'itinéraire sur un vrai Android ; les images
  du dépôt (`docs/apercu.jpg`, `docs/play/ecrans/`) viennent d'elle, l'appli étant la même que celle de la n° 45.
- **n° 45 : tout réussi, `v0.10.45` publiée.**
Contrôlé sur les fichiers de la 0.10.45 après téléchargement : certificat habituel pour l'APK (19,4 Mo, arm64) et
l'AAB (51 Mo), pages de 16 Ko, jeton Mapbox présent dans les deux, autorisations identiques à celles de la 0.9.42,
pas de `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dans la version Play, profils d'itinéraire à leur place dans l'AAB.
Total des tests : 557 (208 `core`, 16 `routing`, 333 `app`).
Jamais vu : le traceur sous un vrai doigt (précision des appuis, vitesse des calculs sur le Galaxy A05s : sur
l'émulateur un itinéraire de 2 à 3 km est prêt en une à deux secondes), un long tracé (la limite de 60 points, un
itinéraire de 100 km refait à chaque point), le traceur en thème sombre et sur tablette (images de test seulement),
et tout ce qui se passe sur un vrai téléphone.
Questions laissées à l'auteur : les mêmes qu'après la 0.9 (Mapbox § 1.2.2, moyen de paiement, fond de départ),
et, pour le traceur : faut-il le crayon à main levée et le mode « ligne droite » de Strava, et « Le plus sûr »
est-il le bon choix de départ.

Mise à jour du 28/11/2026, jalon 9 : **`v0.9.42` publiée** (fabrication n° 42), `main` avancée au même point.
L'auteur avait ajouté le secret `MAPBOX_ACCESS_TOKEN` (« C'est bon j'ai mis le jeton »). Fabrications, toutes
`[sans publication] [essai mapbox]` jusqu'à la n° 40 :
- n° 37, première tentative : secret encore absent, tout déroulé sans les fonds Mapbox ; relancée avec le jeton :
  la liste des fonds, passée à sept, s'ouvrait à mi-hauteur et cachait « Plan IGN » et les suivants (corrigé :
  feuille ouverte en entier, et le scénario fait défiler la liste) ;
- n° 38 : erreur du scénario lui-même (un nom de variable), d'où `pyflakes` avant chaque envoi d'un script ;
- **n° 39 : une carte Mapbox a tourné pour la première fois**, sur l'émulateur Android 15 (OpenGL ES 3.1) : kit
  démarré à la demande, accord demandé, carte de plein air en français avec ses courbes de niveau, trajet
  redessiné (5 891 points bleus), repère en flèche, logo et bouton ⓘ de Mapbox à la place de la mention de
  l'appli, vue de guidage inclinée dans le sens de la marche, « Recentrer » après avoir fait glisser la carte,
  retour à la carte hors ligne, statistiques refusées (« events dispatch disabled »), aucun plantage. Trois
  défauts vus sur ses captures : images satellite refusées par Mapbox (carte noire sous les noms), vue décalée
  sous le panneau d'itinéraire au changement de moteur, et un contrôle du scénario à la mauvaise casse ;
- n° 40 : les trois corrections (satellite sur demande, retour au plan sur refus, marges transmises), mais
  l'émulateur était inutilisable (écran d'accueil bloqué, voir « Vérification sans téléphone ») : aucune carte
  Mapbox n'y a été affichée, rien n'a été appris sur les corrections ;
- n° 41 (première sans « sans publication » : elle aurait publié la 0.9 si tout avait réussi) : scénario entier
  déroulé, écran d'accueil d'Android resté sage. Vu : la vue gardée en passant de MapLibre à Mapbox (le trajet
  reste cadré au-dessus du panneau), le guidage, et l'appli arrêtée puis rouverte directement sur la carte Mapbox
  sans redemander l'accord. Un échec, donc rien de publié : sur le fond satellite (47 refus), l'appli n'est pas
  revenue au plan. La « preuve d'arrivée » des tuiles était trompeuse (`subscribeSourceDataLoaded`, voir la
  décision Mapbox) : détection refaite sur le résultat de chaque demande de tuile, avec un filet de sécurité ;
- **n° 42 : tout réussi, `v0.9.42` publiée.** Sur le fond satellite (47 refus notés par l'appli), elle a
  conclu 2,55 s après le quatrième (« refusée sans qu'aucune de ses tuiles n'arrive » : c'est la voie rapide,
  le filet de sécurité n'a pas eu à servir), affiché « Mapbox n'envoie pas cette carte… » et rouvert son plan,
  mention des sources comprise. Le journal confirme ce sur quoi repose la preuve d'arrivée :
  les demandes de tuile abouties sont bien annoncées, et leur adresse a la forme attendue (« les tuiles
  « mapbox.mapbox-streets-v8,mapbox.mapbox-terrain-v2,mapbox.mapbox-bathymetry-v2 » arrivent » pour la carte de
  plein air, à l'affichage comme à la réouverture de l'appli sur ce fond). Aucun jeton dans le journal publié.
Contrôlé sur les fichiers de la 0.9.42 après téléchargement : certificat habituel pour l'APK (19,4 Mo, arm64) et
l'AAB (51 Mo, trois architectures), pages de 16 Ko, jeton Mapbox présent dans les deux, autorisations et
exigences identiques à celles de la 0.8.36, pas de `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dans la version Play,
profils d'itinéraire à leur place dans l'AAB. Le fond satellite n'y est pas (variable `MAPBOX_SATELLITE` absente).
Trois émulateurs ont affiché une carte Mapbox (n° 39, 41 et 42) : autant d'appareils comptés ce mois-ci sur les
100 du compte d'essai.
Total des tests : 524 (208 `core`, 13 `routing`, 303 `app`). Jamais vu : le thème sombre de Mapbox (`dark-v11`),
la fenêtre du bouton ⓘ, des images satellite réellement affichées, et tout ce qui se passe sur un vrai téléphone.
Questions laissées à l'auteur : faire confirmer par Mapbox le § 1.2.2 (appli de vélo et « vehicle usage ») ;
garder ou non le plan de VeloGo comme fond de départ ; ajouter ou non un moyen de paiement à son compte Mapbox
(il ouvrirait les images satellite et lèverait la limite de 100 appareils par mois).

Mise à jour du 27/11/2026, jalon 8 (`v0.8.36`, fabrication n° 36, publiée ; la n° 35, identique à l'ombrage du
relief près, avait été envoyée sans publication pour regarder les captures d'abord) : sur l'émulateur Android 15, les deux nouveaux styles s'affichent sans une erreur du moteur de
carte dans le journal (plan en ligne avec le relief de Mapterhorn, carte hors ligne, détail d'une sortie, affiche) ;
le bandeau de guidage a dit « 100 m, À gauche · Route du Cimetière » ; la flèche de manœuvre et la position posée
sur le tracé se voient sur les captures du guidage hors ligne. Non vu sur l'émulateur : le thème sombre de la carte
(jugé seulement dans l'aperçu du navigateur), la partie parcourue grisée (le scénario ne suit pas l'itinéraire
assez longtemps : vue dans l'aperçu seulement), la voix qui dit le nom des rues. Non mesuré : la fluidité de la
nouvelle carte sur le Galaxy A05s (le plan en ligne a maintenant un ombrage du relief ; l'ancien avait des
bâtiments en volume, que le nouveau n'a pas). À la n° 36, le tracé d'un itinéraire a été trouvé à l'écran en une
seconde au plus aux quatre endroits vérifiés (de 4 500 à 9 000 points bleus). L'APK et le fichier AAB de la 0.8.36
ont été contrôlés après téléchargement : certificat habituel, pages de 16 Ko, styles de carte embarqués, pas de
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dans la version Play. Total des tests : 480 (208 `core`, 13 `routing`, 259
`app`) ; les « 522 » notés auparavant comptaient 64 résultats d'un ancien dossier de fabrication.

Mise à jour du 27/11/2026 (`v0.7.34`, fabrication n° 34) : l'auteur publie l'appli, qui n'est plus présentée
comme personnelle. Conditions des services relues pour une appli publique (toutes le permettent), mentions des
sources complétées et rendues cliquables, avertissement « Sur la route ». Google Maps étudié puis écarté par
l'auteur. Branche de travail fusionnée dans `main`. L'APK et le fichier AAB de la 0.7.34 ont été contrôlés après
téléchargement (certificat habituel, pages de 16 Ko). Non vérifié : l'appui sur la mention de la carte et le
lien de la météo n'ont été vus qu'en images, pas touchés sur l'émulateur.

Mise à jour du 26/11/2026 au soir (`v0.7.32`, fabrication n° 32) : la « version Play » de l'essai sur émulateur
est désormais l'APK que l'outil de Google tire du fichier AAB, et elle y calcule un itinéraire (vérifié deux
fois : n° 32 et n° 33). Sur Google Play, aucune appli publiée ne porte l'identifiant `fr.velogo.app` ni le nom
« VeloGo » (relevé sur le magasin français ; les marques déposées n'ont pas été vérifiées). Correction de
l'attente du Wi-Fi des cartes hors ligne, trouvée grâce à un émulateur sans Wi-Fi. Ce qui a été vu sur
l'émulateur : « En attente du réseau » (Wi-Fi coupé, son réseau mobile ne donnait pas Internet), puis le
téléchargement qui part seul au retour du Wi-Fi. Ce qui ne l'a pas été : l'annonce « En attente du Wi-Fi » elle-même
(il faudrait un réseau mobile qui marche, comme à la n° 30) et le secours `allow_mobile_data` ; les deux ne sont
couverts que par `PackDownloaderTest` et par l'image `cartes_hors_ligne.png`. La fabrication n° 33
(`[sans publication]`, la première à s'en servir) a tout déroulé sans rien publier.
`bundletool` n'a pas pu être lancé à part dans l'environnement de développement (téléchargement de ses
bibliothèques refusé) : la tâche d'AGP `:app:packagePlaySmokeUniversalApk` fait le même travail, hors ligne.

Mise à jour du 26/11/2026 (`v0.7.27`, fabrication n° 27, première version du jalon 7) : le scénario complet a
tourné sur l'émulateur Android 15 avec le nouveau design, sans qu'aucun de ses repères (textes, descriptions) ait
dû changer, ainsi que la première ouverture et la version Play installée par-dessus l'autre. L'APK et le fichier
AAB publiés portent le certificat `CN=VeloGo` habituel. Restent à confirmer par l'auteur : la lisibilité et la
fluidité sur le Galaxy A05s, et tout ce qui se passe dans la Play Console (aucun compte n'existe encore). Le
dossier des captures de la fiche s'appelle `docs/play/ecrans/` parce que `captures/` est ignoré par Git.
La fabrication n° 28 (explication sur la position rendue compacte pour les petits écrans) n'a pas été publiée :
son essai a buté sur le service d'adresses de l'IGN, muet à ce moment-là. La n° 29 (`v0.7.29` : la même, plus la
seconde tentative de recherche d'adresse et le bouton « Réessayer ») a tout réussi et a été publiée ; contrôlé sur
les fichiers téléchargés : certificat habituel pour l'APK et l'AAB, pages de 16 Ko, trois architectures dans
l'AAB, pas de `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dans la version Play. Les images du dépôt (aperçu du README,
captures de la fiche Google Play) sont restées celles de la n° 27 : aucun des écrans qu'elles montrent n'a changé.

Mise à jour du 22/11/2026 (`v0.6.23`, fabrication n° 23) : position approchée en attendant le GPS, pastille à
états et feuille « Signal GPS ». Le scénario « GPS muet » a tourné sur l'émulateur Android 15 ; rien n'a pu être
vérifié sur le Xiaomi où le problème a été vu. Si le GPS n'y répond toujours pas dehors, demander ce qu'affiche
la feuille « Signal GPS » (titre, satellites captés et utilisés) : c'est le seul diagnostic disponible.

Mise à jour du 22/11/2026 (`v0.6.24`, fabrication n° 24) : boucles (« Boucle », « Revenir au départ »), étapes
numérotées, avertissement « repasse par le départ » et « Arrêter au départ ». La boucle a été calculée sur
l'émulateur en mode avion (étape « 1 » dessinée sur la carte). Le trajet « Entraînement 1 » de l'utilisateur
n'a pas pu être relu (il est sur son téléphone) : son explication repose sur ses deux photos et sur le même
itinéraire refait avec les dalles d'Île-de-France ; à confirmer par ce qu'affiche le panneau quand il le rouvre.

## Sources de données et attributions

OpenStreetMap (ODbL) · OpenFreeMap / OpenMapTiles (tuiles du fond « Plan », « © OpenMapTiles » sur la carte) · Mapbox (fonds
« Mapbox » et « Mapbox Satellite », par son kit et le compte de l'auteur ; logo et mentions affichés par le kit) · CyclOSM (serveurs OSM
France : en ligne uniquement, appli gratuite et sans but lucratif, User-Agent identifiant l'appli, trafic modéré,
pas de téléchargement en masse) · IGN Géoplateforme (Plan IGN, photos aériennes,
adresses, altitude ; Licence Ouverte 2.0) · Open-Meteo (CC BY 4.0) · Protomaps (BSD, données OSM) · Mapterhorn
(MNT LiDAR HD et RGE ALTI® de l'IGN, Licence Ouverte 2.0 ; relief des deux cartes) · Noto Sans (OFL) · BRouter (MIT).
Les cartes IGN TOP 25 (SCAN 25) sont interdites aux particuliers : non utilisées.
