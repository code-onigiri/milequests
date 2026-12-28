# milequests

FTB Quests alternative quest mod for Forge 1.20.1 and NeoForge 1.21.1.
Chapters of quests in a dependency tree, with an in-game editor and progress shared by a team.

| Target | Minecraft | Loader | Java |
|---|---|---|---|
| `1.20.1-forge` | 1.20.1 | Forge 47.4.32 | 17 |
| `1.21.1-neoforge` | 1.21.1 | NeoForge 21.1.269 | 21 |

## Playing

Press `J` or run `/milequests open` to open the quest book.

Operators, and the owner of a singleplayer world, get an **Edit** button: left-click a quest
to edit it, drag to move it, and right-click to create, link or delete quests.

- Tasks: item collect or submit, mob kill, dimension, location, statistic, checkbox
- Rewards: item, XP, command, random, choice. Each player claims their own unless the
  reward is set to once per team.

Progress is shared within a team:

```
/milequests team create <name>
/milequests team invite <player>
/milequests team join <name>
/milequests team leave
```

## Quest files

Each chapter is a directory and each quest a TOML file:

```
config/milequests/quests/chapters/<chapter>/chapter.toml
config/milequests/quests/chapters/<chapter>/<quest>.toml
```

Changes made outside the game are picked up while it runs, and `/milequests reload` forces
it. A file that fails to parse keeps its last good version and is reported in the editor.
Progress is kept per world in `<world>/milequests/progress.json`.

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
./gradlew :1.20.1-forge:runClient      # dev client
./gradlew :1.21.1-neoforge:runClient   # dev client
```

Jars are written to `versions/<target>/build/libs/`.

## License

[MIT](LICENSE)

## Adding a target

Copy the closest directory under `versions/` to `versions/<mc>-<loader>/` and edit its
`gradle.properties`, sources and mod metadata. Gradle and CI pick it up automatically.
A loader that ModDevGradle does not support (such as Fabric) also needs its own Gradle
plugin declared in the root `build.gradle`.
