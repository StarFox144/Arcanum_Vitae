package arcanum;

import arcanum.weave.logic.WeaveMath;
import arcanum.weave.logic.WeaveMath.Difficulty;
import arcanum.weave.logic.WeaveMath.Field;
import arcanum.weave.logic.WeaveMath.Graph;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты «Плетения» (раздел 6, п. 4.12 плана) на настоящем дереве эссенций мода. */
class WeaveTest {
    private static Graph g;

    @BeforeAll
    static void load() throws IOException {
        Map<String, List<String>> parents = new HashMap<>();
        Path dir = Path.of("src/main/resources/data/arcanum/arcanum/essence");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                JsonObject o = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
                List<String> ps = new ArrayList<>();
                if (o.has("parents")) for (JsonElement e : o.getAsJsonArray("parents")) ps.add(e.getAsString());
                String name = p.getFileName().toString();
                parents.put("arcanum:" + name.substring(0, name.length() - 5), ps);
            }
        }
        g = new Graph(parents);
    }

    private static int e(String name) {
        return g.index("arcanum:" + name);
    }

    private static Set<Integer> poolUpTo(int tier) {
        Set<Integer> pool = new HashSet<>();
        for (int i = 0; i < g.size(); i++) if (g.tier[i] <= tier) pool.add(i);
        return pool;
    }

    @Test
    void gridSizesFollowSection64() {
        assertEquals(37, WeaveMath.grid(3).size());
        assertEquals(61, WeaveMath.grid(4).size());
        assertEquals(91, WeaveMath.grid(5).size());
        var grid = WeaveMath.grid(3);
        int center = grid.cell(0, 0);
        assertEquals(6, grid.nbr[center].length, "у центра шесть соседей");
        assertEquals(3, grid.ring(grid.cell(3, 0)));
    }

    @Test
    void docExampleChainIsRelated() {
        // 6.2: Вода → Холод → Порядок → Металл.
        assertTrue(g.related(e("aqua"), e("gelum")) && g.related(e("gelum"), e("ordo")) && g.related(e("ordo"), e("metallum")));
        assertFalse(g.related(e("aqua"), e("metallum")));
        assertTrue(g.related(e("ignis"), e("ignis")), "одинаковые всегда связаны");
        assertFalse(g.related(e("ignis"), e("aqua")), "первичные между собой не связаны");
    }

    /** 10 000 полей тира 2 решаемы, решение генератора проходит проверку сервера, якоря — по краю и не ближе 3. */
    @Test
    void tenThousandSeedsAreSolvable() {
        Set<Integer> pool = poolUpTo(3);
        List<Integer> candidates = new ArrayList<>(pool);
        Random pick = new Random(6);
        int fields = 0;
        for (int seed = 0; seed < 10_000; seed++) {
            int n = 2 + seed % 4, radius = 3 + seed % 3;
            int[] anchors = unrelated(candidates, n, pick);
            Field f = WeaveMath.generate(seed, radius, anchors, pool, Difficulty.NORMAL, g);
            assertNotNull(f, "поле " + seed + " не построилось");
            for (int a : f.anchorCells) assertEquals(f.grid.radius, f.grid.ring(a), "якорь не на краю");
            for (int a : f.anchorCells) for (int b : f.anchorCells) if (a != b) assertTrue(f.grid.dist(a, b) >= 3);
            Map<Integer, Integer> placed = new HashMap<>();
            f.solution.forEach((c, x) -> placed.put(c, WeaveMath.actual(f, c, x, g)));
            assertTrue(WeaveMath.check(f, placed, g).solved(), "решение генератора не проходит проверку: поле " + seed);
            assertNull(WeaveMath.invalid(f, f.solution, pool));
            fields++;
        }
        assertEquals(10_000, fields);
    }

    private static int[] unrelated(List<Integer> candidates, int n, Random rnd) {
        List<Integer> out = new ArrayList<>();
        while (out.size() < n) {
            int x = candidates.get(rnd.nextInt(candidates.size()));
            if (out.stream().noneMatch(y -> g.related(x, y))) out.add(x);
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    @Test
    void fieldIsDeterministicAndAttemptChangesIt() {
        UUID player = UUID.fromString("00000000-0000-0000-0000-00000000abcd");
        int[] anchors = {e("aqua"), e("metallum")};
        Field a = WeaveMath.generate(WeaveMath.seed(player, "arcanum:alchemy/siphon#0", 0), 3, anchors, poolUpTo(3), Difficulty.NORMAL, g);
        Field b = WeaveMath.generate(WeaveMath.seed(player, "arcanum:alchemy/siphon#0", 0), 3, anchors, poolUpTo(3), Difficulty.NORMAL, g);
        Field c = WeaveMath.generate(WeaveMath.seed(player, "arcanum:alchemy/siphon#0", 1), 3, anchors, poolUpTo(3), Difficulty.NORMAL, g);
        assertArrayEquals(a.anchorCells, b.anchorCells);
        assertArrayEquals(a.voids, b.voids, "выход из GUI поле не перекручивает");
        assertFalse(java.util.Arrays.equals(a.voids, c.voids) && java.util.Arrays.equals(a.anchorCells, c.anchorCells),
                "новая попытка — новое поле");
    }

    @Test
    void unknownEssencesMakeFieldUnsolvable() {
        Set<Integer> primaries = poolUpTo(1);
        assertNull(WeaveMath.generate(1, 3, new int[]{e("aqua"), e("metallum")}, primaries, Difficulty.NORMAL, g),
                "из одних первичных Воду и Металл не связать");
    }

    @Test
    void easyHasNoVoidsAndHardDistorts() {
        Field easy = WeaveMath.generate(5, 4, new int[]{e("aqua"), e("metallum")}, poolUpTo(3), Difficulty.EASY, g);
        for (boolean v : easy.voids) assertFalse(v);
        Field hard = WeaveMath.generate(5, 4, new int[]{e("aqua"), e("metallum")}, poolUpTo(3), Difficulty.HARD, g);
        int distorted = 0;
        for (boolean d : hard.distorted) if (d) distorted++;
        assertTrue(distorted > 0, "в HARD на тире 2 есть искажённые клетки");
        assertFalse(WeaveMath.distortionOn(Difficulty.NORMAL, 4));
        assertTrue(WeaveMath.distortionOn(Difficulty.NORMAL, 5));
    }

    @Test
    void distortionPicksAStableParent() {
        int metallum = e("metallum");
        int x = WeaveMath.distort(42, 7, metallum, g);
        assertEquals(x, WeaveMath.distort(42, 7, metallum, g), "клиент и сервер видят одно и то же");
        assertTrue(x == e("saxum") || x == e("ordo"), "искажение даёт родителя");
        assertEquals(e("ignis"), WeaveMath.distort(42, 7, e("ignis"), g), "у первичной родителей нет");
    }

    @Test
    void qualityAndValidation() {
        Field f = WeaveMath.generate(11, 3, new int[]{e("aqua"), e("metallum")}, poolUpTo(3), Difficulty.EASY, g);
        Map<Integer, Integer> sol = new HashMap<>(f.solution);
        var ok = WeaveMath.check(f, sol, g);
        assertTrue(ok.solved() && ok.elegant() && ok.used() == f.solution.size(), "решение генератора изящно");
        assertTrue(ok.insightChance() >= WeaveMath.INSIGHT_BASE && ok.insightChance() <= WeaveMath.INSIGHT_MAX);
        var none = WeaveMath.check(f, Map.of(), g);
        assertFalse(none.solved());
        assertEquals(List.of(f.anchorCells[1]), none.missing());
        assertNotNull(WeaveMath.invalid(f, Map.of(f.anchorCells[0], e("ignis")), poolUpTo(3)), "на якорь класть нельзя");
        assertNotNull(WeaveMath.invalid(f, Map.of(f.grid.cell(0, 0), e("anima")), poolUpTo(2)), "неизвестную эссенцию класть нельзя");
        int[] hint = WeaveMath.hint(f, Map.of(), g);
        assertNotNull(hint);
        assertEquals(f.solution.get(hint[0]), hint[1], "подсказка — клетка решения");
    }

    @Test
    void resonanceNeedsAFullRelatedRing() {
        Field f = WeaveMath.generate(3, 3, new int[]{e("aqua"), e("metallum")}, poolUpTo(3), Difficulty.EASY, g);
        int center = f.grid.cell(0, 0);
        Map<Integer, Integer> placed = new HashMap<>();
        for (int nb : f.grid.dirs[center]) placed.put(nb, e("ordo"));
        assertTrue(WeaveMath.resonance(f, placed, g, center), "кольцо одинаковых — родственно");
        placed.put(f.grid.dirs[center][0], e("ignis"));
        assertFalse(WeaveMath.resonance(f, placed, g, center), "Пламя и Порядок не родственны — кольцо разорвано");
    }
}
