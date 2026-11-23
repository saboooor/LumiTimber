"""Sample vanilla biome RGB values from a locally installed Java client jar.

Usage: python generate_foliage_palette.py /path/to/minecraft-client.jar
Requires Pillow. Only RGB values are saved; no texture assets are copied.
"""
import io
import json
import sys
import zipfile
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
lines = [
    "# Vanilla 26.3 foliage RGB values, sampled at each biome's base climate.",
    '# Includes explicit biome foliage overrides. No texture assets are bundled.',
]
with zipfile.ZipFile(sys.argv[1]) as client:
    palette = Image.open(io.BytesIO(client.read('assets/minecraft/textures/colormap/foliage.png'))).convert('RGB')
    for name in sorted(client.namelist()):
        if not (name.startswith('data/minecraft/worldgen/biome/') and name.endswith('.json')):
            continue
        biome = json.loads(client.read(name))
        temperature = max(0, min(1, biome['temperature']))
        humidity = max(0, min(1, biome['downfall'])) * temperature
        override = biome['effects'].get('foliage_color')
        if override is not None:
            rgb = int(override.removeprefix('#'), 16) if isinstance(override, str) else override
        else:
            rgb = int.from_bytes(bytes(palette.getpixel((int((1 - temperature) * 255), int((1 - humidity) * 255)))), 'big')
        material = Path(name).stem
        lines.append(f'minecraft\\:{material}={rgb:06x}')
(ROOT / 'src/main/resources/foliage-colors.properties').write_text('\n'.join(lines) + '\n')
print(f'Sampled {len(lines) - 2} biome foliage colors.')
