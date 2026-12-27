"""Check the actual release archive, including its nested plugin and pack manifests."""
import io
import json
import sys
from pathlib import Path
from zipfile import ZipFile


def validate(bundle, paper_version, bedrock_version):
    expected = {
        f'plugins/LumiTimber-{paper_version}.jar': ('plugin.yml', paper_version),
        'plugins/Geyser-Spigot/extensions/LumiTimber-Bedrock-Prototype.jar': ('extension.yml', bedrock_version),
        'plugins/Geyser-Spigot/packs/LumiTimber-Bedrock-Prototype.mcpack': ('manifest.json', bedrock_version),
    }
    with ZipFile(bundle) as archive:
        files = [entry.filename for entry in archive.infolist() if not entry.is_dir()]
        if sorted(files) != sorted(expected):
            raise ValueError(f'Unexpected server bundle contents: {files}')
        for name, (metadata, version) in expected.items():
            data = archive.read(name)
            if data != (bundle.parent / Path(name).name).read_bytes():
                raise ValueError(f'Bundled file differs from staged artifact: {name}')
            with ZipFile(io.BytesIO(data)) as artifact:
                if artifact.testzip() is not None:
                    raise ValueError(f'Corrupt archive: {name}')
                manifest = artifact.read(metadata).decode('utf-8')
                if metadata == 'manifest.json':
                    actual = '.'.join(map(str, json.loads(manifest)['header']['version']))
                    matches = actual == version
                else:
                    matches = f'version: {version}' in manifest.splitlines()
                if not matches:
                    raise ValueError(f'{name} must declare version {version} in {metadata}')
    print(f'Validated server paths, staged bytes and versions in {bundle.name}.')


if __name__ == '__main__':
    validate(Path(sys.argv[1]), sys.argv[2], sys.argv[3])
