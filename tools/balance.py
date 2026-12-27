"""Расчёт баланса: достижимость и цена (п. 4.147).

  balance.py reach          — проход игры с нуля: по зонам и волнам, что стало доступно; в конце — чего достать нельзя
                              (-v — волны, -nochests — без сундуков: дойти до финала можно и без везения)
  balance.py cost [предмет] — во что обходятся ключевые предметы ступеней (минуты, эссенции, эфир)
  balance.py tiers          — все рецепты приборов мода по ступеням: видны и провалы, и слишком дорогие
  balance.py pace           — сколько часов чистой работы просит каждая ступень
  balance.py points         — хватает ли очков исследований по разделам
  balance.py check          — для сборки: тупики и очки без источника, код возврата 1, если нашлись

Рецепты, добыча и исследования читаются из данных мода, ванильные — из распакованного NeoForge (build/moddev).
Откуда что берётся в мире и сколько минут стоит — tools/balance_world.json.
"""
import collections, glob, json, math, os, re, sys, zipfile

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
DATA = os.path.join(ROOT, "src/main/resources/data")
WORLD = json.load(open(os.path.join(ROOT, "tools/balance_world.json"), encoding="utf-8"))
LOSS, KINDS, CAP = 0.75, 6, 64


def rl(s):
    return s if ":" in s else "minecraft:" + s


def fail(why):
    if os.environ.get("GITHUB_ACTIONS"):
        print("::error title=Баланс::" + why.replace("\n", "%0A"))
    sys.exit(why)


# ---------- чтение данных ----------

def load():
    """{ns/путь: json} по всем слоям; мод поверх NeoForge поверх ванили."""
    files, tags = {}, collections.defaultdict(list)
    def put(name, raw):
        if not name.endswith(".json"):
            return
        ns, kind, path = name.split("/", 2)
        if kind == "tags":
            tags[f"{ns}/{path[:-5]}"].append(json.loads(raw))
        elif kind in ("recipe", "loot_table", "arcanum"):
            files[f"{ns}/{kind}/{path[:-5]}"] = json.loads(raw)
    # данные ванили — в jar с ресурсами, теги NeoForge — в любом из остальных: на GitHub исходники не пересобираются
    # и набор jar другой, поэтому нужный ищется по содержимому, а не по имени
    found = sorted(glob.glob(os.path.join(ROOT, "build/moddev/artifacts/*.jar")))
    cache = os.environ.get("GRADLE_USER_HOME") or os.path.expanduser("~/.gradle")
    version = re.search(r"^neo_version=(.+)$", open(os.path.join(ROOT, "gradle.properties"), encoding="utf-8").read(), re.M)
    found += glob.glob(os.path.join(cache, "caches/modules-2/files-2.1/net.neoforged/neoforge", version[1].strip() if version else "*", "*/*-universal.jar"))
    def having(prefix):
        for p in found:
            if not p.endswith("-sources.jar"):
                with zipfile.ZipFile(p) as z:
                    if any(n.startswith(prefix) and n.endswith(".json") for n in z.namelist()):
                        return [p]
        return []
    vanilla, neo = having("data/minecraft/recipe/acacia_"), having("data/c/tags/")
    if not vanilla or not neo:
        fail("нет распакованного NeoForge: сначала ./gradlew build; есть только " + ", ".join(map(os.path.basename, found)))
    for j in vanilla + neo:
        with zipfile.ZipFile(j) as z:
            for n in z.namelist():
                if n.startswith("data/") and n.count("/") > 2 and n.split("/")[2] in ("tags", "recipe"):
                    put(n[5:], z.read(n))
    for p in glob.glob(DATA + "/**/*.json", recursive=True):
        put(os.path.relpath(p, DATA).replace(os.sep, "/"), open(p, encoding="utf-8").read())
    return files, tags


FILES, RAWTAGS = load()
_tags = {}


def tag(kind, name):
    ns, path = rl(name).split(":")
    key = f"{ns}/{kind}/{path}"
    if key not in _tags:
        _tags[key] = []
        out = []
        for t in RAWTAGS.get(key, []):
            for v in t["values"]:
                v = v if isinstance(v, str) else v["id"]
                out += tag(kind, v[1:]) if v.startswith("#") else [rl(v)]
        _tags[key] = list(dict.fromkeys(out))
    return _tags[key]


