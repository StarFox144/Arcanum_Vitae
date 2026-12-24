package arcanum.machine;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.machine.logic.MachineMath;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Эфирный горн (п. 4.132): плавит по восемь предметов за раз на эфире и варит сплавы — эссенции для них сам тянет из трубок. */
public class EtherFurnaceBlockEntity extends MachineBlockEntity {
    public EtherFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ETHER_FURNACE_BE.get(), MachineKind.FURNACE, pos, state);
    }

    private Optional<RecipeHolder<SmeltingRecipe>> smelting(ItemStack stack) {
        return level == null || stack.isEmpty() ? Optional.empty() : level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(stack), level);
    }

    private List<RecipeHolder<AlloyRecipe>> alloys() {
        return level == null ? List.of() : level.getRecipeManager().getAllRecipesFor(Reg.ALLOY_TYPE.get());
    }

    @Override
    public boolean accepts(ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (var a : alloys()) for (var s : a.value().ingredients()) if (s.ingredient().test(stack)) return true;
        return smelting(stack).isPresent();
    }

    @Override
    protected Found find() {
        Found last = Found.NOTHING;
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < input.getSlots(); i++) stacks.add(input.getStackInSlot(i));
        // сплавы — вперёд; больше составных частей — раньше: иначе короткий рецепт съел бы сырьё длинного
        RecipeHolder<AlloyRecipe> best = null;
        int[] plan = null;
        for (var a : alloys()) {
            if (best != null && a.value().ingredients().size() <= best.value().ingredients().size()) continue;
            int[] p = a.value().plan(stacks);
            if (p == null) continue;
            best = a;
            plan = p;
        }
        if (best != null) {
            AlloyRecipe r = best.value();
            Map<ResourceLocation, Integer> need = new TreeMap<>(r.essences().map());
            wanted = need;
            Found f = check(new Job(best.id().toString(), plan, List.of(r.result().copy()), List.of(), 1, r.ether(), r.time(), r.essences(), 0.7f * r.result().getCount()));
            if (f.job() != null) return f;
            last = f;
        }
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack in = stacks.get(i);
            var r = smelting(in);
            if (r.isEmpty() || plan != null && plan[i] > 0) continue; // это ждёт эссенций для сплава
            ItemStack out = r.get().value().getResultItem(level.registryAccess());
            int n = Math.max(1, MachineMath.batch(in.getCount(), MachineMath.SMELT_BATCH, MachineMath.SMELT_ETHER, ether));
            int[] take = new int[stacks.size()];
            take[i] = n;
            Found f = check(new Job(r.get().id() + "#" + i, take, List.of(out.copyWithCount(out.getCount() * n)), List.of(), n, MachineMath.SMELT_ETHER * n, MachineMath.SMELT_TICKS,
                    EssenceList.EMPTY, r.get().value().getExperience() * n));
            if (f.job() != null) return f;
            if (last.why() == Status.IDLE) last = f;
        }
        return last;
    }

    @Override
    protected double[] mouth() {
        return new double[]{-9, 4, -14, 9, 24, 6};
    }
}
