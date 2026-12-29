package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.research.ResearchLogic;
import arcanum.research.ResearchManager;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Сцена {@code -PdebugScreen=windows} (п. 4.120): все окна мода подряд за один запуск — журнал по вкладкам, записи,
 * Плетение, кузня, верстак, столы, путеводитель, аксессуары и категории JEI. Нужна, чтобы смотреть окна на другом языке
 * и при другом масштабе (lang и guiScale в run/options.txt). {@code -PdebugArg=jei,seal} — только шаги с такими именами.
 */
final class DebugWindows {
    private DebugWindows() {}

    /** Записи, которые остаются неизученными: видны требования вместо рецептов. */
    private static final Set<String> CLOSED = Set.of("underside/underside_key", "golems/seals");

    private record Step(String name, Runnable run, long ms) {}

    private static List<Step> plan;
    private static int step = -1;
    private static long until;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            DebugShots.iconsKnowledge(mc);
            knowAll(mc);
            plan = plan(mc);
            String only = System.getProperty("arcanum.debugArg", "");
            if (!only.isEmpty()) plan.removeIf(s -> java.util.Arrays.stream(only.split(",")).noneMatch(n -> (s.name.startsWith("-") ? s.name.substring(1) : s.name).startsWith(n)));
        }
        if (t < 60 || DebugShots.pending() || Util.getMillis() < until) return;
        if (++step == plan.size()) {
            warp(mc, 0, 0); // мир отладки общий: Помутнение не должно достаться другим сценам
            until = Util.getMillis() + 1500;
            return;
        }
        if (step > plan.size()) {
            DebugShots.finish("windows");
            return;
        }
        Step s = plan.get(step);
        s.run.run();
        if (!s.name.startsWith("-")) DebugShots.shotAfter(s.name, s.ms);
        until = Util.getMillis() + s.ms + 200;
    }

    private static List<Step> plan(Minecraft mc) {
        List<Step> p = new ArrayList<>();
        for (String tab : new String[]{"basics", "alchemy", "artifacts", "golems", "underside", "forbidden"}) {
            p.add(new Step("tab_" + tab, () -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl(tab), null)), 2500));
        }
        page(p, mc, "page_staff", "artifacts/staff", 0);
        page(p, mc, "page_staff_end", "artifacts/staff", -100);
        page(p, mc, "page_closed", "underside/underside_key", 0);
        page(p, mc, "page_void", "forbidden/void_matter", -100);
        page(p, mc, "page_guardian", "underside/threshold", -8);
        p.add(new Step("weave", () -> WeaveScreen.openDemo(mc.player.blockPosition()), 2500));
        p.add(new Step("forge", () -> server(mc, () -> DebugShots.showForge(mc)), 5000));
        p.add(new Step("workbench", () -> server(mc, () -> DebugShots.showWorkbench(mc)), 5000));
        p.add(new Step("sigils", () -> server(mc, () -> DebugShots.sigilTable(mc, 0)), 5000));
        p.add(new Step("sigils_carry", () -> DebugShots.sigilTable(mc, 1), 3000));
        p.add(new Step("seal", () -> server(mc, () -> DebugShots.showSeals(mc, true)), 7000));
        for (String[] g : new String[][]{{"guide_title", "0"}, {"guide_contents", "1"}, {"guide_steps", "first_steps"}, {"guide_staff", "staff"},
                {"guide_gear", "gear"}, {"guide_ores", "ores"}, {"guide_controls", "controls"}}) {
            p.add(new Step(g[0], () -> {
                mc.setScreen(GuideScreen.at(0));
                if (mc.screen instanceof GuideScreen gs) gs.show(g[1].length() == 1 ? Integer.parseInt(g[1]) : gs.spreadOf(g[1]));
            }, 2500));
        }
        p.add(new Step("modlist", () -> { // п. 4.166: логотип и описание в списке модов
            var list = new net.neoforged.neoforge.client.gui.ModListScreen(null);
            mc.setScreen(list);
            for (var w : list.children())
                if (w instanceof net.neoforged.neoforge.client.gui.widget.ModListWidget mods)
                    mods.children().stream().filter(e -> e.getInfo().getModId().equals(ArcanumMod.ID)).findFirst().ifPresent(list::setSelected);
        }, 2500));
        p.add(new Step("-accessories", () -> {
            mc.setScreen(null);
            DebugShots.accessoriesSetup(mc);
        }, 2500));
        p.add(new Step("accessories", () -> {
            mc.setScreen(new InventoryScreen(mc.player));
            PacketDistributor.sendToServer(new arcanum.core.Net.OpenAccessories());
        }, 4000));
        if (ModList.get().isLoaded("jei")) {
            for (String c : new String[]{"altar", "crucible", "runic", "info"}) {
                p.add(new Step("jei_" + c, () -> {
                    mc.setScreen(new InventoryScreen(mc.player));
                    arcanum.compat.jei.DebugJei.show(c);
                }, 3500));
            }
        }
        return p;
    }

    private static void page(List<Step> p, Minecraft mc, String name, String entry, int scroll) {
        p.add(new Step("-" + name, () -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl(entry.split("/")[0]), ArcanumMod.rl(entry))), 1500));
        p.add(new Step(name, () -> {
            if (scroll != 0 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, scroll);
        }, 1800));
    }

    /** Окно с сервера: сначала закрыть прошлое. */
    private static void server(Minecraft mc, Runnable open) {
        if (mc.player != null && mc.screen != null) mc.player.closeContainer();
        mc.setScreen(null);
        open.run();
    }

    private static void knowAll(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            for (var id : ResearchManager.entries(sp.level()).keySet()) {
                if (!CLOSED.contains(id.getPath())) ResearchLogic.grant(sp, id);
            }
            arcanum.core.Net.syncKnowledge(sp);
        });
        warp(mc, 12, 20); // с десяти постоянных открывается вкладка «Запретное»
    }

    private static void warp(Minecraft mc, int permanent, int temporary) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var w = arcanum.warp.Warp.of(sp);
            w.permanent = permanent;
            w.temporary = temporary;
            arcanum.core.Net.syncKnowledge(sp);
        });
    }
}
