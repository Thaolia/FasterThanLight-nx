# FasterThanLight NX — guide d'installation

Portage homebrew Nintendo Switch de [Project Wormhole](https://gitlab.com/znixian/xftl), la
réimplémentation libre du moteur de **FTL: Faster Than Light**.
Code source : <https://github.com/Thaolia/FasterThanLight-nx>. English version: `README.md`.

**Aucune donnée du jeu n'est incluse : il vous faut votre propre copie de FTL: Faster Than Light**
(le fichier `ftl.dat` de la version PC/Mac/Linux, quelle que soit la boutique, version 1.6 ou ultérieure). FTL est
© Subset Games ; ce projet n'est ni affilié ni approuvé par eux.

## Prérequis

- Une Nintendo Switch 1 sous firmware modifié (Atmosphère) avec le Homebrew Menu.
- Votre propre `ftl.dat` : `<dossier d'installation de FTL>/data/ftl.dat` sous Windows et Linux
  (Steam : clic droit sur FTL → Gérer → Parcourir les fichiers locaux),
  `FTL.app/Contents/Resources/ftl.dat` sous macOS.

## Installation

1. Décompressez cette archive à la **racine** de la carte SD. Elle crée
   `switch/wormhole/FasterThanLight-nx.nro`.
2. Copiez votre `ftl.dat` dans le même dossier : `sdmc:/switch/wormhole/ftl.dat`.
3. Lancez le jeu en **mode application** : maintenez **R** en lançant n'importe quel jeu depuis le
   menu HOME, puis choisissez *FasterThanLight NX* dans le Homebrew Menu. L'album (mode applet) ne
   laisse pas assez de mémoire au jeu : lancé depuis l'album, il affiche un écran rouge quelques
   secondes puis se ferme.

Mise à jour : remplacez le `.nro` ; sauvegardes et réglages restent dans `sdmc:/switch/wormhole/`.

## Commandes

- Écran tactile : appui = clic gauche, appui long = clic droit, deux doigts = molette.
- Manette : stick gauche = curseur, **A** = clic gauche, **B** = clic droit, **X** = pause (espace),
  **Y** = entrée, croix directionnelle = flèches, **L/R** et stick droit = molette,
  **+** = échap (menu), **−** = tab.
- `sdmc:/switch/wormhole/controls.ini` (écrit au premier lancement, commenté) règle la vitesse du
  curseur, la zone morte et l'action de chaque bouton ; supprimez-le pour revenir aux valeurs par
  défaut.

## Fichiers sur la carte SD

| Chemin sous `sdmc:/switch/wormhole/` | Contenu |
|---|---|
| `ftl.dat` | vos données du jeu (obligatoire) |
| `ProjectWormhole/` | profil, partie en cours, `continue.sav` |
| `ProjectWormhole/mods/` | mods Slipstream `.ftl`, chargés dans l'ordre listé dans `order.txt` |
| `log.txt` | journal de la dernière session : joignez-le à tout rapport de bug |

## Limites connues

- Pauses « LOADING... » au démarrage et aux sauts de balise : la console charge de façon synchrone.
- De courts à-coups peuvent survenir toutes les ~20 s (ramasse-miettes).

## Licence et crédits

GNU GPL v2.0 ou ultérieure (voir `LICENSE`). Moteur : Project Wormhole par Campbell Suter (ZNix) et
ses contributeurs ; port Android : Pocket Wormhole ; port Switch construit avec Clearwing VM,
devkitPro et libnx. Liste complète des composants tiers dans `NOTICE.md` du dépôt source.