def options(ing):
    """Чем можно закрыть ячейку: список (предмет, эссенция кристалла или None)."""
    if isinstance(ing, list):
        return [o for i in ing for o in options(i)]
    if isinstance(ing, str):
        return [(x, None) for x in tag("item", ing[1:])] if ing.startswith("#") else [(rl(ing), None)]
    if ing.get("type") == "neoforge:components":
        items = ing["items"] if isinstance(ing["items"], list) else [ing["items"]]
        return [(rl(i), ing.get("components", {}).get("arcanum:essence")) for i in items]
    if ing.get("type") in ("neoforge:compound",):
        return [o for i in ing["children"] for o in options(i)]
    if "tag" in ing:
        return [(x, None) for x in tag("item", ing["tag"])]
    if "item" in ing:
        return [(rl(ing["item"]), None)]
    return []


Rec = collections.namedtuple("Rec", "id type out count slots essences ether crystals research extra")


def recipes():
    out = []
    for key, j in FILES.items():
        ns, kind, path = key.split("/", 2)
        if kind != "recipe" or "type" not in j:
            continue
        t = j["type"].split(":")[-1]
        r = j.get("result")
        res = r if isinstance(r, str) else (r or {}).get("id") or (r or {}).get("item")
        count = j.get("count", 1) if isinstance(r, str) else (r or {}).get("count", 1)
        if not res and "infusion" in j:
            res = "infusion:" + j["infusion"]
        if not res and "effect" in j:
            res = "effect:" + j["effect"]
        if not res:
            continue
        slots = []
        if "pattern" in j:
            c = collections.Counter("".join(j["pattern"]))
            slots = [(options(j["key"][k]), n) for k, n in c.items() if k != " "]
        for k in ("ingredients", "components"):
            for i in j.get(k, []):
                slots.append((options(i), i.get("count", 1) if isinstance(i, dict) else 1))
        for k in ("ingredient", "catalyst", "center", "template", "base", "addition"):
            if k in j:
                slots.append((options(j[k]), 1))
        out.append(Rec(f"{ns}:{path}", t, res if res.split(":")[0] in ("infusion", "effect") else rl(res), count, slots, j.get("essences", {}),
                       j.get("ether", 0), j.get("crystals", {}), j.get("research"), j))
    return out


RECIPES = recipes()
BY_OUT = collections.defaultdict(list)
for _r in RECIPES:
    BY_OUT[_r.out].append(_r)

RESEARCH = {f"arcanum:{k.split('/', 3)[3]}": v for k, v in FILES.items()
            if k.startswith("arcanum/arcanum/research/") and not k.split("/")[-1].startswith("_") and "stages" in v}
ESSENCES = {f"arcanum:{k.split('/')[-1]}": v for k, v in FILES.items() if k.startswith("arcanum/arcanum/essence/")}


# ---------- составы (как essence/logic/AutoCalc) ----------

def compositions():
    manual, bonus = {}, collections.defaultdict(collections.Counter)
    raw = {"items": [], "bonuses": []}
    for k, v in FILES.items():
        for part in raw:
            if f"/arcanum/essences/{part}/" in k:
                raw[part] += v.get("entries", [v])
    raw["items"].sort(key=lambda e: e.get("priority", 0))
    for tagged in (True, False):
        for e in raw["items"]:
            if e["target"].startswith("#") == tagged:
                for i in (tag("item", e["target"][1:]) if tagged else [rl(e["target"])]):
                    manual[i] = {a: n for a, n in e["essences"].items() if n > 0}
    for e in raw["bonuses"]:
        for i in tag("item", e["target"][1:]) if e["target"].startswith("#") else [rl(e["target"])]:
            bonus[i].update(e["essences"])
    kinds = ("crafting_shaped", "crafting_shapeless", "smelting", "blasting", "smoking", "campfire_cooking", "stonecutting", "smithing_transform")
    by = collections.defaultdict(list)
    for r in RECIPES:
        if r.type in kinds and r.out not in manual and r.slots:
            by[r.out].append(r)
    known = dict(manual)
    buckets = {f"minecraft:{b}_bucket": "minecraft:bucket" for b in ("water", "milk", "lava", "powder_snow")}
    buckets["minecraft:honey_bottle"] = "minecraft:glass_bottle"
    def evaluate(r, strict):
        s, hit = collections.Counter(), False
        for opts, n in r.slots:
            best = min((o for o, _ in opts if o in known and o != r.out), key=lambda o: sum(known[o].values()), default=None)
            if best is None:
                if strict and opts:
                    return None
                continue
            hit = True
            for a, v in known[best].items():
                s[a] += v * n
            for a, v in known.get(buckets.get(best), {}).items():
                s[a] -= v * n
        c = {a: min(CAP, math.floor(LOSS * v / r.count)) for a, v in s.items()}
        c = sorted(((a, v) for a, v in c.items() if v > 0), key=lambda e: (-e[1], e[0]))[:KINDS]
        return dict(c) if hit else None
    for passes, strict in ((16, True), (8, False)):
        for _ in range(passes):
            changed = False
            for out, rs in by.items():
                old = known.get(out)
                if not strict and old is not None:
                    continue
                cands = [c for c in (evaluate(r, strict) for r in rs) if c]
                if cands:
                    best = min(cands, key=lambda c: sum(c.values()))
                    if old is None or sum(best.values()) < sum(old.values()):
                        known[out] = best
                        changed = True
            if not changed:
                break
    for i, b in bonus.items():
        if i not in manual:
            m = collections.Counter(known.get(i, {}))
            m.update(b)
            known[i] = {a: min(CAP, v) for a, v in m.items()}
    return {i: c for i, c in known.items() if c}


