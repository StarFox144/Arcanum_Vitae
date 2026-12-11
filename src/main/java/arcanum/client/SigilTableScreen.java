package arcanum.client;

import arcanum.staff.SigilItem;
import arcanum.staff.SigilTableMenu;
import arcanum.staff.StaffData;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.logic.SigilMath;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Окно Стола печатей (п. 4.68): слева рунный круг — посох в середине, гнёзда по ободу (активная печать — в золотом
 * ореоле, гнёзда сверх ёмкости — под замком); справа — карточка печати под мышью (или активной): ступень, как тратит
 * эфир, цена в этом посохе, перезарядка, модификаторы, сродство с сердечником. Ниже — слот гнезда печати с кнопкой.
 */
public class SigilTableScreen extends AbstractContainerScreen<SigilTableMenu> {
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_FADED = 0xFF7A6A50;
    private static final int COL_GOLD = 0xFF9A6A10;
    private static final int COL_RED = 0xFFA03020;
    private static final int INFO_X = 124, INFO_Y = 22, INFO_W = 98;
    private Button socketButton;
    private final long opened = net.minecraft.Util.getMillis();

    public SigilTableScreen(SigilTableMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = SigilTableMenu.WIDTH;
        imageHeight = SigilTableMenu.HEIGHT;
        inventoryLabelX = SigilTableMenu.INV_X;
        inventoryLabelY = SigilTableMenu.INV_Y - 11;
    }

