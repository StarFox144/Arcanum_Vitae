package arcanum.ward;

import arcanum.core.Reg;
import arcanum.ward.logic.WardMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Тотем-поглотитель (раздел 15). ПКМ пустой рукой — запас и время до разрыва. Свойство {@code full}
 * меняет модель: полный тотем видно издалека.
 */
public class AbsorberTotemBlock extends BaseEntityBlock {
    public static final MapCodec<AbsorberTotemBlock> CODEC = simpleCodec(AbsorberTotemBlock::new);
    public static final BooleanProperty FULL = BooleanProperty.create("full");
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    public AbsorberTotemBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FULL, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FULL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FULL, WardMath.full(AbsorberTotemItem.absorbed(ctx.getItemInHand())));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AbsorberTotemBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Reg.ABSORBER_TOTEM_BE.get(), AbsorberTotemBlockEntity::serverTick);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof AbsorberTotemBlockEntity totem)) return InteractionResult.PASS;
        if (!level.isClientSide) player.displayClientMessage(describe(totem.stored(), totem.ticksToBurst()), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** «Скверна 120 / 500» или «Полон: лопнет через 4:10». */
    public static Component describe(float stored, int ticksToBurst) {
        if (ticksToBurst >= 0) {
            int s = ticksToBurst / 20;
            return Component.translatable("tooltip.arcanum.totem.full", String.format("%d:%02d", s / 60, s % 60));
        }
        return Component.translatable("tooltip.arcanum.totem.stored", String.format("%.0f", stored),
                String.format("%.0f", WardMath.TOTEM_CAPACITY));
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(FULL) || random.nextInt(2) != 0) return;
        level.addParticle(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.5,
                pos.getY() + 1.05, pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.5, 0, 0.05, 0);
    }
}
