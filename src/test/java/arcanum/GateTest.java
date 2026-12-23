package arcanum;

import arcanum.gate.logic.GateMath;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Врата (п. 4.124): цена, проём, сборка арки, повороты и данные без игры. */
class GateTest {
    private static final Path RES = Path.of("src/main/resources");

    private static JsonObject json(String path) throws IOException {
        return JsonParser.parseString(Files.readString(RES.resolve(path))).getAsJsonObject();
    }

    @Test
    void costGrowsAndFitsTheStore() {
        assertEquals(6, GateMath.cost(0, true));
        float was = 0;
        for (int d = 0; d <= 60000; d += 250) {
            float c = GateMath.cost(d, true);
            assertTrue(c >= was && c <= GateMath.MAX_COST, "цена на " + d);
            assertTrue(GateMath.cost(d, false) >= 30 && GateMath.cost(d, false) <= GateMath.MAX_COST, "в чужой мир на " + d);
            was = c;
        }
        assertEquals(GateMath.MAX_COST, was, "дальше — не дороже");
        assertTrue(GateMath.CAPACITY > GateMath.MAX_COST, "запаса хватает на любой путь");
        assertEquals(0, GateMath.pour(50, GateMath.CAPACITY), "полные врата не пьют");
        assertEquals(20, GateMath.pour(50, 100));
        assertEquals(0, GateMath.pour(0.3f, 0), "крохи не берут");
    }

    @Test
    void filmFillsTheArch() {
        assertTrue(GateMath.inside(0, 30, 0) && GateMath.inside(23, 10, 0) && !GateMath.inside(25, 10, 0));
        assertTrue(GateMath.inside(0, 63, 0) && !GateMath.inside(0, 65, 0) && !GateMath.inside(22, 60, 0), "свод круглый");
        for (int a = 0; a < 360; a += 5) {
            double r = GateMath.reach(Math.toRadians(a), 33.5), x = Math.cos(Math.toRadians(a)), y = Math.sin(Math.toRadians(a));
            assertTrue(GateMath.inside(x * (r - 0.1), 33.5 + y * (r - 0.1), 0) && !GateMath.inside(x * (r + 0.1), 33.5 + y * (r + 0.1), 0), "край на " + a);
        }
    }

    @Test
    void stonesRiseInOrder() {
        for (int i = 0; i < 22; i++) {
            assertEquals(0, GateMath.stone(0, i, 22));
            assertEquals(1, GateMath.stone(1, i, 22), 1e-4);
            for (float t = 0; t <= 1; t += 0.02f) {
                float k = GateMath.stone(t, i, 22);
                assertTrue(k >= 0 && k <= 1.1f, "камень " + i + " улетел на " + k);
                if (i > 0) assertTrue(GateMath.stone(t, i - 1, 22) > 0 || k == 0, "камни встают снизу вверх");
            }
        }
    }

    @Test
    void travellerFacesOutwards() {
        // вошёл прямо в лицо врат (смотрит навстречу) — вышел, глядя туда же, куда вторые врата
        for (float from : new float[]{0, 90, 180, -90}) for (float to : new float[]{0, 90, 180, -90}) {
            assertEquals(GateMath.wrap(to), GateMath.exitYaw(from + 180, from, to, true), 1e-3);
            assertEquals(GateMath.wrap(to), GateMath.exitYaw(from, from, to, false), 1e-3, "и с тыла тоже");
            assertEquals(GateMath.wrap(to + 20), GateMath.exitYaw(from + 200, from, to, true), 1e-3, "наклон взгляда сохраняется");
        }
    }

    @Test
    void modelHasEveryStone() throws IOException {
        Set<String> bones = new HashSet<>();
        json("assets/arcanum/geo/entity/path_gate.geo.json").getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")
                .forEach(b -> bones.add(b.getAsJsonObject().get("name").getAsString()));
        for (int i = 0; i < 22; i++) assertTrue(bones.contains("st_" + i), "камень " + i);
        for (int i = 0; i < GateMath.LINKS; i++) assertTrue(bones.contains("rune_" + i), "руна " + i);
        for (String b : new String[]{"moss", "moss_l", "moss_r", "crystal", "belt_r", "belt_l"}) assertTrue(bones.contains(b), b);
        for (String t : new String[]{"entity/path_gate", "entity/path_gate_old", "fx/gate_film", "fx/gate_film_hi", "item/path_gate", "item/path_rune", "item/path_rune_sign"})
            assertTrue(Files.exists(RES.resolve("assets/arcanum/textures/" + t + ".png")), t);
    }

    /** Разрушенные врата чинятся слитками из того же мира, а сундук рядом даёт первые руны. */
    @Test
    void ruinTeachesTheRecipe() throws IOException {
        String research = json("data/arcanum/arcanum/research/basics/gates.json").toString();
        assertTrue(research.contains("\"arcanum:path_gate\"") && research.contains("runic/path_gate") && research.contains("runic/path_rune"));
        assertTrue(json("data/arcanum/loot_table/chests/broken_gate.json").toString().contains("arcanum:path_rune"));
        String loot = json("data/arcanum/loot_table/blocks/path_gate.json").toString();
        assertTrue(loot.contains("\"broken\":\"false\"") && loot.contains("\"broken\":\"true\""), "разрушенные врата не выпадают целыми");
        assertTrue(json("data/c/tags/block/relocation_not_supported.json").toString().contains("arcanum:path_gate_part"));
    }
}
