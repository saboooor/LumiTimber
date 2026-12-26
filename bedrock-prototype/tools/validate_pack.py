"""Check pack references and keep the extension catalog aligned with client entities."""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'src/pack'
assert (PACK / 'manifest.json').is_file(), f'Missing pack manifest: {PACK}'
docs = {path: json.loads(path.read_text()) for path in PACK.rglob('*.json')}
geometries, animations, controllers, entities = {}, {}, {}, {}
for path, doc in docs.items():
    for geometry in doc.get('minecraft:geometry', []):
        key = geometry['description']['identifier']
        assert key not in geometries, f'Duplicate geometry: {key}'
        geometries[key] = geometry
    animations.update(doc.get('animations', {}))
    controllers.update(doc.get('render_controllers', {}))
    if 'minecraft:client_entity' in doc:
        entity = doc['minecraft:client_entity']['description']
        key = entity['identifier']
        assert key not in entities, f'Duplicate entity: {key}'
        entities[key] = entity
for name, entity in entities.items():
    for geometry in entity['geometry'].values():
        assert geometry in geometries, (name, geometry)
    for animation in entity['animations'].values():
        assert animation in animations, (name, animation)
        for bone in animations[animation]['bones']:
            for geometry in entity['geometry'].values():
                assert bone in {b['name'] for b in geometries[geometry]['bones']}, (name, bone)
    for controller in entity['render_controllers']:
        assert controller in controllers, (name, controller)
        definition = controllers[controller]
        assert definition['geometry'].split('.')[1] in entity['geometry']
        references = definition['textures'] + [texture for values in definition.get('arrays', {}).get('textures', {}).values()
                                               for texture in values]
        for expression in references:
            for texture in re.findall(r'Texture\.(\w+)', expression):
                assert texture in entity['textures'], (name, texture)
        for materials in definition['materials']:
            for material in materials.values():
                assert material.split('.')[1] in entity['materials']
catalog = set((ROOT / 'src/main/resources/tree-materials.txt').read_text().splitlines())
assert catalog == set(json.loads((ROOT / 'tree-materials.json').read_text()))
probes = set((ROOT / 'src/main/resources/tint-probes.txt').read_text().splitlines())
assert {'lumitimber:' + name for name in catalog | probes} == set(entities) - {'lumitimber:prototype_log'}
assert len(probes) == 6
for part in ['bark', 'ends']:
    fixed = controllers[f'controller.render.lumitimber.probe_fixed_{part}']
    assert fixed['color'] == {'r': 1.0, 'g': 0.0, 'b': 1.0, 'a': 1.0}
    assert 'query.property' not in json.dumps(fixed), 'Fixed-color control must be independent of property delivery'
    overlay = controllers[f'controller.render.lumitimber.probe_overlay_{part}']
    assert overlay['overlay_color'] == {'r': 0.0, 'g': 1.0, 'b': 1.0, 'a': 0.6}
    assert 'query.property' not in json.dumps(overlay)
height = animations['animation.lumitimber.tint_probe_height']['bones']['axis']['scale']
assert height[0] == height[2] == 1.0 and 'tint_r' in height[1] and '0.25' in height[1]
probe_class = (ROOT.parent / 'src/main/java/ca/saboor/lumitimber/BedrockTintDiagnostic.java').read_text()
modes = re.findall(r'"([a-z_]+)"', re.search(r'MODES = \{([^}]+)\}', probe_class)[1])
assert {'tint_probe_v29_' + mode for mode in modes} == probes
manifest = docs[PACK / 'manifest.json']
for material, entry in json.loads((ROOT / 'tree-materials.json').read_text()).items():
    if 'tint' in entry:
        entity = entities['lumitimber:' + material]
        assert entity['materials']['default'] == 'entity_alphatest'
        assert not any('variable.tint_' in line for line in entity['scripts']['initialize'])
        assert all('controller.render.lumitimber.foliage_' in controller for controller in entity['render_controllers'])
        for channel, fallback in zip(['r', 'g', 'b'], entry['tint']):
            assert 0 < fallback < 1, (material, channel, fallback)
            assert f'variable.tint_{channel} = variable.tint_ready ? query.property(\'lumitimber:tint_{channel}\') : {fallback};' in entity['scripts']['pre_animation']
        assert entity['textures'] == {'bark': entry['bark'], 'ends': entry['ends']}
for part in ['bark', 'ends']:
    controller = controllers[f'controller.render.lumitimber.foliage_{part}']
    assert controller['textures'] == ['Texture.' + part]
    assert controller['overlay_color'] == {'r': 'variable.tint_r', 'g': 'variable.tint_g', 'b': 'variable.tint_b', 'a': 0.6}
    assert 'color' not in controller
    assert 'query.property' not in json.dumps(controller), 'Read RGB during animation, not in the render-controller pass'
    assert 'arrays' not in controller and 'uv_anim' not in controller
    assert 'color' not in controllers[f'controller.render.lumitimber.tree_{part}']
    assert 'overlay_color' not in controllers[f'controller.render.lumitimber.tree_{part}']
    probe = controllers[f'controller.render.lumitimber.probe_biome_{part}']
    assert probe['overlay_color'] == controller['overlay_color']
    assert 'query.property' not in json.dumps(probe)
probe = entities['lumitimber:tint_probe_v29_biome']
assert probe['materials']['default'] == 'entity_alphatest'
for channel in ['r', 'g', 'b']:
    assert f"variable.tint_{channel} = query.property('lumitimber:tint_{channel}');" in probe['scripts']['pre_animation']
assert not list((PACK / 'materials').glob('*.material')), 'Use shipped Bedrock materials, not custom shader permutations'
assert not list((PACK / 'textures').rglob('*.png')), 'Use vanilla textures with runtime tint, not texture variants'
for entity in entities.values():
    assert set(entity['materials'].values()) <= {'entity_alphatest', 'entity_alphatest_change_color'}
# Check the actual registered Geyser property names against every pack query.
extension = (ROOT / 'src/main/java/ca/saboor/lumitimber/bedrock/TimberPrototypeExtension.java').read_text()
property_list = re.search(r'PROPERTY_NAMES = \{([^}]+)\}', extension)[1]
registered = set(re.findall(r'"([a-z_]+)"', property_list))
queried = set(re.findall(r"query.property\('lumitimber:([a-z_]+)'\)", json.dumps(list(docs.values()))))
assert queried <= registered, f'Unregistered properties: {queried - registered}'
for name, geometry in geometries.items():
    if name.startswith('geometry.lumitimber.tree_'):
        parents = {bone['name']: bone.get('parent') for bone in geometry['bones']}
        assert parents['anchor'] is None
        assert parents['rotation_x'] == 'anchor'
        assert parents['rotation_y'] == 'rotation_x'
        assert parents['rotation_z'] == 'rotation_y'
        assert parents['axis'] == 'rotation_z'
assert f'PACK_ID = UUID.fromString("{manifest["header"]["uuid"]}")' in extension, 'Status command must recognize the pack UUID'
assert manifest['header']['version'] == manifest['modules'][0]['version']
assert manifest['header']['uuid'] != manifest['modules'][0]['uuid']
print(f'Validated {len(docs)} JSON files, {len(catalog)} tree materials, all model/animation/render references.')
