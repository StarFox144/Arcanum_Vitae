package arcanum;

import arcanum.boss.logic.BossMath;
import arcanum.essence.logic.EssenceTree;
import arcanum.underside.logic.LabyrinthLayout;
import arcanum.underside.logic.LabyrinthLayout.Room;
import arcanum.underside.logic.LockMath;
import arcanum.underside.logic.MirrorMath;
import arcanum.warp.logic.WarpMath;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Часть 3 вехи 3.0 (п. 4.28): боссы тира 4, головоломки 18.4, Безмолвный амулет. */
class Tier4Test {
    // ---------- Матерь Слизи ----------

    @Test
    void motherLureNeedsLookingAtHer() {
        assertTrue(BossMath.lookingAt(0, 0, 1, 0, 0, 5), "прямо на неё");
        assertTrue(BossMath.lookingAt(0, -0.3, 1, 0, 0, 5), "чуть ниже — всё ещё видит");
        double a = Math.toRadians(BossMath.LURE_CONE + 3);
        assertFalse(BossMath.lookingAt(Math.sin(a), 0, Math.cos(a), 0, 0, 5), "отвёл взгляд дальше конуса — тяга отпускает");
        assertFalse(BossMath.lookingAt(0, 0, -1, 0, 0, 5), "спиной к ней");
        assertFalse(BossMath.lookingAt(0, 0, 0, 0, 0, 5), "без взгляда — нет");
    }

