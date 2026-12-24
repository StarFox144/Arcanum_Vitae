package arcanum.machine;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.machine.logic.MachineMath;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Рунные жернова (п. 4.132): два катка мелют сразу два предмета; руда и сырой металл дают больше, чем печь. */
public class MillstonesBlockEntity extends MachineBlockEntity {
    public MillstonesBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.MILLSTONES_BE.get(), MachineKind.MILLSTONES, pos, state);
    }

    private java.util.Optional<RecipeHolder<MillingRecipe>> recipe(ItemStack stack) {
        return level == null || stack.isEmpty() ? java.util.Optional.empty() : level.getRecipeManager().getRecipeFor(Reg.MILLING_TYPE.get(), new SingleRecipeInput(stack), level);
    }

    @Override
    public boolean accepts(ItemStack stack) {
        return recipe(stack).isPresent();
    }

    @Override
    protected Found find() {
        Found last = Found.NOTHING;
        for (int i = 0; i < input.getSlots(); i++) {
            ItemStack in = input.getStackInSlot(i);
            var r = recipe(in);
            if (r.isEmpty()) continue;
            MillingRecipe m = r.get().value();
            int n = Math.max(1, MachineMath.batch(in.getCount(), MachineMath.MILL_BATCH, m.ether(), ether));
            int[] take = new int[input.getSlots()];
            take[i] = n;
            Found f = check(new Job(r.get().id() + "#" + i, take, List.of(m.result().copyWithCount(m.result().getCount() * n)), m.extra(), n, m.ether() * n, m.time(), EssenceList.EMPTY, 0));
            if (f.job() != null) return f;
            last = f;
        }
        return last;
    }

    @Override
    protected double[] mouth() {
        return new double[]{-11, 38, 5, 11, 58, 27};
    }
}
