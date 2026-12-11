package arcanum.logistics;

import arcanum.core.Reg;
import arcanum.logistics.logic.DistillMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Фильтр-колонна (12.2): ставится над дистиллятором и снижает отходы с 5 % до 1 %. Забитая ({@code clogged})
 * не фильтрует; ПКМ пустой рукой — вычистить Шлак Скверны.
 */
public class FilterColumnBlock extends BaseEntityBlock {
    public static final MapCodec<FilterColumnBlock> CODEC = simpleCodec(FilterColumnBlock::new);
    public static final BooleanProperty CLOGGED = BooleanProperty.create("clogged");

    public FilterColumnBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CLOGGED, false));
    }

    /** Форма из модели (веха «Арт»): стеклянная колонна в латунной оправе. */
    private static final VoxelShape SHAPE = box(2, 0, 2, 14, 16, 14);

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CLOGGED);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FilterColumnBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof FilterColumnBlockEntity filter)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        int slag = filter.clean();
        if (slag > 0) {
            Block.popResource(level, pos.above(), new ItemStack(Reg.CORRUPTION_SLAG.get(), slag));
            player.displayClientMessage(Component.translatable("message.arcanum.filter_cleaned", slag), true);
        } else {
            player.displayClientMessage(Component.translatable("message.arcanum.filter_state",
                    Math.round(filter.fill()), Math.round(DistillMath.FILTER_CAPACITY)), true);
        }
        return InteractionResult.CONSUME;
    }
}
