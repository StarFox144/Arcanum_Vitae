package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.essence.Compositions;
import arcanum.essence.Essence;
import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry.Requirement;
import arcanum.research.ResearchLogic;
import net.minecraft.core.Registry;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Баланс (п. 4.147): общая Теория и то, что любую эссенцию можно постичь по обычным предметам. Остальное считает tools/balance.py. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class BalanceGameTests {
    private BalanceGameTests() {}

    @GameTest(template = "empty")
    public static void commonTheoryCoversEveryTab(GameTestHelper helper) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        PlayerKnowledge k = PlayerKnowledge.of(p);
        ResourceLocation basics = ArcanumMod.rl("basics"), golems = ArcanumMod.rl("golems");
        k.points.clear();
        k.addPoints(golems, PlayerKnowledge.THEORY, 2);
        k.addPoints(basics, PlayerKnowledge.THEORY, 3);
        Requirement five = new Requirement("points", golems.toString(), PlayerKnowledge.THEORY, 5, true);
        Requirement six = new Requirement("points", golems.toString(), PlayerKnowledge.THEORY, 6, true);
        helper.assertTrue(ResearchLogic.met(five, k, p) && !ResearchLogic.met(six, k, p), "нехватку Теории должна закрывать общая, и не больше, чем её есть");
        k.spendTheory(golems, 4);
        helper.assertTrue(k.points(golems, PlayerKnowledge.THEORY) == 0 && k.points(basics, PlayerKnowledge.THEORY) == 1, "сначала тратится Теория раздела, потом общая");
        helper.assertTrue(k.theory(basics) == 1, "Теория Основ не должна считаться дважды");
        k.addPoints(basics, PlayerKnowledge.OBSERVATION, 9);
        Requirement look = new Requirement("points", golems.toString(), PlayerKnowledge.OBSERVATION, 1, true);
        helper.assertTrue(!ResearchLogic.met(look, k, p), "Наблюдение общим не бывает");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyEssenceCanBeLearnedFromItems(GameTestHelper helper) {
        Registry<Essence> reg = Essences.registry(helper.getLevel().registryAccess()).orElseThrow();
        Map<ResourceLocation, Integer> carriers = new HashMap<>();
        Compositions.INSTANCE.items(helper.getLevel().getServer()).forEach((item, comp) -> {
            if (!(item instanceof SpawnEggItem)) comp.map().keySet().forEach(e -> carriers.merge(e, 1, Integer::sum));
        });
        Set<ResourceLocation> known = new HashSet<>();
        for (boolean more = true; more; ) {
            more = false;
            for (ResourceLocation id : reg.keySet()) if (carriers.containsKey(id) && known.containsAll(reg.get(id).parents())) more |= known.add(id);
        }
        Set<String> lost = new TreeSet<>(), rare = new TreeSet<>();
        for (ResourceLocation id : reg.keySet()) {
            if (!known.contains(id)) lost.add(id.getPath());
            if (carriers.getOrDefault(id, 0) < 2) rare.add(id.getPath());
        }
        helper.assertTrue(lost.isEmpty(), "по предметам не постичь: " + lost);
        helper.assertTrue(rare.isEmpty(), "есть меньше чем в двух предметах: " + rare);
        helper.succeed();
    }
}
