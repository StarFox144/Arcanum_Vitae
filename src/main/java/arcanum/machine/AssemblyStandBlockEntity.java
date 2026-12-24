package arcanum.machine;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.machine.logic.MachineMath;
import arcanum.runic.RunicRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Сборочный стан (п. 4.133): собирает предмет по чертежу — рецепт верстака или рунический. Вместо кристаллов берёт из трубок
 * сами эссенции, посох ему не нужен. Замены по меткам (любые доски вместо дубовых) стан проверяет самим рецептом.
 */
public class AssemblyStandBlockEntity extends MachineBlockEntity {
    /** Цена обычного рецепта в эфире; сколько единиц эссенции заменяют один кристалл; время обычной и рунической сборки. */
    public static final float CRAFT_ETHER = 0.5f;
    public static final int CRYSTAL_UNITS = 8, CRAFT_TICKS = 80, RUNIC_TICKS = 160;

    private final ItemStackHandler plan = new ItemStackHandler(1) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return BlueprintItem.of(stack) != null;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            forget();
            touch();
        }
    };

    /** Разобранный чертёж: рецепт, клетки и память о том, какая вещь в какие клетки годится (биты). */
    private record Read(Blueprint print, RecipeHolder<?> holder, List<ItemStack> cells, int kinds, List<ItemStack> seen, List<Integer> masks) {}

    @Nullable
    private Read read;
    private boolean fresh;

    public AssemblyStandBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ASSEMBLY_STAND_BE.get(), MachineKind.ASSEMBLY, pos, state);
    }

    public ItemStackHandler plan() {
        return plan;
    }

    @Nullable
    public Blueprint print() {
        return BlueprintItem.of(plan.getStackInSlot(0));
    }

    private void forget() {
        read = null;
        fresh = false;
    }

    @Nullable
    private Read read() {
        if (fresh || level == null) return read;
        fresh = true;
        Blueprint b = print();
        RecipeHolder<?> h = b == null ? null : b.holder(level);
        read = h == null || !Blueprint.matches(h, b.grid(), level) ? null : new Read(b, h, b.grid(), BlueprintItem.counted(b.grid()).size(), new ArrayList<>(), new ArrayList<>());
        return read;
    }

    /** В какие клетки чертежа годится вещь: сама она или замена, с которой рецепт остаётся тем же. */
    private int mask(Read r, ItemStack stack) {
        if (stack.isEmpty()) return 0;
        for (int i = 0; i < r.seen.size(); i++) if (ItemStack.isSameItemSameComponents(r.seen.get(i), stack)) return r.masks.get(i);
        int mask = 0;
        NonNullList<ItemStack> grid = NonNullList.withSize(Blueprint.CELLS, ItemStack.EMPTY);
        for (int c = 0; c < Blueprint.CELLS; c++) grid.set(c, r.cells.get(c).copy());
        for (int c = 0; c < Blueprint.CELLS; c++) {
            ItemStack was = grid.get(c);
            if (was.isEmpty()) continue;
            if (!ItemStack.isSameItemSameComponents(was, stack)) {
                grid.set(c, stack.copyWithCount(1));
                boolean ok = Blueprint.matches(r.holder, grid, level) && ItemStack.isSameItem(Blueprint.recipe(r.holder).assemble(CraftingInput.of(3, 3, grid), level.registryAccess()), r.print.result());
                grid.set(c, was);
                if (!ok) continue;
            }
            mask |= 1 << c;
        }
        if (r.seen.size() >= 64) {
            r.seen.clear();
            r.masks.clear();
        }
        r.seen.add(stack.copyWithCount(1));
        r.masks.add(mask);
        return mask;
    }

    @Override
    public boolean accepts(ItemStack stack) {
        Read r = read();
        return r != null && mask(r, stack) != 0;
    }

    /** Одна деталь занимает не больше двух гнёзд (одного, если деталей много) — иначе остальным не останется места. */
    @Override
    protected boolean room(ItemStack stack) {
        Read r = read();
        int mask = r == null ? 0 : mask(r, stack);
        if (mask == 0) return false;
        int cell = Integer.lowestOneBit(mask), same = 0;
        for (int i = 0; i < input.getSlots(); i++) if ((mask(r, input.getStackInSlot(i)) & cell) != 0) same++;
        int need = Math.ceilDiv(Integer.bitCount(mask), Math.max(1, stack.getMaxStackSize()));
        return same < Math.max(r.kinds > 4 ? 1 : 2, need);
    }

    @Override
    protected Found find() {
        Read r = read();
        if (r == null) return new Found(null, Status.NO_PLAN);
        EssenceList essences = EssenceList.EMPTY;
        float cost = CRAFT_ETHER;
        int time = CRAFT_TICKS;
        if (r.holder.value() instanceof RunicRecipe runic) {
            Map<ResourceLocation, Integer> need = new TreeMap<>();
            runic.crystals().map().forEach((k, v) -> need.put(k, v * CRYSTAL_UNITS));
            essences = new EssenceList(need);
            wanted = need;
            cost = Math.max(CRAFT_ETHER, Math.min(MachineMath.CAPACITY, runic.ether()));
            time = RUNIC_TICKS;
        }
        // сначала клетки, которым подходит меньше всего гнёзд: иначе дуб уйдёт туда, где сгодилась бы и берёза
        int n = input.getSlots();
        int[] masks = new int[n], take = new int[n];
        for (int i = 0; i < n; i++) masks[i] = mask(r, input.getStackInSlot(i));
        List<Integer> order = new ArrayList<>();
        for (int c = 0; c < Blueprint.CELLS; c++) if (!r.cells.get(c).isEmpty()) order.add(c);
        order.sort(java.util.Comparator.comparingInt(c -> {
            int fit = 0;
            for (int m : masks) if ((m >> c & 1) != 0) fit++;
            return fit;
        }));
        NonNullList<ItemStack> grid = NonNullList.withSize(Blueprint.CELLS, ItemStack.EMPTY);
        for (int c : order) {
            int best = -1;
            for (int i = 0; i < n; i++) {
                if ((masks[i] >> c & 1) == 0 || input.getStackInSlot(i).getCount() <= take[i]) continue;
                boolean exact = ItemStack.isSameItemSameComponents(input.getStackInSlot(i), r.cells.get(c));
                if (best < 0 || exact) best = i;
                if (exact) break;
            }
            if (best < 0) return Found.NOTHING;
            take[best]++;
            grid.set(c, input.getStackInSlot(best).copyWithCount(1));
        }
        var recipe = Blueprint.recipe(r.holder);
        CraftingInput in = CraftingInput.of(3, 3, grid);
        if (!recipe.matches(in, level)) return Found.NOTHING;
        ItemStack result = recipe.assemble(in, level.registryAccess());
        if (result.isEmpty()) return Found.NOTHING;
        List<ItemStack> out = new ArrayList<>(List.of(result));
        for (ItemStack rest : recipe.getRemainingItems(in)) if (!rest.isEmpty()) out.add(rest); // вёдра и склянки — туда же, в готовое
        return check(new Job(r.holder.id().toString(), take, out, List.of(), 1, cost, time, essences, 0));
    }

    /** Брошенное на стол. */
    @Override
    protected double[] mouth() {
        return new double[]{-12, 16, 4, 12, 27, 28};
    }

    @Override
    void fall() {
        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, plan.getStackInSlot(0));
        plan.setStackInSlot(0, ItemStack.EMPTY);
        super.fall();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("plan", plan.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("plan")) plan.deserializeNBT(registries, tag.getCompound("plan"));
        forget();
    }
}
