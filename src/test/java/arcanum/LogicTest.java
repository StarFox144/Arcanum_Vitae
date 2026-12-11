package arcanum;

import arcanum.essence.logic.AutoCalc;
import arcanum.essence.logic.EssenceTree;
import arcanum.essence.logic.Mixing;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты формул (раздел 26 плана): расчёт эссенций, родство, раствор тигля. */
class LogicTest {
    private static final AutoCalc.Params P = AutoCalc.Params.DEFAULT;

    private static Map<String, Map<String, Integer>> manual() {
        Map<String, Map<String, Integer>> m = new HashMap<>();
        m.put("ingot", Map.of("metallum", 4, "terra", 1, "ordo", 1));
        m.put("stick", Map.of("herba", 1));
        m.put("bucket", Map.of("metallum", 9));
        m.put("milk_bucket", Map.of("vita", 2, "metallum", 9));
        return m;
    }

    @Test
    void formulaAppliesLossAndDividesByCount() {
        // 9 слитков -> 1 блок: floor(0.75 * 9 * 4) = 27 Металла, floor(0.75 * 9) = 6 остальных.
        var recs = List.of(new AutoCalc.Rec<>("block", 1, repeat("ingot", 9)));
        var out = AutoCalc.compute(manual(), recs, k -> null, P);
        assertEquals(Map.of("metallum", 27, "terra", 6, "ordo", 6), out.get("block"));
    }

    @Test
    void manualAssignmentsAreNeverRecalculated() {
        var recs = List.of(new AutoCalc.Rec<>("ingot", 9, List.of(List.of("block"))),
                new AutoCalc.Rec<>("block", 1, repeat("ingot", 9)));
        var out = AutoCalc.compute(manual(), recs, k -> null, P);
        assertFalse(out.containsKey("ingot"));
        assertTrue(out.containsKey("block"));
    }

    @Test
    void cheapestRecipeWins() {
        var recs = List.of(new AutoCalc.Rec<>("tool", 1, repeat("ingot", 3)),
                new AutoCalc.Rec<>("tool", 1, repeat("ingot", 2)));
        var out = AutoCalc.compute(manual(), recs, k -> null, P);
        assertEquals(6, out.get("tool").get("metallum")); // floor(0.75 * 8)
    }

    @Test
    void cyclesDoNotHangOrInventEssences() {
        var recs = List.of(new AutoCalc.Rec<>("a", 1, List.of(List.of("b"))),
                new AutoCalc.Rec<>("b", 1, List.of(List.of("a"))));
        var out = AutoCalc.compute(manual(), recs, k -> null, P);
        assertNull(out.get("a"));
        assertNull(out.get("b"));
    }

    @Test
    void chainsDeeperThanOnePassResolve() {
        var recs = List.of(new AutoCalc.Rec<>("c", 1, repeat("b", 2)),
                new AutoCalc.Rec<>("b", 1, repeat("a", 2)),
                new AutoCalc.Rec<>("a", 1, repeat("ingot", 2)));
        var out = AutoCalc.compute(manual(), recs, k -> null, P);
        assertEquals(6, out.get("a").get("metallum"));
        assertEquals(9, out.get("b").get("metallum"));
        assertEquals(13, out.get("c").get("metallum"));
    }

    @Test
    void returnedContainerIsSubtracted() {
        var recs = List.of(new AutoCalc.Rec<>("cake", 1, List.of(List.of("milk_bucket"), List.of("milk_bucket"))));
        var out = AutoCalc.compute(manual(), recs, k -> k.equals("milk_bucket") ? "bucket" : null, P);
        assertEquals(Map.of("vita", 3), out.get("cake")); // металл вёдер не попадает в торт
    }

    @Test
    void craftingNeverCreatesEssences() {
        // Защита от эксплойтов (раздел 21.3): результат × количество не больше суммы ингредиентов.
        var recs = List.of(new AutoCalc.Rec<>("nuggets", 9, List.of(List.of("ingot"))),
                new AutoCalc.Rec<>("block", 1, repeat("ingot", 9)),
                new AutoCalc.Rec<>("rod", 4, repeat("ingot", 2)));
        var out = AutoCalc.compute(manual(), recs, k -> null, P);
        assertTrue(AutoCalc.total(out.getOrDefault("nuggets", Map.of())) * 9 <= 6);
        assertTrue(AutoCalc.total(out.get("block")) <= 9 * 6);
        assertTrue(AutoCalc.total(out.get("rod")) * 4 <= 2 * 6);
    }

    @Test
    void smithingStyleRecipeSumsAllThreeSlots() {
        // Кузнечный рецепт (п. 3.2 v1.1): шаблон + основа + добавка, все три расходуются.
        Map<String, Map<String, Integer>> m = manual();
        m.put("template", Map.of("magia", 4));
        m.put("diamond_sword", Map.of("vitrum", 8, "telum", 2));
        m.put("netherite_ingot", Map.of("metallum", 8, "ignis", 4));
        var recs = List.of(new AutoCalc.Rec<>("netherite_sword", 1,
                List.of(List.of("template"), List.of("diamond_sword"), List.of("netherite_ingot"))));
        var out = AutoCalc.compute(m, recs, k -> null, P);
        assertEquals(Map.of("vitrum", 6, "metallum", 6, "magia", 3, "ignis", 3, "telum", 1), out.get("netherite_sword"));
    }

