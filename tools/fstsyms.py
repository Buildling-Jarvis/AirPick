# Extracts the word list (output symbol table) embedded in a Vosk Gr.fst graph.
# Usage: python3 tools/fstsyms.py path/to/graph/Gr.fst > words.txt
import struct, sys
MAGIC = struct.pack('<i', 2125658996)
def parse(data, off):
    p = off + 4
    n, = struct.unpack_from('<i', data, p); p += 4 + n          # name
    p += 8                                                       # available_key
    size, = struct.unpack_from('<q', data, p); p += 8
    words = []
    for _ in range(size):
        n, = struct.unpack_from('<i', data, p); p += 4
        words.append(data[p:p+n].decode('utf-8')); p += n
        p += 8
    return words
data = open(sys.argv[1], 'rb').read()
offs = []; i = data.find(MAGIC)
while i != -1 and len(offs) < 4:
    offs.append(i); i = data.find(MAGIC, i + 1)
tables = []
for o in offs:
    try: tables.append(parse(data, o))
    except Exception as e: pass
words = max(tables, key=len)
sys.stdout.write('\n'.join(words) + '\n')
