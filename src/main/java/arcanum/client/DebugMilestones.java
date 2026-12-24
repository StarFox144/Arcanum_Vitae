package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Сцена {@code -PdebugScreen=milestones} (п. 4.127): вкладка достижений кусками сверху вниз, подсказка под курсором,
 * всплывающее достижение, пластинки и надпись проигрывателя.
 */
final class DebugMilestones {
    private DebugMilestones() {}

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, needFrames;

    static void tick(Minecraft mc, int t) {
        if (t == 0) plan(mc);
        if (t < 60 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            mc.setScreen(null);
            mc.options.hideGui = true;
            DebugShots.finish("milestones");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static void plan(Minecraft mc) {
        mc.options.hideGui = false;
        step(() -> server(mc, sp -> {
            var all = sp.server.getAdvancements();
            sp.server.getCommands().performPrefixedCommand(sp.server.createCommandSourceStack().withSuppressedOutput(),
                    "advancement revoke " + sp.getScoreboardName() + " from arcanum:root");
            // половина выполнена, половина — нет: видны обе рамки; tame/phoenix оставлены для всплывающего
            for (String s : List.of("root", "monocle", "first_entry", "crucible", "starsilver", "staff", "first_cast", "first_brew", "golem", "honey_forest",
                    "tame", "mage_tower", "tower_awake", "errand", "guardian", "enter_underside", "labyrinth", "slime_daughter", "choir_voice")) {
                var a = all.get(ArcanumMod.rl(s));
                if (a != null) for (String c : a.value().criteria().keySet()) sp.getAdvancements().award(a, c);
            }
        }), 14000, null);
        step(() -> {
            var ads = mc.player.connection.getAdvancements();
            mc.setScreen(new AdvancementsScreen(ads));
            ads.setSelectedTab(mc.player.connection.getAdvancements().get(ArcanumMod.rl("root")), true);
        }, 1500, null);
        step(() -> scroll(mc, 0, 5000), 1200, "tree_0");
        for (int i = 1; i <= 8; i++) step(() -> scroll(mc, 0, -100), 1000, "tree_" + i);
        step(() -> scroll(mc, -5000, 0), 1000, "tree_right");
        step(() -> {
            mc.setScreen(null);
            server(mc, sp -> Milestones.award(sp, "phoenix"));
        }, 2200, "toast_goal");
        step(() -> server(mc, sp -> Milestones.award(sp, "gate_travel")), 7000, "toast_task");
        step(() -> server(mc, sp -> {
            BlockPos at = sp.blockPosition().relative(sp.getDirection(), 2);
            sp.serverLevel().setBlockAndUpdate(at, Blocks.JUKEBOX.defaultBlockState());
            sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.DISCS.get("ash_remembers").get()));
            if (sp.serverLevel().getBlockEntity(at) instanceof JukeboxBlockEntity box) box.setTheItem(new ItemStack(Reg.DISCS.get("honey_noon").get()));
        }), 1500, "jukebox");
        step(() -> server(mc, sp -> {
            int slot = 0;
            for (var d : Reg.DISCS.values()) sp.getInventory().setItem(slot++, new ItemStack(d.get()));
        }), 1500, null);
        step(() -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(mc.player, mc.level.enabledFeatures(), false)), 1500, "discs");
    }

    /** Вкладка двигается, как мышью: первое движение ваниль тратит на захват. */
    private static void scroll(Minecraft mc, double dx, double dy) {
        if (mc.screen == null) return;
        mc.screen.mouseDragged(0, 0, 0, 0, 0);
        mc.screen.mouseDragged(0, 0, 0, dx, dy);
    }

    private static void step(Runnable run, long after, String shot) {
        PLAN.add(new Step(run, after, shot));
    }

    private static void server(Minecraft mc, Consumer<ServerPlayer> run) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null) run.accept(sp);
        });
    }
}