    @Test
    void bonusAddsAndCaps() {
        var out = AutoCalc.applyBonus(Map.of("metallum", 63, "herba", 1), Map.of("metallum", 5, "telum", 2), P);
        assertEquals(Map.of("metallum", 64, "herba", 1, "telum", 2), out);
        assertEquals(Map.of("tutela", 2), AutoCalc.applyBonus(Map.of(), Map.of("tutela", 2), P));
    }

    @Test
    void bonusEssenceSurvivesKindLimit() {
        Map<String, Integer> base = new HashMap<>();
        for (int i = 0; i < 6; i++) base.put("e" + i, 10 + i);
        var out = AutoCalc.applyBonus(base, Map.of("telum", 1), P);
        assertEquals(6, out.size());
        assertEquals(1, out.get("telum"));
        assertFalse(out.containsKey("e0")); // выпала мельчайшая эссенция базы
    }

    @Test
    void limitsKindsAndAmounts() {
        Map<String, Map<String, Integer>> m = new HashMap<>();
        Map<String, Integer> rich = new HashMap<>();
        for (int i = 0; i < 9; i++) rich.put("e" + i, 100 + i);
        m.put("rich", rich);
        var out = AutoCalc.compute(m, List.of(new AutoCalc.Rec<>("x", 1, repeat("rich", 2))), k -> null, P);
        assertEquals(6, out.get("x").size());
        assertTrue(out.get("x").values().stream().allMatch(v -> v == 64));
    }

    @Test
    void kinshipRule() {
        EssenceTree tree = new EssenceTree(Map.of(
                "aqua", List.of(), "ordo", List.of(), "terra", List.of(),
                "gelum", List.of("aqua", "ordo"), "saxum", List.of("terra", "ordo"),
                "metallum", List.of("saxum", "ordo")));
        assertTrue(tree.validate().isEmpty());
        assertEquals(1, tree.tier("aqua"));
        assertEquals(2, tree.tier("gelum"));
        assertEquals(3, tree.tier("metallum"));
        // Пример из раздела 6.2 плана: Вода → Холод → Порядок → Металл.
        assertTrue(tree.related("aqua", "gelum"));
        assertTrue(tree.related("gelum", "ordo"));
        assertTrue(tree.related("ordo", "metallum"));
        assertFalse(tree.related("aqua", "metallum"));
        assertTrue(tree.related("aqua", "aqua"));
    }

    @Test
    void validationCatchesBrokenTrees() {
        assertFalse(new EssenceTree(Map.of("a", List.of("b", "c"), "b", List.of(), "c", List.of("a", "b"))).validate().isEmpty());
        assertFalse(new EssenceTree(Map.of("a", List.of("zzz", "b"), "b", List.of())).validate().isEmpty());
        assertFalse(new EssenceTree(Map.of("a", List.of("b"), "b", List.of())).validate().isEmpty());
        assertFalse(new EssenceTree(Map.of("p", List.of(), "q", List.of(),
                "x", List.of("p", "q"), "y", List.of("q", "p"))).validate().isEmpty());
    }

    @Test
    void solutionColorIsWeightedAverage() {
        assertEquals(0x7F0000, Mixing.mixColor(new int[]{0xFF0000, 0x000000}, new int[]{1, 1}, 0));
        assertEquals(0xFF0000, Mixing.mixColor(new int[]{0xFF0000, 0x0000FF}, new int[]{5, 0}, 0));
        assertEquals(0x123456, Mixing.mixColor(new int[]{0xFF0000}, new int[]{0}, 0x123456));
        int mixed = Mixing.mixColor(new int[]{0xFF0000, 0x0000FF}, new int[]{3, 1}, 0);
        assertEquals(0xBF, (mixed >> 16) & 0xFF);
        assertEquals(0x3F, mixed & 0xFF);
    }

    @Test
    void overflowSpillsExactlyTheExcess() {
        Map<String, Integer> sol = new TreeMap<>(Map.of("a", 400, "b", 150, "c", 10));
        assertEquals(60, Mixing.spillOverflow(sol, 500));
        assertEquals(500, sol.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(340, sol.get("a")); // излишек снимается с самой крупной эссенции
        assertEquals(0, Mixing.spillOverflow(sol, 500));

        Map<String, Integer> even = new TreeMap<>(Map.of("a", 10, "b", 10));
        assertEquals(15, Mixing.spillOverflow(even, 5));
        assertEquals(5, even.values().stream().mapToInt(Integer::intValue).sum());
    }

    private static List<List<String>> repeat(String item, int n) {
        List<List<String>> list = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) list.add(List.of(item));
        return list;
    }
}
