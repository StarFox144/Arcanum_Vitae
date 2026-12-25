package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.familiar.Familiars;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxSong;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Достижения и пластинки (п. 4.127): дерево загрузилось целиком, шаги складываются, пластинки играют. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class MilestoneGameTests {
    private MilestoneGameTests() {}

    /** Игра приняла все файлы: с ошибкой в условии достижение молча пропадает вместе с ветвью. */
    @GameTest(template = "empty")
    public static void milestoneTreeLoads(GameTestHelper helper) {
        var all = helper.getLevel().getServer().getAdvancements();
        for (String s : new String[]{"monocle", "crucible", "prospector", "all_brews", "feast", "all_golems", "hive_queen", "mad_mage", "all_beasts", "ray_rider",
                "tower_awake", "renown", "gate_travel", "music", "edges", "castle", "labyrinth", "silent_choir", "world_weaver", "trophies", "lapse", "machine_relay", "thread_link", "runic_blueprint", "manufactory"}) {
            AdvancementHolder a = all.get(ArcanumMod.rl(s));
            helper.assertTrue(a != null, "не загрузилось: " + s);
            helper.assertTrue(all.tree().get(a) != null && all.tree().get(a).root().holder().id().equals(ArcanumMod.rl("root")), "оторвано от корня: " + s);
        }
        long own = all.getAllAdvancements().stream().filter(a -> a.id().getNamespace().equals(ArcanumMod.ID) && a.value().display().isPresent()).count();
        helper.assertTrue(own >= 50, "достижений мода " + own);
        helper.succeed();
    }

    /** Достижение из шагов выполняется только со всеми шагами; лишний шаг и чужой игрок ничего не ломают. */
    @GameTest(template = "empty")
    public static void milestoneStepsAddUp(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        String[] beasts = {"moon_lynx", "ether_moth", "mist_heron", "frost_stag", "void_ray"};
        for (int i = 0; i < beasts.length; i++) {
            helper.assertTrue(!Milestones.has(player, "all_beasts"), "выполнено раньше времени: шагов " + i);
            Milestones.step(player, "all_beasts", beasts[i]);
            Milestones.step(player, "all_beasts", beasts[i]);
            Milestones.step(player, "all_beasts", "dragon");
        }
        helper.assertTrue(Milestones.has(player, "all_beasts"), "пять видов приручены, а достижения нет");
        Milestones.award(null, "tame");
        helper.assertTrue(!Milestones.has(player, "tame"), "чужое достижение");
        Milestones.award(player, "tame");
        helper.assertTrue(Milestones.has(player, "tame"), "одношаговое не выдалось");
        helper.succeed();
    }

    /** Настоящее приручение: и первый фамильяр, и шаг «Ковчега». */
    @GameTest(template = "empty")
    public static void milestoneTameCounts(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var lynx = helper.spawnWithNoFreeWill(Reg.MOON_LYNX.get(), 2, 2, 2);
        Familiars.tame(lynx, player);
        helper.assertTrue(Milestones.has(player, "tame"), "приручил, а достижения нет");
        AdvancementHolder a = helper.getLevel().getServer().getAdvancements().get(ArcanumMod.rl("all_beasts"));
        var step = player.getAdvancements().getOrStartProgress(a).getCriterion("moon_lynx");
        helper.assertTrue(step != null && step.isDone(), "рысь не засчитана в «Ковчег»");
        helper.succeed();
    }

    /** У каждой пластинки есть песня, и проигрыватель её узнаёт. */
    @GameTest(template = "empty")
    public static void discsPlayInJukebox(GameTestHelper helper) {
        var access = helper.getLevel().registryAccess();
        Reg.DISCS.forEach((name, item) -> {
            ItemStack stack = new ItemStack(item.get());
            helper.assertTrue(stack.has(DataComponents.JUKEBOX_PLAYABLE), name + ": не пластинка");
            var song = JukeboxSong.fromStack(access, stack);
            helper.assertTrue(song.isPresent(), name + ": песни нет");
            helper.assertTrue(song.get().value().lengthInTicks() > 60 * 20, name + ": слишком короткая");
        });
        helper.assertTrue(Reg.DISCS.size() == 5, "пластинок " + Reg.DISCS.size());
        helper.succeed();
    }
}
