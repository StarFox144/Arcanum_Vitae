import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Генератор данных и плейсхолдер-текстур Arcanum Vitae. Запуск из папки mod:
 *   java tools/GenAssets.java
 * Создаёт: определения 42 эссенций, рецепты кристаллов для тигля и текстуры 16×16.
 * Текстуры — временные заглушки до появления настоящего арта (раздел 27 плана).
 */
public class GenAssets {
    static final Path RES = Path.of("src/main/resources");

    // id, цвет, родитель 1, родитель 2 (пусто у первичных)
    static final String[][] ESSENCES = {
            {"ignis", "E8572A", "", ""}, {"aqua", "3A8FD8", "", ""}, {"terra", "6B8E3A", "", ""},
            {"ventus", "E6E0A8", "", ""}, {"ordo", "E9E9F5", "", ""}, {"chaos", "4A3A5A", "", ""},
            // Уровень 2
            {"vita", "D63A5A", "terra", "aqua"}, {"lux", "FFF2A0", "ventus", "ignis"},
            {"gelum", "A8E0F0", "aqua", "ordo"}, {"saxum", "8A8A8A", "terra", "ordo"},
            {"motus", "C8C8E0", "ventus", "ordo"}, {"vacuum", "5A5A6A", "ventus", "chaos"},
            {"venenum", "7AB82A", "aqua", "chaos"}, {"potentia", "F0D040", "ignis", "ordo"},
            {"cinis", "6A5A50", "ignis", "chaos"}, {"vapor", "D0E8F0", "ignis", "aqua"},
            {"pulvis", "B8A078", "terra", "chaos"}, {"tempestas", "8AB0D8", "ventus", "aqua"},
            // Уровень 3
            {"herba", "3EA83A", "vita", "terra"}, {"bestia", "A0683A", "vita", "motus"},
            {"metallum", "B0B8C8", "saxum", "ordo"}, {"vitrum", "80E8E0", "saxum", "lux"},
            {"mors", "404048", "vita", "chaos"}, {"umbra", "2A2A3A", "lux", "vacuum"},
            {"mens", "F0A0C8", "potentia", "ordo"}, {"machina", "8090A0", "motus", "saxum"},
            {"fames", "9A3A2A", "vita", "vacuum"}, {"tutela", "4A7AC8", "saxum", "potentia"},
            {"telum", "C83A3A", "potentia", "chaos"}, {"iter", "D8A050", "motus", "terra"},
            {"magia", "B060E8", "potentia", "lux"},
            // Уровень 4 (формулы исправлены так, чтобы оба родителя были уровня 3 или ниже)
            {"homo", "F0C8A0", "bestia", "mens"}, {"faber", "A07850", "machina", "mens"},
            {"anima", "E8E8FF", "vita", "magia"}, {"larva", "5A7A5A", "mors", "motus"},
            {"corruptio", "7A2A8A", "magia", "chaos"}, {"alienum", "4A2A6A", "vacuum", "umbra"},
            {"tempus", "D0C090", "motus", "mens"}, {"avaritia", "E8C030", "fames", "metallum"},
            {"sensus", "60D0B0", "mens", "ventus"}, {"esca", "E89040", "fames", "herba"},
            {"pannus", "E0D0C0", "bestia", "herba"},
    };

    public static void main(String[] args) throws IOException {
        if (args.length > 0 && args[0].equals("threshold_arena")) { // п. 4.94: только шаблон арены «Порог»
            thresholdArena();
            return;
        }
        Map<String, Integer> tiers = new LinkedHashMap<>();
        for (String[] e : ESSENCES) {
            int tier = e[2].isEmpty() ? 1 : Math.max(tiers.get(e[2]), tiers.get(e[3])) + 1;
            tiers.put(e[0], tier);
            String parents = e[2].isEmpty() ? "[]" : "[\"arcanum:" + e[2] + "\", \"arcanum:" + e[3] + "\"]";
            write("data/arcanum/arcanum/essence/" + e[0] + ".json", "{\n  \"color\": \"#" + e[1] + "\",\n  \"parents\": "
                    + parents + ",\n  \"tier\": " + tier + "\n}\n");

            // Кристалл эссенции X: осколок Шардита (тег arcanum:crystal_catalysts) + X×8 + Порядок×2 (для самого Порядка — ×10).
            String essences = e[0].equals("ordo") ? "\"arcanum:ordo\": 10"
                    : "\"arcanum:" + e[0] + "\": 8, \"arcanum:ordo\": 2";
            write("data/arcanum/recipe/crucible/crystal_" + e[0] + ".json", "{\n  \"type\": \"arcanum:crucible\",\n"
                    + "  \"research\": \"arcanum:alchemy/essence_crystals\",\n"
                    + "  \"catalyst\": { \"tag\": \"arcanum:crystal_catalysts\" },\n"
                    + "  \"essences\": { " + essences + " },\n"
                    + "  \"result\": { \"id\": \"arcanum:essence_crystal\", \"components\": { \"arcanum:essence\": \"arcanum:"
                    + e[0] + "\" } }\n}\n");
        }
        System.out.println("Эссенций: " + ESSENCES.length + ", уровни: " + tiers);

        sprite("item/monocle", Map.of('G', 0xE8B83A, 'g', 0xA87820, 'b', 0x9FD8E8, 'w', 0xFFFFFF, 'D', 0x8A6A20),
                "................",
                "................",
                "....GGGGGG......",
                "...GgbbbbgG.....",
                "..GgbwbbbbgG....",
                "..GbwbbbbbbG....",
                "..GbbbbbbbbG....",
                "..GbbbbbbbbG....",
                "..GgbbbbbbgG....",
                "...GgbbbbgG.....",
                "....GGGGGG......",
                ".........D......",
                "..........D.....",
                "...........D....",
                "............D...",
                "................");
        sprite("item/journal", Map.of('B', 0x4A2E1A, 'b', 0x7A4E2A, 'P', 0xB48CFF, 'p', 0xE8DCC0),
                "................",
                "..BBBBBBBBBBB...",
                "..BbbbbbbbbbBp..",
                "..BbbbbPbbbbBp..",
                "..BbbbPPPbbbBp..",
                "..BbbPbPbPbbBp..",
                "..BbbbbPbbbbBp..",
                "..BbbbbPbbbbBp..",
                "..BbbbPPPbbbBp..",
                "..BbbbbbbbbbBp..",
                "..BbbbbbbbbbBp..",
                "..BbbbbbbbbbBp..",
                "..BBBBBBBBBBBp..",
                "...ppppppppppp..",
                "................",
                "................");
        sprite("item/insight_dust", Map.of('P', 0x9A6CE0, 'p', 0x6A48B0, 'c', 0x7FE0FF, 's', 0xFFFFFF),
                "................",
                "................",
                ".......s........",
                "............s...",
                "...s............",
                "........c.......",
                ".....cc.p.......",
                "....cpPpc.c.....",
                "...cpPPpPpc.....",
                "..cpPpPPpPpc....",
                ".cpPPpPpPPpPc...",
                ".pPpPPpPPpPpp...",
                "..pppppppppp....",
                "................",
                "................",
                "................");
        // Кристалл — в оттенках серого: цвет эссенции накладывается в игре.
        sprite("item/essence_crystal", Map.of('W', 0xFFFFFF, 'L', 0xE0E0E0, 'M', 0xB0B0B0, 'D', 0x787878),
                "................",
                ".......W........",
                "......WLW.......",
                "......WLLM......",
                ".....WLLMM......",
                ".....WLLMMD.....",
                "....WLLLMMD.....",
                "....WLLMMMD.....",
                "....WLLMMMD.....",
                "....WLLMMDD.....",
                ".....LLMMDD.....",
                ".....LMMMD......",
                "......MMDD......",
                "......MDD.......",
                ".......D........",
                "................");
        sprite("item/alchemical_fertilizer", Map.of('g', 0x3E8A2E, 'G', 0x6CC84A, 't', 0x8A6A3A, 'S', 0xC8B08A, 's', 0x9A8060),
                "................",
                "................",
                "......gg........",
                ".....gGGg.......",
                "....gGGGGg......",
                ".....tttt.......",
                "....sSSSSs......",
                "...sSSgSSSs.....",
                "...sSgGgSSs.....",
                "...sSSgSSSs.....",
                "...sSSSSSSs.....",
                "...sSSSSSSs.....",
                "....ssssss......",
                "................",
                "................",
                "................");
        crucibleSide();
        emptyStructure();
        nodeGlow();
        tier1();
        corruption();
        ores();
        silverwood();
        distillation();
        ritual();
        wards();
        tubes();
        warp();
        weave();
        mobs();
        golems();
        etherSteel();
        threshold();
        underside();
        labyrinth();
        tier4();
        finale();
        voidGear();
        utilities();
        worldFinds();
        essenceIcons();
    }

    // ---------- Големы (веха 2.0, раздел 16): ядра поведения и оболочка из Звёздного серебра ----------

