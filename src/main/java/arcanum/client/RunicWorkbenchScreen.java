package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.content.EssenceCrystalItem;
import arcanum.runic.RunicCrafting;
import arcanum.runic.RunicWorkbenchMenu;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Экран рунического верстака (раздел 10, 24.1): стиль «старая бумага + чернила», как у журнала.
 * Сверху — шесть кристальных слотов, в центре — сетка 3×3, справа — результат и слот посоха.
 * Если рецепт нельзя выполнить, результат приглушён, а причина видна в подсказке.
 */
public class RunicWorkbenchScreen extends AbstractContainerScreen<RunicWorkbenchMenu> {
    private static final int COL_FRAME = 0xFF4A3A28;
    private static final int COL_PAPER = 0xFFE9DDC0;
    private static final int COL_SLOT = 0xFFCDBE96;
    private static final int COL_SLOT_IN = 0xFFB8A57E;
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_OK = 0xFF3A7A36;
    private static final int COL_BAD = 0xFF9A3B2E;

    private final ItemStack ghostStaff = StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 0f);
    private final ItemStack ghostCrystal = EssenceCrystalItem.of(ArcanumMod.rl("ordo"));

    public RunicWorkbenchScreen(RunicWorkbenchMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 186;
        inventoryLabelY = RunicWorkbenchMenu.INV_Y - 11;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        PaperUi.panel(g, x + 4, y + 4, imageWidth - 8, imageHeight - 8);
        PaperUi.sketch(g, "rune_circle", x + RunicWorkbenchMenu.GRID_X + 26, y + RunicWorkbenchMenu.GRID_Y + 26, 74, 74);
        g.fill(x + RunicWorkbenchMenu.CRYSTAL_X - 3, y + RunicWorkbenchMenu.CRYSTAL_Y + 17, x + RunicWorkbenchMenu.CRYSTAL_X + 6 * 18 + 1,
                y + RunicWorkbenchMenu.CRYSTAL_Y + 19, 0xFFB88A38);
        g.fill(x + RunicWorkbenchMenu.CRYSTAL_X - 3, y + RunicWorkbenchMenu.CRYSTAL_Y + 19, x + RunicWorkbenchMenu.CRYSTAL_X + 6 * 18 + 1,
                y + RunicWorkbenchMenu.CRYSTAL_Y + 20, 0xFF5A3E18);
        PaperUi.inset(g, x + 4, y + RunicWorkbenchMenu.INV_Y - 12, imageWidth - 8, 88);
        PaperUi.divider(g, x + 6, y + RunicWorkbenchMenu.INV_Y - 14, imageWidth - 12);

        for (Slot slot : menu.slots) {
            int sx = x + slot.x, sy = y + slot.y;
            if (slot.index == RunicWorkbenchMenu.RESULT_SLOT) PaperUi.resultSlot(g, sx, sy);
            else PaperUi.slot(g, sx, sy);
        }
        // Подсказки пустых слотов: бледный посох и кристалл.
        ghost(g, menu.slots.get(RunicCrafting.STAFF), ghostStaff);
        for (int i = 0; i < 6; i++) ghost(g, menu.slots.get(RunicCrafting.CRYSTALS + i), ghostCrystal);

        g.blitSprite(arcanum.ArcanumMod.rl("ink_arrow"), x + 91, y + RunicWorkbenchMenu.RESULT_Y + 2, 36, 12);
    }

    private void ghost(GuiGraphics g, Slot slot, ItemStack stack) {
        if (slot.hasItem()) return;
        int sx = leftPos + slot.x, sy = topPos + slot.y;
        g.renderFakeItem(stack, sx, sy);
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.fill(sx, sy, sx + 16, sy + 16, 0xB0B8A57E);
        g.pose().popPose();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        PaperUi.ribbon(g, font, title, -4, -17);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, COL_INK, false);

        RunicCrafting.Status status = menu.status();
        if (status == RunicCrafting.Status.NONE) return;
        float cost = menu.cost();
        if (cost > 0f) {
            boolean ok = status == RunicCrafting.Status.OK;
            Component line = Component.translatable("gui.arcanum.runic.ether", format(cost));
            g.drawString(font, line, RunicWorkbenchMenu.RESULT_X + 8 - font.width(line) / 2, RunicWorkbenchMenu.RESULT_Y - 16,
                    ok ? COL_OK : COL_BAD, false);
        }
    }

    /** Появление окна (п. 4.55). */
    private final long opened = net.minecraft.Util.getMillis();

    /** Затемнение — во весь экран, проявляется вместе с окном (п. 4.55). */
    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        renderWorkbench(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
    }

    private void renderWorkbench(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Slot result = menu.slots.get(RunicWorkbenchMenu.RESULT_SLOT);
        RunicCrafting.Status status = menu.status();
        boolean blocked = result.hasItem() && status != RunicCrafting.Status.OK;
        if (blocked) {
            // «Полупрозрачный» результат (раздел 10.2): крафт невозможен.
            int sx = leftPos + result.x, sy = topPos + result.y;
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.fill(sx, sy, sx + 16, sy + 16, 0xA0E9DDC0);
            g.pose().popPose();
        }
        if (blocked && isHovering(result.x, result.y, 16, 16, mouseX, mouseY)) {
            List<Component> tip = new ArrayList<>(getTooltipFromContainerItem(result.getItem()));
            tip.add(reason(status).withStyle(ChatFormatting.RED));
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
        } else {
            renderTooltip(g, mouseX, mouseY);
        }
    }

    private net.minecraft.network.chat.MutableComponent reason(RunicCrafting.Status status) {
        return switch (status) {
            case NO_STAFF -> Component.translatable("gui.arcanum.runic.no_staff", format(menu.cost()));
            case NO_ETHER -> Component.translatable("gui.arcanum.runic.no_ether", format(menu.cost()), format(Math.max(0, menu.staffEther())));
            case NO_CRYSTALS -> Component.translatable("gui.arcanum.runic.no_crystals");
            default -> Component.empty();
        };
    }

    private static String format(float v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.format("%.1f", v);
    }
}