COMP = compositions()


# ---------- мир ----------

def loot_items(key):
    """Что выпадает по таблице добычи (без учёта шансов)."""
    out = set()
    def walk(o):
        if isinstance(o, dict):
            if o.get("type", "").endswith("item") and "name" in o:
                out.add(rl(o["name"]))
            if o.get("type", "").endswith(":loot_table") and isinstance(o.get("value"), str):
                out.update(loot_items(o["value"]))
            for v in o.values():
                walk(v)
        elif isinstance(o, list):
            for v in o:
                walk(v)
    ns, path = rl(key).split(":")
    walk(FILES.get(f"{ns}/loot_table/{path}", {}))
    return out


def vanilla_items():
    out = set(WORLD["vanilla_late"]) and set()
    for k, ts in RAWTAGS.items():
        if k.startswith("minecraft/item/") or k.startswith("c/item/"):
            for t in ts:
                out.update(rl(v) for v in t["values"] if isinstance(v, str) and not v.startswith("#"))
    for r in RECIPES:
        if r.id.startswith("minecraft:"):
            out.add(r.out)
            out.update(o for s, _ in r.slots for o, _ in s)
    out.update(i for i in COMP)
    return {i for i in out if i.startswith("minecraft:")}


def zone_grants(zone, chests=True):
    """Предметы, блоки и существа, которые зона даёт сразу."""
    z = WORLD["zones"][zone]
    items = {rl(i) if ":" in i else "arcanum:" + i for i in z.get("items", [])}
    blocks = {"arcanum:" + b for b in z.get("blocks", [])}
    ents = {"arcanum:" + e for e in z.get("entities", [])}
    for b in blocks:
        items |= {b} | loot_items(b.replace(":", ":blocks/"))
    for e in ents:
        items |= loot_items(e.replace(":", ":entities/"))
    for c in z.get("chests", []) if chests else ():
        items |= loot_items("arcanum:" + c)
    return items, blocks, ents


STATION = {"runic": "arcanum:runic_workbench", "crucible": "arcanum:crucible", "altar": "arcanum:ritual_matrix",
           "milling": "arcanum:rune_millstones", "alloying": "arcanum:ether_furnace"}


