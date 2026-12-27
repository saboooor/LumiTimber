"""Generate vanilla tree entities and models from the checked-in texture catalog."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'src/pack'
CATALOG = json.loads((ROOT / 'tree-materials.json').read_text())


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + '\n')


def prop(name):
    return "query.property('lumitimber:" + name + "')"


def tint_script(fallback):
    # New extensions supply the immutable source RGB in the actor variant. A zero
    # variant means an older extension, so retain its three property channels.
    lines = [
        'variable.tint_rgb = query.variant;',
        'variable.tint_available = ' + ' && '.join(
            f"query.has_property('lumitimber:tint_{ch}')" for ch in 'rgb') + ';',
        'variable.tint_ready = variable.tint_available ? (' +
        ' || '.join(f'{prop("tint_" + ch)} < 1.0' for ch in 'rgb') + ') : 0;',
    ]
    for ch, divisor, default in zip('rgb', [65536, 256, 1], fallback):
        packed = f'math.mod(math.floor(variable.tint_rgb / {divisor}.0), 256.0) / 255.0'
        legacy = f'variable.tint_ready ? {prop("tint_" + ch)} : {default}'
        lines.append(f'variable.tint_{ch} = variable.tint_rgb > 0 ? {packed} : ({legacy});')
    return lines


def foliage_overlay():
    # Fit the vanilla mix near texture brightness 0.54 and side lighting 0.8.
    # For alpha 0.25 and overlay light boost 0.35 * alpha, the target coefficient
    # is 0.54 * 0.8 / ((0.8 + 0.35 * 0.25) * 0.25). Subtract 0.54 * 3 times
    # the modeled green dye (#5E7C16) already present in the texture.
    return {**{ch: f'variable.tint_rgb > 0 ? math.clamp(1.95 * variable.tint_{ch} - {base}, 0.0, 1.0) : variable.tint_{ch}'
               for ch, base in zip('rgb', [0.60, 0.79, 0.14])},
            'a': 'variable.tint_rgb > 0 ? 0.25 : 0.6'}


for material, item in CATALOG.items():
    variables = ['rx', 'ry', 'rz']
    scripts = {
        'initialize': [f'variable.{name} = {prop(name)};' for name in variables],
        'pre_animation': [
            f'variable.{name} = math.lerp(variable.{name}, {prop(name)}, math.clamp(query.delta_time * 40.0, 0.0, 1.0));'
            for name in variables
        ],
        'animate': ['transform'],
    }
    tinted = 'tint' in item
    if tinted:
        scripts['pre_animation'] += tint_script(item['tint'])
    textures = {'bark': item['bark'], 'ends': item['ends']}
    write(PACK / 'entity/trees' / f'{material}.entity.json', {
        'format_version': '1.10.0',
        'minecraft:client_entity': {'description': {
            'identifier': 'lumitimber:' + material,
            'materials': {'default': 'entity_alphatest_change_color' if tinted else 'entity_alphatest'},
            'textures': textures,
            'geometry': {part: 'geometry.lumitimber.tree_' + item['shape'] + '_' + part
                         for part in ['bark', 'ends']},
            'animations': {'transform': 'animation.lumitimber.tree_transform'},
            'scripts': scripts,
            'render_controllers': [f'controller.render.lumitimber.{"foliage" if tinted else "tree"}_{part}'
                                   for part in ['bark', 'ends']],
        }},
    })

(ROOT / 'src/main/resources/tree-materials.txt').write_text('\n'.join(sorted(CATALOG)) + '\n')
geometries = []
for shape in ['cube', 'carpet', 'vine', 'cross']:
    for part, faces in [('bark', ['north', 'south', 'east', 'west']), ('ends', ['up', 'down'])]:
        origin, size = [-8, -8, -8], [16, 16, 16]
        if shape == 'carpet':
            size = [16, 1, 16]
        elif shape == 'vine':
            origin, size = [-8, -8, 7.9], [16, 16, 0]
        elif shape == 'cross':
            origin, size = [-8, -8, 0], [16, 16, 0]
        cubes = [{'origin': origin, 'size': size,
                  'uv': {face: {'uv': [0, 0], 'uv_size': [16, 16]} for face in faces}}]
        if shape == 'cross' and part == 'bark':
            cubes.append({'origin': [0, -8, -8], 'size': [0, 16, 16],
                          'uv': {face: {'uv': [0, 0], 'uv_size': [16, 16]}
                                 for face in ['east', 'west']}})
        # Separate bones guarantee Rx * Ry * Rz independent of engine Euler order.
        bones = [{'name': 'anchor', 'pivot': [0, 0, 0]}]
        parent = 'anchor'
        for axis in ['x', 'y', 'z']:
            name = 'rotation_' + axis
            bone = {'name': name, 'pivot': [0, 0, 0]}
            if parent is not None:
                bone['parent'] = parent
            bones.append(bone)
            parent = name
        bones.append({'name': 'axis', 'parent': parent, 'pivot': [0, 0, 0], 'cubes': cubes})
        geometries.append({
            'description': {'identifier': f'geometry.lumitimber.tree_{shape}_{part}',
                            'texture_width': 16, 'texture_height': 16,
                            'visible_bounds_width': 128, 'visible_bounds_height': 128,
                            'visible_bounds_offset': [0, 0, 0]},
            'bones': bones,
        })
write(PACK / 'models/entity/tree.geo.json', {'format_version': '1.12.0', 'minecraft:geometry': geometries})
bones = {'anchor': {'position': ["query.property('lumitimber:" + key + "')" for key in ['px', 'py', 'pz']]}}
for index, axis in enumerate(['x', 'y', 'z']):
    rotation = [0, 0, 0]
    # Bedrock bone rotations use the opposite angular sign to JOML rotations.
    # Position properties already use model coordinates; only negate bone angles.
    rotation[index] = '-variable.r' + axis
    bones['rotation_' + axis] = {'rotation': rotation}
bones['axis'] = {'rotation': ["query.property('lumitimber:axis') == 2 ? 90 : 0", 0,
                              "query.property('lumitimber:axis') == 1 ? 90 : 0"]}
write(PACK / 'animations/tree.animation.json', {
    'format_version': '1.8.0',
    'animations': {'animation.lumitimber.tree_transform': {'loop': True, 'bones': bones}},
})
controllers = {}
for part in ['bark', 'ends']:
    controllers[f'controller.render.lumitimber.tree_{part}'] = {
        'geometry': 'Geometry.' + part,
        'materials': [{'*': 'Material.default'}],
        'textures': ['Texture.' + part],
    }
    controllers[f'controller.render.lumitimber.foliage_{part}'] = {
        'geometry': 'Geometry.' + part,
        'materials': [{'*': 'Material.default'}],
        'textures': ['Texture.' + part],
        # Cache RGB in pre_animation, where the height control proved entity
        # properties are available. Avoid direct queries in the render pass.
        'overlay_color': foliage_overlay(),
    }

# Controls isolate texture/material support from Geyser property delivery.
# New identifiers ensure an older cached pack cannot silently render the probes.
probes = ['fixed', 'biome', 'overlay', 'solid', 'biome_overlay', 'dye']
for mode in probes:
    identifier = 'tint_probe_v29_' + mode
    animations = {'transform': 'animation.lumitimber.tree_transform'}
    if mode == 'biome':
        animations['height'] = 'animation.lumitimber.tint_probe_height'
    write(PACK / 'entity/diagnostics' / f'{identifier}.entity.json', {
        'format_version': '1.10.0',
        'minecraft:client_entity': {'description': {
            'identifier': 'lumitimber:' + identifier,
            'materials': {'default': 'entity_alphatest' if 'overlay' in mode else 'entity_alphatest_change_color'},
            'textures': {'bark': 'textures/blocks/concrete_white' if mode == 'solid' else 'textures/blocks/leaves_oak',
                         'ends': 'textures/blocks/concrete_white' if mode == 'solid' else 'textures/blocks/leaves_oak'},
            'geometry': {part: 'geometry.lumitimber.tree_cube_' + part for part in ['bark', 'ends']},
            'animations': animations,
            'scripts': {'initialize': ['variable.rx = 0;', 'variable.ry = 0;', 'variable.rz = 0;'],
                        'animate': list(animations),
                        **({'pre_animation': tint_script(CATALOG['oak_leaves']['tint'])} if mode == 'biome' else {})},
            'render_controllers': [f'controller.render.lumitimber.probe_{mode}_{part}' for part in ['bark', 'ends']],
        }},
    })
    for part in ['bark', 'ends']:
        controller = {'geometry': 'Geometry.' + part, 'materials': [{'*': 'Material.default'}], 'textures': ['Texture.' + part]}
        if mode in ['fixed', 'solid']:
            controller['color'] = {'r': 1.0, 'g': 0.0, 'b': 1.0, 'a': 1.0}
        elif mode == 'biome':
            controller['overlay_color'] = foliage_overlay()
        elif mode == 'overlay':
            controller['overlay_color'] = {'r': 0.0, 'g': 1.0, 'b': 1.0, 'a': 0.6}
        elif mode == 'biome_overlay':
            controller['overlay_color'] = {**{channel: prop('tint_' + channel) for channel in ['r', 'g', 'b']}, 'a': 0.6}
        controllers[f'controller.render.lumitimber.probe_{mode}_{part}'] = controller
write(PACK / 'animations/tint_probe.animation.json', {
    'format_version': '1.8.0',
    'animations': {'animation.lumitimber.tint_probe_height': {'loop': True, 'bones': {
        'axis': {'scale': [1.0, "query.has_property('lumitimber:tint_r') ? (query.property('lumitimber:tint_r') < 0.99 ? 1.0 : 0.25) : 0.25", 1.0]},
    }}},
})
(ROOT / 'src/main/resources/tint-probes.txt').write_text('\n'.join('tint_probe_v29_' + mode for mode in probes) + '\n')
write(PACK / 'render_controllers/tree.render_controllers.json', {
    'format_version': '1.8.0',
    'render_controllers': controllers,
})
print(f'Generated {len(CATALOG)} tree materials.')

(PACK / 'materials/foliage.material').unlink(missing_ok=True)
