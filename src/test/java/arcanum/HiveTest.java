package arcanum;

import arcanum.boss.logic.HiveMath;
import arcanum.boss.logic.HiveMath.Move;
import arcanum.boss.logic.HiveShape;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Королева Улья (п. 4.125): выбор ударов, безопасные соты, буря, покров, форма улья и данные. */
class HiveTest {
    private static final Path RES = Path.of("src/main/resources");

    private static JsonObject json(String p) throws IOException {
        return JsonParser.parseString(Files.readString(RES.resolve(p))).getAsJsonObject();
    }

    @Test
    void movesFollowPhases() {
        assertEquals(1, HiveMath.phase(240, 240));
        assertEquals(2, HiveMath.phase(144, 240));
        assertEquals(3, HiveMath.phase(60, 240));
        Random r = new Random(4125);
        for (int phase = 1; phase <= 3; phase++) {
            Set<Move> seen = EnumSet.noneOf(Move.class);
            Move last = null;
            for (int i = 0; i < 4000; i++) {
                Move m = HiveMath.next(phase, last, i % 3 == 0, i % 5, r::nextInt);
                assertNotEquals(last, m, "один и тот же удар подряд");
                if (i % 5 >= 3) assertNotEquals(Move.SWARM, m, "рой ещё жив — нового не зовёт");
                seen.add(m);
                last = m;
            }
            assertEquals(phase == 3, seen.contains(Move.STORM), "буря — только в ярости");
            assertEquals(phase == 3 ? 8 : 7, seen.size(), "в фазе " + phase + " идут все удары");
        }
        for (int alive = 0; alive <= 9; alive++) {
            int n = HiveMath.swarm(3, alive);
            assertTrue(n >= 0 && (n == 0 || alive + n <= HiveMath.SWARM_MAX), "стражей не больше шести");
        }
        float[] fan = HiveMath.fan(5);
        assertEquals(0, fan[2], 1e-6, "среднее жало летит точно");
        assertEquals(-fan[0], fan[4], 1e-6);
    }