class Run:
    def __init__(self, chests=True):
        self.chests = chests
        self.items, self.seen, self.zones = set(), set(), []
        self.done, self.known = {}, set()
        self.items |= {i for i in vanilla_items() if i not in WORLD["vanilla_late"]}
        self.wave = 0

    def learn(self):
        """Что можно постичь Моноклем по одним предметам: сначала обе части эссенции, потом она сама."""
        near = {e for i in self.items for e in COMP.get(i, ())}
        while True:
            new = {e for e in near - self.known if all(p in self.known for p in ESSENCES[e].get("parents", []))}
            if not new:
                return
            self.known |= new

    def essence_ok(self, e):
        return any(e in COMP.get(i, ()) for i in self.items)

    def tag_seen(self, t):
        t = t[1:] if t.startswith("#") else t
        return any(x in self.items or x in self.seen for k in ("item", "block", "entity_type") for x in tag(k, t))

    def has(self, t):
        return self.tag_seen(t) if t.startswith("#") else rl(t) in self.items or rl(t) in self.seen

    def req_ok(self, q):
        t, g = q["type"], q.get("item") or q.get("target") or q.get("essence") or ""
        if t in ("item", "craft"):
            return self.has(g)
        if t == "scan":
            g = g.replace("entity:", "")
            return self.has(g) or g.split("/")[0] in self.seen
        if t == "essence":
            return rl(g) in self.known
        if t == "weave":
            return all(rl(a) in self.known for a in q["anchors"])
        return True

    def missing(self, i):
        e = RESEARCH[i]
        out = ["← " + p for p in e.get("parents", []) if p not in self.done]
        return out + [q["type"] + " " + str(q.get("item") or q.get("target") or q.get("essence") or [a for a in q.get("anchors", []) if a not in self.known] or q.get("amount", ""))
                      for s in e["stages"] for q in s.get("requirements", []) if not self.req_ok(q)]

    def lack(self, r):
        out = []
        if r.research and r.research not in self.done:
            out.append("запись " + r.research)
        if r.type in STATION and STATION[r.type] not in self.items:
            out.append("прибор " + STATION[r.type])
        for opts, n in r.slots:
            if not any(o in self.items for o, _ in opts):
                out.append("предмет " + "/".join(o for o, _ in opts[:3]))
            elif all(e and not self.essence_ok(e) for _, e in opts):
                out.append("кристалл " + str(opts[0][1]))
        out += ["эссенция " + e for e in list(r.essences) + list(r.crystals) if not self.essence_ok(e)]
        return out

    def step(self):
        fresh = []
        for z, d in WORLD["zones"].items():
            if z not in self.zones and all(n in self.items or n in self.done for n in d.get("needs", [])):
                self.zones.append(z)
                i, b, e = zone_grants(z, self.chests)
                self.items |= i
                self.seen |= b | e
                fresh.append("зона " + z)
        self.learn()
        for i in RESEARCH:
            if i not in self.done and not self.missing(i):
                self.done[i] = self.wave
                fresh.append(i)
        for m in WORLD["built"]:
            if m["item"] not in self.items and m["research"] in self.done and all(self.has(n) for n in m["needs"]):
                self.items.add(m["item"])
                fresh.append(m["item"])
        while True:
            new = {r.out for r in RECIPES if r.out not in self.items and not self.lack(r)}
            if not new:
                break
            self.items |= new
            fresh += sorted(n for n in new if not n.startswith("minecraft:"))
        self.wave += 1
        return fresh

    def all(self, show=False):
        while True:
            f = self.step()
            if not f:
                return self
            if show:
                print(f"— волна {self.wave}:", ", ".join(x.replace("arcanum:", "") for x in f))


def points():
    """Очки исследований: сколько просят записи и откуда их взять. Возвращает число разделов без источника."""
    need, own, bad = collections.Counter(), collections.Counter(), 0
    for i, e in RESEARCH.items():
        for s in e["stages"]:
            for q in s.get("requirements", []):
                if q["type"] == "points":
                    need[(q.get("category", e["tab"]).split(":")[1], q.get("kind", "observation"))] += q["amount"]
                if q["type"] == "weave":
                    own[(e["tab"].split(":")[1], "theory")] += 1
        for c, ks in e.get("rewards", {}).get("points", {}).items():
            for k, n in ks.items():
                own[(c.split(":")[1], k)] += n
    own[("basics", "theory")] += sum(1 for e in ESSENCES.values() if e.get("parents"))
    print("раздел       вид           нужно  дают записи и Плетения")
    for (c, k), n in sorted(need.items()):
        endless = {"observation": c in ("basics", "alchemy", "artifacts", "underside"), "theory": True, "forbidden": True}[k]
        note = {"observation": "Монокль", "theory": "не хватит — общая Теория Основ", "forbidden": "Помутнение, свитки"}[k] if endless else "НЕТ ИСТОЧНИКА"
        bad += not endless and own[(c, k)] < n
        print(f"{c:12} {k:12} {n:6} {own[(c, k)]:6}  + {note}")
    print("общая Теория Основ: эссенции и записи дают", own[("basics", "theory")], "— сверх этого узлы по 5, боссы, находки, поручения")
    return bad


