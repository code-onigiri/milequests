# milequests

FTB Quests alternative quest mod for Forge 1.20.1 and NeoForge 1.21.1.
This is currently an empty project skeleton with no quest features.

| Target | Minecraft | Loader | Java |
|---|---|---|---|
| `1.20.1-forge` | 1.20.1 | Forge 47.4.32 | 17 |
| `1.21.1-neoforge` | 1.21.1 | NeoForge 21.1.269 | 21 |

## Layout

```
common/                 Java and resources compiled into every target
versions/<mc>-<loader>/ loader entry point, mod metadata and version properties
gradle/target.gradle    build settings shared by all targets
gradle.properties       mod metadata shared by all targets
```

Both loaders use Mojang's official names, so code in `common/` may use Minecraft classes
as long as they are the same in every target. Loader APIs belong in `versions/`.

## Building

Run Gradle with JDK 21. Target JDKs are detected, or downloaded if missing.

```bash
./gradlew build                        # all targets
./gradlew :1.20.1-forge:build          # one target
./gradlew :1.21.1-neoforge:runClient   # dev client
```

Jars are written to `versions/<target>/build/libs/`.

## Adding a target

Copy the closest directory under `versions/` to `versions/<mc>-<loader>/` and edit its
`gradle.properties`, sources and mod metadata. Gradle and CI pick it up automatically.
A loader that ModDevGradle does not support (such as Fabric) also needs its own Gradle
plugin declared in the root `build.gradle`.
