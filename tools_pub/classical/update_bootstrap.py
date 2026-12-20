#!/usr/bin/env python3
"""Regenerate only the small Mov offline seed (never the whole downloaded historical corpus).
Usage: python tools_pub/classical/update_bootstrap.py [checkout/tools/classical-catalog]
Requires the matching PR1 builder source, not a running server or data dump.
"""
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(sys.argv[1]) if len(sys.argv)>1 else root/'tools/classical-catalog'))
import protocol
import seed

maps={k:{} for k in ('alias','composer','work','performer','recording')}
for r in seed.rows():
    kind, identity = r['kind'], r['id']
    if kind == 'recording':
        maps['recording'].setdefault(r['work_id'],[]).append(r)
        continue
    maps[kind][identity]=r
    keys={protocol.norm(a) for a in [r['name']]+r.get('aliases',[])}
    if kind == 'work':
        keys.update(protocol.work_alias(r['composer_id'],n) for n in [r.get('catalog')]+r.get('catalogs',[]) if n)
    for k in sorted(keys-{''}):
        refs=maps['alias'].setdefault(k,[])
        ref={'id':identity,'kind':kind}
        if ref not in refs: refs.append(ref)
for refs in maps['alias'].values():
    refs.sort(key=lambda ref:(ref['kind'],ref['id']))
dest=root/'app/src/main/assets/classical/v1'
# Android AAPT2 automatically decompresses assets/*.gz and strips the .gz suffix when packaging APKs.
# Store plain bootstrap.json and bloom.bin (APK ZIP deflates them identically) so source tree matches runtime assets.
out={'bootstrap.json':protocol.canonical(maps), 'bloom.bin':protocol.bloom(maps['alias'])}
assert sum(map(len,out.values())) < 1_000_000, 'bootstrap exceeds APK budget'
for legacy in ('bootstrap.json.gz', 'bloom.bin.gz'):
    (dest/legacy).unlink(missing_ok=True)
for filename,data in out.items(): (dest/filename).write_bytes(data)
print({k:len(v) for k,v in maps.items()},'bytes',sum(map(len,out.values())))

# Python source -> two UTF-8 strings; at runtime code points (not UTF-16 offsets) index both tables.
from shutil import copyfile
def literal(text):
    return ' +\n        '.join('"'+text[i:i+96].replace('\\','\\\\').replace('"','\\"').replace('$','\\$')+'"' for i in range(0,len(text),96))
pairs=sorted(protocol.FOLD.items())
assert all(len(k)==len(v)==1 for k,v in pairs)
kt=root/'app/src/main/java/moe/ouom/neriplayer/core/classical/catalog/CatalogFold.kt'
kt.write_text('''package moe.ouom.neriplayer.core.classical.catalog

// Generated from OpenCC TSCharacters (Apache-2.0). See assets/classical/licenses.
// Using code points here matters: some traditional characters occupy two UTF-16 units.
internal object CatalogFold {
    private val from = ('''+literal(''.join(k for k,v in pairs))+''').codePoints().toArray()
    private val to = ('''+literal(''.join(v for k,v in pairs))+''').codePoints().toArray()
    fun convert(cp:Int):Int {
        val i=from.binarySearch(cp)
        return if(i>=0) to[i] else cp
    }
}
''',encoding='utf-8')
licenses=dest.parent/'licenses'
licenses.mkdir(exist_ok=True)
copyfile(protocol.HERE/'licenses/OpenCC-Apache-2.0.txt', licenses/'OpenCC-Apache-2.0.txt')