def reach(show, chests=True):
    run = Run(chests).all(show)
    bad = 0
    for z in WORLD["zones"]:
        if z not in run.zones:
            print("НЕ ОТКРЫТА зона", z, [n for n in WORLD["zones"][z]["needs"] if n not in run.items and n not in run.done])
            bad += 1
    for i in RESEARCH:
        if i not in run.done:
            print("НЕ ИЗУЧИТЬ", i, run.missing(i))
            bad += 1
    for r in RECIPES:
        if r.id.startswith("arcanum:") and r.out not in run.items:
            print("НЕ СДЕЛАТЬ", r.id, "→", r.out, run.lack(r))
            bad += 1
    for e in ESSENCES:
        if e not in run.known:
            print("НЕ ПОСТИЧЬ по предметам", e, "части:", [p for p in ESSENCES[e].get("parents", []) if p not in run.known], "носители:", sum(e in c for c in COMP.values()))
            bad += 1
    print(f"записей {len(run.done)} из {len(RESEARCH)}, предметов мода {sum(i.startswith('arcanum:') for i in run.items)}, волн {run.wave}, недостижимого {bad}")
    return bad


# ---------- цена ----------

M = WORLD["minutes"]


class Prices:
    """Минуты на предмет: дешевле всего — из мира или по рецепту; эссенции — из самого выгодного предмета."""
    def __init__(self):
        run = Run().all()
        self.cost, self.how = {}, {}
        for i in run.items:
            ns, _, name = i.partition(":")
            if ns in ("minecraft", "arcanum") and name in M[ns]:
                self.cost[i], self.how[i] = M[ns][name], "мир"
        for i in run.items:
            if i not in self.cost and i not in BY_OUT and i.split(":")[0] in ("minecraft", "arcanum"):
                self.cost[i], self.how[i] = M["default"], "мир?"
        self.ess, self.ess_from = {}, {}
        for _ in range(40):
            if not self.round():
                break

    def round(self):
        moved = False
        for i, c in self.cost.items():
            for e, n in COMP.get(i, {}).items():
                if c / n < self.ess.get(e, 1e9) - 1e-9:
                    self.ess[e], self.ess_from[e] = c / n, i
                    moved = True
        for r in RECIPES:
            c = self.of(r)
            if c is not None and c < self.cost.get(r.out, 1e9) - 1e-9 and self.how.get(r.out) != "мир":
                self.cost[r.out], self.how[r.out] = c, r
                moved = True
        return moved

    def slot(self, opts):
        best = None
        for o, e in opts:
            c = self.crystal(e) if e else self.cost.get(o)
            if c is not None and (best is None or c < best):
                best = c
        return best

    def crystal(self, e):
        """Кристалл эссенции: 10 единиц и основа (рецепт тигля essence_crystal)."""
        return self.ess[e] * 10 + self.cost["minecraft:quartz"] + M["work"]["crucible"] / 4 if e in self.ess else None

    def of(self, r):
        t = M["work"].get(r.type, M["craft"]) + r.ether * M["ether"]
        for opts, n in r.slots:
            c = self.slot(opts)
            if c is None:
                return None
            t += c * n
        for e, n in r.essences.items():
            if e not in self.ess:
                return None
            t += self.ess[e] * n
        for e, n in r.crystals.items():
            if e not in self.ess:
                return None
            t += self.crystal(e) * n
        return t / r.count


def steps():
    """Ступень записи: первая из ступеней, чьи ворота её требуют; остальное — по самой дальней ступени предков."""
    anc = {}
    def up(i):
        if i not in anc:
            anc[i] = {i}
            for p in RESEARCH[i].get("parents", []):
                anc[i] |= up(p)
        return anc[i]
    out, gates = {}, [s["gate"] for s in WORLD["steps"]]
    for k, g in enumerate(gates):
        for i in up(g):
            out.setdefault(i, (k, True))
    for i in RESEARCH:
        if i not in out:
            back = [out[a][0] + (a in gates) for a in up(i) if a in out]
            if i.startswith("arcanum:forbidden/"):
                back = [len(gates) - 1]  # запретное не привязано к лестнице: его держат Помутнение и эфирная сталь
            out[i] = (min(max(back, default=0), len(gates) - 1), False)
    return out


def entry_time(i, pr, crafted):
    """Минуты на запись: что нужно сделать, изучить, сплести. Уже созданное второй раз не считается."""
    t, parts = 0, collections.Counter()
    for s in RESEARCH[i]["stages"]:
        for q in s.get("requirements", []):
            k, g = q["type"], q.get("item") or q.get("target") or ""
            n = q.get("amount", q.get("count", 1))
            if k in ("item", "craft"):
                ids = tag("item", g[1:]) if g.startswith("#") else [rl(g)]
                have = [x for x in ids if x in pr.cost]
                key = ids[0] if ids else g
                fresh = max(0, n - crafted.get(key, 0))
                crafted[key] = max(crafted.get(key, 0), n)
                parts["вещи"] += fresh * min((pr.cost[x] for x in have), default=0)
            elif k == "scan":
                parts["поиск"] += M["scan"]
            elif k == "points":
                parts["очки"] += n * M[q.get("kind", "observation")]
            elif k == "weave":
                parts["плетение"] += M["weave"][str(max(3, min(5, q.get("radius", 3))))]
    return sum(parts.values()), parts


