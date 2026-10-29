#!/usr/bin/env python3
"""Portable SHA-256 output and repository checksum-manifest verification."""
import argparse
import hashlib
from pathlib import Path
import re


def digest(path):
    value = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            value.update(block)
    return value.hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', type=Path, metavar='MANIFEST')
    parser.add_argument('files', nargs='*', type=Path)
    args = parser.parse_args()
    if args.check is not None:
        if args.files:
            parser.error('--check cannot be combined with file arguments')
        checked = 0
        for number, line in enumerate(args.check.read_text().splitlines(), 1):
            if not line.strip() or line.startswith('#'):
                continue
            match = re.fullmatch(r'([0-9a-fA-F]{64}) [ *](.+)', line)
            if not match:
                raise SystemExit(f'Invalid checksum manifest line {number}')
            expected, name = match.groups()
            path = args.check.parent / name
            if digest(path) != expected.lower():
                raise SystemExit(f'{name}: SHA-256 mismatch')
            print(f'{name}: OK')
            checked += 1
        if not checked:
            raise SystemExit('Checksum manifest contains no entries')
    else:
        if not args.files:
            parser.error('provide files or --check MANIFEST')
        for path in args.files:
            print(f'{digest(path)}  {path}')


if __name__ == '__main__':
    main()
