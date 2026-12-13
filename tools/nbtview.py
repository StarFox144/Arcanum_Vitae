"""Превью шаблона структуры без клиента: python tools/nbtview.py <file.nbt> top.png front.png (вид сверху и спереди)."""
import gzip, struct, sys
from PIL import Image
def rd(f):
    d = gzip.open(f).read(); i = [0]
    def u(n): v = d[i[0]:i[0]+n]; i[0] += n; return v
    def s(): n = struct.unpack('>H', u(2))[0]; return u(n).decode()
    def payload(t):
        if t == 1: return u(1)[0]
        if t == 3: return struct.unpack('>i', u(4))[0]
        if t == 8: return s()
        if t == 9:
            et = u(1)[0]; n = struct.unpack('>i', u(4))[0]; return [payload(et) for _ in range(n)]
        if t == 10:
            o = {}
            while True:
                tt = u(1)[0]
                if tt == 0: return o
                k = s(); o[k] = payload(tt)
        raise Exception(t)
    u(1); s(); return payload(10)
t = rd(sys.argv[1])
pal = [p['Name'].split(':')[1] for p in t['palette']]
S = t['size']
COL = {'deepslate_tiles': (70,70,78), 'cracked_deepslate_tiles': (60,60,66), 'chiseled_deepslate': (150,120,200), 'polished_deepslate': (95,95,102),
 'deepslate_bricks': (82,82,90), 'crying_obsidian': (160,60,230), 'obsidian': (25,15,40), 'threshold_core': (230,120,255), 'cracked_deepslate_bricks': (74,74,80),
 'cobbled_deepslate': (88,88,92), 'soul_lantern': (90,220,230), 'polished_blackstone_bricks': (40,36,44), 'tuff_bricks': (120,124,112),
 'chiseled_tuff_bricks': (140,144,130), 'polished_tuff': (130,134,122), 'chiseled_tuff': (110,114,104), 'amethyst_block': (170,110,220),
 'amethyst_cluster': (220,170,255), 'large_amethyst_bud': (200,150,240), 'moss_carpet': (90,130,50), 'chain': (60,60,70), 'soul_campfire': (80,220,240),
 'ether_stone': (130,80,200), 'calcite': (220,220,215), 'smooth_basalt': (50,50,55), 'deepslate_tile_slab': (78,78,86),
 'cracked_polished_blackstone_bricks': (36,32,40), 'moss_block': (80,120,45), 'polished_blackstone': (45,42,50)}
top = Image.new('RGB', (S[0], S[2]), (200,230,255)); hgt = {}
front = Image.new('RGB', (S[0], S[1]), (200,230,255)); fz = {}
for b in t['blocks']:
    x, y, z = b['pos']; n = pal[b['state']]
    if n == 'air': continue
    if hgt.get((x,z), -1) < y: hgt[(x,z)] = y; top.putpixel((x,z), tuple(min(255, int(c*(0.75+0.05*y))) for c in COL.get(n,(255,0,0))))
    if fz.get((x,y), 99) > z: fz[(x,y)] = z; front.putpixel((x, S[1]-1-y), COL.get(n,(255,0,0)))
top.resize((S[0]*12, S[2]*12), Image.NEAREST).save(sys.argv[2])
front.resize((S[0]*12, S[1]*12), Image.NEAREST).save(sys.argv[3])
print(S, len(t['blocks']), sorted(set(COL) ^ set(pal) - {'air'}))