def pace(pr):
    st, crafted, total = steps(), {}, 0
    print("ступень            | путь: записей, часы | всё: записей, часы | цель, ч")
    for k, s in enumerate(WORLD["steps"]):
        out = []
        for main in (True, False):
            ids = [i for i, (n, m) in st.items() if n == k and m == main]
            c = collections.Counter()
            for i in ids:
                c.update(entry_time(i, pr, crafted)[1])
            out.append((len(ids), c))
        a, b = out
        total += sum(a[1].values()) + sum(b[1].values())
        print(f"{s['name']:18} | {a[0]:3} {sum(a[1].values()) / 60:5.1f} | {a[0] + b[0]:3} {(sum(a[1].values()) + sum(b[1].values())) / 60:5.1f} | {s['target']}  "
              + ", ".join(f"{x} {v / 60:.1f}" for x, v in (a[1] + b[1]).most_common()))
    print(f"всего {total / 60:.0f} ч без строительства и дороги")


def show_cost(pr, names):
    for n in names:
        i = n if ":" in n else "arcanum:" + n
        if i not in pr.cost:
            print(f"{n:24} —")
            continue
        r = pr.how[i]
        line = f"{n:24} {pr.cost[i]:7.1f} мин"
        if not isinstance(r, str):
            line += f"  {r.type:9} x{r.count} эссенций {sum(r.essences.values()):3} эфир {r.ether:4}"
        print(line)


def tiers(pr):
    """Все предметы с записью: ступень, цена, во сколько раз отличается от середины своей ступени."""
    st, rows = steps(), collections.defaultdict(list)
    for r in RECIPES:
        if r.research in st and r.out in pr.cost and r.type in STATION:
            c = pr.of(r)
            if c is not None:
                rows[st[r.research][0]].append((c, r))
    for k in sorted(rows):
        v = sorted(rows[k], key=lambda x: x[0])
        mid = v[len(v) // 2][0]
        print(f"== {WORLD['steps'][k]['name']}: рецептов {len(v)}, середина {mid:.1f} мин")
        print("  ", "; ".join(f"{r.id.split(':')[1].split('/')[-1]} {c:.1f}" for c, r in v))


KEY = [["monocle", "crucible", "essence_crystal", "copper_cap", "oak_shaft", "runic_workbench"], ["staff", "aural_stand", "gold_cap", "bone_shaft", "sigil_spark"],
       ["starsilver_ingot", "starsilver_cap", "silverwood_shaft", "starsilver_chestplate", "ritual_matrix", "arcanist_robe", "purity_ward", "sigil_chain"],
       ["ether_steel_ingot", "ether_steel_cap", "ether_steel_shaft", "ether_steel_chestplate", "empty_core", "golem_shell_ether_steel", "ether_battery", "underside_key"],
       ["void_matter_ingot", "void_shaft", "void_chestplate", "silent_cap", "brood_heart", "choir_bell", "crown_of_silence", "weaver_shaft"]]


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "reach"
    if mode == "reach":
        sys.exit(reach("-v" in sys.argv, "-nochests" not in sys.argv) > 0)
    if mode == "check":  # для сборки: тупиков нет и без везения с сундуками, у всех очков есть источник
        sys.exit(reach(False, False) + points() > 0)
    if mode == "points":
        points()
    if mode == "cost":
        P = Prices()
        for k, row in enumerate([sys.argv[2:]] if len(sys.argv) > 2 else KEY):
            print(f"-- ступень {k}" if len(sys.argv) < 3 else "")
            show_cost(P, row)
        if len(sys.argv) < 3:
            print("-- эссенции, минут за единицу:", ", ".join(f"{e.split(':')[1]} {c:.3f} ({P.ess_from[e].split(':')[1]})" for e, c in sorted(P.ess.items(), key=lambda x: -x[1])))
    if mode == "tiers":
        tiers(Prices())
    if mode == "pace":
        pace(Prices())
