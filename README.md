# LumiTimber

LumiTimber is a Paper plugin that detects natural trees and animates the trunk
and canopy falling together. Java players see block displays. Bedrock players
can see the same fall with the optional Geyser-Spigot extension and pack.

## Build and install

Use JDK 25, Gradle and Python 3. The plugin declares Paper API 26.1.2 and builds
against 26.3-rc-3. Tree materials depend on the server version.

```sh
gradle clean check build
```

- **Paper only** — Copy `target/LumiTimber-1.0.0.jar` into `plugins/`.
- **Paper with Geyser-Spigot** — Stop the server and extract
  `target/LumiTimber-Bedrock-0.2.11.zip` at the server root. Remove older
  duplicate JARs and packs. Restart, reconnect and accept the pack.
  See the [Bedrock guide](bedrock-prototype/README.md) for manual paths,
  troubleshooting and optional Node.js render tests.

## First chop

In Survival, use an axe on a natural tree. By default there is a 25% chance
of falling toward the player. Impacts can deal 14 damage and knock down
nearby trees. Review the `danger` settings before testing in a shared area.
For a harmless preview, use `/timber bedrocktest tree oak` in open space.

## Commands

`/lumitimber` is an alias for `/timber`. All players have `lumitimber.chop`
by default. The administrative permissions below default to operators.

| Command | Permission | Effect |
| --- | --- | --- |
| `/timber` or `/timber toggle` | `lumitimber.chop` | Toggle your saved preference. |
| `/timber on` or `/timber off` | `lumitimber.chop` | Set your preference explicitly. |
| `/timber status` | `lumitimber.chop` | Check your preference, world, stance, tool rules and cooldown. |
| `/timber inspect` | `lumitimber.inspect` | Aim at a log within six blocks to check detection, tool cost and display capacity. Protection checks run during a real chop. |
| `/timber reload check` | `lumitimber.reload` | Validate the file on disk without applying it. |
| `/timber reload` | `lumitimber.reload` | Apply valid settings or keep the last working ones. |
| `/timber bedrockstatus` | `lumitimber.bedrocktest` | Check bridge, session and pack registration. |
| `/timber bedrocktest tree oak swamp` | `lumitimber.bedrocktest` | Preview a fall with swamp RGB `#6A7039` on Bedrock. Java keeps its local biome. |
| `/timber bedrocktinttest compare here forest desert` | `lumitimber.bedrocktest` | Compare oak colors on Bedrock. Use `/timber bedrocktinttest clear` to remove your samples. |

## Configuration

Edit `plugins/LumiTimber/config.yml` using the [bundled defaults](src/main/resources/config.yml).
Use unquoted booleans, numeric limits and YAML lists such as
`disabled-worlds: [lobby, spawn]`. Run `/timber reload check` before applying changes.

- Shared log types use the first matching tree definition in configuration order.
  Player-placed blocks and persistent leaves are excluded from detection.
- Mangrove harvests collect hanging propagules and leave rooted saplings alone.
  Waterlogged blocks leave their water behind when felled.
- Where branches touch another trunk, detection follows vertical logs down to
  the cut or to a block in `replant.soil`, even when replanting is off. Trunks
  with separate supports stay standing. Connected bases, including 2×2 trunks,
  still count together toward `detection.max-logs`.
- A cancelled protection check stops the harvest. Only direct cuts that remove
  logs charge the tool and start a cooldown. The `lumitimber.bypass.cooldown`
  permission skips the cooldown.
- If the animation budget is full, drops are delivered immediately. The
  limit includes blocks whose displays are still spawning. Bedrock rendering
  adds a carrier per supported block. If a wide tree's stump chunk unloads,
  drops can still land at the hinge when its chunk remains loaded.
- Replanting consumes matching drops unless `replant.always` is enabled.
  Use `replant.match-square-trunks` to replant an intact two-by-two base.
  If a site becomes unavailable during planting, the saplings already planted
  keep their break protection and unused drops go to the player or the ground.
