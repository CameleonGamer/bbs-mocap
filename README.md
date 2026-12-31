# BBS Motion Capture Addon

Addon de capture de mouvement 3D temps réel pour **BBS CML Edition 2.0-beta-1** (Minecraft 1.21.4, Fabric), basé sur le système d'addon natif (`bbs-addon` / `bbs-addon-client`).

## Fonctionnalités

- **Sources de capture** :
  - **Kinect Xbox 360** (`bbs_freenect.dll` : Kinect SDK v1.8 `Kinect10.dll` ou `libfreenect`), flux RGB + profondeur, contrôle moteur pitch asynchrone et prévisualisation double caméra.
  - **Webcam USB / UVC** et **autres périphériques USB**.
  - **Smartphone LAN** (serveur HTTPS local + QR code, réglages caméra à distance).
  - **Fichier vidéo** (`.mp4` / `.mkv`, lecture, boucle, vitesse ; sous Linux, avec le FFmpeg configuré dans BBS).
  - **Périphérique virtuel** (`idle` / `walk` / `run`) pour les tests.
- **Vision 3D & IA** :
  - **BlazePose 3D ONNX** (`Lite`, `Full`, `Heavy`, téléchargés automatiquement à la demande).
  - Pont optionnel **NVIDIA Maxine AR** (`bbs_nvar.dll`) si le SDK NVIDIA est installé localement.
  - Capture d'environnement par session, **détection du sol 3D** (RANSAC sur profondeur Kinect + fallback monoculaire), stabilisation et filtrage adaptatif **One-Euro** (coordonnées + quaternions).
- **Retargeting universel & Anti-sol** :
  - Compatible **BOBJ Emoticons**, modèles **Cubic** (`.bbs.json`) et **`MobForm` Vanilla** (Villageois, quadrupèdes, etc.).
  - Clamp cinématique au sol (`BOBJ`, `Cubic`, `MobForm`, `worldRootMotion` Replay et interpolation entre keyframes).
- **Enregistrement, Édition & BBS Movie Editor** :
  - Enregistrement `.mocap.json` (format v2), découpe / suppression / vitesse / miroir / lissage, export **BVH**.
  - Intégration directe dans le Movie Editor BBS (injection `pose` ou pistes par os `pose:<bone>`, option `worldRootMotion`, `keyStep`).
  - Interfaces **Mocap Setup**, **Mocap Config** et **Actor Config** avec thème bureau sombre (`MocapUiTheme`), traductions **FR / EN**.

## Build

Le jar BBS local doit être placé dans `libs/bbs-cml-edition-2.0-beta-1-1.21.4.jar`.

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.11.10-hotspot"

# JAR autonome multi-plateforme (embarque OpenCV, OpenBLAS, JavaCPP et ONNX Runtime via Jar-in-Jar)
gradle build

# Variante plus légère pour Windows uniquement
gradle build -PtargetPlatform=windows-x86_64

# Lancer un client de test (ou double-cliquer sur run-client.bat)
gradle runClient
```

Le JAR généré se trouve dans `build/libs/bbsmocap-1.0.0.jar`.

## Natives Kinect / NVIDIA

- **Windows** : `bbs_freenect.dll` et `bbs_nvar.dll` sont déjà inclus dans `src/main/resources/assets/bbsmocap/natives/windows/`. Voir aussi [docs/KINECT_SETUP.md](docs/KINECT_SETUP.md).
- **Linux / macOS** : les scripts de compilation sont fournis dans `src/native/linux/build.sh` et `src/native/macos/build.sh` (les binaires `.so` / `.dylib` doivent être compilés sur l'OS cible).

## Prérequis

Minecraft 1.21.4 · Fabric Loader ≥ 0.16.14 · Fabric API 0.112.1+1.21.4 · BBS CML Edition 2.0-beta-1 · Java 21 · Gradle ≥ 9.5

## Licence

MIT
