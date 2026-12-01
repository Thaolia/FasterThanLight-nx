# FasterThanLight NX — FTL: Faster Than Light en homebrew Nintendo Switch

<img src="switch/icon.jpg" alt="Icône de FasterThanLight NX" width="128" align="right">


Portage homebrew (NRO) pour Nintendo Switch 1 de [Project Wormhole](https://gitlab.com/znixian/xftl),
la réimplémentation « clean-room » du moteur de **FTL: Faster Than Light** par Campbell Suter (ZNix)
et ses contributeurs, à partir du port Android [Pocket Wormhole](https://github.com/adamkulik/pocket-wormhole).
Le moteur charge tous les assets du jeu depuis votre propre `ftl.dat`.

**Aucun asset de FTL n'est inclus. Vous devez posséder le jeu.** FTL: Faster Than Light est © Subset
Games ; ce projet n'est ni affilié ni approuvé par eux.

English version: [README.md](README.md).

## Téléchargement

Chaque push sur `main` compile le NRO sur GitHub Actions (workflow « Build NRO », artefact
`FasterThanLight-nx-<version>`) ; les versions taguées sont jointes à la page
[Releases](../../releases). Le zip contient `switch/wormhole/FasterThanLight-nx.nro` et un court
guide d'installation (`README.md` en anglais, `LISEZMOI.md` en français) : décompressez-le à la
racine de la carte SD, copiez votre propre `ftl.dat` à côté du NRO et lancez-le en mode application
(voir [Sur la Switch](#sur-la-switch)). Le nom de code interne du projet est *Wormhole NX*.

## État d'avancement

| Phase | État |
|---|---|
| 0. Chaîne d'outils (devkitA64, libnx, mesa, openal-soft, libffi, Clearwing) | fait |
| 1. « Hello Switch » : Kotlin → Clearwing VM → C++ → NRO, contexte GL 4.3 core, tactile/manette, E/S sdmc | fait |
| 2. Moteur extrait dans un module JVM pur `engine/` | fait |
| 3. Trous du runtime (`java.nio.file`, `RandomAccessFile`, parseur SAX…) + transpilation complète sur desktop | fait : un script sur le build desktop atteint le hangar, lance une partie et combat un pirate (voir docs/TESTPLAN.md) |
| 4. Couche plateforme Switch (EGL/GL, OpenAL, tactile + curseur manette, swkbd, romfs) | **tourne sur une vraie Switch 1 (Atmosphère, mode application) : menu à 60 fps, hangar à 53–58 fps, 39 à 48 fps en vol depuis les atlas de textures et le flux de rendu unique (20 à 25 avant), curseur manette et Save + Quit confirmés ; restent un GC de ~120 ms toutes les ~20 s et des chargements d'une demi-seconde aux sauts, suivis avec la ligne `perf:` de `log.txt`** |
| 5. Jouabilité complète, mods, export/import `continue.sav` | Save + Quit / CONTINUE confirmés sur la Switch ; chargement des mods (`order.txt`, `.ftl`) couvert par un test JVM ; parcours complet sur Switch, un mod sur la console, mode dock, veille/réveil et `continue.sav` relu par FTL PC restent à vérifier |

## Comment ça marche

Le moteur est en Kotlin/JVM et la Switch n'a pas de JVM : le bytecode est transpilé en C++ par
[Clearwing VM](https://github.com/SwitchGDX/clearwing-vm) (la « VM » derrière SwitchGDX) puis compilé
avec devkitA64. Le pipeline est piloté par Gradle depuis le module `switch/` :

```
Sources Kotlin/Java ──► classes JVM ──► ProGuard (shrink seulement) ──► transpileur Clearwing ──► C++20
        ──► CMake (Switch.cmake devkitPro | SDL2 hôte) ──► FasterThanLight-nx.nro | ./WormholeNX
```

Détails dans [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) ; les API JDK absentes du runtime Clearwing
sont listées dans [docs/RUNTIME_GAPS.md](docs/RUNTIME_GAPS.md).

## Compilation

Prérequis (Linux / WSL2) :

- JDK 17 (`gradle.properties` fixe `org.gradle.java.home` ; adaptez le chemin à votre machine)
- devkitPro pacman avec `switch-dev switch-mesa switch-libdrm_nouveau switch-glad switch-openal-soft
  switch-sdl2 switch-zlib switch-zziplib dkp-toolchain-vars`, `DEVKITPRO=/opt/devkitpro`
  (openal-soft est bâti avec son backend SDL2, donc SDL2 est aussi lié sur la Switch)
- libffi cross-compilée pour la Switch dans `$DEVKITPRO/portlibs/switch` (voir docs/ARCHITECTURE.md)
- hôte : cmake ≥ 3.22, ninja, rsync, paquets de développement SDL2, zziplib, libffi (cible desktop)
- optionnel : `ccache` ; s'il est dans le `PATH`, le build Gradle le passe à CMake comme lanceur de
  compilation pour l'hôte et pour le compilateur Switch (sinon un changement de header ou de flag
  recompile les ~2400 fichiers générés)
- `-Pwormhole.runtimeChecks=false` compile sans les vérifications null / cast / bornes ni les
  numéros de ligne de Clearwing (plus rapide ; un déréférencement null Java plante alors au lieu
  de lever une exception)
- `wormhole.buildRoot` (par défaut `~/build/FTL_switch` ; à régler avec `-P` ou dans
  `~/.gradle/gradle.properties`) : emplacement du projet C++ transpilé et des builds CMake. À garder
  sur un système de fichiers local rapide (pas `/mnt/c` sous WSL2).

```
./gradlew :switch:nro          # shrink + transpile + CMake → <buildRoot>/WormholeNX/build-switch/FasterThanLight-nx.nro
./gradlew :switch:packageNro   # NRO + guides d'installation zippés → <buildRoot>/release/FasterThanLight-nx-<version>.zip
./gradlew :switch:runDesktop   # même C++ compilé pour l'hôte avec SDL2, puis lancé
./gradlew :switch:deploy       # nxlink --server vers une Switch sur le NetLoader du Homebrew Menu
./gradlew :switch:ryujinx      # lance le NRO dans Ryujinx (ryujinxPath dans local.properties)
./gradlew :engine:test         # tests JVM contre le ftl.dat Steam (variable FTL_DAT pour le remplacer)
```

Le binaire desktop (`<buildRoot>/WormholeNX/build-desktop/WormholeNX`) lit `ftl.dat` dans
`sdmc/switch/wormhole/` à côté de lui (ou le chemin de `ProjectWormhole/ftl-path.txt`) ;
`WORMHOLE_DUMP_DIR=<dossier>` enregistre quelques images rendues en PPM pour vérifier sans écran, et
`WORMHOLE_SCRIPT=<fichier>` rejoue des clics et des touches minutés (voir docs/ARCHITECTURE.md).

`.github/workflows/build-nro.yml` exécute `:switch:test` et `:switch:packageNro` dans le conteneur
`devkitpro/devkita64` (libffi y est cross-compilée avec la recette de docs/ARCHITECTURE.md et mise en
cache) ; pousser un tag `nx-v*` (ex. `nx-v0.1.0` ; les tags `v*` sont ceux des releases Android upstream) publie le zip en release GitHub. Les tests du moteur et de l10n ont
besoin d'un `ftl.dat` Steam et ne tournent donc qu'en local.

Le port Android d'origine reste dans `app/` (activable avec `-PincludeAndroid=true`, nécessite un
SDK Android) ; son README est dans [docs/ANDROID_README.md](docs/ANDROID_README.md).

## Sur la Switch

Lancez le NRO en **mode application** (title override : maintenir R au lancement d'un jeu) — le
mode applet (album) ne laisse pas assez de mémoire au moteur. Copiez `ftl.dat` dans
`sdmc:/switch/wormhole/ftl.dat`. Sauvegardes, mods et journaux vivent sous `sdmc:/switch/wormhole/` :
`log.txt`, `ProjectWormhole/` (profil, `run-save.xml`, et le `continue.sav` au format vanilla écrit
à chaque Save + Quit et à chaque saut de secteur) et `ProjectWormhole/mods/`. Les mods sont des
fichiers Slipstream `.ftl` (ou des dossiers décompressés) déposés là et listés un par ligne dans
`ProjectWormhole/mods/order.txt` ; sans ce fichier, aucun mod n'est chargé.

Une étiquette « LOADING... » s'affiche pendant le démarrage, l'entrée dans le hangar, le début ou
la reprise d'une partie et les sauts de balise : la console charge tout de façon synchrone, ce
sont des pauses. Le coin supérieur droit affiche le niveau de batterie (`+` en charge, en rouge
à 15 % et moins) et les FPS.

Commandes : tactile comme sur Android (tap, appui long = clic droit, deux doigts = molette) ;
le stick gauche déplace un curseur dessiné avec le pointeur de FTL, A = clic gauche, B = clic
droit, X = espace (pause), Y = entrée, croix = flèches, L/R et stick droit = molette, Plus =
échap, Moins = tab. Le curseur apparaît après une action manette et disparaît au toucher.
`sdmc:/switch/wormhole/controls.ini` règle la vitesse du curseur, la zone morte et la courbe de
réponse du stick gauche, la molette au stick droit, et l'action de chaque bouton (clics, molette ou
n'importe quelle touche, donc les raccourcis de FTL sur les boutons libres) ; le jeu écrit au premier
lancement un exemple commenté avec les valeurs par défaut, et supprimer le fichier les rétablit.
`log.txt` reçoit une ligne `perf:` toutes les 5 s (fps, pire image, passages et durée du GC,
tas) et une ligne `perf: slow frame` pour toute image de 80 ms ou plus, avec ce qu'elle a
chargé ; joignez-les à tout signalement de lenteur. Un plantage ajoute des lignes `crash:`
(adresse, piles native et Java), et les lignes `exit:` montrent jusqu'où une fermeture est
allée : envoyez le fichier entier.

Ryujinx : sa carte SD virtuelle est `%AppData%\Ryujinx\sdcard`, même disposition donc dans
`sdcard\switch\wormhole\ftl.dat` ; ouvrez le NRO par Fichier → Charger une application, ou
placez-le à côté de `ftl.dat` et lancez-le depuis le Homebrew Menu. Renseignez `ryujinxPath` dans
`local.properties` pour `./gradlew :switch:ryujinx`.

## Traductions

Le texte du jeu n'existe qu'en anglais : le moteur ne lit aucun fichier de langue. `:l10n` transforme
une traduction communautaire (un `.ftl` Slipstream, par exemple en français) en un
`translate_<langue>.ftl` propre pour les dialogues d'événements et les infobulles, à installer comme
n'importe quel mod (en **première** ligne de `order.txt`) :

```
./gradlew :l10n:buildTranslation -Plang=fr -Psource=l10n/sources/<traduction>.ftl -Pdat=<votre ftl.dat>
./gradlew :l10n:verifyTranslation -Plang=fr -Pdat=<votre ftl.dat>
```

Les traductions sont le travail de leurs auteurs : aucune n'est livrée avec ce dépôt, et
`l10n/sources/` est ignoré par git. Voir [docs/L10N.md](docs/L10N.md) (en anglais) pour le périmètre,
les contrôles et les limites.

## Licence

GNU General Public License v2.0 ou (à votre choix) toute version ultérieure, comme Project Wormhole
et Pocket Wormhole. Les composants tiers sont listés dans [NOTICE.md](NOTICE.md).