    static void golems() throws IOException {
        // Ядра — рамка Пустого ядра, внутри цвет и знак поведения.
        String[][] cores = {
                {"collector_core", "4A5A8A", "8AB0F0",
                        "........", ".#....#.", ".#....#.", ".##..##.", "..####..", "...##...", "...##...", "........"},
                {"harvester_core", "2E5A2A", "B8E070",
                        "...#....", "..###...", "...#.#..", ".#.###..", ".###.#..", "...###..", "...#....", "...#...."},
                {"guard_core", "6A2424", "F08A6A",
                        "......#.", ".....##.", "....##..", ".#.##...", "..##....", "..##....", ".#..#...", "........"},
                {"porter_core", "5A4A2A", "E8C070",
                        "........", ".######.", ".#....#.", ".######.", ".#.##.#.", ".#....#.", ".######.", "........"},
                {"lumberjack_core", "4A3A22", "C8E070",
                        "..###...", ".#####..", "..####..", "...#....", "...#....", "...#....", "...#....", "........"},
                {"shepherd_core", "3A4A2E", "F0F0E0",
                        "..###...", ".#...#..", ".#...#..", ".....#..", ".....#..", ".....#..", ".....#..", "........"},
                {"alchemist_core", "26385A", "8AE0F0",
                        "...##...", "...##...", "..#..#..", ".#....#.", ".#.##.#.", ".######.", "..####..", "........"},
                {"cleaner_core", "5A5A68", "FFFFFF",
                        "...#....", "...#....", ".#####..", "...#..#.", "...#.###", "......#.", ".#......", "........"},
        };
        for (String[] c : cores) {
            int inner = Integer.parseInt(c[1], 16), glyph = Integer.parseInt(c[2], 16);
            String[] rows = {
                    "................",
                    "................",
                    "......LLLL......",
                    "....LLMWWMLL....",
                    "...LMvvvvvvML...",
                    "...MvvvvvvvvM...",
                    "..LMvvvvvvvvML..",
                    "..LWvvvvvvvvWL..",
                    "..LMvvvvvvvvML..",
                    "..MMvvvvvvvvMM..",
                    "...MvvvvvvvvM...",
                    "...DMvvvvvvMD...",
                    "....DDMMMMDD....",
                    "......DDDD......",
                    "................",
                    "................"};
            // Знак 8×8 кладётся в середину (x 4–11, y 4–11), только поверх внутренней части.
            for (int y = 0; y < 8; y++) {
                char[] row = rows[4 + y].toCharArray();
                for (int x = 0; x < 8; x++) if (c[3 + y].charAt(x) == '#' && row[4 + x] == 'v') row[4 + x] = 'g';
                rows[4 + y] = new String(row);
            }
            sprite("item/" + c[0], Map.of('W', 0xFFFFFF, 'L', 0xDCE6F8, 'M', 0xA8B8D8, 'D', 0x6E80A8, 'v', inner, 'g', glyph), rows);
        }
        // Оболочка из Звёздного серебра: бледно-голубой металл с заклёпками и светлыми прожилками.
        Random rnd = new Random(1716);
        int[] metal = {0xB8C8E8, 0xA8B8D8, 0xC4D2EE, 0x9CAED0};
        BufferedImage shell = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = metal[rnd.nextInt(metal.length)];
            if (x == 0 || y == 0) c = 0xDCE6F8;
            if (x == 15 || y == 15) c = 0x6E80A8;
            if ((x == 3 || x == 12) && (y == 3 || y == 12)) c = 0xFFFFFF;
            if (y == 7 && x > 1 && x < 14 && rnd.nextInt(3) > 0) c = 0xFFF6B0;
            shell.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/golem_shell_starsilver", shell);

        // Печати-метки: пергаментная пластина и белый знак (в мире его красит цвет канала).
        BufferedImage plate = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean border = x == 2 || x == 13 || y == 2 || y == 13;
            int c = border ? 0xB8A57E : (rnd.nextInt(5) == 0 ? 0xE0D2B0 : 0xEDE2C4);
            plate.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/golem_seal_plate", plate);
        String[][] runes = {
                {"send", "E8803A", "...##...", "..####..", ".#.##.#.", "...##...", "...##...", "...##...", ".######.", "........"},
                {"receive", "4A9AE8", ".######.", "...##...", "...##...", "...##...", ".#.##.#.", "..####..", "...##...", "........"},
                {"request", "E8C83A", "..####..", ".##..##.", ".....##.", "....##..", "...##...", "........", "...##...", "........"},
                {"zone", "6AC83A", "###..###", "#......#", "#......#", "........", "........", "#......#", "#......#", "###..###"},
        };
        for (String[] r : runes) {
            BufferedImage rune = blank();
            BufferedImage item = blank();
            int ink = Integer.parseInt(r[1], 16);
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                if (x >= 2 && x <= 13 && y >= 2 && y <= 13) item.setRGB(x, y, plate.getRGB(x, y));
            }
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
                if (r[2 + y].charAt(x) != '#') continue;
                rune.setRGB(4 + x, 4 + y, 0xFFFFFFFF);
                item.setRGB(4 + x, 4 + y, 0xFF000000 | ink);
            }
            save("block/golem_seal_rune_" + r[0], rune);
            save("item/golem_seal_" + r[0], item);
        }

        // Улучшения големов (16.5): латунное кольцо, внутри цвет и знак улучшения.
        String[][] upgrades = {
                {"speed", "2A4A6A", "9AE0FF", "........", "#..#....", ".#..#...", "..#..#..", "..#..#..", ".#..#...", "#..#....", "........"},
                {"strength", "5A2A1A", "F0A060", "........", ".######.", ".######.", "..####..", "..####..", ".######.", ".######.", "........"},
                {"vision", "2A3A2A", "B0F0A0", "........", "..####..", ".#....#.", "#..##..#", "#..##..#", ".#....#.", "..####..", "........"},
                {"fire_resistance", "5A1A0A", "FF8A3A", "...#....", "...##...", "..###...", "..####..", ".#####..", ".######.", "..####..", "........"},
                {"swimming", "1A3A5A", "6AC0FF", "........", ".##..##.", "#..##..#", "........", ".##..##.", "#..##..#", "........", "........"},
                {"luck", "1A4A2A", "60F080", "..#..#..", ".###.##.", "..####..", ".######.", "..####..", ".##.###.", "..#..#..", "...#...."},
                {"silk_touch", "4A3A4A", "F0E0F0", "......#.", ".....##.", "....##..", "...##...", "..##....", ".##.....", ".#......", "........"},
                {"silence", "2A2A30", "8A8AA0", "........", "...##...", "..####..", "..####..", ".######.", "........", "...##...", "........"},
                {"self_repair", "4A1A2A", "FF6A8A", "........", ".##..##.", "########", "########", ".######.", "..####..", "...##...", "........"},
        };
        for (String[] u : upgrades) {
            String[] rows = {
                    "................",
                    "......BBBB......",
                    "....BBbbbbBB....",
                    "...BbbvvvvbbB...",
                    "..BbvvvvvvvvbB..",
                    "..BbvvvvvvvvbB..",
                    ".BbvvvvvvvvvvbB.",
                    ".BbvvvvvvvvvvbB.",
                    ".BbvvvvvvvvvvbB.",
                    ".BbvvvvvvvvvvbB.",
                    "..BbvvvvvvvvbB..",
                    "..BbvvvvvvvvbB..",
                    "...BbbvvvvbbB...",
                    "....BBbbbbBB....",
                    "......BBBB......",
                    "................"};
            for (int y = 0; y < 8; y++) {
                char[] row = rows[4 + y].toCharArray();
                for (int x = 0; x < 8; x++) if (u[3 + y].charAt(x) == '#' && row[4 + x] == 'v') row[4 + x] = 'g';
                rows[4 + y] = new String(row);
            }
            sprite("item/golem_upgrade_" + u[0], Map.of('B', 0x8A6420, 'b', 0xD8A848,
                    'v', Integer.parseInt(u[1], 16), 'g', Integer.parseInt(u[2], 16)), rows);
        }

        // Посох голема: тёмное древко с глиняным навершием и голубой искрой прозрения.
        sprite("item/golem_staff", Map.of('w', 0x6A4A2A, 'W', 0x8A6A40, 'c', 0x9AA4B8, 'C', 0xC0C8D8, 'd', 0x6A7488, 's', 0x7FE0FF),
                "................",
                "...........ccc..",
                "..........cCCCc.",
                "..........cCsCd.",
                "..........cCCCd.",
                "...........ddd..",
                "..........W.....",
                ".........Ww.....",
                "........Ww......",
                ".......Ww.......",
                "......Ww........",
                ".....Ww.........",
                "....Ww..........",
                "...Ww...........",
                "..Ww............",
                "................");
    }

    // ---------- Эфирная сталь (веха 2.0, тир 3): слиток, детали посоха, снаряжение, латы, оболочка голема ----------

    static void etherSteel() throws IOException {
        Random rnd = new Random(1719);
        sprite("item/ether_steel_ingot", Map.of('W', 0xFFFFFF, 'L', 0xD8C8F0, 'M', 0xA890D8, 'D', 0x6A50A0, 's', 0x7FE0FF),
                "................",
                "................",
                "................",
                "...........s....",
                "..........sWs...",
                "......LLLLLs....",
                "....LLWWLLLLM...",
                "...LWWLLLLLMMD..",
                "..LLLLLLLLMMMD..",
                "..MLLLLLLMMMDD..",
                "..MMMMMMMMMDD...",
                "...DDDDDDDDD....",
                "................",
                "................",
                "................",
                "................");
        save("item/staff_shaft_ether_steel", shaft(0xB8A0E8, 0x6A50A0));
        save("item/staff_cap_ether_steel", cap(0xD8C8FF, 0x7A5AB8));
        Map<Character, Integer> PAL = Map.of('M', 0x5A4090, 'm', 0xA890D8, 'W', 0xE0D4FF, 'h', 0x7A5230, 'H', 0x4A3018, 'c', 0x7FE0FF);
        sprite("item/ether_steel_pickaxe", PAL,
                "................",
                "..MMMMMMMM......",
                ".MWWWWWWWWM.....",
                ".Mm..hH..mM.....",
                "..M.hH....M.....",
                "...hH......M....",
                "..hH............",
                ".hH.............",
                "hH..............",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
        sprite("item/ether_steel_axe", PAL,
                "................",
                "....MMM.........",
                "...MWWmM........",
                "..MWmmmMh.......",
                "..MmmmM.hH......",
                "...MmM...hH.....",
                "....M.....hH....",
                "...........hH...",
                "............hH..",
                ".............hH.",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
        sprite("item/ether_steel_shovel", PAL,
                "................",
                "...........MM...",
                "..........MWmM..",
                ".........MWmmM..",
                ".........MmmM...",
                "........hMMM....",
                ".......hH.......",
                "......hH........",
                ".....hH.........",
                "....hH..........",
                "...hH...........",
                "..hH............",
                "................",
                "................",
                "................",
                "................");
        sprite("item/ether_steel_sword", PAL,
                "................",
                ".............WM.",
                "............WmM.",
                "...........WmM..",
                "..........WmM...",
                ".........WmM....",
                "........WmM.....",
                ".......WmM......",
                "..MM..WmM.......",
                "...MMWmM........",
                "....McM.........",
                "....hHM.........",
                "...hH.MM........",
                "..hH............",
                ".MM.............",
                "................");
        sprite("item/ether_steel_helmet", PAL,
                "................",
                "................",
                "................",
                "....MMMMMMMM....",
                "...MWWWWWWWWM...",
                "...MWmmmmmmWM...",
                "...MmmmmmmmmM...",
                "...Mmm.cc.mmM...",
                "...Mm..cc..mM...",
                "...MM......MM...",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
        sprite("item/ether_steel_chestplate", PAL,
                "................",
                "..MMM......MMM..",
                "..MWmM....MmWM..",
                "..MmmmMMMMmmmM..",
                "...MmmWWWWmmM...",
                "....MmmmmmmM....",
                "....MmmccmmM....",
                "....MmmmmmmM....",
                "....MmmmmmmM....",
                "....MmmmmmmM....",
                "....MMMMMMMM....",
                "................",
                "................",
                "................",
                "................",
                "................");
        sprite("item/ether_steel_leggings", PAL,
                "................",
                "....MMMMMMMM....",
                "....MWWWWWWM....",
                "....MmmmmmmM....",
                "....MmmMMmmM....",
                "....MmmM.MmM....",
                "....MmmM.MmM....",
                "....MmmM.MmM....",
                "....MmmM.MmM....",
                "....MMMM.MMM....",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
        sprite("item/ether_steel_boots", PAL,
                "................",
                "................",
                "................",
                "................",
                "................",
                "....MMM..MMM....",
                "....MmM..MmM....",
                "....MmM..MmM....",
                "...MmmM..MmmM...",
                "...MWmM..MWmM...",
                "...MMMM..MMMM...",
                "................",
                "................",
                "................",
                "................",
                "................");
        // Латы на теле: два слоя 64×32 сплошной фиолетовой стали с прожилками (развёртка ванильная).
        int[] steel = {0xA890D8, 0x9A80CC, 0xB4A0E0, 0x8C72BE};
        for (int layer = 1; layer <= 2; layer++) {
            BufferedImage img = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) {
                int c = steel[rnd.nextInt(steel.length)];
                if ((x + y * 3) % 11 == 0) c = 0xE0D4FF;
                if (x % 8 == 0 || y % 8 == 0) c = 0x5A4090;
                img.setRGB(x, y, 0xFF000000 | c);
            }
            save("models/armor/ether_steel_layer_" + layer, img);
        }
        // Оболочка голема из Эфирной стали.
        BufferedImage shell = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = steel[rnd.nextInt(steel.length)];
            if (x == 0 || y == 0) c = 0xE0D4FF;
            if (x == 15 || y == 15) c = 0x5A4090;
            if ((x == 3 || x == 12) && (y == 3 || y == 12)) c = 0x7FE0FF;
            shell.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/golem_shell_ether_steel", shell);

        // Фокус-кузня: тёмный камень с плитой из Эфирной стали сверху и светящейся руной фокуса.
        int[] dark = {0x3A3640, 0x34303A, 0x423D48, 0x2E2A33};
        BufferedImage top = blank(), side = blank(), bottom = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean rim = x == 0 || y == 0 || x == 15 || y == 15;
            int c = rim ? 0x5A4090 : steel[rnd.nextInt(steel.length)];
            double d = Math.hypot(x - 7.5, y - 7.5);
            if (Math.abs(d - 4.5) < 0.7) c = 0x7FE0FF;
            if (d < 1.2) c = 0xE0D4FF;
            top.setRGB(x, y, 0xFF000000 | c);
            int sc = dark[rnd.nextInt(dark.length)];
            if (y < 4) sc = y == 3 ? 0x5A4090 : steel[rnd.nextInt(steel.length)];
            if (y > 5 && (x == 3 || x == 12)) sc = 0x7FE0FF;
            if (y == 10 && x > 3 && x < 12) sc = 0x6A50A0;
            side.setRGB(x, y, 0xFF000000 | sc);
            bottom.setRGB(x, y, 0xFF000000 | dark[rnd.nextInt(dark.length)]);
        }
        save("block/focus_forge_top", top);
        save("block/focus_forge_side", side);
        save("block/focus_forge_bottom", bottom);

        // Печати тиров 2–3 (8.3): пергамент со знаком своей эссенции.
        sigil("item/sigil_exchange", 0x8A6A20, "..####..", ".#....#.", "#..##...", "#.#..#..", "..#..#.#", "...##..#", ".#....#.", "..####..");
        sigil("item/sigil_stasis", 0x3A8FD8, "...#....", ".#.#.#..", "..###...", "#######.", "..###...", ".#.#.#..", "...#....", "........");
        sigil("item/sigil_wind_step", 0x6A6A98, "........", "##..#...", "....##..", "###.###.", "....##..", "##..#...", "........", "........");
        sigil("item/sigil_ward", 0x4A7AC8, ".######.", ".#....#.", ".#.##.#.", ".#.##.#.", ".#....#.", "..#..#..", "...##...", "........");
        sigil("item/sigil_chain_lightning", 0xD88A10, "....##..", "...##...", "..####..", "....##..", "...##...", "..##....", ".##.....", "#.......");
        sigil("item/sigil_raise", 0x5A7A2A, "...##...", "..####..", ".#.##.#.", "...##...", "..####..", "..####..", "..####..", "########");
        sigil("item/sigil_transfer", 0x7A2A8A, "..####..", ".#....#.", "#..##..#", "#.#..#.#", "#.#..#.#", "#..##..#", ".#....#.", "..####..");
        // Иконка эффекта «Стазис» 18×18: голубая снежинка.
        BufferedImage stasis = new BufferedImage(18, 18, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 18; y++) for (int x = 0; x < 18; x++) {
            int dx = x - 9, dy = y - 9;
            boolean arm = (dx == 0 || dy == 0 || dx == dy || dx == -dy) && Math.abs(dx) <= 7 && Math.abs(dy) <= 7;
            if (arm) stasis.setRGB(x, y, Math.abs(dx) + Math.abs(dy) <= 2 ? 0xFFFFFFFF : 0xFF7FE0FF);
        }
        save("mob_effect/stasis", stasis);
        // Якорь перемещения: плачущий обсидиан с фиолетовым вихрем.
        BufferedImage anchorTex = blank();
        int[] obs = {0x1A1028, 0x221432, 0x140C20, 0x2A1A3E};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = obs[rnd.nextInt(obs.length)];
            double d = Math.hypot(x - 7.5, y - 7.5);
            double a = Math.atan2(y - 7.5, x - 7.5);
            if (d < 6.5 && Math.abs(Math.sin(a * 2 + d * 0.9)) < 0.25) c = 0xA040E0;
            if (d < 1.5) c = 0xE0B0FF;
            anchorTex.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/travel_anchor", anchorTex);
        // Эфирная батарея: стеклянная колба в оправе Эфирной стали, внутри — голубой эфир.
        sprite("item/ether_battery", Map.of('M', 0x5A4090, 'm', 0xA890D8, 'G', 0xD8F0F8, 'e', 0x7FE0FF, 'E', 0x3AA8D8, 'W', 0xFFFFFF),
                "................",
                "......MMMM......",
                ".....MmmmmM.....",
                "......MMMM......",
                ".....GGGGGG.....",
                ".....GWeeeG.....",
                ".....GeeeeG.....",
                ".....GeEeeG.....",
                ".....GeeEeG.....",
                ".....GeeeEG.....",
                ".....GEeeeG.....",
                ".....GeEeeG.....",
                ".....GGGGGG.....",
                "......MMMM......",
                ".....MmmmmM.....",
                "......MMMM......");
    }

    // ---------- «Порог» (17, 19.1): арена Стража Порога, Ядро Порога, Сердце, Пустотная пыль, Ключ Изнанки ----------

    static void threshold() throws IOException {
        Random rnd = new Random(1722);
        // Ядро: тёмный сланец с руной — горящей (бодрствует) или погасшей (спит).
        for (boolean dormant : new boolean[]{false, true}) {
            BufferedImage top = blank(), side = blank();
            int glow = dormant ? 0x4A3A5A : 0xC070FF;
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int c = new int[]{0x2A2A30, 0x32323A, 0x26262C}[rnd.nextInt(3)];
                double d = Math.hypot(x - 7.5, y - 7.5);
                if (Math.abs(d - 5) < 0.6 || d < 1.5) c = glow;
                if ((x == 7 || x == 8) && y > 2 && y < 13) c = glow;
                top.setRGB(x, y, 0xFF000000 | c);
                int sc = new int[]{0x2A2A30, 0x32323A, 0x26262C}[rnd.nextInt(3)];
                if (y == 0 || y == 15) sc = 0x1A1A20;
                if (y == 8 && x > 2 && x < 13) sc = glow;
                side.setRGB(x, y, 0xFF000000 | sc);
            }
            String suffix = dormant ? "_dormant" : "";
            save("block/threshold_core_top" + suffix, top);
            save("block/threshold_core_side" + suffix, side);
        }
        sprite("item/threshold_heart", Map.of('D', 0x3A2A4A, 'P', 0x8040C0, 'p', 0xB070F0, 'W', 0xF0D8FF, 'r', 0x5A3A7A),
                "................",
                "................",
                "...DDD...DDD....",
                "..DPPPD.DPPPD...",
                ".DPpWpPDPpppPD..",
                ".DPWppPPPpppPD..",
                ".DPppprPpppPPD..",
                ".DPPpprrrpPPPD..",
                "..DPPprrrpPPD...",
                "...DPPPrPPPD....",
                "....DPPPPPD.....",
                ".....DPPPD......",
                "......DPD.......",
                ".......D........",
                "................",
                "................");
        sprite("item/void_dust", Map.of('V', 0x3A3A4A, 'v', 0x5A5A6A, 'b', 0x1A1A24, 's', 0xA080D0),
                "................",
                "................",
                ".......s........",
                "............s...",
                "...s............",
                "........b.......",
                ".....bb.v.......",
                "....bvVvb.b.....",
                "...bvVVvVvb.....",
                "..bvVvVVvVvb....",
                ".bvVVvVvVVvVb...",
                ".vVvVVvVVvVvv...",
                "..vvvvvvvvvv....",
                "................",
                "................",
                "................");
        sprite("item/underside_key", Map.of('G', 0x4AC8A0, 'g', 0x2A8A70, 'M', 0x5A4090, 'm', 0xA890D8, 'P', 0xC070FF, 'W', 0xFFFFFF),
                "................",
                "....MMMM........",
                "...MmPPmM.......",
                "..MmPWGPmM......",
                "..MPGGGgPM......",
                "..MPGggGPM......",
                "...MmPPmM.......",
                "....MmmM........",
                ".....Mm.........",
                ".....Mm.........",
                ".....MmMM.......",
                ".....Mm.........",
                ".....MmMMM......",
                ".....Mm.........",
                ".....MM.........",
                "................");

        thresholdArena();
    }

    /**
     * Шаблон арены «Порог» (п. 4.94; было 27×12×27, п. 4.86) — 41×24×41, амфитеатр, вырезанный в горе: всё над полом в
     * радиусе 19 — воздух. Пол — круг радиуса 17 из колец (не лучей — лучи от середины читались звездой): у Ядра —
     * чёрный кирпич и светящееся кольцо Эфирного камня, плитка сланца, кольцо рун на 6 (там же, где руны босса), светлое
     * кольцо туфа, кольцо кирпича на 10, выветренная плитка с мхом, кайма. 4 столба под кристаллы-якоря (вершина —
     * плачущий обсидиан на высоте 4). Колоннада на 15: 12 колонн 2×2 (база, ствол с поясом туфа, капитель) и арки между
     * ними с замковым камнем из Эфирного камня и фонарём душ на цепи; три пролёта обрушены (обломки на полу, две колонны
     * обломаны). На севере за колоннадой на помосте — Врата Порога: стрельчатая арка 11×15 из обсидиана и чёрного кирпича,
     * по проёму — светящийся обод из Эфирного камня, на ключе — плачущий обсидиан. На юге — проход. Жаровни душ на
     * постаментах, четыре аметистовые жеоды в полу (кристаллы светятся), мох у края и у колонн.
     */
    static void thresholdArena() throws IOException {
        Random rnd = new Random(1794);
        List<String> palette = new ArrayList<>(List.of("minecraft:air", "minecraft:deepslate_tiles", "minecraft:cracked_deepslate_tiles",
                "minecraft:chiseled_deepslate", "minecraft:polished_deepslate", "minecraft:deepslate_bricks",
                "minecraft:crying_obsidian", "minecraft:obsidian", "arcanum:threshold_core", "minecraft:cracked_deepslate_bricks",
                "minecraft:cobbled_deepslate", "minecraft:soul_lantern[hanging=true,waterlogged=false]", "minecraft:polished_blackstone_bricks",
                "minecraft:tuff_bricks", "minecraft:chiseled_tuff_bricks", "minecraft:polished_tuff", "minecraft:chiseled_tuff",
                "minecraft:amethyst_block", "minecraft:amethyst_cluster[facing=up,waterlogged=false]",
                "minecraft:large_amethyst_bud[facing=up,waterlogged=false]", "minecraft:moss_carpet", "minecraft:chain[axis=y,waterlogged=false]",
                "minecraft:soul_campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]", "arcanum:ether_stone",
                "minecraft:calcite", "minecraft:smooth_basalt", "minecraft:deepslate_tile_slab[type=bottom,waterlogged=false]",
                "minecraft:cracked_polished_blackstone_bricks", "minecraft:moss_block", "minecraft:polished_blackstone"));
        final int AIR = 0, TILE = 1, CRACKED = 2, RUNE = 3, POLISHED = 4, BRICK = 5, CRYING = 6, OBSIDIAN = 7, CORE = 8, CRACKED_BRICK = 9,
                COBBLED = 10, LANTERN = 11, BLACK_BRICK = 12, TUFF_BRICK = 13, TUFF_CAP = 14, TUFF = 15, TUFF_CHISELED = 16, AMETHYST = 17,
                CLUSTER = 18, BUD = 19, MOSS = 20, CHAIN = 21, FIRE = 22, ETHER = 23, CALCITE = 24, BASALT = 25, SLAB = 26, BLACK_CRACKED = 27,
                MOSS_BLOCK = 28, BLACK = 29;
        final int S = 41, H = 24, C = 20;
        int[][][] grid = new int[S][H][S];
        for (int[][] a : grid) for (int[] b : a) java.util.Arrays.fill(b, -1);
        java.util.function.BiFunction<Integer, Integer, Boolean> inside = (x, z) -> x >= 0 && z >= 0 && x < S && z < S;
        // воздух над полом в радиусе 19 и над помостом Врат
        for (int dx = -C; dx <= C; dx++) for (int dz = -C; dz <= C; dz++) {
            boolean dais = dz <= -16 && Math.abs(dx) <= 7;
            if (Math.hypot(dx, dz) > 19.2 && !dais) continue;
            for (int y = 1; y < H; y++) grid[dx + C][y][dz + C] = AIR;
        }
        // ---------- пол: кольца ----------
        Set<Long> runes = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            double a = 2 * Math.PI * i / 8;
            runes.add(key((int) Math.round(Math.cos(a) * 6), (int) Math.round(Math.sin(a) * 6)));
        }
        for (int dx = -C; dx <= C; dx++) for (int dz = -C; dz <= C; dz++) {
            double d = Math.hypot(dx, dz);
            boolean dais = dz <= -15 && dz >= -20 && Math.abs(dx) <= 7;
            if (d > 17.45 && !dais) continue;
            int f;
            if (dx == 0 && dz == 0) f = CORE;
            else if (d < 1.6) f = BLACK_BRICK;
            else if (Math.abs(d - 2.6) < 0.5) f = ETHER;
            else if (d < 5.5) f = rnd.nextInt(100) < 14 ? CRACKED : TILE;
            else if (runes.contains(key(dx, dz))) f = RUNE;
            else if (Math.abs(d - 6) < 0.5) f = POLISHED;
            else if (d < 9.5) f = rnd.nextInt(100) < 10 ? TUFF_CHISELED : TUFF_BRICK;
            else if (Math.abs(d - 10) < 0.5) f = rnd.nextInt(100) < 22 ? CRACKED_BRICK : BRICK;
            else if (d < 15.5) {
                int r = rnd.nextInt(100);
                f = r < 14 ? CRACKED : r < 14 + (int) ((d - 10.5) * 3) ? COBBLED : TILE;
            } else if (Math.abs(d - 16) < 0.55) f = POLISHED;
            else if (d <= 17.45) f = BRICK;
            else f = POLISHED; // помост Врат
            grid[dx + C][0][dz + C] = f;
        }
        // помост Врат: кайма из чёрного кирпича, порог — Эфирный камень
        for (int dx = -7; dx <= 7; dx++) for (int dz = -20; dz <= -15; dz++) {
            if (Math.hypot(dx, dz) <= 16.6) continue;
            if (Math.abs(dx) == 7 || dz == -20) grid[dx + C][0][dz + C] = BLACK_BRICK;
            if (dz == -17 && Math.abs(dx) <= 3) grid[dx + C][0][dz + C] = ETHER;
        }
        // ---------- столбы под кристаллы-якоря: база, ствол, капитель туфа, вершина — плачущий обсидиан на высоте 4 ----------
        for (int sx : new int[]{-8, 8}) for (int sz : new int[]{-8, 8}) {
            int x = sx + C, z = sz + C;
            grid[x][1][z] = BLACK_BRICK;
            grid[x][2][z] = POLISHED;
            grid[x][3][z] = TUFF_CAP;
            grid[x][4][z] = CRYING;
            for (int[] o : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) grid[x + o[0]][1][z + o[1]] = SLAB;
        }
        // ---------- колоннада: 12 колонн 2×2 на радиусе 15, север и юг — между колоннами (Врата и проход) ----------
        int cols = 12;
        double[] ang = new double[cols];
        int[][] foot = new int[cols][2];
        int[] heights = new int[cols];
        boolean[] arch = new boolean[cols]; // арка от колонны k к k + 1
        Set<Integer> gap = Set.of(5, 11), broken = Set.of(2, 6, 10);
        for (int k = 0; k < cols; k++) {
            ang[k] = Math.toRadians(-75 + 30 * k);
            foot[k][0] = (int) Math.round(15 * Math.cos(ang[k])) - 1;
            foot[k][1] = (int) Math.round(15 * Math.sin(ang[k])) - 1;
            arch[k] = !gap.contains(k) && !broken.contains(k);
        }
        for (int k = 0; k < cols; k++) {
            int before = (k + cols - 1) % cols;
            boolean leftOk = arch[before], rightOk = arch[k];
            heights[k] = leftOk || rightOk ? 9 : (k % 2 == 0 ? 5 : 4);
        }
        for (int k = 0; k < cols; k++) {
            int h = heights[k];
            for (int ix = 0; ix < 2; ix++) for (int iz = 0; iz < 2; iz++) {
                int x = foot[k][0] + ix + C, z = foot[k][1] + iz + C;
                for (int y = 1; y <= h; y++) {
                    int b;
                    if (y == 1) b = BLACK_BRICK;
                    else if (h == 9 && y == 8) b = TUFF_CAP;
                    else if (h == 9 && y == 9) b = POLISHED;
                    else if (y == 5) b = TUFF_BRICK;
                    else b = (y % 2 == 0) ? BRICK : POLISHED;
                    if (h < 9 && y == h) b = (ix + iz) % 2 == 0 ? CRACKED_BRICK : BRICK;
                    if (h < 9 && y == h && ix == 1 && iz == 1) b = AIR; // обломанный верх неровный
                    grid[x][y][z] = b;
                }
                if (h < 9 && ix == 0 && iz == 0) grid[x][h + 1][z] = MOSS;
            }
            // база шире ствола: плиты вокруг
            for (int ix = -1; ix <= 2; ix++) for (int iz = -1; iz <= 2; iz++) {
                if (ix >= 0 && ix <= 1 && iz >= 0 && iz <= 1) continue;
                if ((ix == -1 || ix == 2) && (iz == -1 || iz == 2)) continue;
                int x = foot[k][0] + ix + C, z = foot[k][1] + iz + C;
                if (inside.apply(x, z) && grid[x][1][z] == AIR) grid[x][1][z] = SLAB;
            }
        }
        // арки между колоннами по кругу r = 15: исподом — дуга от капители (y 8) до 10 посередине; верх — 10; над целыми
        // пролётами и колоннами — карниз на 11; в замке — Эфирный камень, под ним — фонарь душ на цепи
        for (int k = 0; k < cols; k++) {
            int next = (k + 1) % cols;
            boolean stub = broken.contains(k) && k == 2; // у обрушенного пролёта 2 — обломок арки у колонны 2
            if (!arch[k] && !stub) continue;
            double a0 = ang[k], a1 = ang[next] + (next == 0 ? 2 * Math.PI : 0);
            double gapA = 1.2 / 15; // полширины колонны в радианах
            Set<Long> done = new HashSet<>();
            for (double t = a0; t <= a1; t += 0.004) {
                double u = (t - a0 - gapA) / (a1 - a0 - 2 * gapA);
                if (stub && u > 0.32) break;
                for (double rr : new double[]{14.6, 15.4}) {
                    int x = (int) Math.round(rr * Math.cos(t)) + C, z = (int) Math.round(rr * Math.sin(t)) + C;
                    if (!inside.apply(x, z) || !done.add(key(x, z))) continue;
                    double soffit = u <= 0 || u >= 1 ? 8 : 8 + 2.2 * Math.sqrt(Math.max(0, 1 - (2 * u - 1) * (2 * u - 1)));
                    for (int y = (int) Math.round(soffit); y <= 10; y++) {
                        if (grid[x][y][z] > 0 && grid[x][y][z] != AIR) continue;
                        boolean key = Math.abs(u - 0.5) < 0.07 && y == 10;
                        grid[x][y][z] = key && !stub ? ETHER : (y == 10 && rnd.nextInt(100) < 12 ? CRACKED_BRICK : BRICK);
                    }
                    if (!stub) grid[x][11][z] = POLISHED;
                }
            }
            if (!stub) {
                double mid = (a0 + a1) / 2;
                int x = (int) Math.round(15 * Math.cos(mid)) + C, z = (int) Math.round(15 * Math.sin(mid)) + C;
                if (grid[x][9][z] == AIR) grid[x][9][z] = CHAIN;
                if (grid[x][8][z] == AIR) grid[x][8][z] = LANTERN;
            }
        }
        // обломки под обрушенными пролётами: колотый сланец, плиты, лежачий барабан колонны
        for (int k : broken) {
            int next = (k + 1) % cols;
            double a0 = ang[k], a1 = ang[next] + (next == 0 ? 2 * Math.PI : 0);
            for (int i = 0; i < 9; i++) {
                double t = a0 + (a1 - a0) * (0.15 + 0.7 * rnd.nextDouble()), rr = 12.5 + rnd.nextDouble() * 3.5;
                int x = (int) Math.round(rr * Math.cos(t)) + C, z = (int) Math.round(rr * Math.sin(t)) + C;
                if (inside.apply(x, z) && grid[x][1][z] == AIR && grid[x][0][z] > 0) grid[x][1][z] = i % 3 == 0 ? SLAB : i % 3 == 1 ? COBBLED : CRACKED_BRICK;
            }
            double t = (a0 + a1) / 2;
            int bx = (int) Math.round(13.2 * Math.cos(t)) + C, bz = (int) Math.round(13.2 * Math.sin(t)) + C;
            int tx = (int) Math.round(-Math.sin(t) * 1.0), tz = (int) Math.round(Math.cos(t) * 1.0);
            for (int i = -1; i <= 1; i++) {
                int x = bx + tx * i, z = bz + tz * i;
                if (inside.apply(x, z) && grid[x][1][z] == AIR) grid[x][1][z] = i == 0 ? TUFF_BRICK : POLISHED;
            }
        }
        // ---------- Врата Порога на севере: стрельчатая арка (проём 7, дуги радиуса 6 и 8 из точек ±2.5 на высоте 8) ----------
        for (int dx = -5; dx <= 5; dx++) for (int y = 1; y < H; y++) {
            int ax = Math.abs(dx);
            double inner = y <= 8 ? 99 : 8 + Math.sqrt(Math.max(0, 36 - (ax + 2.5) * (ax + 2.5)));
            double outer = y <= 8 ? 99 : 8 + Math.sqrt(Math.max(0, 64 - (ax + 2.5) * (ax + 2.5)));
            boolean open = ax <= 3 && y <= inner;
            boolean solid = !open && y <= outer && (ax <= 5);
            if (!solid) continue;
            // обод проёма — Эфирный камень (светится), снаружи — чёрный кирпич, в замке — плачущий обсидиан
            boolean rim = (ax == 4 && y <= 9) || (ax <= 3 && y <= inner + 1.2);
            for (int dz : new int[]{-19, -18}) {
                int b = dz == -19 ? OBSIDIAN : rim ? ETHER : (y + ax) % 4 == 0 ? BLACK_CRACKED : BLACK_BRICK;
                if (y <= 2 && ax >= 4) b = TUFF_CAP;
                if (dx == 0 && y >= 13 && dz == -18) b = CRYING;
                grid[dx + C][y][dz + C] = b;
            }
        }
        // фонарь душ на цепи из замка Врат
        for (int y = 11; y <= 12; y++) if (grid[C][y][-18 + C] == AIR) grid[C][y][-18 + C] = CHAIN;
        if (grid[C][10][-18 + C] == AIR) grid[C][10][-18 + C] = LANTERN;
        // ---------- жаровни душ на постаментах ----------
        for (int deg : new int[]{-30, 30, 150, 210}) {
            double a = Math.toRadians(deg);
            int x = (int) Math.round(12.5 * Math.cos(a)) + C, z = (int) Math.round(12.5 * Math.sin(a)) + C;
            grid[x][1][z] = BLACK;
            grid[x][2][z] = FIRE;
        }
        // ---------- аметистовые жеоды в полу: аметист, кальцит, базальт; кристаллы сверху ----------
        for (int deg : new int[]{0, 180, 62, 118}) {
            double a = Math.toRadians(deg), r = deg % 180 == 0 ? 13 : 13.6;
            int gx = (int) Math.round(r * Math.cos(a)), gz = (int) Math.round(r * Math.sin(a));
            // центр — между блоками (ядро 2×2) и неровный край: с центром в блоке ядро и кальцит по углам
            // складывались в «плюс» с белыми углами
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                double ox = dx - 0.5, oz = dz - 0.5;
                double d = Math.hypot(ox, oz) * (1 + 0.2 * Math.sin(Math.atan2(oz, ox) * 3 + a * 2.3));
                int x = gx + dx + C, z = gz + dz + C;
                if (!inside.apply(x, z) || grid[x][0][z] <= 0 || d > 2.75) continue;
                grid[x][0][z] = d < 1.25 ? AMETHYST : d < 2.05 ? CALCITE : BASALT;
                int h = Math.floorMod(dx * 73 + dz * 151 + deg * 7, 5);
                if (d < 1.25 && grid[x][1][z] == AIR) {
                    if (d < 0.8 && h < 3) grid[x][1][z] = CLUSTER;
                    else if (h == 1 || h == 3) grid[x][1][z] = BUD;
                }
            }
        }
        // ---------- мох: пятна у края и у колонн (не на кольцах рун и не на помосте) ----------
        for (int dx = -C; dx <= C; dx++) for (int dz = -C; dz <= C; dz++) {
            double d = Math.hypot(dx, dz);
            if (d < 11 || d > 17.4 || dz < -15) continue;
            double n = Math.sin(dx * 0.55 + 1.3) * Math.cos(dz * 0.5 - 0.7) + 0.6 * Math.sin((dx - dz) * 0.31 + 2.1);
            int x = dx + C, z = dz + C;
            if (n > 0.75 && grid[x][1][z] == AIR && grid[x][0][z] > 0 && grid[x][0][z] != AMETHYST && grid[x][0][z] != CALCITE) {
                grid[x][1][z] = MOSS;
                if (n > 1.2) grid[x][0][z] = MOSS_BLOCK;
            }
        }
        List<int[]> blocks = new ArrayList<>();
        for (int x = 0; x < S; x++) for (int y = 0; y < H; y++) for (int z = 0; z < S; z++) {
            if (grid[x][y][z] >= 0) blocks.add(new int[]{x, y, z, grid[x][y][z]});
        }
        structure("threshold", new int[]{S, H, S}, palette, blocks);
    }

    static long key(int dx, int dz) {
        return ((long) dx << 32) ^ (dz & 0xFFFFFFFFL);
    }

    /** Шаблон структуры NBT (формат ванильных .nbt): палитра «имя[свойство=значение,…]» и блоки {x, y, z, палитра}. */
    static void structure(String name, int[] size, List<String> palette, List<int[]> blocks) throws IOException {
        Path out = RES.resolve("data/arcanum/structure/" + name + ".nbt");
        Files.createDirectories(out.getParent());
        try (java.io.DataOutputStream d = new java.io.DataOutputStream(
                new java.util.zip.GZIPOutputStream(Files.newOutputStream(out)))) {
            d.writeByte(10); d.writeUTF("");
            d.writeByte(3); d.writeUTF("DataVersion"); d.writeInt(3955);
            d.writeByte(9); d.writeUTF("size"); d.writeByte(3); d.writeInt(3);
            for (int v : size) d.writeInt(v);
            d.writeByte(9); d.writeUTF("palette"); d.writeByte(10); d.writeInt(palette.size());
            for (String entry : palette) {
                int br = entry.indexOf('[');
                d.writeByte(8); d.writeUTF("Name"); d.writeUTF(br < 0 ? entry : entry.substring(0, br));
                if (br >= 0) {
                    d.writeByte(10); d.writeUTF("Properties");
                    for (String kv : entry.substring(br + 1, entry.length() - 1).split(",")) {
                        String[] e = kv.split("=");
                        d.writeByte(8); d.writeUTF(e[0]); d.writeUTF(e[1]);
                    }
                    d.writeByte(0);
                }
                d.writeByte(0);
            }
            d.writeByte(9); d.writeUTF("blocks"); d.writeByte(10); d.writeInt(blocks.size());
            for (int[] b : blocks) {
                d.writeByte(9); d.writeUTF("pos"); d.writeByte(3); d.writeInt(3);
                d.writeInt(b[0]); d.writeInt(b[1]); d.writeInt(b[2]);
                d.writeByte(3); d.writeUTF("state"); d.writeInt(b[3]);
                d.writeByte(0);
            }
            d.writeByte(9); d.writeUTF("entities"); d.writeByte(10); d.writeInt(0);
            d.writeByte(0);
        }
    }

    // ---------- Порченые мобы (13.4): текстуры под ванильные модели коровы, человека и слизи ----------

    static void mobs() throws IOException {
        Random rnd = new Random(1708);
        // Зверь (модель коровы, 64×32): тёмно-фиолетовая шкура с прожилками и светящимися глазами.
        BufferedImage beast = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        int[] hide = {0x3A2440, 0x442A4C, 0x4E3058, 0x30203A};
        for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) {
            int c = hide[rnd.nextInt(hide.length)];
            if ((x * 7 + y * 3) % 23 == 0) c = 0x9A3BC0;
            beast.setRGB(x, y, 0xFF000000 | c);
        }
        for (int x : new int[]{7, 8, 11, 12}) beast.setRGB(x, 9, 0xFFFF60F0);
        save("entity/corrupted_beast", beast);

        // Шепчущий (модель человека, 64×64): почти чёрный силуэт с бледными глазами.
        BufferedImage whisper = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        int[] dark = {0x14121A, 0x1A1722, 0x201C2A, 0x0E0C12};
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            boolean used = y < 32 || (y >= 48);
            if (!used) continue;
            whisper.setRGB(x, y, 0xFF000000 | dark[rnd.nextInt(dark.length)]);
        }
        for (int x : new int[]{9, 10, 13, 14}) whisper.setRGB(x, 11, 0xFFE8E8FF);
        save("entity/whisperer", whisper);

        // Ползучая слизь (модель слизи, 64×32): полупрозрачная фиолетовая оболочка, тёмное ядро, чёрные глаза.
        BufferedImage slime = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 32; x++) slime.setRGB(x, y, 0xA0000000 | (rnd.nextBoolean() ? 0x8A3AB0 : 0x7A2A9A));
        for (int y = 16; y < 28; y++) for (int x = 0; x < 24; x++) slime.setRGB(x, y, 0xFF000000 | (rnd.nextBoolean() ? 0x4A1A5A : 0x3A1048));
        for (int y = 0; y < 8; y++) for (int x = 32; x < 40; x++) slime.setRGB(x, y, 0xFF101010);
        for (int y = 8; y < 10; y++) for (int x = 32; x < 36; x++) slime.setRGB(x, y, 0xFF2A0A30);
        save("entity/creeping_slime", slime);

        // Опухоль (внешняя оболочка слизи, 64×32): непрозрачный багрово-фиолетовый нарост с прожилками.
        BufferedImage tumor = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        int[] flesh = {0x6A1A4A, 0x7A2456, 0x5A1440, 0x8A2E62};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 32; x++) {
            int c = flesh[rnd.nextInt(flesh.length)];
            if ((x * 5 + y * 11) % 17 == 0) c = 0xD04080;
            tumor.setRGB(x, y, 0xFF000000 | c);
        }
        save("entity/tumor", tumor);

        // Безмолвная пыль: серая горстка с белыми искрами. Ядро узла: светящаяся сфера в серебряной оправе.
        sprite("item/silent_dust", Map.of('g', 0x8A8E98, 'G', 0xB8BCC8, 'd', 0x5A5E68, 'w', 0xFFFFFF),
                "................",
                "................",
                "................",
                "................",
                "........w.......",
                "......gGg.......",
                ".....gGGGg..w...",
                "....gGgGGgg.....",
                "...dgGGgGGgd....",
                "..dggGGGgGGgd...",
                "..ddgggggggdd...",
                "...ddddddddd....",
                "................",
                "................",
                "................",
                "................");
        sprite("item/node_core", Map.of('W', 0xFFFFFF, 'L', 0xB8E8FF, 'M', 0x6AB8F0, 'D', 0x2A6AA8, 's', 0xC8D0E0, 'S', 0x8A94A8),
                "................",
                "................",
                ".......ss.......",
                ".....sSLLSs.....",
                "....sLLWWLLs....",
                "....SLWWWWLS....",
                "...sLLWWWLLLs...",
                "...SLLLWLLLMS...",
                "...sMLLLLLMMs...",
                "...SMMLLLMMDS...",
                "....sMMMMMDs....",
                "....SDMMMDDS....",
                ".....sSDDSs.....",
                ".......ss.......",
                "................",
                "................");
    }

    // ---------- Плетение (раздел 6) ----------

    static void weave() throws IOException {
        // Шестиугольник «острым верхом» 56×64: заливка (красится в цвет эссенции) с тёмной кромкой и отдельное кольцо.
        BufferedImage hex = new BufferedImage(56, 64, BufferedImage.TYPE_INT_ARGB);
        BufferedImage ring = new BufferedImage(56, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 56; x++) {
            double d = hexDist(x + 0.5 - 28, y + 0.5 - 32);
            if (d <= 31.5) hex.setRGB(x, y, d > 29 ? 0xFF8A8478 : 0xFFFFFFFF);
            if (d <= 31.5 && d > 27.5) ring.setRGB(x, y, 0xFFFFFFFF);
        }
        save("gui/weave_hex", hex);
        save("gui/weave_hex_ring", ring);

        // Столешница: пергамент с гексами и чернильница в углу.
        Random rnd = new Random(1707);
        BufferedImage top = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = (x + y) % 4 == 0 ? 0xD8CBA8 : 0xE8DCBC - rnd.nextInt(3) * 0x050505;
            if (x == 0 || y == 0 || x == 15 || y == 15) c = 0x6A4A2A;
            top.setRGB(x, y, 0xFF000000 | c);
        }
        int[][] hexDots = {{6, 5}, {9, 5}, {4, 8}, {7, 8}, {10, 8}, {6, 11}, {9, 11}};
        for (int[] p : hexDots) top.setRGB(p[0], p[1], 0xFF94701F);
        for (int y = 2; y <= 4; y++) for (int x = 11; x <= 13; x++) top.setRGB(x, y, 0xFF1A1A2A);
        save("block/research_table_top", top);

        sprite("item/parchment", Map.of('P', 0xE8DCBC, 'p', 0xC8B890, 'd', 0x8A7A5A, 'i', 0x5A4A3A),
                "................",
                "................",
                "...pPPPPPPPPp...",
                "...PPPPPPPPPd...",
                "...PPiiiiPPPd...",
                "...PPPPPPPPPd...",
                "...PPiiiiiiPd...",
                "...PPPPPPPPPd...",
                "...PPiiiiiPPd...",
                "...PPPPPPPPPd...",
                "...PPiiiPPPPd...",
                "...PPPPPPPPPd...",
                "...pPPPPPPPPp...",
                "....dddddddd....",
                "................",
                "................");
        sprite("item/quill", Map.of('W', 0xF4F4F0, 'w', 0xC8C8C0, 's', 0x8A8478, 'k', 0x1A1A2A),
                "................",
                "............wW..",
                "...........wWW..",
                "..........wWWw..",
                ".........wWWw...",
                "........wWWw....",
                ".......wWWw.....",
                "......wWWw......",
                ".....wWWw.......",
                "....swWw........",
                "...ssw..........",
                "..ss............",
                ".ks.............",
                ".k..............",
                "................",
                "................");
    }

    /** «Радиус» точки в шестиугольнике острым верхом: на границе равен радиусу описанной окружности (до вершины). */
    static double hexDist(double x, double y) {
        double ax = Math.abs(x), ay = Math.abs(y);
        return Math.max(ax * 2 / Math.sqrt(3), ay + ax / Math.sqrt(3));
    }

    // ---------- Помутнение (раздел 14) ----------

    static void warp() throws IOException {
        // Зелье «Ясный разум»: склянка с бледно-голубым светлым раствором.
        sprite("item/clear_mind_draught", Map.of('G', 0xD8E8F0, 'g', 0x8AA8B8, 'L', 0xBFE8FF, 'l', 0x7FC8F0, 'W', 0xFFFFFF, 'c', 0x8A6A4A),
                "................",
                "................",
                "......cccc......",
                "......gGGg......",
                ".......gg.......",
                ".......GG.......",
                "......gGGg......",
                ".....gLLLWg.....",
                "....gLLLLLWg....",
                "....gLLLLLLg....",
                "....glLLLLLg....",
                "....gllLLLLg....",
                ".....gllllg.....",
                "......gggg......",
                "................",
                "................");
    }

    // ---------- Ритуальный алтарь и Звёздное серебро (веха 1.0, разделы 11 и 8.1) ----------

    static void ritual() throws IOException {
        Random rnd = new Random(1704);
        // Матрица: фиолетовый кристалл с гранями и светлыми прожилками.
        BufferedImage matrix = blank();
        int[] violet = {0x8A4FD0, 0x7440B8, 0x9E62E4, 0x5E3296};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = violet[rnd.nextInt(violet.length)];
            if ((x + y) % 7 == 0) c = 0xD8B8FF;
            if (x == 0 || y == 0) c = 0xC8A0FF;
            matrix.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/ritual_matrix", matrix);

        // Пьедестал: каменный кирпич со вставкой Серебрянника и золотой руной.
        int[] stone = {0x8A8A8A, 0x7E7E7E, 0x969696, 0x737373};
        BufferedImage side = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = stone[rnd.nextInt(stone.length)];
            if (y == 7 || (y < 7 ? x == 7 : x == 3 || x == 11)) c = 0x5C5C5C; // швы кладки
            side.setRGB(x, y, 0xFF000000 | c);
        }
        for (int y = 9; y <= 13; y++) side.setRGB(7, y, 0xFFE8C048);
        side.setRGB(6, 11, 0xFFE8C048);
        side.setRGB(8, 11, 0xFFE8C048);
        save("block/altar_pedestal_side", side);
        BufferedImage top = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean ring = Math.abs(Math.hypot(x - 7.5, y - 7.5) - 5) < 0.8;
            top.setRGB(x, y, 0xFF000000 | (ring ? 0xE8C048 : 0xD0D4DC - rnd.nextInt(3) * 0x0A0A0A));
        }
        save("block/altar_pedestal_top", top);

        // Звёздное серебро: голубовато-серебряный слиток с искрой.
        sprite("item/starsilver_ingot", Map.of('W', 0xFFFFFF, 'L', 0xDCE6F8, 'M', 0xA8B8D8, 'D', 0x6E80A8, 's', 0xFFF6B0),
                "................",
                "................",
                "................",
                "...........s....",
                "..........sWs...",
                "......LLLLLs....",
                "....LLWWLLLLM...",
                "...LWWLLLLLMMD..",
                "..LLLLLLLLMMMD..",
                "..MLLLLLLMMMDD..",
                "..MMMMMMMMMDD...",
                "...DDDDDDDDD....",
                "................",
                "................",
                "................",
                "................");
        save("item/staff_shaft_starsilver", shaft(0xC8D8F0, 0x7A8CB0));
        save("item/staff_cap_starsilver", cap(0xE0ECFF, 0x8098C8));
    }

    // ---------- Трубки, насос и сифон (веха 1.0, раздел 12.2–12.3) ----------

    static void tubes() throws IOException {
        Random rnd = new Random(1706);
        int[] copper = {0xC8794A, 0xB86A3E, 0xD88A58, 0xA85E36};
        // Трубка: стеклянная середина с медными кольцами по краям (одна текстура на сердцевину и отводы).
        BufferedImage tube = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean ring = x < 2 || x > 13 || y < 2 || y > 13;
            int c = ring ? copper[rnd.nextInt(copper.length)] : ((x + y) % 5 == 0 ? 0xE8F4F8 : 0xA8C8D4);
            tube.setRGB(x, y, (ring ? 0xFF000000 : 0xC0000000) | c);
        }
        save("block/essence_tube", tube);
        // Клапан: медный корпус с маховиком — зелёным (открыт) или красным (закрыт).
        for (boolean closed : new boolean[]{false, true}) {
            BufferedImage valve = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) valve.setRGB(x, y, 0xFF000000 | copper[rnd.nextInt(copper.length)]);
            int wheel = closed ? 0xC83A2E : 0x4AA84A;
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                double d = Math.hypot(x - 7.5, y - 7.5);
                if (Math.abs(d - 4.5) < 0.9 || (Math.abs(x - 7.5) < 1 && d < 5) || (Math.abs(y - 7.5) < 1 && d < 5)) valve.setRGB(x, y, 0xFF000000 | wheel);
            }
            save(closed ? "block/essence_valve_closed" : "block/essence_valve", valve);
        }
        // Фильтр: белый поясок (красится в цвет эссенции фильтра) поверх стекла.
        BufferedImage band = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            if (y >= 5 && y <= 10) band.setRGB(x, y, 0xFF000000 | (y == 5 || y == 10 ? 0xD0D0D0 : 0xFFFFFF));
        }
        save("block/filter_tube_band", band);
        // Насос: медный корпус, выход — тёмное отверстие со стрелкой, вход — решётка.
        BufferedImage side = blank(), front = blank(), back = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = copper[rnd.nextInt(copper.length)];
            boolean rivet = (x == 2 || x == 13) && (y == 2 || y == 13);
            side.setRGB(x, y, 0xFF000000 | (rivet ? 0x7A4426 : (y == 7 || y == 8 ? 0x9A5232 : c)));
            boolean hole = Math.hypot(x - 7.5, y - 7.5) < 4;
            front.setRGB(x, y, 0xFF000000 | (hole ? 0x2A1A12 : c));
            boolean grid = Math.hypot(x - 7.5, y - 7.5) < 5 && (x % 2 == 0 || y % 2 == 0);
            back.setRGB(x, y, 0xFF000000 | (grid ? 0x5A3420 : c));
        }
        for (int i = 0; i < 3; i++) { // стрелка на боках: от входа к выходу (вверх по текстуре = к выходу)
            side.setRGB(7, 4 + i, 0xFFF0D080);
            side.setRGB(8, 4 + i, 0xFFF0D080);
        }
        side.setRGB(6, 5, 0xFFF0D080);
        side.setRGB(9, 5, 0xFFF0D080);
        save("block/suction_pump_side", side);
        save("block/suction_pump_front", front);
        save("block/suction_pump_back", back);
        // Сифон: медное основание и стеклянная колба.
        BufferedImage siphon = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = y > 10 ? copper[rnd.nextInt(copper.length)] : (x == 7 || x == 8 ? 0x6A9AB0 : 0xB8D8E4);
            siphon.setRGB(x, y, (y > 10 ? 0xFF000000 : 0xD0000000) | c);
        }
        save("block/siphon", siphon);
        BufferedImage siphonTop = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean neck = Math.hypot(x - 7.5, y - 7.5) < 2.5;
            siphonTop.setRGB(x, y, 0xFF000000 | (neck ? 0x2A1A12 : copper[rnd.nextInt(copper.length)]));
        }
        save("block/siphon_top", siphonTop);
    }

    // ---------- Защита от Скверны и «Связывание» (веха 1.0, разделы 15 и 2.3) ----------

    static void wards() throws IOException {
        Random rnd = new Random(1705);
        // Тотем-поглотитель: тёмный камень с резным белым ликом и каналами; у полного каналы светятся.
        int[] dark = {0x3A3640, 0x34303A, 0x423D48, 0x2E2A33};
        for (boolean full : new boolean[]{false, true}) {
            BufferedImage side = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int c = dark[rnd.nextInt(dark.length)];
                if (x == 2 || x == 13) c = full ? 0xE060FF : 0x6A3A80;               // каналы по краям
                if ((y == 3 || y == 12) && x > 2 && x < 13) c = full ? 0xC048F0 : 0x56306A; // пояса
                side.setRGB(x, y, 0xFF000000 | c);
            }
            // Лик: глаза и рот из «чистого» камня.
            for (int x : new int[]{5, 6, 9, 10}) side.setRGB(x, 6, 0xFFE8F0E0);
            for (int x = 6; x <= 9; x++) side.setRGB(x, 9, 0xFFE8F0E0);
            side.setRGB(5, 8, 0xFFE8F0E0);
            side.setRGB(10, 8, 0xFFE8F0E0);
            save(full ? "block/absorber_totem_side_full" : "block/absorber_totem_side", side);
        }
        BufferedImage top = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            double d = Math.hypot(x - 7.5, y - 7.5);
            int c = d < 3 ? 0x7A2A9A : d < 4 ? 0x56306A : dark[rnd.nextInt(dark.length)];
            top.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/absorber_totem_top", top);

        // Оберег чистоты: белый кальцит с золотой руной.
        int[] white = {0xF0F0EC, 0xE6E6E0, 0xFAFAF6, 0xDCDCD4};
        BufferedImage ward = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) ward.setRGB(x, y, 0xFF000000 | white[rnd.nextInt(white.length)]);
        for (int y = 3; y <= 12; y++) ward.setRGB(7, y, 0xFFE8C048);
        for (int x = 5; x <= 9; x++) ward.setRGB(x, 5, 0xFFE8C048);
        ward.setRGB(5, 10, 0xFFE8C048);
        ward.setRGB(6, 11, 0xFFE8C048);
        ward.setRGB(9, 10, 0xFFE8C048);
        ward.setRGB(8, 11, 0xFFE8C048);
        save("block/purity_ward", ward);
        BufferedImage wardTop = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean ring = Math.abs(Math.hypot(x - 7.5, y - 7.5) - 2.5) < 0.8;
            wardTop.setRGB(x, y, 0xFF000000 | (ring ? 0xE8C048 : white[rnd.nextInt(white.length)]));
        }
        save("block/purity_ward_top", wardTop);



        // Пустое ядро: полая сфера-клетка из Звёздного серебра.
        sprite("item/empty_core", Map.of('W', 0xFFFFFF, 'L', 0xDCE6F8, 'M', 0xA8B8D8, 'D', 0x6E80A8, 'v', 0x2A2440),
                "................",
                "................",
                "......LLLL......",
                "....LLMWWMLL....",
                "...LMvvvvvvML...",
                "...MvvvvvvvvM...",
                "..LMvvvvvvvvML..",
                "..LWvvvvvvvvWL..",
                "..LMvvvvvvvvML..",
                "..MMvvvvvvvvMM..",
                "...MvvvvvvvvM...",
                "...DMvvvvvvMD...",
                "....DDMMMMDD....",
                "......DDDD......",
                "................",
                "................");
    }

    // ---------- Дистилляция и банки (веха 1.0, раздел 12) ----------

    static void distillation() throws IOException {
        Random rnd = new Random(1703);
        int[] copper = {0xC8794A, 0xB86A3E, 0xD88A58, 0xA85E36};
        int rivet = 0x7A4426;

        // Дистиллятор: медные листы с заклёпками; сбоку окошко с фиолетовым паром, сверху воронка.
        BufferedImage side = plate(rnd, copper, rivet);
        for (int y = 5; y <= 11; y++) for (int x = 5; x <= 10; x++) {
            boolean frame = y == 5 || y == 11 || x == 5 || x == 10;
            side.setRGB(x, y, 0xFF000000 | (frame ? 0x5A3420 : (y < 8 ? 0x8C6CB8 : 0xB49AE0)));
        }
        save("block/distiller_side", side);
        BufferedImage top = plate(rnd, copper, rivet);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            double r = Math.hypot(x - 7.5, y - 7.5);
            if (r < 4.2) top.setRGB(x, y, 0xFF000000 | (r < 2.6 ? 0x1E1418 : 0x6A3C22));
        }
        save("block/distiller_top", top);
        save("block/distiller_bottom", plate(rnd, new int[]{0x8A5232, 0x7A4628, 0x96603C}, rivet));

        // Фильтр-колонна: медная рама и окно со слоями угля и соли; забитая — слои фиолетовой грязи.
        for (boolean clogged : new boolean[]{false, true}) {
            BufferedImage col = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int c;
                if (x < 3 || x > 12 || y < 2 || y > 13) c = copper[rnd.nextInt(copper.length)];
                else if (x == 3 || x == 12) c = 0x5A3420;
                else {
                    int layer = (y - 2) / 3;
                    c = clogged ? (layer % 2 == 0 ? 0x4A2A58 : 0x6A3C7C)
                            : (layer % 2 == 0 ? (rnd.nextInt(4) == 0 ? 0x3A3A3A : 0x262626) : (rnd.nextInt(4) == 0 ? 0xFFFFFF : 0xE8E2E0));
                }
                col.setRGB(x, y, 0xFF000000 | c);
            }
            save(clogged ? "block/filter_column_side_clogged" : "block/filter_column_side", col);
        }
        save("block/filter_column_top", plate(rnd, copper, rivet));

        // Банка: почти прозрачное стекло с бликами, пробковая крышка, белая жидкость (цвет даёт эссенция).
        BufferedImage glass = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean edge = x == 0 || x == 15 || y == 0 || y == 15;
            int a = edge ? 0xB0 : 0x30;
            int c = edge ? 0xDDEEF2 : 0xF4FAFC;
            if (!edge && (x == 3 && y > 2 && y < 9 || x == 4 && y > 3 && y < 7)) { a = 0xC0; c = 0xFFFFFF; }
            glass.setRGB(x, y, (a << 24) | c);
        }
        save("block/essence_jar_glass", glass);
        BufferedImage lid = blank();
        int[] cork = {0xB08A5A, 0x9C7848, 0xC49A68, 0x8A6A40};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) lid.setRGB(x, y, 0xFF000000 | cork[rnd.nextInt(cork.length)]);
        save("block/essence_jar_lid", lid);
        BufferedImage liquid = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int v = 0xD8 + rnd.nextInt(0x28);
            liquid.setRGB(x, y, 0xE0000000 | (v << 16) | (v << 8) | v);
        }
        save("block/essence_jar_liquid", liquid);

        sprite("item/corruption_slag", Map.of('D', 0x2E1A36, 'M', 0x4A2A58, 'L', 0x7A4C8F, 'g', 0xB070D0),
                "................",
                "................",
                "................",
                "......MMM.......",
                "....MMLMMM......",
                "...MLLMMDMM.....",
                "...MLgMMDDM.MM..",
                "..MMLMMDDDMMLMM.",
                "..MMMMDDDMMLgMD.",
                "..DMMDDDMMMMMDD.",
                "...DDDDMMDDDDD..",
                "....DDDDDDDD....",
                "................",
                "................",
                "................",
                "................");
    }

    /** Металлический лист: шум из палитры, швы и заклёпки по углам. */
    static BufferedImage plate(Random rnd, int[] palette, int rivet) {
        BufferedImage img = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = palette[rnd.nextInt(palette.length)];
            if (x == 0 || y == 0) c = palette[0];
            if (x == 15 || y == 15) c = palette[palette.length - 1];
            img.setRGB(x, y, 0xFF000000 | c);
        }
        for (int[] p : new int[][]{{2, 2}, {13, 2}, {2, 13}, {13, 13}}) img.setRGB(p[0], p[1], 0xFF000000 | rivet);
        return img;
    }

    // ---------- Серебрянник (веха 1.0, раздел 17.2) ----------

    static void silverwood() throws IOException {
        Random rnd = new Random(1702);
        int[] bark = {0xC8CCD4, 0xB4B9C2, 0xDDE0E6, 0xA6ACB6};
        int[] wood = {0xE4DCCB, 0xD6CCB8, 0xEDE6D8, 0xCFC3AC};

        // Кора: вертикальные серебристые полосы, тёмные «чечевички» и редкие фиолетовые искры.
        BufferedImage log = blank();
        for (int x = 0; x < 16; x++) {
            int base = bark[rnd.nextInt(bark.length)];
            for (int y = 0; y < 16; y++) log.setRGB(x, y, 0xFF000000 | (rnd.nextInt(4) == 0 ? bark[rnd.nextInt(bark.length)] : base));
        }
        for (int i = 0; i < 7; i++) {
            int x = rnd.nextInt(14), y = rnd.nextInt(16);
            log.setRGB(x, y, 0xFF6E7480);
            log.setRGB(x + 1, y, 0xFF7E8490);
        }
        for (int i = 0; i < 3; i++) log.setRGB(rnd.nextInt(16), rnd.nextInt(16), 0xFFC9A8F0);
        save("block/silverwood_log", log);

        BufferedImage stripped = blank();
        for (int x = 0; x < 16; x++) {
            int base = wood[rnd.nextInt(wood.length)];
            for (int y = 0; y < 16; y++) stripped.setRGB(x, y, 0xFF000000 | (rnd.nextInt(5) == 0 ? wood[rnd.nextInt(wood.length)] : base));
        }
        save("block/stripped_silverwood_log", stripped);

        for (boolean barked : new boolean[]{true, false}) {
            BufferedImage top = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                double r = Math.hypot(x - 7.5, y - 7.5);
                int c;
                if (r > 6.6) c = barked ? bark[rnd.nextInt(bark.length)] : wood[3];
                else c = ((int) r % 2 == 0) ? 0xE6DECE : 0xCDBFA6;
                top.setRGB(x, y, 0xFF000000 | c);
            }
            save(barked ? "block/silverwood_log_top" : "block/stripped_silverwood_log_top", top);
        }

        // Доски: четыре ряда со швами и сдвинутыми стыками.
        BufferedImage planks = blank();
        for (int y = 0; y < 16; y++) {
            int row = y / 4;
            for (int x = 0; x < 16; x++) {
                int c = wood[(row + x / 5 + rnd.nextInt(2)) % wood.length];
                if (y % 4 == 3) c = 0xA89A82;
                else if ((x + row * 6) % 16 == 0) c = 0xB8AA90;
                planks.setRGB(x, y, 0xFF000000 | c);
            }
        }
        save("block/silverwood_planks", planks);

        // Листва: серебристо-мятная, с просветами (cutout) и белыми бликами.
        int[] leaf = {0xA9C9BE, 0x8FB5A8, 0xC5DDD5, 0x7FA396};
        BufferedImage leaves = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            if (rnd.nextInt(100) < 20) continue;
            leaves.setRGB(x, y, 0xFF000000 | (rnd.nextInt(30) == 0 ? 0xF4FAF8 : leaf[rnd.nextInt(leaf.length)]));
        }
        save("block/silverwood_leaves", leaves);

        sprite("block/silverwood_sapling", Map.of('L', 0xA9C9BE, 'l', 0x7FA396, 'S', 0xC8CCD4, 's', 0x8E949E, 'w', 0xF4FAF8),
                "................",
                "................",
                "......lLL.......",
                ".....lLwLLl.....",
                "....lLLLLwLl....",
                "....lLlLLLLl....",
                ".....lLLSlLl....",
                "...lLl.lSs......",
                "..lLwLl.Ss.lL...",
                "..lLLLl.SslLLl..",
                "...ll...Ss.lLl..",
                "........Ss......",
                ".......sSs......",
                "........Ss......",
                ".......sSs......",
                "........Ss......");
        save("item/staff_shaft_silverwood", shaft(0xD0D4DC, 0x8E949E));
    }

    // ---------- Мир: руды (веха 1.0) ----------

    /** Шардит шести первичных эссенций (кластер + осколок), соляная руда и соль. */
    static void ores() throws IOException {
        // Форма кластера и осколка в «яркостях»: W — блик, L — светлая грань, M — основная, D — тень.
        String[] cluster = {
                "................",
                "................",
                "................",
                ".......W........",
                "......WLM.......",
                "......WLM.......",
                "..W...LLM...W...",
                "..LM..LMD..WL...",
                "..LM..LMD..LM...",
                "..LMD.LMD..LMD..",
                "..LMD.LMD.WLMD..",
                "...MD.LMD.LLMD..",
                "...MDWLMDDLMD...",
                "...MDLLMMDLMD...",
                "....DLMMDDMD....",
                "....DDMMDDDD....",
        };
        String[] shard = {
                "................",
                "................",
                "...........W....",
                "..........WLM...",
                ".........WLLMD..",
                "........WLLMMD..",
                ".......WLLLMD...",
                "......WLLLMMD...",
                ".....WLLLMMD....",
                ".....LLLMMD.....",
                "....LLLMMD......",
                "....LLMMD.......",
                "....LMMD........",
                ".....MD.........",
                "................",
                "................",
        };
        for (String[] e : ESSENCES) {
            if (!e[2].isEmpty()) continue;
            int color = Integer.parseInt(e[1], 16);
            Map<Character, Integer> pal = Map.of('W', shade(color, 1.6), 'L', shade(color, 1.2),
                    'M', shade(color, 0.9), 'D', shade(color, 0.6));
            sprite("block/" + e[0] + "_shardite", pal, cluster);
            sprite("item/" + e[0] + "_shard", pal, shard);
        }

        Random rnd = new Random(1701);
        int[] stone = {0x7F7F7F, 0x747474, 0x8A8A8A, 0x6E6E6E};
        int[] deep = {0x4D4D52, 0x45454A, 0x56565B, 0x3E3E43};
        int[] salt = {0xF4ECEA, 0xE8D4D2, 0xFFFFFF, 0xD8BEBC};
        for (boolean deepslate : new boolean[]{false, true}) {
            int[] base = deepslate ? deep : stone;
            BufferedImage ore = blank();
            for (int y = 0; y < 16; y++) {
                int band = deepslate ? base[(y / 3) % base.length] : -1;
                for (int x = 0; x < 16; x++) {
                    int c = band >= 0 && rnd.nextInt(3) > 0 ? band : base[rnd.nextInt(base.length)];
                    ore.setRGB(x, y, 0xFF000000 | c);
                }
            }
            // Пять гнёзд соли: ядро 2×2 с бликом, пара пикселей вокруг и тень снизу.
            int[][] nests = {{2, 2}, {10, 3}, {5, 8}, {12, 10}, {3, 13}};
            for (int[] n : nests) {
                for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) {
                    int c = dx == 0 && dy == 0 ? salt[2] : salt[rnd.nextInt(2)];
                    ore.setRGB(n[0] + dx, n[1] + dy, 0xFF000000 | c);
                }
                for (int k = 0; k < 2; k++) {
                    int x = Math.min(15, Math.max(0, n[0] - 1 + rnd.nextInt(4)));
                    int y = Math.min(15, Math.max(0, n[1] - 1 + rnd.nextInt(4)));
                    if ((ore.getRGB(x, y) & 0xFFFFFF) != salt[2]) ore.setRGB(x, y, 0xFF000000 | salt[3]);
                }
                if (n[1] + 2 < 16) ore.setRGB(n[0] + 1, n[1] + 2, 0xFF000000 | (deepslate ? 0x2E2E33 : 0x5A5A5A));
            }
            save(deepslate ? "block/deepslate_salt_ore" : "block/salt_ore", ore);
        }

        // Соль: розовато-белые кубики каменной соли.
        BufferedImage item = blank();
        int[][] cubes = {{4, 8, 4}, {9, 7, 4}, {6, 3, 4}};
        for (int[] c : cubes) {
            for (int y = 0; y < c[2]; y++) for (int x = 0; x < c[2]; x++) {
                int col = y == 0 || x == 0 ? 0xFFFFFF : (x == c[2] - 1 || y == c[2] - 1 ? 0xD8BEBC : 0xF0E2E0);
                item.setRGB(c[0] + x, c[1] + y, 0xFF000000 | col);
            }
        }
        save("item/salt", item);
    }

    /** Цвет эссенции, осветлённый (k &gt; 1) или затемнённый (k &lt; 1); тёмные эссенции получают видимый блик. */
    static int shade(int rgb, double k) {
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int c = (rgb >> shift) & 0xFF;
            int v = k >= 1 ? (int) Math.min(255, c * k + (k - 1) * 90) : (int) (c * k);
            out = (out << 8) | Math.max(0, Math.min(255, v));
        }
        return out;
    }

    /** Пустые шаблоны для игровых тестов (GameTest): 5×5×5 и высокий 5×16×5. Сжатый NBT, записанный вручную. */
    static void emptyStructure() throws IOException {
        emptyStructure("empty", 5);
        emptyStructure("empty_tall", 16); // для деревьев: крона выше площадки 5×5×5
    }

    static void emptyStructure(String name, int height) throws IOException {
        Path out = RES.resolve("data/arcanum/structure/" + name + ".nbt");
        Files.createDirectories(out.getParent());
        try (java.io.DataOutputStream d = new java.io.DataOutputStream(
                new java.util.zip.GZIPOutputStream(Files.newOutputStream(out)))) {
            d.writeByte(10); d.writeUTF("");                       // корневой compound
            d.writeByte(3); d.writeUTF("DataVersion"); d.writeInt(3955); // 1.21.1
            d.writeByte(9); d.writeUTF("size"); d.writeByte(3); d.writeInt(3);
            d.writeInt(5); d.writeInt(height); d.writeInt(5);
            d.writeByte(9); d.writeUTF("palette"); d.writeByte(10); d.writeInt(1);
            d.writeByte(8); d.writeUTF("Name"); d.writeUTF("minecraft:air");
            d.writeByte(0);                                        // конец элемента palette
            d.writeByte(9); d.writeUTF("blocks"); d.writeByte(10); d.writeInt(0);
            d.writeByte(9); d.writeUTF("entities"); d.writeByte(10); d.writeInt(0);
            d.writeByte(0);                                        // конец корня
        }
    }

    /** Бок тигля: тёмный металл с шумом и светящимися рунами. */
    static void crucibleSide() throws IOException {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Random rnd = new Random(42);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int base = 0x34 + rnd.nextInt(10) - (y > 12 ? 10 : 0) + (y < 2 ? 14 : 0);
                img.setRGB(x, y, 0xFF000000 | (base << 16) | (base << 8) | (base + 8));
            }
        }
        String[] runes = {
                "................",
                "................",
                "................",
                "................",
                "................",
                "...R....R...R...",
                "..R.R..RRR..R...",
                "...R....R..RRR..",
                "..R.R...R...R...",
                "...R...R.R..R...",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................"};
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                if (runes[y].charAt(x) == 'R') img.setRGB(x, y, 0xFFB48CFF);
            }
        }
        Path out = RES.resolve("assets/arcanum/textures/block/crucible_side.png");
        Files.createDirectories(out.getParent());
        if (!ART.contains("block/crucible_side")) ImageIO.write(img, "png", out.toFile());
    }

    /**
     * Свечение узла силы 32×32 для RenderType.eyes (аддитивное смешивание): прозрачность задаётся яркостью,
     * чёрный — пусто. Мягкое ядро и шесть лучей; цвет даёт рендер.
     */
    static void nodeGlow() throws IOException {
        int n = 32;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                double dx = (x + 0.5) / n * 2 - 1, dy = (y + 0.5) / n * 2 - 1;
                double r = Math.sqrt(dx * dx + dy * dy);
                double core = Math.exp(-r * r * 9);
                double halo = Math.max(0, 1 - r) * 0.35;
                double angle = Math.atan2(dy, dx);
                double rays = Math.pow(Math.max(0, Math.cos(angle * 3)), 12) * Math.max(0, 1 - r) * 0.5;
                int v = (int) Math.round(255 * Math.min(1, core + halo + rays));
                img.setRGB(x, y, 0xFF000000 | (v << 16) | (v << 8) | v);
            }
        }
        Path out = RES.resolve("assets/arcanum/textures/entity/aura_node.png");
        Files.createDirectories(out.getParent());
        if (!ART.contains("entity/aura_node")) ImageIO.write(img, "png", out.toFile());
    }

    // ---------- Тир 1 (веха 0.4): посох из слоёв, детали, печати, верх рунического верстака ----------

    static void tier1() throws IOException {
        // Древко: диагональ снизу-слева вверх-вправо, 2 пикселя толщиной, с тенью.
        save("item/staff_shaft_oak", shaft(0x8A6236, 0x5E4022));
        save("item/staff_shaft_bone", shaft(0xE8E2CC, 0xB4AC90));
        // Навершие: кольцо вокруг верхнего конца древка.
        save("item/staff_cap_copper", cap(0xD9824A, 0x9C5A2E));
        save("item/staff_cap_gold", cap(0xF2CC4A, 0xB08A20));
        // Сердечник: белый камень внутри кольца — окрашивается цветом эссенции (tintindex 2).
        BufferedImage core = blank();
        int[][] gem = {{11, 2, 0xFFFFFF}, {12, 2, 0xE8E8E8}, {13, 2, 0xD0D0D0}, {11, 3, 0xF0F0F0}, {12, 3, 0xFFFFFF},
                {13, 3, 0xC8C8C8}, {11, 4, 0xD8D8D8}, {12, 4, 0xC0C0C0}, {13, 4, 0xA8A8A8}};
        for (int[] p : gem) core.setRGB(p[0], p[1], 0xFF000000 | p[2]);
        save("item/staff_core", core);

        // Сбалансированный сердечник: шесть первичных цветов вокруг светлого центра.
        BufferedImage balanced = blank();
        int[] primals = {0xE8572A, 0x3A8FD8, 0x6B8E3A, 0xE6E0A8, 0xE9E9F5, 0x4A3A5A};
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * 2 * i / 6;
            int cx = 8 + (int) Math.round(Math.cos(a) * 4), cy = 8 + (int) Math.round(Math.sin(a) * 4);
            for (int dx = -1; dx <= 0; dx++) for (int dy = -1; dy <= 0; dy++) balanced.setRGB(cx + dx, cy + dy, 0xFF000000 | primals[i]);
        }
        for (int dx = -1; dx <= 0; dx++) for (int dy = -1; dy <= 0; dy++) balanced.setRGB(8 + dx, 8 + dy, 0xFFFFFFFF);
        save("item/balanced_core", balanced);

        // Печати: бумажный квадрат с руной своего цвета.
        sigil("item/sigil_spark", 0xE8572A, "...##...", "..#..#..", "..#.##..", ".#..#.#.", ".#.##..#", "#..#...#", "#......#", ".######.");
        sigil("item/sigil_rift", 0x7A5A3A, "#.......", ".#......", "..#.....", "..##....", "....#...", "....##..", "......#.", ".......#");
        sigil("item/sigil_gust", 0x5A8AB8, "..####..", ".#....#.", "#..##..#", "#.#..#.#", "#.#.#..#", "#..#...#", ".#....#.", "..####..");
        sigil("item/sigil_lantern", 0xC89A20, "...##...", "..####..", ".######.", "########", "########", ".######.", "..####..", "...##...");

        // Верх рунического верстака: тёмное дерево с фиолетовым кругом и точками рун.
        BufferedImage top = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Random rnd = new Random(7);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int v = 0x42 + rnd.nextInt(10) + ((x / 4) % 2 == 0 ? 4 : 0);
                top.setRGB(x, y, 0xFF000000 | (v << 16) | ((v - 14) << 8) | (v - 26));
                double r = Math.hypot(x - 7.5, y - 7.5);
                if (Math.abs(r - 5.5) < 0.6) top.setRGB(x, y, 0xFF9A5AD8);
                if (r < 1.2) top.setRGB(x, y, 0xFFD8B8FF);
            }
        }
        int[][] runes = {{7, 2}, {13, 7}, {8, 13}, {2, 8}};
        for (int[] p : runes) top.setRGB(p[0], p[1], 0xFFE8D8FF);
        save("block/runic_workbench_top", top);
    }

    // ---------- Скверна и очищение (веха 0.6) ----------

    static void corruption() throws IOException {
        Random rnd = new Random(1306);
        int[] grass = {0x5B3A6E, 0x6A4380, 0x4E3160, 0x7A4C8F, 0x63407A};
        int[] dirt = {0x6A4A36, 0x5C3F2E, 0x77553D, 0x4F3627};

        BufferedImage top = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) top.setRGB(x, y, 0xFF000000 | grass[rnd.nextInt(grass.length)]);
        for (int i = 0; i < 6; i++) top.setRGB(rnd.nextInt(16), rnd.nextInt(16), 0xFFB070D0);
        save("block/corrupted_grass_top", top);

        BufferedImage side = blank();
        for (int x = 0; x < 16; x++) {
            int fringe = 3 + rnd.nextInt(3);
            for (int y = 0; y < 16; y++) {
                int c = y < fringe ? grass[rnd.nextInt(grass.length)] : dirt[rnd.nextInt(dirt.length)];
                side.setRGB(x, y, 0xFF000000 | c);
            }
        }
        save("block/corrupted_grass_side", side);

        BufferedImage leaves = blank();
        int[] leaf = {0x4A2E5C, 0x5E3A74, 0x6F4686, 0x3E2650};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            if (rnd.nextInt(100) < 22) continue; // просветы — модель с cutout
            leaves.setRGB(x, y, 0xFF000000 | leaf[rnd.nextInt(leaf.length)]);
        }
        save("block/corrupted_leaves", leaves);

        BufferedImage bark = blank();
        int[] barkC = {0x3B2B3F, 0x4A3650, 0x2E2232, 0x55405C};
        for (int x = 0; x < 16; x++) {
            int base = barkC[rnd.nextInt(barkC.length)];
            for (int y = 0; y < 16; y++) {
                int c = rnd.nextInt(5) == 0 ? barkC[rnd.nextInt(barkC.length)] : base;
                if (rnd.nextInt(40) == 0) c = 0x9A5AC0; // прожилки Скверны
                bark.setRGB(x, y, 0xFF000000 | c);
            }
        }
        save("block/corrupted_log", bark);

        BufferedImage ring = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            double r = Math.hypot(x - 7.5, y - 7.5);
            int c = r > 6.6 ? barkC[rnd.nextInt(barkC.length)] : ((int) r % 2 == 0 ? 0x6E4A63 : 0x5A3B52);
            ring.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/corrupted_log_top", ring);

        // Цветок Чистоты: белые лепестки, бледно-золотая середина, зелёный стебель.
        BufferedImage flower = blank();
        for (int y = 9; y < 16; y++) flower.setRGB(7 + (y % 3 == 0 ? 1 : 0), y, 0xFF3E8A3A);
        flower.setRGB(6, 12, 0xFF4FA048);
        flower.setRGB(9, 11, 0xFF4FA048);
        int[][] petals = {{7, 3}, {8, 3}, {5, 5}, {10, 5}, {5, 6}, {10, 6}, {6, 4}, {9, 4}, {6, 7}, {9, 7}, {7, 8}, {8, 8}, {6, 5}, {9, 5}, {6, 6}, {9, 6}};
        for (int[] p : petals) flower.setRGB(p[0], p[1], 0xFFF4F4FF);
        for (int[] p : new int[][]{{7, 5}, {8, 5}, {7, 6}, {8, 6}}) flower.setRGB(p[0], p[1], 0xFFE8D27A);
        flower.setRGB(7, 4, 0xFFE6E8F8);
        flower.setRGB(8, 7, 0xFFE6E8F8);
        save("block/purity_flower", flower);

        // Очищающая соль: горка белых кристаллов.
        BufferedImage salt = blank();
        for (int y = 7; y < 14; y++) {
            int half = (y - 6);
            for (int x = 8 - half; x < 8 + half; x++) {
                if (x < 1 || x > 14) continue;
                int c = rnd.nextInt(4) == 0 ? 0xD8DCE6 : (rnd.nextInt(3) == 0 ? 0xFFFFFF : 0xEEF0F6);
                salt.setRGB(x, y, 0xFF000000 | c);
            }
        }
        for (int i = 0; i < 4; i++) salt.setRGB(4 + rnd.nextInt(8), 9 + rnd.nextInt(4), 0xFFB8C4DC);
        save("item/purifying_salt", salt);
    }

    /** Лабиринты Изнанки (18.2): Незыблемая кладка, руны, руна-ловушка, Сердце лабиринта, Сундук потерь. */
    static void labyrinth() throws IOException {
        Random rnd = new Random(1822);
        BufferedImage masonry = bricks(rnd);
        save("block/steadfast_masonry", masonry);
        save("block/steadfast_masonry_rune", withRune(masonry, 0x8A5CE0, 0xD0B0FF));
        // Руна-ловушка — тот же пол, руна едва видна; горящая — холодным огнём душ.
        save("block/trap_rune", withRune(masonry, 0x4A4058, 0x5A4E6A));
        save("block/trap_rune_lit", withRune(masonry, 0x3FB8D8, 0xA8F4FF));

        // Сердце лабиринта: огранённый кристалл — тусклый (спит), алый-фиолетовый (бой), золотой (пройден).
        int[][] heart = {{0x3A2450, 0x5A3A78, 0x241634}, {0xA03CD8, 0xE070FF, 0x6A1C9A}, {0xD8B040, 0xFFF0A0, 0x9A7020}};
        String[] phases = {"dormant", "awake", "passed"};
        for (int i = 0; i < 3; i++) {
            BufferedImage img = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int d = Math.abs(x - 7) + Math.abs(y - 7);
                int c = d < 3 ? heart[i][1] : (x + y) % 5 == 0 ? heart[i][2] : heart[i][0];
                if (x == 0 || y == 0 || x == 15 || y == 15) c = heart[i][2];
                img.setRGB(x, y, 0xFF000000 | c);
            }
            save("block/labyrinth_heart_" + phases[i], img);
        }

        // Сундук потерь: тёмное дерево, сиреневые оковки и замок.
        BufferedImage side = blank(), top = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int wood = new int[]{0x3A2A22, 0x44322A, 0x34261E}[rnd.nextInt(3)];
            if (y % 4 == 0) wood = 0x2A1E18;
            int s = wood, t = wood;
            if (x <= 1 || x >= 14 || y <= 1 || y >= 14) s = t = 0x6A5A8A;
            if (y == 6 || y == 7) s = 0x6A5A8A;
            if (x >= 6 && x <= 9 && y >= 5 && y <= 9) s = (x == 7 || x == 8) && y == 8 ? 0x1A1020 : 0xB898E8;
            side.setRGB(x, y, 0xFF000000 | s);
            top.setRGB(x, y, 0xFF000000 | t);
        }
        save("block/loss_chest_side", side);
        save("block/loss_chest_top", top);
    }

    /** Боссы тира 4, головоломки лабиринта и Безмолвный амулет (п. 4.28). */
    static void tier4() throws IOException {
        Random rnd = new Random(1928);
        // Матерь Слизи (модель слизи, 64×32): мутная зелёно-фиолетовая оболочка, тёмное ядро, белёсые глаза.
        BufferedImage mother = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 32; x++) {
            int c = rnd.nextInt(4) == 0 ? 0x5A8A3A : rnd.nextBoolean() ? 0x6A3A8A : 0x5A2E7A;
            mother.setRGB(x, y, 0xB0000000 | c);
        }
        for (int y = 16; y < 28; y++) for (int x = 0; x < 24; x++) mother.setRGB(x, y, 0xFF000000 | (rnd.nextBoolean() ? 0x2A3A1A : 0x3A1A48));
        for (int y = 0; y < 8; y++) for (int x = 32; x < 40; x++) mother.setRGB(x, y, 0xFFD8F0C0);
        for (int y = 8; y < 10; y++) for (int x = 32; x < 36; x++) mother.setRGB(x, y, 0xFF1A0A20);
        save("entity/mother_of_slime", mother);

        // Фигура Хора (модель человека, 64×64): светлый балахон и капюшон — цвет даёт голос (окраска в рендере).
        BufferedImage singer = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            boolean used = y < 32 || y >= 48;
            if (!used) continue;
            int c = new int[]{0xE8E8F0, 0xD8D8E4, 0xF0F0F8, 0xC8C8D8}[rnd.nextInt(4)];
            if ((x + y * 3) % 11 == 0) c = 0xB0B0C4;
            singer.setRGB(x, y, 0xFF000000 | c);
        }
        for (int y = 8; y < 16; y++) for (int x = 8; x < 16; x++) singer.setRGB(x, y, 0xFF101018); // лицо — тьма под капюшоном
        for (int x : new int[]{10, 13}) singer.setRGB(x, 11, 0xFFFFFFFF);
        save("entity/choir_singer", singer);

        // Порченая слизь: полупрозрачные пятна.
        BufferedImage ooze = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int a = 0x90 + rnd.nextInt(0x40);
            int c = rnd.nextInt(5) == 0 ? 0x7AB040 : rnd.nextBoolean() ? 0x6A2A8A : 0x58207A;
            ooze.setRGB(x, y, (a << 24) | c);
        }
        save("block/corrupted_ooze", ooze);

        // Призма: серебристое стекло в латунной рамке.
        BufferedImage mirror = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = (x + y) % 6 == 0 ? 0xF4F8FF : 0xA8B8D0;
            if (x == 0 || x == 15 || y == 0 || y == 15) c = 0xB08A3A;
            mirror.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/labyrinth_mirror", mirror);

        BufferedImage masonry = bricks(new Random(1822));
        // Светоч: кладка с золотым сияющим окном.
        BufferedImage emitter = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = masonry.getRGB(x, y);
            double d = Math.hypot(x - 7.5, y - 7.5);
            if (d < 5) c = 0xFF000000 | (d < 2.5 ? 0xFFF8D0 : 0xF0C060);
            else if (d < 6) c = 0xFF8A6A2A;
            emitter.setRGB(x, y, c);
        }
        save("block/beam_emitter", emitter);
        // Приёмник: кристалл в кладке — тусклый и горящий.
        for (boolean lit : new boolean[]{false, true}) {
            BufferedImage img = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int c = masonry.getRGB(x, y);
                int d = Math.abs(x - 7) + Math.abs(y - 7);
                if (d <= 5) c = 0xFF000000 | (lit ? (d <= 2 ? 0xFFFFE0 : 0xF0D070) : (d <= 2 ? 0x6A6A88 : 0x44445A));
                img.setRGB(x, y, c);
            }
            save("block/beam_receiver" + (lit ? "_lit" : ""), img);
        }
        // Пьедестал замка: верх — рунный круг-гнездо для кристалла.
        save("block/lock_pedestal_top", withRune(masonry, 0x3FB8A0, 0x9AF0D8));
        // Печать хранилища: кладка с золотой печатью.
        BufferedImage seal = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = masonry.getRGB(x, y);
            double d = Math.hypot(x - 7.5, y - 7.5);
            if (Math.abs(d - 5) < 0.8 || ((x == 7 || x == 8) && y >= 3 && y <= 12) || ((y == 7 || y == 8) && x >= 3 && x <= 12)) c = 0xFFD8A840;
            seal.setRGB(x, y, c);
        }
        save("block/vault_seal", seal);

        // Ядро Порчи: тёмная сфера с пульсирующим фиолетовым сердцем. Безмолвный осколок: бледный клинок-скол.
        sprite("item/corruption_core", Map.of('o', 0x2A1030, 'p', 0x6A2A8A, 'P', 0xB050E0, 'w', 0xF0B0FF, 'g', 0x5A8A3A),
                "................",
                ".....oooooo.....",
                "...oopppppppo...",
                "..oppppPPppppo..",
                "..opppPPPPpppo..",
                ".opppPPwwPPpppo.",
                ".oppPPwwwwPPppo.",
                ".oppPPwwwwPPppo.",
                ".opppPPwwPPpppo.",
                ".opgppPPPPppgpo.",
                "..oppgpPPpgppo..",
                "..oppppggppppo..",
                "...oopppppppo...",
                ".....oooooo.....",
                "................",
                "................");
        sprite("item/silent_shard", Map.of('d', 0x5A5E78, 'g', 0x9AA0B8, 'w', 0xE8ECF8, 'b', 0xC0C8E0),
                "................",
                "..........dd....",
                ".........dwgd...",
                "........dwbgd...",
                ".......dwbgd....",
                "......dwbgd.....",
                ".....dwbgd......",
                "....dwbgd.......",
                "...dwbgd........",
                "...dbgd.........",
                "..dbgd..........",
                "..dgd...........",
                "..dd............",
                "................",
                "................",
                "................");
        sprite("item/silent_amulet", Map.of('c', 0x8A8E98, 'C', 0xC8CCD8, 's', 0x5A6A8A, 'S', 0xA8C0E8, 'w', 0xFFFFFF),
                "....cc....cc....",
                "...c..c..c..c...",
                "...c...cc...c...",
                "....c......c....",
                ".....c....c.....",
                "......CCCC......",
                ".....CssssC.....",
                "....CsSSSSsC....",
                "....CsSwwSsC....",
                "....CsSwwSsC....",
                "....CsSSSSsC....",
                ".....CssssC.....",
                "......CCCC......",
                "................",
                "................",
                "................");
    }

    /** Финал (п. 4.29): Ткач Миров, клетки поля Плетения, Нить Мироздания, Корона Безмолвия. */
    static void finale() throws IOException {
        Random rnd = new Random(1940);
        // Ткач (модель человека, 64×64): тёмный балахон, прошитый золотыми нитями; лицо — свет.
        BufferedImage weaver = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            boolean used = y < 32 || y >= 48;
            if (!used) continue;
            int c = new int[]{0x1A1428, 0x221A34, 0x161022, 0x281E3A}[rnd.nextInt(4)];
            if ((x * 3 + y) % 9 == 0 || (x - y * 2) % 13 == 0) c = 0xD8A840;
            weaver.setRGB(x, y, 0xFF000000 | c);
        }
        for (int y = 8; y < 16; y++) for (int x = 8; x < 16; x++) weaver.setRGB(x, y, 0xFFFFF0C0);
        for (int x : new int[]{10, 13}) weaver.setRGB(x, 11, 0xFF4A2A10);
        save("entity/world_weaver", weaver);

        BufferedImage masonry = bricks(new Random(1822));
        // Якорь Плетения: шестиугольное гнездо в кладке; узел нити — кольцо. Горящие — золотом.
        for (boolean lit : new boolean[]{false, true}) {
            BufferedImage anchor = blank(), node = blank();
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int a = masonry.getRGB(x, y), n = a;
                int hex = Math.max(Math.abs(x - 7) + Math.abs(y - 7) / 2, Math.abs(y - 7));
                if (hex <= 5) a = 0xFF000000 | (hex <= 2 ? (lit ? 0xFFF0B0 : 0xC0A8E8) : (lit ? 0xD8A840 : 0x6A5090));
                double d = Math.hypot(x - 7.5, y - 7.5);
                if (Math.abs(d - 4.5) < 1.0) n = 0xFF000000 | (lit ? 0xFFE080 : 0x8A80A8);
                if (d < 1.5) n = 0xFF000000 | (lit ? 0xFFFFF0 : 0x5A5070);
                anchor.setRGB(x, y, a);
                node.setRGB(x, y, n);
            }
            save("block/weave_anchor" + (lit ? "_lit" : ""), anchor);
            save("block/weave_node" + (lit ? "_lit" : ""), node);
        }

        sprite("item/world_thread", Map.of('g', 0xD8A840, 'G', 0xFFE890, 'w', 0xFFFFF0, 'd', 0x8A6420),
                "................",
                "............Gw..",
                "...........Gg...",
                "..........gd....",
                ".........gd.....",
                "....gg..gd......",
                "...g..gGd.......",
                "...g...Gg.......",
                "....g.gd.g......",
                ".....gd...g.....",
                "....gd....g.....",
                "...gd....g......",
                "..gd...gg.......",
                ".wG.............",
                "................",
                "................");
        sprite("item/crown_of_silence", Map.of('s', 0xA8B0C8, 'S', 0xE0E8F8, 'g', 0xD8A840, 'w', 0xFFFFFF, 'd', 0x5A6078),
                "................",
                "................",
                "..S....S....S...",
                "..Sw..SwS..wS...",
                "..sS.SsdsS.Ss...",
                "..ssSsdddsSss...",
                "..sssddgddsss...",
                "..dgdgdgdgdgd...",
                "..sssssssssss...",
                "..ddddddddddd...",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
    }

    /** Пустотная материя и детали посоха тира 4 (п. 4.30): перекрашенные спрайты Эфирной стали, слои посоха, латы. */
    static void voidGear() throws IOException {
        String[][] pairs = {{"ether_steel_ingot", "void_matter_ingot"}, {"ether_steel_pickaxe", "void_matter_pickaxe"},
                {"ether_steel_axe", "void_matter_axe"}, {"ether_steel_shovel", "void_matter_shovel"}, {"ether_steel_sword", "void_matter_sword"},
                {"ether_steel_helmet", "void_helmet"}, {"ether_steel_chestplate", "void_chestplate"},
                {"ether_steel_leggings", "void_leggings"}, {"ether_steel_boots", "void_boots"}};
        for (String[] p : pairs) save("item/" + p[1], voidTint(ImageIO.read(RES.resolve("assets/arcanum/textures/item/" + p[0] + ".png").toFile())));
        save("item/staff_shaft_void", shaft(0x4A2A6A, 0x1A0E2A));
        save("item/staff_shaft_weaver", shaft(0xE8C060, 0x8A6420));
        save("item/staff_cap_silent", cap(0xD0D8F0, 0x6A7290));
        // Латы на теле: два слоя 64×32 почти чёрной материи с бирюзовыми прожилками.
        Random rnd = new Random(1960);
        for (int layer = 1; layer <= 2; layer++) {
            BufferedImage img = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) {
                int c = new int[]{0x1A1026, 0x22142E, 0x140C1E, 0x281A36}[rnd.nextInt(4)];
                if ((x * 2 + y * 5) % 17 == 0) c = 0x6AE0C8;
                if (x % 8 == 0 || y % 8 == 0) c = 0x3A2450;
                img.setRGB(x, y, 0xFF000000 | c);
            }
            save("models/armor/void_layer_" + layer, img);
        }
    }

    /** Перекраска в Пустоту: тёмно-фиолетовая растяжка по яркости, самые яркие пиксели — бирюзовые искры. */
    static BufferedImage voidTint(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < src.getHeight(); y++) for (int x = 0; x < src.getWidth(); x++) {
            int argb = src.getRGB(x, y);
            int a = argb >>> 24;
            if (a == 0) continue;
            double l = (0.3 * ((argb >> 16) & 255) + 0.59 * ((argb >> 8) & 255) + 0.11 * (argb & 255)) / 255.0;
            int c;
            if (l > 0.86) c = 0x7FF0D8;
            else {
                double t = Math.min(1, l * 1.25);
                int r = (int) (0x14 + (0x7A - 0x14) * t), g = (int) (0x0C + (0x4A - 0x0C) * t), b = (int) (0x22 + (0xB0 - 0x22) * t);
                c = (r << 16) | (g << 8) | b;
            }
            out.setRGB(x, y, (a << 24) | c);
        }
        return out;
    }

    /** Безделушки и утилиты 20.3–20.4 (п. 4.31). */
    static void utilities() throws IOException {
        sprite("item/reserve_amulet", Map.of('c', 0xA8B8D8, 'C', 0xE0ECFF, 'b', 0x3A6AB0, 'B', 0x7FD0FF, 'w', 0xFFFFFF),
                "....cc....cc....",
                "...c..c..c..c...",
                "...c...cc...c...",
                "....c......c....",
                ".....c....c.....",
                "......CCCC......",
                ".....CbbbbC.....",
                "....CbBBBBbC....",
                "....CbBwwBbC....",
                "....CbBBBBbC....",
                "....CbBBBBbC....",
                ".....CbbbbC.....",
                "......CCCC......",
                "................",
                "................",
                "................");
        sprite("item/step_ring", Map.of('g', 0xD8A840, 'G', 0xFFE090, 'd', 0x8A6420, 'e', 0x6A3AB0, 'E', 0xC090FF),
                "................",
                "................",
                "......eEe.......",
                ".....eEEEe......",
                "......eEe.......",
                ".....gGGGg......",
                "....gG...Gg.....",
                "...gG.....Gd....",
                "...g.......d....",
                "...g.......d....",
                "...dg.....gd....",
                "....dg...gd.....",
                ".....ddddd......",
                "................",
                "................",
                "................");
        sprite("item/vision_map", Map.of('p', 0xD8C8A0, 'P', 0xF0E4C0, 'd', 0x8A7A5A, 'v', 0x8A3AB0, 'V', 0xD090FF, 'e', 0x2A1030),
                "................",
                "..dddddddddddd..",
                "..dPPPPPPPPPPd..",
                "..dPppPPPppPPd..",
                "..dPPvvvvvPPPd..",
                "..dPvVVVVVvPPd..",
                "..dvVVeeeVVvPd..",
                "..dvVeeeeeVvPd..",
                "..dvVVeeeVVvPd..",
                "..dPvVVVVVvPPd..",
                "..dPPvvvvvPPPd..",
                "..dPPppPPPppPd..",
                "..dPPPPPPPPPPd..",
                "..dddddddddddd..",
                "................",
                "................");
        sprite("item/bottomless_bag", Map.of('l', 0x7A4A2A, 'L', 0xA06A3A, 'd', 0x4A2A18, 'v', 0x3A1A4A, 'V', 0x8A5AC0, 's', 0xC8A060),
                "................",
                "......ssss......",
                ".....s....s.....",
                "......ssss......",
                ".....dLLLLd.....",
                "....dLLLLLLd....",
                "...dLLVVVVLLd...",
                "...dLVvvvvVLd...",
                "..dLLVvvvvVLLd..",
                "..dLLVvvvvVLLd..",
                "..dLLLVVVVLLLd..",
                "..dLLLLLLLLLLd..",
                "...dLLLLLLLLd...",
                "....dddddddd....",
                "................",
                "................");
        // Эфирная лампа: решётка Звёздного серебра поверх ровного бело-голубого свечения.
        BufferedImage lamp = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = (x + y) % 2 == 0 ? 0xE8F4FF : 0xD0E8FF;
            if (x == 0 || y == 0 || x == 15 || y == 15 || x == 7 || x == 8 || y == 7 || y == 8) c = 0x8098C8;
            if (Math.abs(x - 7.5) + Math.abs(y - 7.5) < 2.5) c = 0xFFFFFF;
            lamp.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/ether_lamp", lamp);
    }

    /** Мир, раздел 17 (п. 4.32): руды, растения, Узловой камень, находки мест силы. */
    static void worldFinds() throws IOException {
        Random rnd = new Random(1717);
        // Звёздная руда: глубинный сланец с бело-голубыми искрами. Ртутный камень: камень с киноварью и серебряными каплями.
        BufferedImage star = blank(), mercury = blank(), node = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int deep = new int[]{0x3A3A40, 0x44444C, 0x34343A, 0x4A4A52}[rnd.nextInt(4)];
            int stone = new int[]{0x7A7A7A, 0x848484, 0x707070, 0x8C8C8C}[rnd.nextInt(4)];
            star.setRGB(x, y, 0xFF000000 | deep);
            mercury.setRGB(x, y, 0xFF000000 | stone);
            int brick = (y % 8 == 0 || (x + (y / 8) * 8) % 16 == 0) ? 0x5A5A5A : new int[]{0x8A8A8A, 0x949494, 0x7E7E7E}[rnd.nextInt(3)];
            node.setRGB(x, y, 0xFF000000 | brick);
        }
        for (int[] p : new int[][]{{3, 3}, {11, 4}, {6, 9}, {12, 12}, {2, 12}, {8, 6}}) {
            star.setRGB(p[0], p[1], 0xFFFFFFFF);
            star.setRGB(Math.min(15, p[0] + 1), p[1], 0xFF9AD8FF);
            star.setRGB(p[0], Math.min(15, p[1] + 1), 0xFF9AD8FF);
        }
        for (int[] p : new int[][]{{4, 4}, {5, 4}, {10, 3}, {11, 9}, {12, 9}, {3, 11}, {7, 13}}) mercury.setRGB(p[0], p[1], 0xFFB0281E);
        for (int[] p : new int[][]{{6, 6}, {9, 11}, {13, 5}}) mercury.setRGB(p[0], p[1], 0xFFE8ECF0);
        for (int y = 4; y <= 11; y++) for (int x = 4; x <= 11; x++) {
            double d = Math.hypot(x - 7.5, y - 7.5);
            if (Math.abs(d - 3) < 0.7) node.setRGB(x, y, 0xFF8A5CE0);
            if (d < 1.3) node.setRGB(x, y, 0xFFD0B0FF);
        }
        save("block/star_ore", star);
        save("block/mercury_stone", mercury);
        save("block/node_stone", node);

        // Ночной огнецвет: днём — сомкнутый бутон, ночью — раскрытый светящийся цветок. Трупник — бледный, с багровой серединой.
        sprite("block/night_bloom", Map.of('g', 0x3A7A3A, 'G', 0x5AA050, 'b', 0x4A5A9A, 'B', 0x6A7AC0),
                "................", "................", "................", "................",
                "................", "................", ".......bb.......", "......bBBb......",
                ".......bb.......", ".......g........", "....G..g........", ".....G.g..G.....",
                "......Gg.G......", ".......gG.......", ".......g........", ".......g........");
        sprite("block/night_bloom_lit", Map.of('g', 0x3A7A3A, 'G', 0x5AA050, 'y', 0xF0E080, 'Y', 0xFFFFD0, 'p', 0x9AB0FF),
                "................", "................", "................", "......p.p.......",
                ".....pyYyp......", "....pyYYYyp.....", "....yYYYYYy.....", ".....pyYyp......",
                "......p.p.......", ".......g........", "....G..g........", ".....G.g..G.....",
                "......Gg.G......", ".......gG.......", ".......g........", ".......g........");
        sprite("block/corpse_flower", Map.of('g', 0x4A5A3A, 'G', 0x6A7A4A, 'w', 0xD8D0C0, 'W', 0xEEE8DA, 'r', 0x7A1A2A),
                "................", "................", "................", "................",
                ".....w...w......", "....wWw.wWw.....", ".....wWrWw......", "....wWrrrWw.....",
                ".....wWrWw......", "......wgw.......", ".......g........", "....G..g..G.....",
                ".....G.g.G......", "......Ggg.......", ".......g........", ".......g........");

        sprite("item/star_fragment", Map.of('w', 0xFFFFFF, 'b', 0x9AD8FF, 'B', 0x5A90D0),
                "................", "................", ".......w........", ".......b........",
                "......bwb.......", "..w..bBwBb..w...", "...bbBwwwBbb....", "....bwwwwwb.....",
                "...bbBwwwBbb....", "..w..bBwBb..w...", "......bwb.......", ".......b........",
                ".......w........", "................", "................", "................");
        sprite("item/quicksilver", Map.of('s', 0xC8CCD4, 'S', 0xF0F4FA, 'd', 0x7A808A, 'w', 0xFFFFFF),
                "................", "................", "................", "................",
                "................", "......ssss......", ".....sSSSSs.....", "....sSwwSSsd....",
                "....sSwSSSsd....", "....sSSSSssd....", ".....sssssd.....", "......dddd......",
                "................", "................", "................", "................");
        sprite("item/journal_scraps", Map.of('p', 0xE0D4B0, 'P', 0xF0E8D0, 'i', 0x3A2A1A, 'd', 0xA08A60),
                "................", "................", "...pppp.........", "...piiPp........",
                "...pPPPpd.......", "...piiPpd..ppp..", "...pPPPd...pPPp.", "....ddd...piiPp.",
                "..........pPPPp.", ".....ppp..piPPd.", "....pPPPp..ddd..", "....piiPp.......",
                "....pPPPd.......", ".....ddd........", "................", "................");
        sprite("item/star_chart", Map.of('p', 0x2A3A6A, 'P', 0x3A4A80, 'w', 0xFFFFFF, 'y', 0xF0E080, 'd', 0x1A2448, 'r', 0xC8A060),
                "................", "..rrrrrrrrrrrr..", "..pPPPPPPPPPPd..", "..pPw.PPPP.PPd..",
                "..pPP.PPyP.PPd..", "..pPPP.PP.PwPd..", "..pPwPPP.PPPPd..", "..pPPP.PPyPPPd..",
                "..pPPPPwPP.PPd..", "..pP.PPPPPPwPd..", "..pPPyPP.PPPPd..", "..pPPPPPPPPPPd..",
                "..rrrrrrrrrrrr..", "................", "................", "................");
        sprite("item/forbidden_scroll", Map.of('p', 0x8A7A5A, 'P', 0xB0A070, 'v', 0x6A2A8A, 'V', 0xB060E0, 'd', 0x4A3A2A, 'r', 0x7A1A1A),
                "................", "...dddddddd.....", "...rPPPPPPr.....", "....PvVPvP......",
                "....PPPPPP......", "....PvPVvP......", "....PPPPPP......", "....PVvPvP......",
                "....PPPPPP......", "....PvPPVP......", "....PPPPPP......", "...rPPPPPPr.....",
                "...dddddddd.....", "................", "................", "................");
    }

    /** Тёмно-сиреневая кирпичная кладка: ряды по 4 пикселя, швы темнее, кирпичи сдвинуты через ряд. */
    static BufferedImage bricks(Random rnd) {
        BufferedImage img = blank();
        int[] tones = {0x3A3446, 0x34303F, 0x403A4C, 0x37323F};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int row = y / 4;
            int shift = row % 2 == 0 ? 0 : 4;
            boolean seam = y % 4 == 3 || (x + shift) % 8 == 7;
            int c = seam ? 0x1E1A26 : tones[rnd.nextInt(tones.length)];
            img.setRGB(x, y, 0xFF000000 | c);
        }
        return img;
    }

    /** Та же текстура с руной поверх: кольцо и вертикальная черта. */
    static BufferedImage withRune(BufferedImage base, int dim, int bright) {
        BufferedImage img = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            double d = Math.hypot(x - 7.5, y - 7.5);
            int c = base.getRGB(x, y);
            if (Math.abs(d - 4.5) < 0.7) c = 0xFF000000 | dim;
            if ((x == 7 || x == 8) && y >= 4 && y <= 11) c = 0xFF000000 | bright;
            if (d < 1.2) c = 0xFF000000 | bright;
            img.setRGB(x, y, c);
        }
        return img;
    }

    /** Изнанка (18): Эфирный камень рамки, камень и мох островов, анимированный портал. */
    static void underside() throws IOException {
        Random rnd = new Random(1818);
        // Эфирный камень: тёмная полированная плита с фиолетовыми светящимися прожилками.
        BufferedImage ether = blank();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = new int[]{0x24202E, 0x2A2636, 0x201C28}[rnd.nextInt(3)];
            if (x == 0 || y == 0) c = 0x34303F;
            if (x == 15 || y == 15) c = 0x16141C;
            ether.setRGB(x, y, 0xFF000000 | c);
        }
        for (int vein = 0; vein < 3; vein++) {
            int x = 2 + rnd.nextInt(12), y = 1 + rnd.nextInt(3);
            for (int step = 0; step < 14 && y < 15; step++) {
                if (x > 0 && x < 15) ether.setRGB(x, y, 0xFF000000 | (step % 3 == 0 ? 0xC8A0FF : 0x8A5CE0));
                y++;
                x += rnd.nextInt(3) - 1;
            }
        }
        save("block/ether_stone", ether);

        // Камень Изнанки: бледно-сиреневый, в крапинку.
        BufferedImage stone = blank();
        int[] stoneTones = {0xB8B0C4, 0xA8A0B8, 0xC2BACE, 0xB0A8BE};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = stoneTones[rnd.nextInt(stoneTones.length)];
            if (rnd.nextInt(9) == 0) c = 0x8C849C;
            stone.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/underside_stone", stone);

        // Мох: тёмный сине-зелёный с редкими сиреневыми искрами; сбоку — бахрома поверх камня.
        BufferedImage moss = blank();
        int[] mossTones = {0x3E5C64, 0x4A6A6E, 0x567A78, 0x44626A};
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = mossTones[rnd.nextInt(mossTones.length)];
            if (rnd.nextInt(28) == 0) c = 0x9A7AC8;
            moss.setRGB(x, y, 0xFF000000 | c);
        }
        save("block/underside_moss_top", moss);
        BufferedImage mossSide = blank();
        for (int x = 0; x < 16; x++) {
            int fringe = 3 + rnd.nextInt(3);
            for (int y = 0; y < 16; y++) {
                int c = y < fringe ? mossTones[rnd.nextInt(mossTones.length)] : stone.getRGB(x, y) & 0xFFFFFF;
                if (y == fringe && rnd.nextBoolean()) c = 0x3A5058;
                mossSide.setRGB(x, y, 0xFF000000 | c);
            }
        }
        save("block/underside_moss_side", mossSide);

        // Портал: 32 кадра бесшовных волн (периоды кратны 16), от глубокого фиолетового к светло-сиреневому.
        int frames = 32;
        BufferedImage portal = new BufferedImage(16, 16 * frames, BufferedImage.TYPE_INT_ARGB);
        for (int f = 0; f < frames; f++) {
            double t = 2 * Math.PI * f / frames;
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                double u = 2 * Math.PI * x / 16, v = 2 * Math.PI * y / 16;
                double val = Math.sin(u + v + t) + 0.6 * Math.sin(2 * u - v - 2 * t) + 0.4 * Math.sin(3 * v + t)
                        + 0.25 * Math.sin(u - 3 * v + 3 * t);
                double k = Math.max(0, Math.min(1, (val + 2.25) / 4.5));
                int r = (int) (0x2A + k * (0xE0 - 0x2A)), g = (int) (0x0A + k * k * (0xB8 - 0x0A)), b = (int) (0x50 + k * (0xFF - 0x50));
                int a = (int) (0xB0 + k * 0x40);
                portal.setRGB(x, f * 16 + y, a << 24 | r << 16 | g << 8 | b);
            }
        }
        save("block/underside_portal", portal);
        write("assets/arcanum/textures/block/underside_portal.png.mcmeta", "{ \"animation\": { \"frametime\": 2, \"interpolate\": true } }\n");
    }


    // ---------- Веха «Арт», часть 1: иконки 42 эссенций ----------
    // Знак 7×7 своей формы, залитый цветом эссенции, с обводкой в 1 пиксель: клетка 9×9.
    // Один атлас (textures/font/essences.png, 8 столбцов) служит и шрифтом arcanum:essences (символы U+E000…),
    // и текстурой для GUI. Клетка 42 — «неизвестная эссенция» (серый «?»).
    static final Map<String, String[]> GLYPHS = new LinkedHashMap<>();

    static void glyph(String id, String... rows) {
        if (rows.length != 7) throw new IllegalStateException(id + ": " + rows.length + " строк");
        for (String r : rows) if (r.length() != 7) throw new IllegalStateException(id + ": «" + r + "»");
        GLYPHS.put(id, rows);
    }

    static void essenceIcons() throws IOException {
        // Первичные — алхимические треугольники и знаки стихий.
        glyph("ignis", "...#...", "..#.#..", "..#.#..", ".#...#.", ".#...#.", "#.....#", "#######");
        glyph("aqua", "#######", "#.....#", ".#...#.", ".#...#.", "..#.#..", "..#.#..", "...#...");
        glyph("terra", "#######", "#.....#", "#######", ".#...#.", "..#.#..", "..#.#..", "...#...");
        glyph("ventus", "...#...", "..#.#..", "..#.#..", ".#...#.", "#######", "#.....#", "#######");
        glyph("ordo", "#######", "#.....#", "#.....#", "#..#..#", "#.....#", "#.....#", "#######");
        glyph("chaos", "#..#..#", ".#.#.#.", "..###..", "#######", "..###..", ".#.#.#.", "#..#..#");
        // Уровень 2.
        glyph("vita", ".##.##.", "#######", "#######", "#######", ".#####.", "..###..", "...#...");
        glyph("lux", "...#...", ".#...#.", "..###..", "#.###.#", "..###..", ".#...#.", "...#...");
        glyph("gelum", "..#.#..", "...#...", "#.###.#", ".##.##.", "#.###.#", "...#...", "..#.#..");
        glyph("saxum", ".......", "..####.", ".######", "###.###", "####.##", "#######", ".#####.");
        glyph("motus", "#..#...", ".#..#..", "..#..#.", "...#..#", "..#..#.", ".#..#..", "#..#...");
        glyph("vacuum", "..###..", ".#...#.", "#.....#", "#.....#", "#.....#", ".#...#.", "..###..");
        glyph("venenum", "...#...", "...#...", "..###..", ".##.##.", ".#.####", ".######", "..####.");
        glyph("potentia", "....##.", "...##..", "..##...", ".#####.", "...##..", "..##...", ".##....");
        glyph("cinis", "..#....", "....#..", ".#.....", ".......", "..###..", ".#####.", "#######");
        glyph("vapor", "..#..#.", ".#..#..", "..#..#.", "...#..#", "..#..#.", ".......", "#######");
        glyph("pulvis", "...#...", ".......", "..#.#..", ".......", ".#.#.#.", ".......", "#.#.#.#");
        glyph("tempestas", "..##...", ".####..", "#######", "#######", ".......", ".#.#.#.", "#.#.#..");
        // Уровень 3.
        glyph("herba", ".....##", "##..###", "###.##.", ".####..", "...#...", "...#...", ".#####.");
        glyph("bestia", "..#.#..", "#.....#", ".......", "..###..", ".#####.", ".#####.", "..###..");
        glyph("metallum", ".......", ".......", "..###..", ".#####.", "#######", "#######", ".......");
        glyph("vitrum", "...#...", "..#.#..", ".#...#.", "#.....#", ".#...#.", "..#.#..", "...#...");
        glyph("mors", ".#####.", "#######", "#..#..#", "#######", ".##.##.", ".#####.", ".#.#.#.");
        glyph("umbra", "..###..", ".##....", "##.....", "##.....", "##.....", ".##....", "..###..");
        glyph("mens", ".......", "..###..", ".#...#.", "#..#..#", ".#...#.", "..###..", ".......");
        glyph("machina", "..#.#..", ".#####.", "###.###", ".#...#.", "###.###", ".#####.", "..#.#..");
        glyph("fames", ".......", "#######", "##.#.##", ".#...#.", ".#...#.", ".#...#.", ".......");
        glyph("tutela", "#######", "#..#..#", "#.###.#", "#..#..#", ".#...#.", "..#.#..", "...#...");
        glyph("telum", "...#...", "..###..", "..###..", "..###..", ".#####.", "...#...", "...#...");
        glyph("iter", "...####", ".....##", "....#.#", "...#..#", "..#....", ".#.....", "#......");
        glyph("magia", "...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", "##...##");
        // Уровень 4.
        glyph("homo", "...#...", "..###..", "...#...", "#######", "...#...", "..#.#..", ".#...#.");
        glyph("faber", "#######", "#######", "...#...", "...#...", "...#...", "...#...", "...#...");
        glyph("anima", "...#...", "..##...", "..###..", ".#####.", ".##.##.", ".#####.", "..###..");
        glyph("larva", "..###..", ".#####.", ".#.#.#.", ".#####.", ".#####.", ".#####.", ".#.#.#.");
        glyph("corruptio", ".#####.", "#######", "#######", ".##.##.", ".#...#.", ".#...#.", ".....#.");
        glyph("alienum", "#..#..#", "#..#..#", ".#.#.#.", "..###..", "...#...", "..#.#..", ".#...#.");
        glyph("tempus", "#######", ".#...#.", "..#.#..", "...#...", "..#.#..", ".#####.", "#######");
        glyph("avaritia", "..###..", ".#####.", "###.###", "###.###", "###.###", ".#####.", "..###..");
        glyph("sensus", ".#.#.#.", ".#.#.#.", ".#####.", "######.", ".#####.", "..###..", "..###..");
        glyph("esca", "...#...", "...##..", ".##.##.", "#######", "#######", "#######", ".##.##.");
        glyph("pannus", "#######", ".#####.", ".#...#.", ".#####.", ".#...#.", ".#####.", "#######");
        glyph("unknown", "..###..", ".#...#.", ".....#.", "...##..", "...#...", ".......", "...#...");

        int cols = 8, cell = 9, n = ESSENCES.length + 1, rows = (n + cols - 1) / cols;
        BufferedImage atlas = new BufferedImage(cols * cell, rows * cell, BufferedImage.TYPE_INT_ARGB);
        StringBuilder chars = new StringBuilder();
        for (int i = 0; i < rows * cols; i++) {
            if (i % cols == 0) chars.append(i == 0 ? "\n    \"" : "\",\n    \"");
            if (i >= n) {
                chars.append("\\u0000");
                continue;
            }
            chars.append(String.format("\\u%04x", 0xE000 + i));
            String id = i < ESSENCES.length ? ESSENCES[i][0] : "unknown";
            int color = i < ESSENCES.length ? Integer.parseInt(ESSENCES[i][1], 16) : 0x8C8272;
            String[] mask = GLYPHS.get(id);
            if (mask == null) throw new IllegalStateException("нет знака у " + id);
            drawGlyph(atlas, (i % cols) * cell, (i / cols) * cell, mask, color);
        }
        chars.append("\"\n  ");
        if (GLYPHS.size() != n) throw new IllegalStateException("знаков " + GLYPHS.size() + ", нужно " + n);
        save("font/essences", atlas);
        write("assets/arcanum/font/essences.json", "{\n  \"providers\": [\n    {\n      \"type\": \"bitmap\",\n"
                + "      \"file\": \"arcanum:font/essences.png\",\n      \"height\": 9,\n      \"ascent\": 8,\n      \"chars\": ["
                + chars.toString().replace("\n    ", "\n        ").replace("\"\n  ", "\"\n      ") + "]\n    }\n  ]\n}\n");
    }

    /** Знак: заливка цветом (верхняя кромка светлее, нижняя темнее) и обводка по 8 соседям. */
    static void drawGlyph(BufferedImage img, int ox, int oy, String[] mask, int color) {
        boolean[][] on = new boolean[9][9];
        for (int y = 0; y < 7; y++) for (int x = 0; x < 7; x++) on[y + 1][x + 1] = mask[y].charAt(x) == '#';
        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        double luma = 0.299 * r + 0.587 * g + 0.114 * b;
        // Тёмные эссенции (Тень, Смерть, Хаос, Чужое) обводятся светлым, иначе знак пропадёт в чёрной обводке.
        int outline = luma < 80 ? mix(0xE8DCC0, color, 0.25) : mix(0x1E1610, color, 0.25);
        for (int y = 0; y < 9; y++) {
            for (int x = 0; x < 9; x++) {
                int argb;
                if (on[y][x]) {
                    boolean top = y == 0 || !on[y - 1][x], bottom = y == 8 || !on[y + 1][x];
                    int c = top && !bottom ? mix(0xFFFFFF, color, 0.72) : bottom && !top ? shade(color, 0.78) : color;
                    argb = 0xFF000000 | c;
                } else {
                    boolean near = false;
                    for (int dy = -1; dy <= 1 && !near; dy++)
                        for (int dx = -1; dx <= 1 && !near; dx++) {
                            int yy = y + dy, xx = x + dx;
                            near = yy >= 0 && yy < 9 && xx >= 0 && xx < 9 && on[yy][xx];
                        }
                    argb = near ? 0xFF000000 | outline : 0;
                }
                img.setRGB(ox + x, oy + y, argb);
            }
        }
    }

    /** Смесь двух цветов: a·(1−k) + b·k. */
    static int mix(int a, int b, double k) {
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int ca = (a >> shift) & 255, cb = (b >> shift) & 255;
            out = (out << 8) | (int) Math.round(ca * (1 - k) + cb * k);
        }
        return out;
    }
    static BufferedImage blank() {
        return new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
    }

    static BufferedImage shaft(int main, int shade) {
        BufferedImage img = blank();
        for (int t = 0; t <= 9; t++) {
            img.setRGB(2 + t, 14 - t, 0xFF000000 | main);
            img.setRGB(3 + t, 14 - t, 0xFF000000 | shade);
            if (t < 9) img.setRGB(2 + t, 13 - t, 0xFF000000 | main);
        }
        return img;
    }

    static BufferedImage cap(int main, int shade) {
        BufferedImage img = blank();
        int[][] ring = {{11, 1}, {12, 1}, {13, 1}, {10, 2}, {14, 2}, {10, 3}, {14, 3}, {10, 4}, {14, 4}, {11, 5}, {13, 5}};
        for (int[] p : ring) img.setRGB(p[0], p[1], 0xFF000000 | (p[1] >= 4 || p[0] == 14 ? shade : main));
        return img;
    }

    static void sigil(String name, int ink, String... rune) throws IOException {
        BufferedImage img = blank();
        for (int y = 2; y <= 13; y++) {
            for (int x = 2; x <= 13; x++) {
                boolean border = x == 2 || x == 13 || y == 2 || y == 13;
                img.setRGB(x, y, border ? 0xFFB8A57E : 0xFFEDE2C4);
            }
        }
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) if (rune[y].charAt(x) == '#') img.setRGB(4 + x, 4 + y, 0xFF000000 | ink);
        }
        save(name, img);
    }

    /** Текстуры, у которых уже есть настоящий арт (их пишет tools/GenArt.py): заглушки поверх них не пишутся. */
    static final Set<String> ART = loadArt();

    static Set<String> loadArt() {
        try {
            Set<String> out = new HashSet<>();
            for (String line : Files.readAllLines(Path.of("tools/art_manifest.txt"), StandardCharsets.UTF_8))
                if (!line.isBlank() && !line.startsWith("#")) out.add(line.trim());
            return out;
        } catch (IOException e) {
            return Set.of();
        }
    }

    static void save(String name, BufferedImage img) throws IOException {
        if (ART.contains(name)) return;
        Path out = RES.resolve("assets/arcanum/textures/" + name + ".png");
        Files.createDirectories(out.getParent());
        ImageIO.write(img, "png", out.toFile());
    }

    static void sprite(String name, Map<Character, Integer> palette, String... rows) throws IOException {
        if (ART.contains(name)) return;
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                Integer c = palette.get(rows[y].charAt(x));
                img.setRGB(x, y, c == null ? 0 : 0xFF000000 | c);
            }
        }
        Path out = RES.resolve("assets/arcanum/textures/" + name + ".png");
        Files.createDirectories(out.getParent());
        ImageIO.write(img, "png", out.toFile());
    }

    static void write(String path, String content) throws IOException {
        Path out = RES.resolve(path);
        Files.createDirectories(out.getParent());
        Files.writeString(out, content, StandardCharsets.UTF_8);
    }
}
