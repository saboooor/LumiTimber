# LumiTimber Bedrock trees

Whole-tree rendering for Bedrock clients connected through Geyser-Spigot. The
working oak-log experiment remains available as `/timber bedrocktest`.

## Install

Build with Java 25 and Gradle from the repository root:

```sh
gradle test assemble
```

For a matched install, stop the server and extract
`target/LumiTimber-Bedrock-<version>.zip` at the server root (the directory
containing `plugins/`). The ZIP contains just the three files below and leaves
configuration files alone. Remove older copies with different filenames before
restarting. To build only this bundle and its inputs, run
`gradle :bedrock-prototype:bedrockBundle`.

For manual installation, replace all three artifacts together:

| Artifact in `target/` | Server destination |
| --- | --- |
| `LumiTimber-1.0.0.jar` | `plugins/` |
| `LumiTimber-Bedrock-Prototype.jar` | `plugins/Geyser-Spigot/extensions/` |
| `LumiTimber-Bedrock-Prototype.mcpack` | `plugins/Geyser-Spigot/packs/` |

Use Geyser-Spigot with API 2.11.0 or later and a Paper version compatible with
this plugin. Restart, reconnect Bedrock clients, and accept the updated pack.
These artifacts retain their prototype filenames to replace previous installs.
Install the **0.2.11 extension and resource pack together**. Remove duplicate
older jars. The Paper bridge stays on v3. Updating just the pack leaves the
older overlay active because older extensions do not send the dye or packed RGB.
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

Use `/timber bedrocktest tree` in an open area to preview an oak fall. Use tab
completion after `tree` to see the species supported by the server. Try
`/timber bedrocktest tree dark_oak` or `/timber bedrocktest tree flowering_azalea`.
Newer servers also offer `red_poplar`, `orange_poplar` and `yellow_poplar`.
The 25-piece sample starts eight blocks ahead and falls to your right.
It uses the normal Java and Bedrock
renderers, source biome, timing, terrain checks, bounce and cleanup. Nearby
players can compare the same fall on both clients. It requires the existing
Bedrock test permission, enabled animations, and enough free animation slots.
It does not edit blocks, create loot, harm players, or trigger other trees.

To check Bedrock foliage without traveling, try `/timber bedrocktest tree oak swamp`
and then `/timber bedrocktest tree oak desert`. The message shows the expected
RGB value (`#6A7039` for swamp). The optional biome applies only to the sample
leaves on Bedrock. Java keeps using the local biome. Oak, jungle, acacia and
dark oak support this option. Other species keep their fixed colors.

Chop a natural oak tree with an axe. Java viewers should see block displays and
Bedrock viewers should see textured custom entities following the same fall.
Carriers are hidden from Java viewers and shown only to Bedrock connections.
Ordinary armor stands are unaffected. The server continues to own drops,
damage, terrain impact, bounce, domino effects, and replanting.

For a rigid canopy on flat ground, set `animation.canopy-contact: true` and
reload. The tree can stop when a leaf reaches a solid upper face at the cut
height. This changes the impact angle, including the location of damage,
domino checks and realistic drops, for both clients. It is off by default.
Very low branches still tilt at least 45 degrees. This check does not model
uneven terrain or foliage bending.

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

## Compare biome colors side by side

Run `/timber bedrocktinttest compare` on Bedrock to view swamp, jungle and
desert oak leaves together under the same light. These use the same oak model
as falling trees. Chat shows the expected source RGB for each numbered sample.
Try `/timber bedrocktinttest compare here forest snowy_plains` or choose one
to three biomes with tab completion. `here` uses the biome at your feet.
Chat marks the fallback color when the local biome is missing from the palette.
The command uses the same diagnostic
permission and cleanup timer as the six controls below. The updated Geyser
extension is needed to count these production models in the mapping report.

## Diagnose foliage tint

From Bedrock, run `/timber bedrocktinttest` with the existing
`lumitimber.bedrocktest` permission (op by default). It creates six temporary
controls in front of the player, visible only to that player, and removes them
after 60 seconds. Run `/timber bedrocktinttest clear` to remove your controls
or comparison samples immediately, even if Geyser has disconnected. Running
another test replaces your previous samples. Quitting, changing worlds and
plugin shutdown also remove them. It does not change world blocks or normal trees.

The command reports the source biome, expected RGB, and how many probes Geyser
initialized. The server log records each probe and the RGB values queued for it.
The `tint_probe_v29_*` names and the diagnostic version in chat identify the
original six probes. Check the installed extension and accepted pack versions
separately.

| Position | Probe | Expected behavior |
| --- | --- | --- |
| Top left, 1 | Literal color on oak leaves | Magenta, independent of Geyser RGB |
| Top middle, 2 | Production tint on oak leaves | Green dye plus source RGB correction. Height independently tests the red channel property and shrinks to a quarter at its default |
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
swamp color. Probe 2 now uses the same material and tint expressions as falling
oak leaves. Compare its color with probe 6 in daylight. A match in multiple
biomes suggests the green dye works but the correction is missing.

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

Models with naturally colored textures use `entity_alphatest`. The eight
grayscale foliage models use `entity_alphatest_change_color`. Geyser sets
actor color 13 (green) to tint the original texture while preserving detail.
It also carries the original 24-bit RGB in the numeric variant field. This
fits in a Molang float, and no variant textures are needed.

In `pre_animation` the pack decodes `query.variant` and uses a 25% overlay
to adjust the green base toward the source RGB. A zero variant selects the
legacy property overlay with a species fallback for missing or white values.
The correction approximates a multiply near the average leaf brightness.
Bedrock lighting, dye palettes, and graphics modes can change the result.
Standalone shader comparisons do not verify live client metadata delivery.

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

Gradle `check` and `assemble` verify the three paths in the server ZIP, compare
the contents with the staged artifacts and check the packaged versions. Run
`gradle :bedrock-prototype:validateBedrockBundle` to repeat just this check and
its build dependencies.

```sh
python bedrock-prototype/tools/generate_tree_pack.py
python bedrock-prototype/tools/validate_pack.py
gradle test assemble
```

To run the optional Molang tests from the repository root with Node.js and npm, use

```sh
npm --prefix bedrock-prototype/tools/molang ci --ignore-scripts
npm --prefix bedrock-prototype/tools/molang test
```

These execute the checked-in animation and render-controller expressions
against every palette biome, missing or delayed property data, and fall and
bounce rotations at several frame rates. To check a built pack, point
`LUMITIMBER_PACK` at the directory containing its extracted `manifest.json`.
The interpreter runs outside Minecraft and cannot confirm client rendering.
Node.js is optional for the Gradle build.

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
- [Actor color indices](https://learn.microsoft.com/en-us/minecraft/creator/scriptapi/minecraft/server/palettecolor)
- [Molang queries](https://learn.microsoft.com/en-us/minecraft/creator/reference/content/molangreference/examples/molangconcepts/queryfunctions)
- [Render-controller color](https://learn.microsoft.com/en-us/minecraft/creator/reference/content/visualreference/render_controller.v1.8.0)
- [Bedrock material definitions](https://learn.microsoft.com/en-us/minecraft/creator/documents/material-files)
