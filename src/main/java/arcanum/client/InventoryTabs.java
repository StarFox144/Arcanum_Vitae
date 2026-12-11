package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.core.Reg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Вкладки над окном инвентаря (п. 4.63): «Инвентарь» и «Аксессуары» — как вкладки творческого режима, слева сверху.
 * В творческом инвентаре сверху свои вкладки, поэтому там — кнопка с амулетом рядом с бронёй (на вкладке «Инвентарь
 * выживания»). Нажатие просит сервер открыть {@link arcanum.accessory.AccessoryMenu}; обратно — обычный инвентарь.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class InventoryTabs {
    private InventoryTabs() {}

    static final int TAB_W = 26, TAB_H = 32;
    private static final ResourceLocation[] UNSELECTED = {ResourceLocation.withDefaultNamespace("container/creative_inventory/tab_top_unselected_1"),
            ResourceLocation.withDefaultNamespace("container/creative_inventory/tab_top_unselected_2")};
    private static final ResourceLocation[] SELECTED = {ResourceLocation.withDefaultNamespace("container/creative_inventory/tab_top_selected_1"),
            ResourceLocation.withDefaultNamespace("container/creative_inventory/tab_top_selected_2")};
    /** Кнопка в творческом инвентаре: x, y от угла окна, размер. */
    static final int CREATIVE_X = 129, CREATIVE_Y = 19, CREATIVE_SIZE = 18;

    static ItemStack icon(int tab) {
        return tab == 0 ? new ItemStack(Items.CHEST) : new ItemStack(Reg.SILENT_AMULET.get());
    }

    static Component label(int tab) {
        return Component.translatable(tab == 0 ? "gui.arcanum.tab.inventory" : "gui.arcanum.tab.accessories");
    }

    static int tabX(AbstractContainerScreen<?> s, int tab) {
        return s.getGuiLeft() + tab * (TAB_W + 1);
    }

    static int tabY(AbstractContainerScreen<?> s) {
        return s.getGuiTop() - 28;
    }

    static boolean over(AbstractContainerScreen<?> s, int tab, double mx, double my) {
        int x = tabX(s, tab), y = tabY(s);
        return mx >= x && mx < x + TAB_W && my >= y && my < y + 28;
    }

    /**
     * Вкладки поверх уже нарисованного окна; selected — текущая (0 — инвентарь, 1 — аксессуары). Выбранная заходит
     * на рамку окна и сливается с ним, невыбранная обрезана по верхнему краю — как будто лежит под окном.
     */
    static void draw(GuiGraphics g, AbstractContainerScreen<?> s, int selected) {
        for (int tab = 0; tab < 2; tab++) {
            int x = tabX(s, tab), y = tabY(s);
            if (tab == selected) {
                g.blitSprite(SELECTED[tab], x, y, TAB_W, TAB_H);
            } else {
                g.enableScissor(x, y, x + TAB_W, s.getGuiTop());
                g.blitSprite(UNSELECTED[tab], x, y, TAB_W, TAB_H);
                g.disableScissor();
            }
            g.pose().pushPose();
            g.pose().translate(0, 0, 100);
            g.renderItem(icon(tab), x + 5, y + 9);
            g.pose().popPose();
        }
    }

    static void tooltip(GuiGraphics g, AbstractContainerScreen<?> s, int mx, int my) {
        for (int tab = 0; tab < 2; tab++) {
            if (over(s, tab, mx, my)) g.renderTooltip(Minecraft.getInstance().font, label(tab), mx, my);
        }
    }

    static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
    }

    static void openAccessories() {
        click();
        PacketDistributor.sendToServer(new Net.OpenAccessories());
    }

    private static boolean creativeInventory(Screen s) {
        return s instanceof CreativeModeInventoryScreen c && c.isInventoryOpen();
    }

    static boolean overCreative(AbstractContainerScreen<?> s, double mx, double my) {
        int x = s.getGuiLeft() + CREATIVE_X, y = s.getGuiTop() + CREATIVE_Y;
        return mx >= x && mx < x + CREATIVE_SIZE && my >= y && my < y + CREATIVE_SIZE;
    }

    @SubscribeEvent
    static void onBackground(net.neoforged.neoforge.client.event.ContainerScreenEvent.Render.Background event) {
        if (event.getContainerScreen() instanceof InventoryScreen s) draw(event.getGuiGraphics(), s, 0);
    }

    @SubscribeEvent
    static void onRenderPost(ScreenEvent.Render.Post event) {
        GuiGraphics g = event.getGuiGraphics();
        int mx = event.getMouseX(), my = event.getMouseY();
        if (event.getScreen() instanceof InventoryScreen s) {
            tooltip(g, s, mx, my);
        } else if (creativeInventory(event.getScreen())) {
            var s = (AbstractContainerScreen<?>) event.getScreen();
            int x = s.getGuiLeft() + CREATIVE_X, y = s.getGuiTop() + CREATIVE_Y;
            boolean hover = overCreative(s, mx, my);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.fill(x, y, x + CREATIVE_SIZE, y + CREATIVE_SIZE, 0xFF373737);
            g.fill(x + 1, y + 1, x + CREATIVE_SIZE, y + CREATIVE_SIZE, 0xFFFFFFFF);
            g.fill(x + 1, y + 1, x + CREATIVE_SIZE - 1, y + CREATIVE_SIZE - 1, hover ? 0xFFA8A8C8 : 0xFF8B8B8B);
            g.renderItem(icon(1), x + 1, y + 1);
            g.pose().popPose();
            if (hover) g.renderTooltip(Minecraft.getInstance().font, label(1), mx, my);
        }
    }

    @SubscribeEvent
    static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0) return;
        if (event.getScreen() instanceof InventoryScreen s && over(s, 1, event.getMouseX(), event.getMouseY())) {
            openAccessories();
            event.setCanceled(true);
        } else if (creativeInventory(event.getScreen())
                && overCreative((AbstractContainerScreen<?>) event.getScreen(), event.getMouseX(), event.getMouseY())) {
            openAccessories();
            event.setCanceled(true);
        }
    }
}
