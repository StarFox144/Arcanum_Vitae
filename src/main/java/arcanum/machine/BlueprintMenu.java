package arcanum.machine;

import arcanum.core.Reg;
import arcanum.runic.RunicRecipe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Окно чертежа (п. 4.133): девять призрачных клеток — щелчок вещью кладёт её образ, пустой рукой стирает. Как только раскладка
 * складывается в рецепт, он сразу записан на лист в руке.
 */
public class BlueprintMenu extends AbstractContainerMenu {
    public static final int GRID_X = 34, GRID_Y = 20, RESULT_X = 124, RESULT_Y = 38, INV_Y = 108, RESULT = Blueprint.CELLS, INV = RESULT + 1;

    private final SimpleContainer cells = new SimpleContainer(Blueprint.CELLS + 1);
    /** [0] — Verdict, [1] — цена в эфире ×10. */
    private final ContainerData data = new SimpleContainerData(2);
    private final Player player;
    private final InteractionHand hand;
    /** Слот пояса, где лежит сам чертёж: его нельзя сдвинуть, пока окно открыто. */
    private final int locked;

    public BlueprintMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, buf.readBoolean() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
    }

    public BlueprintMenu(int id, Inventory inventory, InteractionHand hand) {
        super(Reg.BLUEPRINT_MENU.get(), id);
        this.player = inventory.player;
        this.hand = hand;
        this.locked = hand == InteractionHand.MAIN_HAND ? inventory.selected : -1;
        for (int i = 0; i < Blueprint.CELLS; i++) addSlot(new Ghost(cells, i, GRID_X + i % 3 * 18, GRID_Y + i / 3 * 18));
        addSlot(new Ghost(cells, RESULT, RESULT_X, RESULT_Y));
        for (int r = 0; r < 3; r++) for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + r * 9 + c, 8 + c * 18, INV_Y + r * 18));
        for (int c = 0; c < 9; c++) {
            boolean own = c == locked;
            addSlot(new Slot(inventory, c, 8 + c * 18, INV_Y + 58) {
                @Override
                public boolean mayPickup(Player p) {
                    return !own;
                }

                @Override
                public boolean mayPlace(ItemStack stack) {
                    return !own;
                }
            });
        }
        addDataSlots(data);
        Blueprint b = BlueprintItem.of(paper());
        if (b != null) {
            List<ItemStack> grid = b.grid();
            for (int i = 0; i < Blueprint.CELLS; i++) cells.setItem(i, grid.get(i));
        }
        if (!player.level().isClientSide) check(false);
    }

    private static final class Ghost extends Slot {
        Ghost(SimpleContainer c, int i, int x, int y) {
            super(c, i, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }

    private ItemStack paper() {
        return player.getItemInHand(hand);
    }

    public Blueprint.Verdict verdict() {
        return Blueprint.Verdict.values()[Math.floorMod(data.get(0), Blueprint.Verdict.values().length)];
    }

    public float ether() {
        return data.get(1) / 10f;
    }

    /** Записанный рецепт — по нему экран показывает кристаллы. */
    public Blueprint written() {
        return BlueprintItem.of(paper());
    }

    public List<ItemStack> grid() {
        List<ItemStack> out = new ArrayList<>(Blueprint.CELLS);
        for (int i = 0; i < Blueprint.CELLS; i++) out.add(cells.getItem(i));
        return out;
    }

    /** Вся раскладка разом — из JEI или с перетащенной вещью. */
    public void fill(List<ItemStack> grid) {
        for (int i = 0; i < Blueprint.CELLS; i++) cells.setItem(i, i < grid.size() ? grid.get(i).copyWithCount(1) : ItemStack.EMPTY);
        check(true);
    }

    private void check(boolean write) {
        if (player.level().isClientSide) return;
        Blueprint.Search s = Blueprint.search(player.level(), player, grid());
        cells.setItem(RESULT, s.result().copy());
        data.set(0, s.verdict().ordinal());
        data.set(1, Math.round(10 * (s.holder() == null ? 0 : s.holder().value() instanceof RunicRecipe r ? r.ether() : AssemblyStandBlockEntity.CRAFT_ETHER)));
        ItemStack paper = paper();
        if (!write || !(paper.getItem() instanceof BlueprintItem)) return;
        if (s.holder() == null) paper.remove(Reg.BLUEPRINT_DATA.get());
        else {
            paper.set(Reg.BLUEPRINT_DATA.get(), Blueprint.of(s.holder().id(), grid(), s.result()));
            if (s.verdict() == Blueprint.Verdict.RUNIC) arcanum.core.Milestones.award(player, "runic_blueprint");
        }
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (type == ClickType.SWAP && (button == locked || button == 40 && hand == InteractionHand.OFF_HAND)) return;
        if (slot >= 0 && slot < INV) {
            if (slot == RESULT || type == ClickType.QUICK_CRAFT || type == ClickType.PICKUP_ALL || type == ClickType.CLONE) return;
            ItemStack held = type == ClickType.PICKUP ? getCarried() : type == ClickType.SWAP ? player.getInventory().getItem(button) : ItemStack.EMPTY;
            cells.setItem(slot, held.copyWithCount(1));
            check(true);
            return;
        }
        super.clicked(slot, button, type, player);
    }

    /** Shift-щелчок по своей вещи кладёт её образ в первую пустую клетку. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < INV || !slots.get(index).hasItem() || slots.get(index).getItem().getItem() instanceof BlueprintItem) return ItemStack.EMPTY;
        for (int i = 0; i < Blueprint.CELLS; i++)
            if (cells.getItem(i).isEmpty()) {
                cells.setItem(i, slots.get(index).getItem().copyWithCount(1));
                check(true);
                break;
            }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index >= INV && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public boolean stillValid(Player player) {
        return paper().getItem() instanceof BlueprintItem;
    }
}
