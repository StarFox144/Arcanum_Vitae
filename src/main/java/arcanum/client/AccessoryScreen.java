package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.accessory.AccessoryMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/**
 * Вкладка «Аксессуары» (п. 4.63): окно ванильного инвентаря (броня, персонаж, вторая рука, рюкзак), а на месте сетки
 * крафта — четыре гнезда: голова и шея сверху, два кольца снизу. Пустое гнездо показывает силуэт того, что в него
 * надевается. Сверху — вкладки «Инвентарь» и «Аксессуары».
 */
public class AccessoryScreen extends EffectRenderingInventoryScreen<AccessoryMenu> {
    private static final ResourceLocation INVENTORY = ResourceLocation.withDefaultNamespace("textures/gui/container/inventory.png");
    private static final ResourceLocation[] EMPTY = {ArcanumMod.rl("textures/gui/accessory_head.png"), ArcanumMod.rl("textures/gui/accessory_neck.png"),
            ArcanumMod.rl("textures/gui/accessory_ring.png"), ArcanumMod.rl("textures/gui/accessory_ring.png")};
    private static final String[] HINT = {"gui.arcanum.accessory.head", "gui.arcanum.accessory.neck", "gui.arcanum.accessory.ring",
            "gui.arcanum.accessory.ring"};
    private float xMouse, yMouse;

    public AccessoryScreen(AccessoryMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        titleLabelX = 97;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        xMouse = mouseX;
        yMouse = mouseY;
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
        InventoryTabs.tooltip(g, this, mouseX, mouseY);
        if (hoveredSlot instanceof AccessoryMenu.AccessorySlot slot && !slot.hasItem() && menu.getCarried().isEmpty()) {
            g.renderTooltip(font, Component.translatable(HINT[slot.getSlotIndex()]), mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        g.blit(INVENTORY, x, y, 0, 0, imageWidth, imageHeight);
        // вместо стрелки и клетки результата крафта — гладкая панель (сетка 2×2 остаётся гнёздами)
        g.fill(x + 134, y + 16, x + 172, y + 62, 0xFFC6C6C6);
        for (int i = 0; i < 4; i++) {
            var slot = menu.slots.get(AccessoryMenu.ACC + i);
            if (!slot.hasItem()) g.blit(EMPTY[i], x + slot.x, y + slot.y, 0, 0, 16, 16, 16, 16);
        }
        InventoryScreen.renderEntityInInventoryFollowsMouse(g, x + 26, y + 8, x + 75, y + 78, 30, 0.0625f, xMouse, yMouse, minecraft.player);
        InventoryTabs.draw(g, this, 1);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, 0x404040, false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && InventoryTabs.over(this, 0, mx, my)) {
            InventoryTabs.click();
            var mc = minecraft;
            mc.player.closeContainer();
            mc.setScreen(new InventoryScreen(mc.player));
            return true;
        }
        if (InventoryTabs.over(this, 1, mx, my)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    protected boolean hasClickedOutside(double mx, double my, int left, int top, int button) {
        return super.hasClickedOutside(mx, my, left, top, button) && !InventoryTabs.over(this, 0, mx, my) && !InventoryTabs.over(this, 1, mx, my);
    }
}
