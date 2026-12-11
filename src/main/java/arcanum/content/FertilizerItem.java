package arcanum.content;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Алхимическое удобрение: действует как три порции костной муки разом. */
public class FertilizerItem extends Item {
    private static final int STRENGTH = 3;

    public FertilizerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        boolean any = false;
        for (int i = 0; i < STRENGTH; i++) {
            // Отдельный стак костной муки, чтобы каждое применение не тратило само удобрение.
            ItemStack meal = new ItemStack(Items.BONE_MEAL);
            if (!BoneMealItem.applyBonemeal(meal, level, pos, context.getPlayer())) break;
            any = true;
        }
        if (!any) return InteractionResult.PASS;
        if (!level.isClientSide) {
            level.levelEvent(1505, pos, 15);
            context.getItemInHand().shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
