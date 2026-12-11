package arcanum.logistics;

import arcanum.content.EssenceCrystalItem;
import arcanum.essence.Essences;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Фильтрующая трубка (12.2): тянет и пропускает только одну эссенцию. ПКМ кристаллом эссенции — задать фильтр
 * (кристалл не тратится), Shift + ПКМ пустой рукой — снять. Без фильтра работает как обычная трубка.
 */
public class FilterTubeBlock extends TubeBlock {
    public static final MapCodec<FilterTubeBlock> CODEC = simpleCodec(FilterTubeBlock::new);

    public FilterTubeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!(stack.getItem() instanceof EssenceCrystalItem)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        ResourceLocation essence = EssenceCrystalItem.essenceOf(stack);
        if (essence == null || !(level.getBlockEntity(pos) instanceof TubeBlockEntity tube)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide) {
            tube.setFilter(essence);
            player.displayClientMessage(Component.translatable("message.arcanum.tube_filter", Essences.name(essence)), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof TubeBlockEntity tube)) return InteractionResult.PASS;
        if (!level.isClientSide) {
            if (player.isShiftKeyDown()) tube.setFilter(null);
            ResourceLocation f = tube.filter();
            player.displayClientMessage(f == null ? Component.translatable("message.arcanum.tube_filter_none")
                    : Component.translatable("message.arcanum.tube_filter", Essences.name(f)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
