package arcanum.client;

import arcanum.golem.GolemStaffItem;
import arcanum.golem.SealKind;
import arcanum.golem.SealMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.DyeColor;

/**
 * Окно печати-метки (16.4) в стиле журнала: строка фильтра из 9 образцов, число печати (оставлять N, приоритет,
 * сколько запрашивать) с кнопками −10 −1 +1 +10 и 16 цветов-каналов.
 */
public class SealScreen extends AbstractContainerScreen<SealMenu> {
    private static final int COL_FRAME = 0xFF4A3A28;
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_FADED = 0xFF7A6A50;
    private static final int VALUE_Y = 52;
    private static final int BUTTONS_Y = 62;
    private static final int COLORS_Y = 94;
    private static final int SWATCH = 9;

    public SealScreen(SealMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 202;
        inventoryLabelY = SealMenu.INV_Y - 11;
    }

    @Override
    protected void init() {
        super.init();
        String[] labels = {"-10", "-1", "+1", "+10"};
        int x = 8;
        for (int i = 0; i < labels.length; i++) {
            int id = SealMenu.BUTTON_VALUE + i, w = labels[i].length() > 2 ? 26 : 20;
            addRenderableWidget(Button.builder(Component.literal(labels[i]), b -> press(id))
                    .bounds(leftPos + x, topPos + BUTTONS_Y, w, 16).build(PaperButton::new));
            x += w + 2;
        }
    }

    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        PaperUi.panel(g, x + 4, y + 4, imageWidth - 8, imageHeight - 8);
        g.blitSprite(arcanum.ArcanumMod.rl("wax_seal"), x + imageWidth - 30, y + 4, 22, 22);
        PaperUi.inventory(g, x + 4, y + SealMenu.INV_Y, imageWidth - 8);
        for (Slot slot : menu.slots) {
            int sx = x + slot.x, sy = y + slot.y;
            PaperUi.slot(g, sx, sy);
        }
        // Цвета-каналы: эмалевые фишки; выбранная — последней, крупнее и в золотом кольце.
        for (int i = 0; i < 16; i++) {
            if (i != menu.color()) dye(g, i, x + swatchX(i), y + COLORS_Y, 0);
        }
        int on = menu.color(), sx = x + swatchX(on), sy = y + COLORS_Y;
        UiShapes.image(g, "chip_ring", sx - 3, sy - 3, SWATCH + 6, SWATCH + 6, 0xFFFFFFFF);
        dye(g, on, sx, sy, 1);
    }

    private static void dye(GuiGraphics g, int i, int x, int y, int grow) {
        UiShapes.image(g, "chip", x - grow, y - grow, SWATCH + 2 * grow, SWATCH + 2 * grow, 0xFF000000 | DyeColor.byId(i).getTextureDiffuseColor());
    }

    private static int swatchX(int i) {
        return 8 + i * (SWATCH + 1);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        SealKind kind = menu.kind();
        PaperUi.ribbon(g, font, title, 2, 2);
        g.drawString(font, Component.translatable("gui.arcanum.seal.filter." + kind.id), 8, SealMenu.FILTER_Y - 10, COL_FADED, false);
        g.drawString(font, Component.translatable("gui.arcanum.seal.value." + kind.id, menu.value()), 8, VALUE_Y, COL_INK, false);
        g.drawString(font, Component.translatable("gui.arcanum.seal.channel", GolemStaffItem.channelName(menu.color())),
                8, COLORS_Y - 11, COL_INK, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, COL_INK, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (int i = 0; i < 16; i++) {
            int sx = leftPos + swatchX(i), sy = topPos + COLORS_Y;
            if (mouseX >= sx && mouseX < sx + SWATCH && mouseY >= sy && mouseY < sy + SWATCH) {
                press(i);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
