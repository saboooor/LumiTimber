# LumiTimber Bedrock trees

Whole-tree rendering for Bedrock clients connected through Geyser-Spigot. The
working oak-log experiment remains available as `/timber bedrocktest`.

## Install

Build with Java 25 and Gradle from the repository root:

```sh
gradle test assemble
```

Replace all three artifacts together:

| Artifact in `target/` | Server destination |
| --- | --- |
| `LumiTimber-1.0.0.jar` | `plugins/` |
| `LumiTimber-Bedrock-Prototype.jar` | `plugins/Geyser-Spigot/extensions/` |
| `LumiTimber-Bedrock-Prototype.mcpack` | `plugins/Geyser-Spigot/packs/` |

Use Geyser-Spigot with API 2.11.0 or later and a Paper version compatible with
this plugin. Restart, reconnect Bedrock clients, and accept the updated pack.
These artifacts retain their prototype filenames to replace previous installs.
The extension and pack version is now **0.2.10**. Remove duplicate older jars.
The 0.2.10 tint-rendering change is pack-only and works with the 0.2.9 jars.
Standalone/proxy Geyser is unsupported because the bridge connects to Paper in
its own JVM. Geyser's entity API is experimental.

Startup should print:

```text
Bedrock tree renderer connected: 60 materials (biome RGB bridge v3).
```

`bedrock.enabled: true` enables carriers when the extension has connected. Set it
to false and reload LumiTimber to disable carriers for subsequent falls. Java
rendering continues to work without the extension.

## Check the installation

Run `/timber bedrockstatus` from the console or with the
`lumitimber.bedrocktest` permission. It reports whether Bedrock rendering is
enabled, the bridge connection, registered materials, active carriers, and
the extension and pack versions. It flags disabled tree animations. Players
also see whether Geyser recognizes their session. A failed lookup leaves
the other checks available. The command does not spawn entities.

A missing or mismatched pack means Geyser did not register exactly one
LumiTimber pack matching the extension version. Check the pack directory,
remove older copies, and restart. If version reporting is unavailable, the
extension may predate this command. A match confirms server registration
only. Reconnect and accept the pack to test it on the client.

## Try a tree

Chop a natural oak tree with an axe. Java viewers should see block displays and
Bedrock viewers should see textured custom entities following the same fall.
Carriers are hidden from Java viewers and shown only to Bedrock connections.
Ordinary armor stands are unaffected. The server continues to own drops,
damage, terrain impact, bounce, domino effects, and replanting.

Check these with both clients:

- Trees falling north, south, east, west, and diagonally: position, hinge, rotation.
- Logs with X/Y/Z axes, stripped logs, bark-only wood, and different leaf types.
- Oak leaves in plains, forest, swamp, and desert: keep their source biome color
  throughout the fall. Also check a tree crossing a biome boundary and a viewer
  entering range mid-animation. Spruce/birch keep their species colors; cherry
  and other already-colored textures keep their original colors.
- Terrain collisions and bounce; animation-disabled and active-block-limit fallbacks.
- Multiple viewers, including someone entering view during an active fall.
- Chunk unloading, world changes, and plugin shutdown: no lingering carriers.
- Several large trees simultaneously: client frame rate and server tick time.

The original `/timber bedrocktest` still runs a single cube, reports whether
Geyser mapped its carrier after one second, and removes it after ten seconds.
This diagnostic keeps its original fixed animation and temporarily visible Java
carrier; normal whole-tree carriers are hidden from Java players.

## Diagnose foliage tint

From Bedrock, run `/timber bedrocktinttest` with the existing
`lumitimber.bedrocktest` permission (op by default). It creates six temporary
controls in front of the player, visible only to that player, and removes them
after 60 seconds. Running it again replaces the previous controls; plugin
shutdown removes them too. It does not change world blocks or normal trees.

The command reports the source biome, expected RGB, and how many probes Geyser
initialized. The server log records each probe and the RGB values queued for it.
New `tint_probe_v29_*` entity identifiers require the 0.2.9 pack, so an older
cached pack cannot quietly supply an old diagnostic model.

| Position | Probe | Expected behavior |
| --- | --- | --- |
| Top left, 1 | Literal color on oak leaves | Magenta, independent of Geyser RGB |
| Top middle, 2 | Cached-property overlay on oak leaves | Biome overlay using RGB read in `pre_animation`; full height when RGB arrives, quarter height at default/missing RGB |
| Top right, 3 | Literal overlay on oak leaves | Cyan overlay, independent of Geyser RGB |
| Bottom left, 4 | Literal color on white concrete | Magenta; isolates leaf-texture behavior |
| Bottom middle, 5 | Direct-property overlay on oak leaves | Control for RGB queries evaluated directly in a render controller |
| Bottom right, 6 | Actor dye metadata on oak leaves | Green; isolates the actor dye path from render-controller color |

Report the six colors and probe 2's height (or provide a screenshot). These
controls distinguish property delivery, animation-versus-render query context,
render-controller color binding, leaf texture masks, and actor dye behavior.

