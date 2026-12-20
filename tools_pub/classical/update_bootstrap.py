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
import bootstrap

# Keep this legacy maintenance entry point in lockstep with the authoritative static builder.
dest=root/'app/src/main/assets/classical/v1'
for filename, data in bootstrap.payload().items():
    (dest/filename).write_bytes(data)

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
