#!/usr/bin/env python3
"""Keep referenced SFCompose symbols and their official asset closures before signing."""

import argparse
import copy
import gzip
import json
from pathlib import Path
import re
import zipfile


PREFIX = 'assets/glasmio/sfcompose/'
LITERAL = re.compile(r'["\']([a-z0-9_.]+)["\']|>\s*([a-z0-9_.]+)\s*<')
SHARD_SIZE = 1024 * 1024


def source_names(source_root, library_sources):
    names = set()

    def scan(filename, data):
        if Path(filename).suffix in ('.kt', '.java', '.xml') and Path(filename).name != 'SfSymbolCatalog.kt':
            for literal, xml_text in LITERAL.findall(data.decode('utf-8')):
                names.add(literal or xml_text)

    for path in sorted(source_root.rglob('*')):
        if path.is_file() and path.suffix in ('.kt', '.java', '.xml'):
            scan(path.name, path.read_bytes())
    archives = sorted(library_sources.glob('*.jar'))
    required = {f'glasmio-{module}.jar' for module in ('core', 'glass', 'icons', 'ui', 'scaffold')}
    if required - {path.name for path in archives}:
        raise ValueError('All five Glasmio library source archives are required')
    for path in archives:
        with zipfile.ZipFile(path) as archive:
            for filename in archive.namelist():
                if not filename.endswith('/'):
                    scan(filename, archive.read(filename))
    return names


def subset(args):
    if args.catalog.suffix == '.zip':
        with zipfile.ZipFile(args.catalog) as catalog:
            catalog_data = catalog.read('index.json.gz')
    else:
        catalog_data = args.catalog.read_bytes()
    catalog = json.loads(gzip.decompress(catalog_data))
    if catalog['format'] != 'sfcompose-build-data-v1':
        raise ValueError('Unsupported SFCompose build-data format')
    with zipfile.ZipFile(args.input) as archive:
        if archive.testzip():
            raise ValueError('Input APK failed CRC validation')
        records = {}
        index = gzip.decompress(archive.read(PREFIX + 'index.sfc')).decode('utf-8').splitlines()
        if index[0] != 'GSFC1':
            raise ValueError('Unsupported Glasmio shard format')
        for row in index[1:]:
            path, shard, offset, size = row.split('\t')
            records[path] = (int(shard), int(offset), int(size))
        aliases = {}
        for row in gzip.decompress(archive.read(PREFIX + 'names.sfc')).decode('utf-8').splitlines():
            parts = row.split('\t')
            aliases[parts[0]] = parts[-1]
        selected = sorted({aliases[name] for name in source_names(args.sources, args.library_sources)
                           if name in aliases})
        if not selected:
            raise ValueError('No referenced SFCompose symbols found')
        paths = set()
        for name in selected:
            paths.update(catalog['symbols'][name])
        missing = paths - records.keys()
        if missing:
            raise ValueError(f'APK is missing official symbol dependencies: {sorted(missing)}')
        shards = {}

        def payload(path):
            shard, offset, size = records[path]
            if shard not in shards:
                shards[shard] = archive.read(PREFIX + f'{shard}.sfc')
            data = shards[shard][offset:offset + size]
            if len(data) != size:
                raise ValueError(f'Truncated symbol payload: {path}')
            return data

        replacements = {}
        buffer = bytearray()
        number = 0
        packed_records = []
        for path in sorted(paths):
            data = payload(path)
            if not 0 < len(data) <= SHARD_SIZE:
                raise ValueError(f'Invalid symbol payload size: {path}')
            if buffer and len(buffer) + len(data) > SHARD_SIZE:
                replacements[f'{number}.sfc'] = bytes(buffer)
                buffer.clear()
                number += 1
            packed_records.append(f'{path}\t{number}\t{len(buffer)}\t{len(data)}')
            buffer.extend(data)
        replacements[f'{number}.sfc'] = bytes(buffer)
        replacements['index.sfc'] = gzip.compress(
            ('GSFC1\n' + '\n'.join(packed_records)).encode('utf-8'), mtime=0)
        retained = set(selected)
        replacements['names.sfc'] = gzip.compress('\n'.join(
            name if name == target else f'{name}\t{target}'
            for name, target in sorted(aliases.items()) if target in retained
        ).encode('utf-8'), mtime=0)

        with zipfile.ZipFile(args.output, 'w') as output:
            for entry in archive.infolist():
                if not entry.filename.startswith(PREFIX):
                    output.writestr(copy.copy(entry), archive.read(entry.filename))
            for name, data in sorted(replacements.items()):
                entry = zipfile.ZipInfo(PREFIX + name, (1980, 1, 1, 0, 0, 0))
                entry.compress_type = zipfile.ZIP_STORED
                output.writestr(entry, data)

        with zipfile.ZipFile(args.output) as output:
            if output.testzip():
                raise ValueError('Subset APK failed CRC validation')
            for row in packed_records:
                path, shard, offset, size = row.split('\t')
                actual = output.read(PREFIX + f'{shard}.sfc')[int(offset):int(offset) + int(size)]
                if actual != payload(path):
                    raise ValueError(f'Symbol payload changed: {path}')
            for entry in archive.infolist():
                if not entry.filename.startswith(PREFIX) and output.read(entry.filename) != archive.read(entry.filename):
                    raise ValueError(f'Unrelated APK entry changed: {entry.filename}')
    size = args.output.stat().st_size
    print(f'Retained {len(selected)} symbols, {len(paths)} payloads, APK {size:,} bytes')
    print('Retained symbols: ' + ', '.join(selected))
    if size > 10_000_000:
        raise ValueError(f'APK exceeds the 10 MB release limit: {size:,} bytes')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--catalog', type=Path, required=True)
    parser.add_argument('--sources', type=Path, required=True)
    parser.add_argument('--library-sources', type=Path, required=True)
    parser.add_argument('--input', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.input.resolve() == args.output.resolve():
        parser.error('Input and output must be different files')
    subset(args)


if __name__ == '__main__':
    main()
