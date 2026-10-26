#!/usr/bin/env python3
"""Fail before commit if staged content contains private keys/tokens or forbidden runtime artifacts."""
from pathlib import Path
import subprocess,re,sys
root=Path(__file__).resolve().parents[1]
files=subprocess.check_output(['git','diff','--cached','--name-only','--diff-filter=ACMR','-z'],cwd=root).decode().split('\0')
patterns=[re.compile(rb'-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----'),re.compile(rb'\bgh[pousr]_[A-Za-z0-9]{30,}\b'),re.compile(rb'\bgithub_pat_[A-Za-z0-9_]{40,}\b')]
for name in filter(None,files):
 p=Path(name)
 if any(x in ('signing','qa','captures','build','dist') for x in p.parts) or p.suffix.lower() in ('.apk','.apkm','.xapk','.jks','.keystore','.img','.qcow2','.ttf','.otf','.ttc','.woff','.woff2'):
  raise SystemExit('Forbidden staged path: '+name)
 data=subprocess.check_output(['git','show',':'+name],cwd=root)
 if len(data)>10*1024*1024:raise SystemExit('Unexpected large staged file: '+name)
 if any(pattern.search(data) for pattern in patterns):raise SystemExit('Secret-like content in staged file: '+name)
print('Staged file/key/token/artifact scan passed')