The live 0.2.9 test used swamp RGB `#6A7039`: probe 2 was full height, the
literal cyan overlay rendered, and actor dye was green, while the requested
render-controller colors and direct-property overlay did not reproduce the
swamp color. The 0.2.10 revision routes probe 2 and normal foliage through the
working overlay mechanism with cached RGB. Its final appearance still needs
live confirmation.

## Models and bridge

There are 60 definitions: all configured vanilla log/wood variants, including
stripped forms, leaves (including poplar colors), and tree attachments. The
catalog is `tree-materials.json`. Models reference built-in Bedrock textures;
no texture variants or Minecraft texture assets are bundled.

For every supported block, Paper creates one visible-by-default-false armor
stand at the shared stump pivot. Before showing it to Bedrock players, it
registers an immutable material/axis/transform/tint snapshot. The Geyser extension
maps only those UUIDs to custom entities, sets the initial snapshot before
spawn, and suppresses registered Java companion displays when Geyser forwards
them. Original block displays remain the Java renderer.

The server moves each carrier through actual world coordinates at the exact
quaternion-rotated block center. Model translation properties remain zero;
Bedrock model-axis conventions cannot redirect the block's trajectory.
Movement and server animation update every tick (20 Hz instead of 10 Hz).
Only block orientation is smoothed in the resource pack; it cannot affect
carrier position. Native-client motion smoothness still requires live testing.

All models use Bedrock's built-in `entity_alphatest` material. Tinted foliage
uses the foliage render controllers' `overlay_color` field with blend strength
0.6. Molang refreshes RGB variables in `pre_animation`; the render controllers
read those cached variables rather than querying properties during rendering.
Missing or still-white spawn properties use a species fallback until biome RGB
arrives. Untinted textures have no overlay. There are no custom materials, UV
changes, or texture variants.

Overlay blending preserves the original texture and alpha cutouts, but it is
an approximation: texture contrast and lighting can differ from a block's native
multiplicative foliage tint. The chosen RGB still follows the source biome.

Paper samples each block's original biome before creating its carrier. RGB is
included in the spawn snapshot and sent as three Geyser entity properties before
the entity spawns, including for late viewers. Every subsequent animation frame
resends the same source RGB along with orientation, so an initial default can be
corrected and foliage keeps its source color as it falls across biomes.
The bridge checks protocol v3 before connecting. A mismatched plugin/extension
logs instructions to replace both jars rather than silently omitting biome RGB.
Spruce, birch, and mangrove use their vanilla fixed species tints. Biome-tinted
leaves and vines use the vanilla 26.3 palette in
`src/main/resources/foliage-colors.properties`; custom biomes not in that palette
use the default foliage green. Client resource-pack color-map overrides and
client-specific biome blending settings are not reproduced.

Carriers share the existing animation cleanup tag, are nonpersistent, and are
removed on completion, pivot-chunk unload, or shutdown. The active-block limit
still counts tree blocks: with the extension, supported blocks use **two server
entities per block**, one display and one carrier. Large-tree load testing is
still needed before choosing production limits.

Vines, hanging moss, propagules, and moss carpets use simplified plane/cross/
carpet models. Their detailed block-state shapes are not reproduced. Configured custom materials outside the catalog do
not get a Bedrock model. Adding a material requires a matching Bedrock texture
entry, regeneration, and replacing the extension and pack together.

## Local verification

```sh
python bedrock-prototype/tools/generate_tree_pack.py
python bedrock-prototype/tools/validate_pack.py
gradle test assemble
```

The validator checks JSON, identifiers, geometry, animation bone references,
render-controller references, overlay material/strength/fallbacks, and catalog alignment.
It rejects render-controller property queries in the production foliage path,
requiring the animation-stage cached RGB variables instead.
It also checks the independent fixed-color/overlay controls, property-height
control, and probe identifier agreement across Paper, Geyser, and the pack.
It compares every queried property against the actual Geyser registrations and
rejects custom material variants and bundled texture variants. Gradle runs this
validation before packaging `src/pack`, so a missing source directory fails
the build instead of leaving an old pack in `target/`.
The foliage palette can be regenerated from a locally installed vanilla client
jar with `python bedrock-prototype/tools/generate_foliage_palette.py /path/to/minecraft-client.jar`
(requires Pillow). This extracts RGB values only. Normal builds do not require
a client jar or Pillow. Unit tests check biome/species colors, verify that every
animation frame carries the captured RGB, and compare all
cube corners across eight headings and several fall/bounce angles in both
coordinate systems. These checks do not establish Bedrock client rendering
parity. The single-cube carrier was verified in-game by the user; whole-tree
alignment, property smoothing, and performance still need live testing.

References:

- [Geyser entity API](https://geysermc.org/wiki/geyser/custom-entities/)
- [Geyser extensions](https://geysermc.org/wiki/geyser/extensions/)
- [Resource packs](https://geysermc.org/wiki/geyser/packs/)
- [Render-controller color](https://learn.microsoft.com/en-us/minecraft/creator/reference/content/visualreference/render_controller.v1.8.0)
- [Bedrock material definitions](https://learn.microsoft.com/en-us/minecraft/creator/documents/material-files)
