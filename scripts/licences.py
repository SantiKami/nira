"""Puts what Nira is made of, with every licence, into the app: licences/parts.txt and licences/texts/ -> assets/licences.txt"""
import glob, os, re
os.chdir(os.path.join(os.path.dirname(__file__), '..'))
rows = [l for l in open('licences/parts.txt', encoding='utf8').read().splitlines() if l and not l.startswith('#')]
bad = [l for l in rows if not l.startswith('== ') and (l.count(' | ') != 2 or not all(l.split(' | ')))]
assert not bad, bad
o = ['Nira. Copyright (C) 2026 SantiKami',
     'This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License, version 3, as published by the Free Software Foundation. '
     'It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.',
     'Nira is not made or endorsed by the makers of the parts below. Source of Nira: https://github.com/SantiKami/nira']
for l in rows:
    o.append('\n' + l[3:].upper() if l.startswith('== ') else '\n'.join(l.split(' | ')))
texts = {os.path.basename(f)[:-4]: open(f, encoding='utf8').read().strip() for f in glob.glob('licences/texts/*.txt')}
texts['GPL-3.0'] = open('LICENSE', encoding='utf8').read().strip('\n')
common = ['GPL-3.0', 'GPL-2.0', 'LGPL-3.0', 'LGPL-2.1', 'LGPL-2.0', 'MPL-2.0', 'Apache-2.0', 'Unicode-3.0', 'CC-BY-SA-3.0']
for n in common + sorted(set(texts) - set(common), key=str.lower):
    title = {'rust-parts': 'The Rust parts of adblock-rust', 'rust': 'MIT, as used by Rust and its parts'}.get(n, n)
    o.append(f'\n== {title}')
    o += [re.sub(r'[ \t]+$', '', p, flags=re.M) for p in re.split(r'\n\s*\n', texts[n]) if p.strip()]
open('app/src/main/assets/licences.txt', 'w', encoding='utf8', newline='\n').write('\n\n'.join(o) + '\n')
print(len(rows), 'parts,', len(texts), 'texts,', os.path.getsize('app/src/main/assets/licences.txt') // 1024, 'KB')
