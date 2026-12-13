#!/usr/bin/env python3
"""Publish a new game version to the update channel.
Usage: python3 tools/publish.py path/to/index.html "What changed" [--min-shell N]
Writes app/index.html and app/version.json (version is read from BUILD_ID in the file). Commit and push afterwards."""
import sys, re, json, hashlib, os, datetime, shutil
src, notes = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else ''
min_shell = int(sys.argv[sys.argv.index('--min-shell') + 1]) if '--min-shell' in sys.argv else 0
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
data = open(src, 'rb').read()
m = re.search(rb"BUILD_ID='v(\d+)'", data)
if not m: sys.exit('BUILD_ID not found in ' + src)
ver = int(m.group(1))
os.makedirs(os.path.join(root, 'app'), exist_ok=True)
shutil.copyfile(src, os.path.join(root, 'app', 'index.html'))
old = {}
try: old = json.load(open(os.path.join(root, 'app', 'version.json')))
except Exception: pass
if old.get('version', 0) >= ver: sys.exit(f'Version {ver} is not newer than the published {old.get("version")}. Bump BUILD_ID first.')
rel = 'https://github.com/SarcasticLoudmouth/crucible-cardpacks/releases/latest'
manifest = {
  'version': ver, 'build': f'v{ver}', 'date': datetime.date.today().isoformat(), 'notes': notes,
  'file': 'index.html', 'size': len(data), 'sha256': hashlib.sha256(data).hexdigest(), 'minShell': max(min_shell, old.get('minShell', 0)),
  'android': old.get('android', {'shell': 2, 'url': rel, 'notes': ''}),
  'windows': old.get('windows', {'shell': 1, 'url': rel, 'notes': ''}),
}
json.dump(manifest, open(os.path.join(root, 'app', 'version.json'), 'w'), indent=1)
print(f'Published v{ver}: {len(data)} bytes, sha256 {manifest["sha256"][:12]}…')
