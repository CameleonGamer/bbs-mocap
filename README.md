# BBS Motion Capture Addon

Addon de capture de mouvement pour **BBS CML Edition 2.0-beta-1** (Minecraft 1.21.4, Fabric), basé sur le système d'addon natif de BBS (`bbs-addon` / `bbs-addon-client`).

**Documentation complète (fonctionnement, utilisation, développement) : [docs/WIKI.md](docs/WIKI.md)**

## En bref

- **Device virtuel** simulé (idle / walk / run) + couche d'abstraction `MocapDevice` / `MocapDeviceManager`
- **Forme `mocap_skeleton`** avec rendu 2D dans l'éditeur et rendu 3D dans le monde (lignes + joints)
- **Flux live** : les poses du device animent la forme en cours d'édition
- **Enregistrement** : buffer de frames + sauvegarde/rechargement JSON (`config/bbsmocap/recordings/`)
- **Panel dashboard** : Connect, Start/Stop Stream, Record, Save, Load Last
- Intégrations BBS : keyframe factories (pose, quaternion), clip `mocap_record`, fonction Molang `mocap.smooth(x)`, settings, l10n

## Build

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.11.10-hotspot"
gradle build        # jar dans build/libs/ (Gradle ≥ 9.5 requis, voir WIKI)
gradle runClient    # client de test
```

Le jar BBS local doit être dans `libs/bbs-cml-edition-2.0-beta-1-1.21.4.jar` (référencé par `build.gradle`).

## Utilisation rapide

1. Lancer le jeu → ouvrir le dashboard BBS
2. Créer une forme **Mocap Skeleton** (Forms Editor)
3. Onglet **Motion Capture** → **Connect** → **Start Stream** → la forme s'anime
4. **Record** → **Stop Recording** → **Save** pour exporter la capture

## Prérequis

Minecraft 1.21.4 · Fabric Loader ≥ 0.16.14 · Fabric API 0.112.1+1.21.4 · BBS CML Edition 2.0-beta-1 · Java 21 · Gradle ≥ 9.5

## Licence

MIT
