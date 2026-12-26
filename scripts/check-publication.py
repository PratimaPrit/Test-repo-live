"""Scan publishable files or Git snapshots without printing credential values.

This is a pre-publication safeguard, not a guarantee against every secret format.
Known private values are loaded only from the ignored root .env.
"""
import argparse
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PUBLIC_FIXTURES = {'whsec_aiopen_r2_test'}
PATTERNS = [
    rb'-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----',
    rb'AIza[0-9A-Za-z_-]{30,}',
    rb'(?:gh[pousr]_|github_pat_)[0-9A-Za-z_]{30,}',
    rb'sk-ant-[0-9A-Za-z_-]{30,}',
    rb'AKIA[0-9A-Z]{16}',
    rb'eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}',
]


def git(*args):
    return subprocess.check_output(
        ['git', '-c', f'safe.directory={ROOT.as_posix()}', *args], cwd=ROOT)


def private_values():
    values = []
    env = ROOT / '.env'
    if env.exists():
        for line in env.read_text(encoding='utf-8-sig').splitlines():
            name, sep, value = line.partition('=')
            value = value.strip().strip('\"\'')
            if sep and re.search(r'KEY|SECRET|PASSWORD|TOKEN', name) and len(value) >= 12 and value not in PUBLIC_FIXTURES:
                values.append(value.encode())
    return values


def forbidden(path):
    p = Path(path)
    name = p.name.lower()
    return (
        name == 'project_description.docx'
        or (name.startswith('.env') and name != '.env.example')
        or name in {'credentials', 'credentials.json', 'id_rsa', 'id_ed25519'}
        or p.suffix.lower() in {'.pem', '.key', '.p12', '.pfx', '.jks', '.keystore', '.log'}
        or any(part in {'.cache', '.tools', 'secrets', '.aws', 'node_modules', 'target'} for part in p.parts)
    )


def scan(entries):
    private = private_values()
    errors = []
    count = 0
    for path, content in entries:
        count += 1
        if forbidden(path):
            errors.append((path, 'private or excluded file'))
        if any(value in content for value in private):
            errors.append((path, 'matches a private .env credential'))
        if any(re.search(pattern, content) for pattern in PATTERNS):
            errors.append((path, 'credential signature detected'))
    for path, reason in sorted(set(errors)):
        print(f'BLOCKED: {path}: {reason}')
    print(f'Scanned {count} file snapshots; findings: {len(set(errors))}. Credential values were not printed.')
    return bool(errors)


def entries(mode):
    if mode == 'history':
        seen = set()
        for commit in git('rev-list', '--all').decode().splitlines():
            for record in git('ls-tree', '-rz', commit).split(b'\0'):
                if not record:
                    continue
                meta, path = record.split(b'\t', 1)
                _, kind, blob = meta.split()
                key = (path, blob)
                if kind != b'blob' or key in seen:
                    continue
                seen.add(key)
                yield path.decode(), git('cat-file', 'blob', blob.decode())
    elif mode == 'staged':
        for raw in git('ls-files', '-z').split(b'\0'):
            if raw:
                path = raw.decode()
                yield path, git('show', ':' + path)
    else:
        names = git('ls-files', '-z', '--cached', '--others', '--exclude-standard').split(b'\0')
        for raw in sorted(set(names)):
            if raw and (ROOT / raw.decode()).is_file():
                yield raw.decode(), (ROOT / raw.decode()).read_bytes()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mode', choices=['working', 'staged', 'history'], default='working')
    args = parser.parse_args()
    raise SystemExit(scan(entries(args.mode)))