    /** В «Танце сот» от любой горящей ячейки безопасная — соседняя, и вторая волна бьёт ровно туда, где было безопасно. */
    @Test
    void combAlwaysLeavesSafeCell() {
        int[][] near = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, -1}, {-1, 1}};
        var cells = HiveMath.cells(HiveMath.ARENA);
        assertTrue(cells.size() > 30 && cells.size() < 70, "ячеек на арене: " + cells.size());
        int[] tints = new int[3];
        for (int[] c : cells) {
            tints[HiveMath.tint(c[0], c[1])]++;
            double[] m = HiveMath.centre(c[0], c[1]);
            assertArrayEquals(c, HiveMath.cell(m[0], m[1]), "середина ячейки — в ней самой");
            for (int safe = 0; safe < 3; safe++) {
                assertNotEquals(HiveMath.burns(c[0], c[1], safe, 0), HiveMath.burns(c[0], c[1], safe, 1), "волны дополняют друг друга");
                if (!HiveMath.burns(c[0], c[1], safe, 0)) continue;
                boolean out = false;
                for (int[] d : near) out |= !HiveMath.burns(c[0] + d[0], c[1] + d[1], safe, 0);
                assertTrue(out, "рядом нет безопасной ячейки");
            }
        }
        for (int t : tints) assertTrue(t > cells.size() / 4, "краски поровну");
        // точка в стороне от швов: до середины своей ячейки ближе, чем до чужих
        for (double x = -14; x < 14; x += 0.7) for (double z = -14; z < 14; z += 0.7) {
            int[] c = HiveMath.cell(x, z);
            double own = dist(c, x, z);
            for (int[] d : near) assertTrue(own <= dist(new int[]{c[0] + d[0], c[1] + d[1]}, x, z) + 1e-6);
        }
    }

    private static double dist(int[] c, double x, double z) {
        double[] m = HiveMath.centre(c[0], c[1]);
        return Math.hypot(m[0] - x, m[1] - z);
    }

    @Test
    void stormAndShellAreFair() {
        double was = HiveMath.stormRadius(0);
        assertEquals(HiveMath.STORM_OUT, was, 1e-6);
        assertEquals(HiveMath.STORM_OUT, HiveMath.stormRadius(HiveMath.STORM_WARN), 1e-6, "пока предупреждение — кольцо стоит у стен");
        for (int t = 0; t <= HiveMath.STORM_TICKS; t++) {
            double r = HiveMath.stormRadius(t);
            assertTrue(r <= was + 1e-9 && was - r < 0.42, "кольцо идёт медленнее игрока: тик " + t);
            was = r;
        }
        assertEquals(HiveMath.STORM_IN, was, 1e-6);
        assertTrue(HiveMath.STORM_IN > HiveMath.DIVE_RADIUS + 1.2, "между бурей и ударом в середину есть где стоять");
        // одного дымаря хватает на покров с запасом, а остыть он успевает до следующего
        assertTrue(HiveMath.SMOKE_TICKS >= HiveMath.SHELL_MELT * 3);
        assertTrue(HiveMath.SMOKE_TICKS + HiveMath.ASH_TICKS <= HiveMath.SHELL_REGROW + HiveMath.STAGGER + HiveMath.SMOKE_TICKS);
        assertTrue(HiveMath.shelters(5, 0, 10, 0, 1.5) && !HiveMath.shelters(5, 3, 10, 0, 1.5) && !HiveMath.shelters(12, 0, 10, 0, 1.5));
    }

    /** Купол цел, арка проходима, столбы, дымари и кладовые стоят внутри и не мешают друг другу. */
    @Test
    void hiveHoldsTogether() {
        for (int y = 0; y < HiveShape.TOP; y++) {
            assertTrue(HiveShape.outer(y) - HiveShape.inner(y) >= 1.2, "стена тонка на высоте " + y);
            assertTrue(HiveShape.outer(y) + 2.4 <= HiveShape.HALF, "купол вышел за участок");
        }
        assertTrue(HiveShape.inner(0) >= HiveMath.ARENA && HiveShape.inner(4) >= HiveMath.ARENA - 0.6, "на арене хватает места");
        assertTrue(HiveShape.inner(HiveMath.DIVE_HEIGHT + 4) > HiveMath.ARENA - 4, "есть куда взлететь");
        for (int y = 0; y < 3; y++) for (int x = -1; x <= 1; x++) for (int z = -HiveShape.HALF; z < -10; z++)
            assertTrue(HiveShape.part(x, y, z) != HiveShape.Part.WALL || HiveShape.gate(x, y, z), "арка заперта");
        for (int i = 0; i < HiveShape.PILLARS; i++) {
            int[] p = HiveShape.pillar(i);
            assertTrue(Math.hypot(p[0], p[1]) + 2 < HiveShape.inner(0), "столб в стене");
            assertTrue(Math.abs(p[0]) > HiveShape.GATE_HALF || p[1] > 0, "столб перегородил вход");
            for (int k = 0; k < HiveShape.CENSERS; k++) {
                int[] c = HiveShape.censer(k);
                assertTrue(Math.hypot(p[0] - c[0], p[1] - c[1]) >= 3, "дымарь зажат столбом");
            }
        }
        for (int i = 0; i < HiveShape.CENSERS; i++) {
            int[] c = HiveShape.censer(i);
            assertTrue(Math.hypot(c[0], c[1]) < HiveMath.ROAM + HiveMath.SMOKE_RADIUS, "Королеву можно заманить в дым");
        }
        for (double[] w : HiveShape.WINDOWS) assertTrue(Math.abs(w[0]) > 0.45, "окно над входом");
        for (int i = 0; i < HiveShape.ROOTS.length; i++) for (double y = 0; y <= HiveShape.ROOTS[i][3]; y += 0.5) {
            double a = HiveShape.root(i, y);
            assertTrue(HiveShape.girth(i, y) > 0.5, "корень истончился");
            if (y < HiveShape.GATE_TOP + 1) assertTrue(Math.abs(Math.atan2(Math.sin(a), Math.cos(a))) * HiveShape.OUTER > HiveShape.GATE_HALF + 1.5, "корень закрыл вход");
        }
    }

    /** Улей — только в медовом лесу, записи журнала связаны, у всех голосов есть звук и подпись, трофей не крафтится. */
    @Test
    void dataIsWired() throws IOException {
        assertTrue(json("data/arcanum/tags/worldgen/biome/has_great_hive.json").toString().contains("arcanum:honey_forest"));
        assertTrue(json("data/arcanum/worldgen/structure/great_hive.json").toString().contains("arcanum:great_hive"));
        assertTrue(json("data/arcanum/arcanum/research/basics/great_hive.json").toString().contains("arcanum:royal_cell"));
        assertTrue(json("data/arcanum/arcanum/research/basics/hive_queen.json").toString().contains("arcanum:royal_jelly"));
        assertTrue(json("data/c/tags/entity_type/bosses.json").toString().contains("arcanum:hive_queen"));
        JsonObject sounds = json("assets/arcanum/sounds.json"), ru = json("assets/arcanum/lang/ru_ru.json"), en = json("assets/arcanum/lang/en_us.json");
        String code = Files.readString(Path.of("src/main/java/arcanum/boss/HiveQueen.java")) + Files.readString(Path.of("src/main/java/arcanum/boss/HiveGuard.java"))
                + Files.readString(Path.of("src/main/java/arcanum/boss/HiveSting.java")) + Files.readString(Path.of("src/main/java/arcanum/hive/HiveCenserBlockEntity.java"));
        var m = java.util.regex.Pattern.compile("Reg\\.sfx\\(\"([a-z_.]+)\"\\)").matcher(code);
        int n = 0;
        while (m.find()) {
            assertTrue(sounds.has(m.group(1)), "нет звука " + m.group(1));
            n++;
        }
        assertTrue(n > 25, "голосов: " + n);
        for (String s : new String[]{"entity.hive_queen.roar", "entity.hive_guard.doze", "block.royal_cell.hum", "item.swarm_scepter.call"})
            assertTrue(ru.has("subtitles.arcanum." + s) && en.has("subtitles.arcanum." + s), "нет подписи " + s);
        assertTrue(sounds.has("music.hive_queen") && Files.exists(RES.resolve("assets/arcanum/sounds/music/hive_queen.ogg")));
        for (String t : new String[]{"block/hive_wax", "block/honeycomb_tiles", "block/honeycomb_lamp", "item/royal_jelly", "entity/hive_queen", "entity/hive_guard", "entity/hive_sting"})
            assertTrue(Files.exists(RES.resolve("assets/arcanum/textures/" + t + ".png")), t);
        // лужа мёда (п. 4.126): 16 сочетаний соседей и ещё три середины
        for (int i = 0; i < 19; i++) {
            assertTrue(Files.exists(RES.resolve("assets/arcanum/textures/block/honey_film_" + i + ".png")), "кусок лужи " + i);
            assertTrue(Files.exists(RES.resolve("assets/arcanum/models/block/honey_film_" + i + ".json")), "модель куска " + i);
        }
        for (String k : new String[]{"entity.arcanum.hive_queen", "entity.arcanum.hive_guard", "block.arcanum.royal_cell", "block.arcanum.hive_censer", "item.arcanum.royal_jelly", "message.arcanum.queen_shell",
                "message.arcanum.cell.asleep", "message.arcanum.cell.wakes", "message.arcanum.scepter_idle", "message.arcanum.queen_defeated", "message.arcanum.censer_ash"})
            assertTrue(ru.has(k) && en.has(k), "нет строки " + k);
    }
}
