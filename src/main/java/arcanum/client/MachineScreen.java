package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.machine.AssemblyStandBlockEntity;
import arcanum.machine.Blueprint;
import arcanum.machine.BlueprintItem;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineKind;
import arcanum.machine.MachineMenu;
import arcanum.machine.logic.MachineMath;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Окно большой машины (п. 4.132): сверху запас эфира и эссенции, слева сырьё, справа готовое, снизу словами — что происходит. */
public class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    private static final int INK = 0xFF3B2F20, OK = 0xFF3A7A36, BAD = 0xFF9A3B2E, SOFT = 0xFF7A6A50;
    private static final int VIAL_X = 12, VIAL_Y = 11, VIAL_W = 152, CHIP_Y = 25, ARROW_X = 70, STATUS_Y = 80;

    private final long opened = net.minecraft.Util.getMillis();

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = MachineMenu.INV_Y + menu.drop + 82;
        inventoryLabelY = MachineMenu.INV_Y + menu.drop - 11;
    }

    private MachineBlockEntity machine() {
        return menu.machine;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        MachineBlockEntity m = machine();
        PaperUi.panel(g, x + 4, y + 4, imageWidth - 8, imageHeight - 8);
        if (menu.drop == 0) PaperUi.sketch(g, "rune_circle", x + 88, y + MachineMenu.SLOT_Y + 18, 40, 40);
        PaperUi.inventory(g, x + 4, y + MachineMenu.INV_Y + menu.drop, imageWidth - 8);
        for (Slot slot : menu.slots) PaperUi.slot(g, x + slot.x, y + slot.y);
        UiShapes.vial(g, x + VIAL_X, y + VIAL_Y, VIAL_W, m.ether() / MachineMath.CAPACITY, 0xFF5FC8FF, 0f, 0);
        // ход работы: чернила заливают бледную стрелку
        float k = m.done(partialTick);
        float ax = x + ARROW_X, ay = y + MachineMenu.SLOT_Y + 12;
        UiShapes.image(g, "ink_arrow", ax, ay, 36, 12, 0x48FFFFFF);
        if (k > 0) {
            int c = m.kind() == MachineKind.FURNACE ? 0xFFFFB07A : 0xFFFFFFFF;
            UiShapes.part(g, "ink_arrow", ax, ay, 36 * k, 12, 0, 0, k, 1, c);
        }
        chips(g, x, y);
        if (m instanceof AssemblyStandBlockEntity stand) ghosts(g, x, y, stand);
    }

    /** Чего ещё не хватает по чертежу: бледные образы в пустых гнёздах; без чертежа — бледный лист под стрелкой. */
    private void ghosts(GuiGraphics g, int x, int y, AssemblyStandBlockEntity stand) {
        Blueprint b = stand.print();
        if (b == null) {
            ghost(g, new ItemStack(arcanum.core.Reg.BLUEPRINT.get()), x + MachineMenu.PLAN_X, y + MachineMenu.PLAN_Y);
            return;
        }
        int slot = 0;
        next:
        for (ItemStack part : BlueprintItem.counted(b.grid())) {
            for (int i = 0; i < menu.inputs(); i++) if (ItemStack.isSameItem(menu.slots.get(i).getItem(), part)) continue next;
            while (slot < menu.inputs() && menu.slots.get(slot).hasItem()) slot++;
            if (slot >= menu.inputs()) return;
            ghost(g, part, x + menu.slots.get(slot).x, y + menu.slots.get(slot).y);
            slot++;
        }
    }

    private void ghost(GuiGraphics g, ItemStack stack, int x, int y) {
        g.renderFakeItem(stack, x, y);
        g.fill(net.minecraft.client.renderer.RenderType.guiGhostRecipeOverlay(), x, y, x + 16, y + 16, 0xA0A8835A);
        if (stack.getCount() > 1) g.renderItemDecorations(font, stack, x, y);
    }

    /** Помощница и эссенции сплава: есть/нужно. */
    private void chips(GuiGraphics g, int x, int y) {
        MachineBlockEntity m = machine();
        var know = ClientHooks.knowledge;
        EssenceIcons.draw(g, m.helper(), x + VIAL_X + 1, y + CHIP_Y - 1);
        g.drawString(font, m.help() + "/" + MachineMath.HELP_CAPACITY, x + VIAL_X + 12, y + CHIP_Y, m.help() > 0 ? OK : SOFT, false);
        int at = x + 164;
        List<Map.Entry<ResourceLocation, Integer>> wanted = new ArrayList<>(m.wanted().entrySet());
        for (int i = wanted.size() - 1; i >= 0; i--) {
            var e = wanted.get(i);
            int have = Math.min(m.stored(e.getKey()), e.getValue());
            String s = have + "/" + e.getValue();
            at -= font.width(s);
            g.drawString(font, s, at, y + CHIP_Y, have >= e.getValue() ? OK : BAD, false);
            at -= 11;
            EssenceIcons.draw(g, know.knownEssences.contains(e.getKey()) ? e.getKey() : null, at, y + CHIP_Y - 1);
            at -= 4;
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        PaperUi.ribbon(g, font, title, -4, -17);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, INK, false);
        MachineBlockEntity m = machine();
        Component line = m.line();
        int w = Math.min(font.width(line), 150);
        PaperUi.fitted(g, font, line, 88 - w / 2, STATUS_Y + menu.drop, 150, m.working() ? OK : m.status().calm() ? SOFT : BAD, false);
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
        MachineBlockEntity m = machine();
        List<Component> tip = new ArrayList<>();
        if (isHovering(VIAL_X, VIAL_Y, VIAL_W, 9, mouseX, mouseY)) {
            tip.add(Component.translatable("message.arcanum.machine.ether", Mth.floor(m.ether()), (int) MachineMath.CAPACITY));
            tip.add(Component.translatable("gui.arcanum.machine.ether_hint").withStyle(ChatFormatting.GRAY));
        } else if (isHovering(VIAL_X, CHIP_Y - 1, 46, 10, mouseX, mouseY)) {
            tip.add(EssenceChips.name(m.helper(), ClientHooks.knowledge));
            tip.add(Component.translatable("gui.arcanum.machine.help_hint").withStyle(ChatFormatting.GRAY));
        } else if (!m.wanted().isEmpty() && isHovering(62, CHIP_Y - 1, 104, 10, mouseX, mouseY)) {
            m.wanted().forEach((id, n) -> tip.add(EssenceChips.name(id, ClientHooks.knowledge).copy().append(" " + Math.min(n, m.stored(id)) + "/" + n)));
            tip.add(Component.translatable("gui.arcanum.machine.essence_hint").withStyle(ChatFormatting.GRAY));
        }
        if (m instanceof AssemblyStandBlockEntity stand && stand.print() == null && isHovering(MachineMenu.PLAN_X, MachineMenu.PLAN_Y, 16, 16, mouseX, mouseY) && menu.getCarried().isEmpty())
            tip.add(Component.translatable("gui.arcanum.machine.plan_hint"));
        if (m instanceof arcanum.machine.OreCallerBlockEntity && hoveredSlot != null && hoveredSlot.index < menu.inputs() && !hoveredSlot.hasItem() && menu.getCarried().isEmpty())
            tip.add(Component.translatable("gui.arcanum.machine.sample_hint"));
        if (!tip.isEmpty()) {
            List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
            for (Component c : tip) lines.addAll(font.split(c, 170));
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else renderTooltip(g, mouseX, mouseY);
        UiMotion.end(g);
    }
}