    @Override
    protected void init() {
        super.init();
        socketButton = addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.sigil_table.socket"), b -> {
                    if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, SigilTableMenu.BUTTON_SOCKET);
                }).bounds(leftPos + SigilTableMenu.SOCKET_X + 21, topPos + SigilTableMenu.SOCKET_Y - 1, imageWidth - SigilTableMenu.SOCKET_X - 29, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.arcanum.sigil_table.socket.desc")))
                .build(PaperButton::new));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        socketButton.active = menu.canSocket();
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        PaperUi.panel(g, x + 4, y + 4, imageWidth - 8, imageHeight - 8);
        int cx = x + SigilTableMenu.CX, cy = y + SigilTableMenu.CY, d = 2 * SigilTableMenu.RADIUS + 30;
        PaperUi.sketch(g, "rune_circle", cx, cy, d, d);
        PaperUi.inset(g, x + INFO_X - 4, y + INFO_Y - 4, INFO_W + 8, SigilTableMenu.SOCKET_Y - INFO_Y - 2);
        PaperUi.inset(g, x + 4, y + SigilTableMenu.INV_Y - 12, imageWidth - 8, 88);
        PaperUi.divider(g, x + 6, y + SigilTableMenu.INV_Y - 14, imageWidth - 12);
        StaffData data = menu.data();
        int active = data == null ? -1 : data.activeIndex();
        for (int i = 0; i < SigilTableMenu.SIGILS; i++) {
            int[] at = SigilTableMenu.sigilPos(i);
            int sx = x + at[0], sy = y + at[1];
            if (data == null) {
                g.setColor(1f, 1f, 1f, 0.35f);
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                PaperUi.slot(g, sx, sy);
                com.mojang.blaze3d.systems.RenderSystem.disableBlend();
                g.setColor(1f, 1f, 1f, 1f);
            } else if (i < data.slotCount()) {
                if (i == active) {
                    g.fill(sx - 3, sy - 3, sx + 19, sy + 19, 0x90E8B838);
                    g.fill(sx - 2, sy - 2, sx + 18, sy + 18, 0xC0F8D870);
                }
                PaperUi.slot(g, sx, sy);
            } else {
                lock(g, sx, sy);
            }
        }
        PaperUi.resultSlot(g, cx - 8, cy - 8);
        if (data != null) { // эфир посоха — полоской под счётом печатей
            float k = data.capacity() <= 0 ? 0 : Math.min(1f, data.ether() / data.capacity());
            g.fill(cx - 16, cy + 25, cx + 16, cy + 29, 0xFF6A5A40);
            g.fill(cx - 15, cy + 26, cx + 15, cy + 28, 0xFF2A2218);
            g.fill(cx - 15, cy + 26, cx - 15 + Math.round(30 * k), cy + 28, 0xFF6FB8F0);
        }
        for (int i = SigilTableMenu.INV0; i < SigilTableMenu.INV_END; i++) {
            var slot = menu.slots.get(i);
            PaperUi.slot(g, x + slot.x, y + slot.y);
        }
        int hx = x + HELP_X, hy = y + HELP_Y;
        g.fill(hx - 2, hy - 2, hx + 9, hy + 11, overHelp(mouseX, mouseY) ? 0xFFB8A57E : 0xFFCDBE96);
        g.fill(hx - 1, hy - 1, hx + 8, hy + 10, 0xFFE9DDC0);
        g.drawString(font, "?", hx + 1, hy + 1, COL_INK, false);
        PaperUi.slot(g, x + SigilTableMenu.SOCKET_X, y + SigilTableMenu.SOCKET_Y);
    }

    /** Гнездо под замком: тёмная клетка и чернильный замочек. */
    private static void lock(GuiGraphics g, int sx, int sy) {
        g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0x60302418);
        g.fill(sx, sy, sx + 16, sy + 16, 0x40180C04);
        int lx = sx + 5, ly = sy + 4;
        g.fill(lx + 1, ly, lx + 5, ly + 1, 0xC03B2F20);
        g.fill(lx, ly + 1, lx + 1, ly + 4, 0xC03B2F20);
        g.fill(lx + 5, ly + 1, lx + 6, ly + 4, 0xC03B2F20);
        g.fill(lx - 1, ly + 4, lx + 7, ly + 9, 0xC03B2F20);
        g.fill(lx + 2, ly + 5, lx + 4, ly + 7, 0xC0B8A57E);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        PaperUi.ribbon(g, font, title, 2, 2);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, COL_INK, false);
        int x = INFO_X, y = INFO_Y;
        StaffData data = menu.data();
        if (data == null) {
            g.drawWordWrap(font, Component.translatable("gui.arcanum.sigil_table.empty"), x, y, INFO_W, COL_FADED);
            return;
        }
        String count = data.sigils().size() + "/" + data.slotCount();
        g.drawString(font, count, SigilTableMenu.CX - font.width(count) / 2, SigilTableMenu.CY + 15, COL_FADED, false);
        int bottom = SigilTableMenu.SOCKET_Y - 5;
        ItemStack carried = menu.getCarried();
        if (carried.getItem() instanceof SigilItem) {
            Component why = menu.refusal(carried);
            g.drawWordWrap(font, why != null ? why : Component.translatable("gui.arcanum.sigil_table.drop"), x, y, INFO_W, why != null ? COL_RED : COL_GOLD);
            y += 10 * font.split(why != null ? why : Component.translatable("gui.arcanum.sigil_table.drop"), INFO_W).size() + 4;
        }
        // карточка: печать под мышью в гнезде, иначе печать под мышью в инвентаре, иначе активная
        Sigil focus = null;
        List<arcanum.staff.SigilMod> mods = List.of();
        boolean inStaff = false;
        if (hoveredSlot instanceof SigilTableMenu.SigilSlot slot && data.sigilAt(slot.index) != null) {
            focus = data.sigilAt(slot.index);
            mods = SigilMath.modsOf(data.sigils().get(slot.index));
            inStaff = true;
        } else if (hoveredSlot != null && hoveredSlot.getItem().getItem() instanceof SigilItem item) {
            focus = item.sigil();
            mods = SigilItem.mods(hoveredSlot.getItem());
        } else if (data.activeSigil() != null) {
            focus = data.activeSigil();
            mods = data.activeAllMods();
            inStaff = true;
        }
        if (focus == null) {
            g.drawWordWrap(font, Component.translatable("gui.arcanum.sigil_table.no_sigils"), x, y, INFO_W, COL_FADED);
            return;
        }
        boolean isActive = inStaff && focus == data.activeSigil();
        MutableComponent name = Component.translatable("sigil.arcanum." + focus.id);
        if (isActive) name = Component.literal("▶ ").append(name);
        g.drawString(font, name, x, y, COL_GOLD, false);
        y += 11;
        // строки карточки — пока помещаются над слотом гнезда; остальное видно в подсказке печати
        for (Component line : card(data, focus, mods)) {
            for (var part : font.split(line, INFO_W)) {
                if (y + 8 > bottom) return;
                g.drawString(font, part, x, y, COL_INK, false);
                y += 9;
            }
            y += 1;
        }
    }

    /** Ether: 180 / 250 — подсказка у полоски эфира в круге. */
    private boolean overEther(int mouseX, int mouseY) {
        int cx = leftPos + SigilTableMenu.CX, cy = topPos + SigilTableMenu.CY;
        return menu.data() != null && mouseX >= cx - 16 && mouseX < cx + 16 && mouseY >= cy + 14 && mouseY < cy + 30;
    }

    /** Значок «?» в углу круга: подсказка по управлению. */
    private static final int HELP_X = 8, HELP_Y = 20;

    private boolean overHelp(int mouseX, int mouseY) {
        int hx = leftPos + HELP_X, hy = topPos + HELP_Y;
        return mouseX >= hx - 2 && mouseX < hx + 9 && mouseY >= hy - 2 && mouseY < hy + 11;
    }

    /** Строки карточки печати: ступень и расход, цена в этом посохе, перезарядка, сродство, модификаторы. */
    static List<Component> card(StaffData data, Sigil s, List<arcanum.staff.SigilMod> mods) {
        java.util.ArrayList<Component> out = new java.util.ArrayList<>();
        out.add(Component.translatable("gui.arcanum.sigil_table.tier." + s.tier).append(" · ")
                .append(Component.translatable("tooltip.arcanum.sigil.mode." + s.mode.name().toLowerCase())));
        StaffData probe = data.hasSigil(s) ? data : data.withSigilAt(StaffData.MAX_SLOTS, s, mods);
        out.add(Component.translatable("gui.arcanum.sigil_table.cost", String.format("%.1f", probe.cost(s))));
        if (s.cooldown > 0) out.add(Component.translatable("gui.arcanum.sigil_table.cooldown", String.format("%.1f", s.cooldown / 20f)));
        var match = probe.match(s);
        out.add(match == arcanum.staff.logic.StaffMath.CoreMatch.MATCH
                ? Component.translatable("gui.arcanum.sigil_table.match", arcanum.essence.Essences.name(s.affinity)).withColor(0x2E7A28)
                : Component.translatable("gui.arcanum.sigil_table.affinity", arcanum.essence.Essences.name(s.affinity)));
        if (!mods.isEmpty()) out.add(SigilItem.modsLine(mods, data.modSlots()));
        return out;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        if (overEther(mouseX, mouseY)) {
            StaffData d = menu.data();
            g.renderComponentTooltip(font, List.of(
                    Component.translatable("gui.arcanum.sigil_table.staff", String.format("%.0f", d.ether()), Math.round(d.capacity())),
                    Component.translatable("gui.arcanum.sigil_table.slots", d.sigils().size(), d.slotCount()).withStyle(ChatFormatting.GRAY)),
                    mouseX, mouseY);
        }
        if (overHelp(mouseX, mouseY)) {
            g.renderComponentTooltip(font, List.of(Component.translatable("gui.arcanum.sigil_table.help.1"),
                    Component.translatable("gui.arcanum.sigil_table.help.2").withStyle(ChatFormatting.GRAY),
                    Component.translatable("gui.arcanum.sigil_table.help.3").withStyle(ChatFormatting.GRAY),
                    Component.translatable("gui.arcanum.sigil_table.help.4").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
        }
        UiMotion.end(g);
    }

    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }
}
