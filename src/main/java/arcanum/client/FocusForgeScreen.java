package arcanum.client;

import arcanum.content.EssenceCrystalItem;
import arcanum.essence.Essences;
import arcanum.staff.FocusForgeBlockEntity;
import arcanum.staff.FocusForgeMenu;
import arcanum.staff.SigilItem;
import arcanum.staff.SigilMod;
import arcanum.staff.logic.SigilMath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayList;
import java.util.List;

/**
 * Окно Фокус-кузни (8.3): слева печать и кристалл, справа — модификаторы. Кнопка доступна, когда модификатор подходит
 * печати и в слоте кристалл его эссенции; подсказка объясняет эффект и цену. Эфир ауры проверяет сервер.
 */
public class FocusForgeScreen extends AbstractContainerScreen<FocusForgeMenu> {
    private static final int COL_FRAME = 0xFF4A3A28;
    private static final int COL_PAPER = 0xFFE9DDC0;
    private static final int COL_SLOT = 0xFFCDBE96;
    private static final int COL_SLOT_IN = 0xFFB8A57E;
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_FADED = 0xFF7A6A50;
    private final List<Button> modButtons = new ArrayList<>();

    public FocusForgeScreen(FocusForgeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 226;
        inventoryLabelY = FocusForgeMenu.INV_Y - 11;
    }

    @Override
    protected void init() {
        super.init();
        modButtons.clear();
        SigilMod[] all = SigilMod.values();
        for (int i = 0; i < all.length; i++) {
            SigilMod mod = all[i];
            int id = i;
            Button b = Button.builder(Component.translatable("sigil_mod.arcanum." + mod.id), btn -> press(id))
                    .bounds(leftPos + 92, topPos + 6 + i * 15, 78, 14)
                    .tooltip(Tooltip.create(Component.translatable("sigil_mod.arcanum." + mod.id + ".desc")
                            .append("\n").append(Component.translatable("gui.arcanum.forge.crystal",
                                    Essences.name(FocusForgeBlockEntity.essenceFor(mod))))))
                    .build(PaperButton::new);
            modButtons.add(addRenderableWidget(b));
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.forge.clear"), btn -> press(FocusForgeMenu.BUTTON_CLEAR))
                .bounds(leftPos + 8, topPos + 114, 70, 14).build(PaperButton::new));
    }

    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        SigilMod[] all = SigilMod.values();
        for (int i = 0; i < modButtons.size(); i++) {
            modButtons.get(i).active = FocusForgeBlockEntity.check(menu.sigil(), menu.crystal(), all[i]) == FocusForgeBlockEntity.Result.OK;
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        PaperUi.panel(g, x + 4, y + 4, imageWidth - 8, imageHeight - 8);
        g.setColor(1f, 1f, 1f, 0.6f); // рисунок бледнее гнёзд и подписей, которые лежат поверх
        PaperUi.sketch(g, "anvil_sketch", x + 33, y + 48, 60, 40);
        g.setColor(1f, 1f, 1f, 1f);
        PaperUi.inventory(g, x + 4, y + FocusForgeMenu.INV_Y, imageWidth - 8);
        for (Slot slot : menu.slots) {
            int sx = x + slot.x, sy = y + slot.y;
            PaperUi.slot(g, sx, sy);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        PaperUi.ribbon(g, font, title, 2, 2);
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.forge.sigil"), 47, FocusForgeMenu.SIGIL_Y + 4, 42, COL_INK, false);
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.forge.crystal_slot"), 47, FocusForgeMenu.CRYSTAL_Y + 4, 42, COL_INK, false);
        var mods = SigilItem.mods(menu.sigil());
        Component now = mods.isEmpty() ? Component.translatable("gui.arcanum.forge.none") : SigilItem.modsLine(mods, SigilMath.MAX_MODS);
        PaperUi.block(g, font, now, 8, 72, 81, 28, COL_INK);
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.forge.ether", (int) SigilMath.FORGE_ETHER), 8, 103, 81, COL_FADED, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, COL_INK, false);
        if (!menu.crystal().isEmpty() && EssenceCrystalItem.essenceOf(menu.crystal()) == null) {
            g.drawString(font, "?", 46, FocusForgeMenu.CRYSTAL_Y + 14, COL_FADED, false);
        }
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        PaperUi.slotHover(g, slot);
    }

    /** Появление окна (п. 4.55). */
    private final long opened = net.minecraft.Util.getMillis();

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        UiMotion.end(g);
    }

    /** Затемнение — во весь экран, проявляется вместе с окном (п. 4.55). */
    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }
}