    @Test
    void motherGeysersStartNearPlayers() {
        double[][] pools = {{10, 0}, {1, 0}, {5, 5}, {0, 9}};
        double[][] players = {{0, 0}};
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[]{1, 2, 3, 0}, BossMath.geyserOrder(pools, players, 10), "ближняя лужа — первой");
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[]{1, 2}, BossMath.geyserOrder(pools, players, 2), "не больше max");
        double[][] two = {{0, 0}, {10, 1}};
        int[] both = BossMath.geyserOrder(pools, two, 2);
        assertTrue(both[0] + both[1] == 1, "у каждого игрока — по ближней луже");
        assertEquals(0, BossMath.geyserOrder(new double[0][], players, 10).length);
        org.junit.jupiter.api.Assertions.assertArrayEquals(new int[]{0, 1}, BossMath.geyserOrder(new double[][]{{3, 3}, {1, 1}}, new double[0][], 5), "без игроков — как есть");
    }

    @Test
    void motherPhasesByHealth() {
        float max = BossMath.MOTHER_HEALTH;
        assertEquals(1, BossMath.motherPhase(max, max));
        assertEquals(1, BossMath.motherPhase(max * 0.61f, max));
        assertEquals(2, BossMath.motherPhase(max * 0.6f, max), "60 % — вторая фаза (выводок, растворение)");
        assertEquals(2, BossMath.motherPhase(max * 0.31f, max));
        assertEquals(3, BossMath.motherPhase(max * 0.3f, max), "30 % — третья (дождь, ярость)");
        assertEquals(3, BossMath.motherPhase(0, max));
        assertEquals(3, BossMath.motherPhase(0, 0), "без здоровья — последняя фаза");
        assertEquals(2, BossMath.motherPhase(450, 750), "фазы — доли, и с масштабом");
    }

    @Test
    void lashArcAndEmbrace() {
        assertTrue(BossMath.inLash(0, 3, 0f), "прямо перед ней (yaw 0 — юг)");
        assertFalse(BossMath.inLash(0, -3, 0f), "за спиной — нет");
        assertFalse(BossMath.inLash(0, 5.5, 0f), "дальше 5 блоков — нет");
        assertTrue(BossMath.inLash(2, 2, 0f), "45° в сторону — да");
        assertFalse(BossMath.inLash(3, 0.5, 0f), "почти сбоку — нет");
        assertTrue(BossMath.inLash(-3, 0, 90f), "yaw 90 — смотрит на запад");
        assertFalse(BossMath.embraceBroken(10, 5f));
        assertTrue(BossMath.embraceBroken(BossMath.EMBRACE_TICKS, 0f), "дольше 4 секунд не держит");
        assertTrue(BossMath.embraceBroken(5, BossMath.EMBRACE_BREAK), "30 урона по ней — вырвался");
        assertTrue(BossMath.ARENA_LEASH < 10, "дочери не уходят из комнаты 16×16");
        assertTrue(BossMath.CHAMBER_LEASH < 16, "Матерь — в своём зале");
    }

    @Test
    void daughtersVaryByLabyrinth() {
        int[] seen = new int[3];
        for (long s = 0; s < 300; s++) {
            long start = s * 7919L - 150_000L;
            int v = BossMath.daughterVariant(start);
            assertTrue(v >= 0 && v < 3);
            assertEquals(v, BossMath.daughterVariant(start), "одинаково при каждой загрузке");
            seen[v]++;
        }
        for (int n : seen) assertTrue(n > 50, "встречаются все три дочери: " + java.util.Arrays.toString(seen));
    }

    // ---------- Безмолвный Хор ----------

    @Test
    void choirFallsInOrder() {
        boolean[] all = {true, true, true};
        assertTrue(BossMath.mayFall(0, all), "Глушитель — первым");
        assertFalse(BossMath.mayFall(1, all));
        assertFalse(BossMath.mayFall(2, all));
        assertTrue(BossMath.mayFall(1, new boolean[]{false, true, true}), "без Глушителя — Вестник");
        assertFalse(BossMath.mayFall(2, new boolean[]{false, true, true}), "Целитель — последним");
        assertTrue(BossMath.mayFall(2, new boolean[]{false, false, true}));
        assertTrue(BossMath.ORBIT_RADIUS + 1 < 7, "фигуры парят внутри арены");
    }

    @Test
    void guardianMechanics() {
        assertEquals(1f, BossMath.linkFactor(0), 1e-6, "без привратников — весь урон");
        assertEquals(0.75f, BossMath.linkFactor(1), 1e-6);
        assertEquals(0.5f, BossMath.linkFactor(2), 1e-6);
        assertEquals(0.5f, BossMath.linkFactor(5), 1e-6, "не больше половины");
        assertEquals(0, BossMath.sweepAngle(0), 1e-9);
        assertEquals(360, BossMath.sweepAngle(BossMath.SWEEP_TICKS), 1e-9, "оборот за время луча");
        assertTrue(BossMath.inSweep(0, 5, 0f, 0), "луч смотрит туда же, куда Страж (yaw 0 — юг)");
        assertFalse(BossMath.inSweep(0, -5, 0f, 0), "за спиной — нет");
        assertFalse(BossMath.inSweep(2, 5, 0f, 0), "в стороне от луча — нет");
        assertFalse(BossMath.inSweep(0, 5, 0f, 1.0), "подпрыгнул — луч прошёл под ним");
        assertFalse(BossMath.inSweep(0, 11, 0f, 0), "дальше 10 — нет");
        assertTrue(BossMath.inSweep(-5, 0, 90f, 0), "yaw 90 — запад");
        assertTrue(BossMath.SLAM_RADIUS / BossMath.SLAM_SPEED < BossMath.SLAM_INTERVAL_RAGE, "волна успевает пройти до следующей");
        assertTrue(BossMath.SLAM_RADIUS < BossMath.LEASH && BossMath.SWEEP_LENGTH < BossMath.LEASH, "удары — в пределах арены");
    }

    @Test
    void choirSongsGeometry() {
        assertTrue(BossMath.inCone(0, 5, 0f, BossMath.SHRIEK_RANGE, BossMath.SHRIEK_HALF_ANGLE), "вопль — прямо перед Вестником");
        assertFalse(BossMath.inCone(3.5, 2, 0f, BossMath.SHRIEK_RANGE, BossMath.SHRIEK_HALF_ANGLE), "60° в сторону — мимо");
        assertFalse(BossMath.inCone(0, 9, 0f, BossMath.SHRIEK_RANGE, BossMath.SHRIEK_HALF_ANGLE), "дальше 8 — мимо");
        assertEquals(BossMath.inLash(2, 2, 0f), BossMath.inCone(2, 2, 0f, BossMath.LASH_RANGE, BossMath.LASH_HALF_ANGLE), "хлыст — тот же конус");
        assertEquals(0, BossMath.ringRadius(-5, 0.5), 1e-9, "кольцо ещё не пошло");
        assertEquals(5, BossMath.ringRadius(10, 0.5), 1e-9);
        assertTrue(BossMath.ringHits(5.4, 5, 0), "на полу в кольце — задело");
        assertFalse(BossMath.ringHits(5.4, 5, 1.0), "подпрыгнул — пролетело под ним");
        assertFalse(BossMath.ringHits(7, 5, 0), "далеко от кольца — мимо");
        assertTrue(BossMath.CHORUS_RADIUS / BossMath.CHORUS_SPEED < BossMath.CHORUS_INTERVAL, "хорал успевает отзвучать до следующего");
        assertTrue(BossMath.CATHEDRAL_ORBIT < 9 && BossMath.CATHEDRAL_ORBIT > BossMath.ORBIT_RADIUS, "в Соборе Хор кружит шире, но над нефом");
    }

    @Test
    void sanctuaryShieldsTheMostWounded() {
        assertEquals(-1, BossMath.mostWounded(new float[]{180, 180, 180}, new float[]{180, 180, 180}, BossMath.SANCTUARY_BELOW), "все целы");
        assertEquals(1, BossMath.mostWounded(new float[]{150, 60, 100}, new float[]{180, 180, 180}, BossMath.SANCTUARY_BELOW));
        assertEquals(2, BossMath.mostWounded(new float[]{170, 170, 100}, new float[]{180, 180, 180}, BossMath.SANCTUARY_BELOW));
        assertEquals(-1, BossMath.mostWounded(new float[]{150}, new float[]{180}, BossMath.SOLO_SANCTUARY), "солист — только раненый всерьёз");
    }

    @Test
    void voicesVaryByLabyrinth() {
        int[] seen = new int[3];
        int differ = 0;
        for (long s = 0; s < 300; s++) {
            long start = s * 7919L - 150_000L;
            int v = BossMath.voiceVariant(start);
            assertTrue(v >= 0 && v < 3);
            assertEquals(v, BossMath.voiceVariant(start), "одинаково при каждой загрузке");
            if (v != BossMath.daughterVariant(start)) differ++;
            seen[v]++;
        }
        for (int n : seen) assertTrue(n > 50, "встречаются все три голоса: " + java.util.Arrays.toString(seen));
        assertTrue(differ > 100, "голос выбирается не так же, как дочь");
    }

    // ---------- Безмолвный амулет ----------

    @Test
    void amuletHalvesEventWarp() {
        assertArrayEquals(new int[]{0, 1}, WarpMath.dampen(1, 0), "первая единица — в половинку");
        assertArrayEquals(new int[]{1, 0}, WarpMath.dampen(1, 1), "вторая — целая единица");
        assertArrayEquals(new int[]{1, 0}, WarpMath.dampen(2, 0));
        assertArrayEquals(new int[]{2, 1}, WarpMath.dampen(5, 0));
        assertArrayEquals(new int[]{0, 1}, WarpMath.dampen(0, 1), "ноль не трогает половинку");
        int total = 0, half = 0;
        for (int i = 0; i < 10; i++) {
            int[] d = WarpMath.dampen(1, half);
            total += d[0];
            half = d[1];
        }
        assertEquals(5, total, "10 событий по 1 — ровно 5");
    }

    // ---------- Планировка: три головоломки и босс ----------

    @Test
    void layoutHasOnePuzzleOfEachKind() {
        Set<LabyrinthLayout.Boss> bosses = EnumSet.noneOf(LabyrinthLayout.Boss.class);
        for (long seed = 0; seed < 200; seed++) {
            LabyrinthLayout l = LabyrinthLayout.generate(seed);
            assertEquals(3, l.count(Room.PUZZLE));
            Set<LabyrinthLayout.Puzzle> kinds = EnumSet.noneOf(LabyrinthLayout.Puzzle.class);
            for (int i = 0; i < LabyrinthLayout.SIZE * LabyrinthLayout.SIZE; i++) {
                if (l.room(i) == Room.PUZZLE) assertTrue(kinds.add(l.puzzle(i)), "вид не повторяется");
                else assertNull(l.puzzle(i));
            }
            assertEquals(EnumSet.allOf(LabyrinthLayout.Puzzle.class), kinds);
            bosses.add(l.bossKind());
        }
        assertEquals(EnumSet.allOf(LabyrinthLayout.Boss.class), bosses, "встречаются оба босса");
    }

    // ---------- Зеркальный зал ----------

    @Test
    void mirrorHallIsSolvableAndScrambled() {
        Set<Integer> slots = Set.of(2, 4, 10);
        for (long seed = 0; seed < 400; seed++) {
            MirrorMath.Layout l = MirrorMath.generate(seed);
            assertTrue(slots.contains(l.emitterZ()), "Светоч — не в проёме: " + l.emitterZ());
            boolean onWall = l.receiverX() == 0 || l.receiverX() == 15 || l.receiverZ() == 0 || l.receiverZ() == 15;
            assertTrue(onWall, "Приёмник в стене");
            int along = l.receiverX() == 0 || l.receiverX() == 15 ? l.receiverZ() : l.receiverX();
            assertTrue(slots.contains(along), "Приёмник — не в проёме: " + along);
            assertFalse(l.receiverX() == 0 && l.receiverZ() == l.emitterZ(), "Приёмник — не на месте Светоча");
            assertTrue(MirrorMath.trace(l.emitterZ(), l.solution()).hits(l.receiverX(), l.receiverZ()), "решение доводит луч: " + seed);
            assertFalse(MirrorMath.trace(l.emitterZ(), l.initial()).hits(l.receiverX(), l.receiverZ()), "сразу не решено: " + seed);
            Set<Long> seen = new HashSet<>();
            int turns = 0;
            for (MirrorMath.Mirror m : l.mirrors()) {
                assertTrue(m.x() % 2 == 0 && m.z() % 2 == 0 && m.x() >= 2 && m.x() <= 10 && m.z() >= 2 && m.z() <= 10, "призма на сетке");
                assertTrue(seen.add(MirrorMath.key(m.x(), m.z())), "одна призма на узел");
            }
            for (long cell : MirrorMath.trace(l.emitterZ(), l.solution()).cells()) if (l.solution().containsKey(cell)) turns++;
            assertTrue(turns >= MirrorMath.MIN_MIRRORS && turns <= MirrorMath.MAX_MIRRORS, "поворотов на пути: " + turns);
            assertTrue(l.mirrors().size() >= turns + MirrorMath.MIN_DECOYS, "есть ложные призмы");
        }
    }

    @Test
    void mirrorReflection() {
        // «/»: восток → север, север → восток, запад → юг, юг → запад.
        assertEquals(3, MirrorMath.reflect(0, true));
        assertEquals(0, MirrorMath.reflect(3, true));
        assertEquals(1, MirrorMath.reflect(2, true));
        assertEquals(2, MirrorMath.reflect(1, true));
        // «\»: восток → юг, юг → восток, запад → север, север → запад.
        assertEquals(1, MirrorMath.reflect(0, false));
        assertEquals(0, MirrorMath.reflect(1, false));
        assertEquals(3, MirrorMath.reflect(2, false));
        assertEquals(2, MirrorMath.reflect(3, false));
        assertEquals(MirrorMath.Layout.class, MirrorMath.generate(7).getClass());
        assertEquals(MirrorMath.generate(7), MirrorMath.generate(7), "раскладка по зерну одна и та же");
    }

    // ---------- Эссенциальный замок ----------

    private static EssenceTree tree() throws IOException {
        Map<String, List<String>> parents = new HashMap<>();
        Path dir = Path.of("src/main/resources/data/arcanum/arcanum/essence");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String name = p.getFileName().toString();
                var obj = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
                List<String> ps = new ArrayList<>();
                obj.getAsJsonArray("parents").forEach(e -> ps.add(e.getAsString()));
                parents.put("arcanum:" + name.substring(0, name.length() - 5), ps);
            }
        }
        return new EssenceTree(parents);
    }

    @Test
    void essentialLockChains() throws IOException {
        EssenceTree tree = tree();
        Set<String> pairs = new HashSet<>();
        for (long seed = 0; seed < 300; seed++) {
            String[] r = LockMath.chain(tree, seed);
            assertNotNull(r);
            assertTrue(tree.tier(r[0]) <= LockMath.MAX_END_TIER && tree.tier(r[1]) <= LockMath.MAX_END_TIER, "концы — уровни 1–2");
            assertFalse(tree.related(r[0], r[1]), "без звена цепь не замкнуть");
            List<String> links = LockMath.links(tree, r[0], r[1]);
            assertFalse(links.isEmpty());
            assertTrue(links.stream().anyMatch(b -> tree.tier(b) <= LockMath.MAX_LINK_TIER), "звено достижимо");
            for (String b : links) assertTrue(LockMath.solved(tree, r, r[0], b, r[1]));
            assertFalse(LockMath.solved(tree, r, r[1], links.get(0), r[0]), "концы не меняются местами");
            assertFalse(LockMath.solved(tree, r, r[0], r[0], r[1]), "звено — не сам конец");
            pairs.add(r[0] + ">" + r[1]);
        }
        assertTrue(pairs.size() > 20, "замки разные: " + pairs.size());
        // Пламя и Вода — звено только Пар.
        assertEquals(List.of("arcanum:vapor"), LockMath.links(tree, "arcanum:ignis", "arcanum:aqua"));
        assertTrue(LockMath.solved(tree, new String[]{"arcanum:ignis", "arcanum:aqua"}, "arcanum:ignis", "arcanum:vapor", "arcanum:aqua"));
        assertFalse(LockMath.solved(tree, new String[]{"arcanum:ignis", "arcanum:aqua"}, "arcanum:ignis", "arcanum:lux", "arcanum:aqua"));
    }
}
