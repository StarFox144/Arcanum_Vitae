package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.machine.MachinePattern;
import arcanum.machine.logic.BuildPlan;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Плашка чертежа (п. 4.136): каких блоков ещё не хватает; что уже есть в сумке — светлым, чего нет — розовым. */
final class BuildHud {
    private BuildHud() {}

    private static final int ROW = 17, TALL = 22;

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        MachinePattern.Fit fit = BuildGhost.fit();
        if (fit == null || mc.player == null || mc.options.hideGui || mc.screen != null || mc.player.blockPosition().distManhattan(fit.master()) > 20) return;
        MachinePattern p = MachinePattern.of(fit.kind());
        Map<Character, Integer> need = new LinkedHashMap<>();
        for (int y = 0; y < p.plan.height(); y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++)
            if (p.plan.solid(x, y, z) && fit.cells()[BuildPlan.index(x, y, z)] != MachinePattern.State.RIGHT) need.merge(p.plan.at(x, y, z), 1, Integer::sum);
        List<Character> order = List.copyOf(p.plan.count().keySet());
        Component title = Component.translatable(MachinePattern.block(fit.kind()).getDescriptionId()), state = need.isEmpty() && fit.bad() == 0
                ? Component.translatable("hud.arcanum.build.ready") : fit.bad() > 0 ? Component.translatable("hud.arcanum.build.bad", fit.bad())
                : Component.translatable("hud.arcanum.build.left", p.plan.blocks() - fit.right());
        List<List<FormattedCharSequence>> names = new ArrayList<>(); // длинное имя — в две строки, а не мельче соседних
        int w = Math.max(mc.font.width(title), mc.font.width(state)), room = Math.max(Math.min(138, g.guiWidth() / 2 - 50), g.guiWidth() / 3 - 40), rows = 0;
        for (var e : need.entrySet()) {
            Component c = Component.literal(e.getValue() + " × ").append(p.name(e.getKey()));
            List<FormattedCharSequence> lines = mc.font.split(c, room);
            if (lines.size() > 2) lines = lines.subList(0, 2);
            names.add(lines);
            rows += lines.size() > 1 ? TALL : ROW;
            for (FormattedCharSequence l : lines) w = Math.max(w, 18 + mc.font.width(l));
        }
        int pw = w + 16, ph = 32 + rows + (need.isEmpty() ? 0 : 1), x = g.guiWidth() - pw - 6, y = Math.max(4, (g.guiHeight() - ph) / 2 - 16);
        float in = UiMotion.ease(BuildGhost.since(), 220);
        g.pose().pushPose();
        g.pose().translate((1f - in) * 14f, 0f, 0f);
        g.setColor(1f, 1f, 1f, in);
        RenderSystem.enableBlend();
        g.blitSprite(ArcanumMod.rl("hud_plate"), x, y, pw, ph);
        RenderSystem.disableBlend();
        g.setColor(1f, 1f, 1f, 1f);
        g.drawString(mc.font, title, x + 8, y + 7, 0xFFF2E2B8, true);
        g.drawString(mc.font, state, x + 8, y + 18, fit.bad() > 0 ? 0xFFFF9A8C : need.isEmpty() ? 0xFFB8F0B0 : 0xFFC8D4E8, true);
        int ty = y + 30, i = 0;
        for (var e : need.entrySet()) {
            int at = order.indexOf(e.getKey());
            boolean have = mc.player.getAbilities().instabuild || carried(mc.player.getInventory(), p.choices(at)) >= e.getValue();
            List<FormattedCharSequence> lines = names.get(i++);
            int tall = lines.size() > 1 ? TALL : ROW;
            List<ItemStack> all = p.choices(at); // годится не одно — значок перебирает замены
            g.renderItem(all.get((int) (Util.getMillis() / 1200 % all.size())).copyWithCount(1), x + 6, ty + (tall - ROW) / 2);
            for (int l = 0; l < lines.size(); l++) g.drawString(mc.font, lines.get(l), x + 26, ty + (lines.size() > 1 ? 1 + l * 9 : 4), have ? 0xFFFFFFFF : 0xFFF0A8B0, true);
            ty += tall;
        }
        g.pose().popPose();
    }

    private static int carried(Inventory inv, List<ItemStack> choices) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && choices.stream().anyMatch(c -> c.is(s.getItem()))) n += s.getCount();
        }
        return n;
    }
}
