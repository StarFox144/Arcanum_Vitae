package arcanum.client;

import arcanum.machine.AssemblyStandBlockEntity;
import arcanum.machine.Blueprint;
import arcanum.machine.BlueprintMenu;
import arcanum.runic.RunicRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.util.List;
import java.util.Map;

/** Окно чертежа (п. 4.133): раскладка вещей-образов, результат и слова о том, что записано. */
public class BlueprintScreen extends AbstractContainerScreen<BlueprintMenu> {
    private static final int INK = 0xFF3B2F20, OK = 0xFF3A7A36, BAD = 0xFF9A3B2E, SOFT = 0xFF7A6A50;
    private static final int NOTE_Y = 80;

    private final long opened = net.minecraft.Util.getMillis();

    public BlueprintScreen(BlueprintMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = BlueprintMenu.INV_Y + 82;
        inventoryLabelY = BlueprintMenu.INV_Y - 11;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        PaperUi.panel(g, x + 4, y + 4, imageWidth - 8, imageHeight - 8);
        PaperUi.inventory(g, x + 4, y + BlueprintMenu.INV_Y, imageWidth - 8);
        for (Slot slot : menu.slots) PaperUi.slot(g, x + slot.x, y + slot.y);
        boolean ok = good();
        UiShapes.image(g, "ink_arrow", x + 93, y + BlueprintMenu.RESULT_Y + 2, 26, 12, ok ? 0xFFFFFFFF : 0x48FFFFFF);
    }

    private boolean good() {
        return menu.verdict() == Blueprint.Verdict.OK || menu.verdict() == Blueprint.Verdict.RUNIC;
    }

    /** Эссенции рунического рецепта — вместо кристаллов стан берёт их из трубок. */
    private List<Map.Entry<ResourceLocation, Integer>> essences() {
        Blueprint b = menu.written();
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (b == null || level == null || menu.verdict() != Blueprint.Verdict.RUNIC) return List.of();
        var h = b.holder(level);
        return h != null && h.value() instanceof RunicRecipe r ? r.crystals().sorted() : List.of();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        PaperUi.ribbon(g, font, title, -4, -17);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, INK, false);
        String key = "gui.arcanum.blueprint." + menu.verdict().name().toLowerCase(java.util.Locale.ROOT);
        Component note = Component.translatable(key);
        PaperUi.fitted(g, font, note, 88 - Math.min(font.width(note), 152) / 2, NOTE_Y, 152, good() ? OK : menu.verdict() == Blueprint.Verdict.EMPTY ? SOFT : BAD, false);
        if (!good()) return;
        var know = ClientHooks.knowledge;
        int at = 98;
        String cost = trim(menu.ether());
        g.drawString(font, Component.translatable("jei.arcanum.machine.ether", cost), at, BlueprintMenu.RESULT_Y + 24, INK, false);
        for (var e : essences()) at = EssenceChips.draw(g, font, e.getKey(), e.getValue() * AssemblyStandBlockEntity.CRYSTAL_UNITS, at, BlueprintMenu.GRID_Y - 4, know, INK) + 3;
    }

    static String trim(float v) {
        return v == (int) v ? String.valueOf((int) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        PaperUi.slotHover(g, slot);
    }

    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        UiMotion.end(g);
    }
}
