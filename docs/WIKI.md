# Wiki — BBS Motion Capture

> Addon de capture de mouvement pour **BBS CML Edition 2.0-beta-1 (Minecraft 1.21.4)**
> basé sur le système d'addon natif (`bbs-addon` / `bbs-addon-client`).

---

## Table des matières

1. [Comment ça fonctionne](#1-comment-ça-fonctionne)
   - [Architecture](#architecture)
   - [Flux de données](#flux-de-données)
   - [Composants](#composants)
2. [Installation](#2-installation)
   - [Prérequis](#prérequis)
   - [Compiler](#compiler)
   - [Installer le mod](#installer-le-mod)
3. [Utilisation dans le jeu](#3-utilisation-dans-le-jeu)
   - [Ouvrir le dashboard](#ouvrir-le-dashboard)
   - [Le panel Motion Capture](#le-panel-motion-capture)
   - [Visualiser une capture (forme mocap_skeleton)](#visualiser-une-capture)
   - [Enregistrer et sauvegarder](#enregistrer-et-sauvegarder)
   - [Scénario complet pas à pas](#scénario-complet-pas-à-pas)
4. [Format des fichiers de capture](#4-format-des-fichiers-de-capture)
5. [Développement](#5-développement)
   - [Structure du projet](#structure-du-projet)
   - [L'API BBS utilisée](#lapi-bbs-utilisée)
   - [Ajouter un nouveau device](#ajouter-un-nouveau-device)
   - [Localisation](#localisation)
6. [Dépannage / FAQ](#6-dépannage--faq)
7. [État actuel et feuille de route](#7-état-actuel-et-feuille-de-route)

---

## 1. Comment ça fonctionne

### Architecture

L'addon est découpé en **deux côtés**, comme tous les addons BBS :

| Côté | Classe | Rôle |
|---|---|---|
| Common (serveur + client) | `com.bbsmocap.common.BBSMocapAddon` | Enregistre les formes, clips, keyframes, fonctions Molang, settings et source packs |
| Client uniquement | `com.bbsmocap.client.BBSMocapClientAddon` | Enregistre le panel du dashboard, le renderer, et le flux de données live |

Le **cœur de la capture** est la couche *devices* (`com.bbsmocap.common.devices`) :

```
MocapDevice (abstraction d'un capteur)
  ├── VirtualMocapDevice  → device de test/démo (génère des cycles idle/walk/run)
  └── (futur) USB/Network/Webcam devices

MocapDeviceManager (singleton)
  ├── registerDevice / connectDevice / disconnectDevice
  ├── pollAllDevices()   → interroge chaque device en streaming
  └── DeviceListener     → événements (onDeviceConnected, onDataReceived, ...)
```

Chaque device produit des **poses** (`MocapPose`) : un squelette hiérarchique de **bones** (`MocapBone`), chacun avec position `Vector3f`, rotation `Quaternionf` et scale `Vector3f`.

### Flux de données

```
VirtualMocapDevice.pollData()
        │  (60 Hz, cycles idle/walk/run)
        ▼
MocapDeviceManager.pollAllDevices()   ← appelé par UIMocapPanel.update() (tick du dashboard)
        │
        ▼  (événement onDataReceived)
MocapRecorder ─────────────┐         │
(accumule les frames)      │         ▼
        │                  │   BBSMocapClientAddon (DeviceListener)
        ▼                  │         │
Fichier JSON (save/load)   │         ▼
                           │   FormUtilsClient.getCurrentForm()
                           │   └─ si MocapSkeletonForm → form.updateFromDevice(pose)
                           │               │  (lissage optionnel via smoothingFactor)
                           ▼               ▼
                    MocapSkeletonRenderer
                    ├── renderInUI()  → diagramme 2D dans l'éditeur de forme
                    └── render3D()    → lignes (os) + boîtes (joints) dans le monde
```

### Composants

| Composant | Description |
|---|---|
| `MocapPose` / `MocapBone` | Données squelettiques (position, rotation quaternion, scale, hiérarchie parent/enfant), sérialisables en JSON |
| `MocapSkeletonForm` | Forme BBS personnalisée (`Link.bbs("mocap_skeleton")`). Stocke la pose courante + options (lissage, affichage os/joints, épaisseur, taille des joints) |
| `MocapPoseKeyframeFactory` | Factory de keyframes pour interpoler des poses complètes (utilisée par le système de timeline BBS) |
| `QuaternionKeyframeFactory` | Factory de keyframes pour les rotations quaternion (SLERP) |
| `MocapRecordClip` | Clip timeline marqueur de session de capture (sous-classe de `Clip`) |
| `MocapSmoothFunction` | Fonction Molang `mocap.smooth(x)` — smoothstep 0..1 pour adoucir les transitions |
| `MocapRecorder` | Enregistre les poses reçues en mémoire, avec **sauvegarde/rechargement JSON** |
| `UIMocapPanel` | Panel du dashboard : Connect, Start/Stop Stream, Record, Save, Load Last |
| `MocapSkeletonRenderer` | Rendu du squelette (2D dans l'éditeur, 3D dans le monde) |

---

## 2. Installation

### Prérequis

- **Minecraft 1.21.4** (Fabric)
- **Fabric Loader ≥ 0.16.14**
- **Fabric API 0.112.1+1.21.4**
- **BBS CML Edition 2.0-beta-1-1.21.4** (jar dans `libs/` au build)
- **Java 21** (JDK Temurin/Eclipse Adoptium recommandé)

> Le jar BBS étant compilé avec Loom 1.17.13, le build exige **Gradle ≥ 9.5.0**.

### Compiler

```powershell
# Depuis la racine du projet
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.11.10-hotspot"
gradle build
```

Le jar final est dans `build/libs/bbsmocap-1.0.0.jar`.

### Installer le mod

1. Copier `bbsmocap-1.0.0.jar` dans le dossier `mods/` de votre instance
2. Y placer aussi BBS CML Edition (s'il n'y est pas déjà) et Fabric API
3. Lancer le jeu avec Fabric

> En développement, `gradle runClient` lance directement une instance de test.

---

## 3. Utilisation dans le jeu

### Ouvrir le dashboard

Le dashboard BBS s'ouvre avec la keybind **« dashboard »** de BBS (configurable dans `config/bbs/keybinds.json`). L'onglet ajouté par l'addon s'appelle **Motion Capture** (icône code `CODE`).

### Le panel Motion Capture

| Bouton | Effet |
|---|---|
| **Connect** | Crée et connecte le device virtuel (squelette humanoïde simulé) |
| **Start Stream / Stop Stream** | Lance/arrête l'interrogation du device à chaque tick du dashboard. Active aussi la forme courante (si c'est un `mocap_skeleton`) : `connected` + `recordingMode` |
| **Record / Stop Recording** | Démarre/arrête l'accumulation des frames dans le buffer du `MocapRecorder` (démarre le stream automatiquement si besoin) |
| **Save** | Écrit le buffer dans `config/bbsmocap/recordings/recording_<timestamp>.json` |
| **Load Last** | Recharge le fichier `.json` le plus récent du dossier de captures |

Le label **Frames: N** affiche le nombre de frames actuellement en mémoire. Le label de statut affiche l'état de la connexion et confirme les sauvegardes/chargements.

### Visualiser une capture

1. Ouvrir le **Forms Editor** du dashboard BBS
2. Créer une forme **« Mocap Skeleton »** (type `mocap_skeleton`, enregistré par l'addon)
3. Dans le panel **Motion Capture**, cliquer **Connect** puis **Start Stream**
4. Le squelette s'anime **en direct** dans la prévisualisation de l'éditeur (diagramme 2D) et dans le monde (lignes + joints 3D)
5. Les options de la forme permettent d'ajuster le rendu : `showBones`, `showJoints`, `boneThickness`, `jointSize`, et le lissage (`enableSmoothing`, `smoothingFactor`)

> Les mouvements simulés par le device virtuel : **idle** (respiration, tête qui tourne), **walk** (bras et jambes balancés), **run** (amplitude plus grande + inclinaison). La vitesse et le type de mouvement se règlent dans la config du device (`DeviceConfig`, clés `motion_type` / `walk_speed`).

### Enregistrer et sauvegarder

1. Connecter le device, démarrer le stream
2. Cliquer **Record** → les frames s'accumulent (le compteur monte)
3. Cliquer **Stop Recording**
4. Cliquer **Save** → fichier JSON écrit dans `config/bbsmocap/recordings/`
5. **Load Last** pour recharger la dernière capture en mémoire

### Scénario complet pas à pas

```
1. Lancer le jeu (Fabric + BBS + addon)
2. Ouvrir le dashboard BBS
3. Onglet "Forms" → créer une forme "Mocap Skeleton"
4. Onglet "Motion Capture" (notre panel)
5. Connect
6. Start Stream        → la forme s'anime en live
7. Record              → capture quelques secondes
8. Stop Recording
9. Save                → config/bbsmocap/recordings/recording_XXX.json
10. (plus tard) Load Last → la capture revient en mémoire
```

---

## 4. Format des fichiers de capture

Les captures sont des JSON « BBS » produits par `DataStringifier` (mode `jsonLike`). Structure :

```json
{
  "Version": 1,
  "Frames": [
    {
      "Timestamp": 1737123456789,
      "RootBone": "root",
      "Bones": [
        {
          "Name": "left_thigh",
          "Position": { "X": -0.2, "Y": -0.1, "Z": 0.0 },
          "Rotation": { "X": 0.0, "Y": 0.0, "Z": 0.45, "W": 0.89 },
          "Scale":    { "X": 1.0, "Y": 1.0, "Z": 1.0 },
          "Parent": "left_hip"
        }
      ]
    }
  ]
}
```

| Champ | Type | Description |
|---|---|---|
| `Version` | int | Version du format (actuellement 1) |
| `Timestamp` | long | Horodatage en ms |
| `RootBone` | string | Nom du bone racine |
| `Name` | string | Nom du bone |
| `Position` | map | Position locale X/Y/Z (relative au parent) |
| `Rotation` | map | Rotation locale en quaternion (X/Y/Z/W) |
| `Scale` | map | Échelle locale |
| `Parent` | string | Nom du bone parent (absent pour la racine) |

---

## 5. Développement

### Structure du projet

```
src/main/
├── java/com/bbsmocap/
│   ├── common/
│   │   ├── BBSMocapAddon.java          # Entrypoint addon (common)
│   │   ├── data/                       # MocapPose, MocapBone
│   │   ├── devices/                    # MocapDevice, DeviceConfig, MocapDeviceManager, VirtualMocapDevice
│   │   ├── forms/                      # MocapSkeletonForm
│   │   ├── keyframes/                  # MocapPoseKeyframeFactory, QuaternionKeyframeFactory
│   │   ├── clips/                      # MocapRecordClip
│   │   ├── math/                       # MocapSmoothFunction (Molang)
│   │   └── recording/                  # MocapRecorder (buffer + save/load)
│   └── client/
│       ├── BBSMocapClientAddon.java    # Entrypoint addon (client)
│       ├── render/                     # MocapSkeletonRenderer
│       └── ui/panels/                  # UIMocapPanel
└── resources/
    ├── fabric.mod.json                 # entrypoints bbs-addon / bbs-addon-client
    └── assets/bbsmocap/
        ├── icon.png                    # icône de l'addon
        └── l10n/en_US.json             # localisation
```

### L'API BBS utilisée

Toutes les classes BBS sont sous le package racine **`mchorse.bbs_mod.*`** (et **non** `mchorse.bbs.*`).

| Système | API |
|---|---|
| Entrypoint | `extends BBSAddon` / `BBSClientAddon`, méthodes `protected void registerXxx(RegisterXxxEvent)` |
| Formes | `Form` (hérite de `ValueGroup`, ajout via `.add(value)`), enregistrement via `event.getForms().register(Link.bbs("nom"), Classe, null)` |
| Renderers | `FormRenderer<T>` : `renderInUI(UIContext, x, y, w, h)` + `render3D(FormRenderingContext)` ; enregistrement via `event.registerRenderer(Classe, IFormRendererFactory)` |
| Keyframes | `IKeyframeFactory<T>` : `fromData(BaseType)`, `toData(T)`, `createEmpty()`, `copy(T)`, `interpolate(...)` |
| Clips | `Clip` (hérite de `ValueGroup`, méthode abstraite `create()`), enregistrement via `event.getFactory().register(Link.bbs("nom"), Classe, ClipFactoryData)` |
| Molang | `Function` / `NNFunction` (constructeur `(MathBuilder, IExpression[], String)`), enregistrement via `event.register("nom", Classe)` |
| Settings | `event.register(Icon, "id", Consumer<SettingsBuilder>)` avec `builder.getInt/getFloat/getBoolean/getString(...)` |
| Source packs | `event.provider.register(new InternalAssetsSourcePack("bbsmocap", "assets/bbsmocap", getClass()))` |
| Dashboard | `event.dashboard.getPanels().registerPanel(UIDashboardPanel, IKey, Icon)` |
| Données | `MapType` (`putInt/getInt/putFloat/putString/...`), `ListType` (itérable), `DataStringifier.jsonLike()` → JSON, `DataParser.parse(String)` |
| Localisation | `L10n.lang("clef")` → `IKey` ; formatage via `.format(args)` |

### Ajouter un nouveau device

1. Étendre `MocapDevice` et implémenter `connect()`, `disconnect()`, `pollData()` (retourne une `MocapPose` ou `null`), `calibrate()`, `getConfig()`
2. Enregistrer l'instance via `MocapDeviceManager.getInstance().registerDevice(device)`
3. Le panel et le flux live fonctionnent sans autre changement

Exemple de skeleton reçu par frame : `MocapPose.createHumanoidSkeleton()` (21 bones : root, spine, chest, neck, head, épaules/bras/avant-bras/mains, hanches/cuisses/tibias/pieds).

### Localisation

- Fichier : `src/main/resources/assets/bbsmocap/l10n/en_US.json`
- Clés préfixées `bbsmocap.*`
- Accès dans le code : `L10n.lang("bbsmocap.panel.title")`, formatage : `L10n.lang("bbsmocap.panel.frames").format(nb)`

---

## 6. Dépannage / FAQ

**Le build échoue avec « Mod was built with a newer version of Loom »**
Le jar BBS est compilé avec Loom 1.17.13. Mettre à jour `build.gradle` (fabric-loom `1.17.13`) et utiliser **Gradle ≥ 9.5** (Loom 1.17.x exige Gradle 9.5+).

**Le jeu ne démarre pas / addon non chargé**
Vérifier que `fabric.mod.json` déclare bien les entrypoints `bbs-addon` et `bbs-addon-client`, et que la dépendance `bbs >=2.0-beta-1` est satisfaite (BBS CML Edition présent dans `mods/`).

**Le squelette n'apparaît pas dans le monde**
Le rendu 3D s'exécute uniquement quand la forme `mocap_skeleton` est rendue (dans l'éditeur ou posée dans un film). Vérifier que `showBones`/`showJoints` n'ont pas été désactivés... *NB : ces options pilotent actuellement le rendu UI ; le rendu 3D affiche toujours os + joints.*

**Rien ne s'anime dans l'éditeur**
La forme doit être **connectée et en recording mode** — conditions activées automatiquement par le bouton **Start Stream** du panel. Sans forme ouverte, les poses sont quand même accumulées par le recorder si Record est actif.

**Où sont les fichiers de capture ?**
`config/bbsmocap/recordings/recording_*.json` (dossier `config` de l'instance Minecraft).

---

## 7. État actuel et feuille de route

### Fonctionnel
- Device virtuel (idle/walk/run) + manager de devices
- Forme `mocap_skeleton` + renderer 2D (éditeur) et 3D (monde)
- Flux live vers la forme éditée (avec lissage)
- Enregistrement en mémoire + sauvegarde/rechargement JSON
- Panel dashboard complet (connect, stream, record, save, load)
- Keyframe factories (pose + quaternion), clip `mocap_record`, fonction Molang `mocap.smooth`
- Settings globaux (enabled, smoothing, buffer_size), source pack interne, icône, localisation en_US

### À venir (idées)
- Lecture d'une capture enregistrée sur une forme (replay du buffer)
- Écriture des frames dans le timeline BBS via un clip `mocap_record`
- Vrais devices (série, réseau, MediaPipe/webcam)
- Éditeur de squelette (gizmos) et remapping de bones
