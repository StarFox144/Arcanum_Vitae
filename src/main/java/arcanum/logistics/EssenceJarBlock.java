package arcanum.logistics;

import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.logistics.logic.JarMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Банка эссенции (12.2). ПКМ пустой рукой — показать содержимое, Shift + ПКМ — наклеить ярлык по текущей
 * эссенции или снять его. Свойство {@code fill} (0–8) выбирает высоту жидкости в модели.
 */
public class EssenceJarBlock extends BaseEntityBlock {
    public static final MapCodec<EssenceJarBlock> CODEC = simpleCodec(EssenceJarBlock::new);
    public static final IntegerProperty FILL = IntegerProperty.create("fill", 0, JarMath.FILL_STEPS);
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 14, 13);

    public EssenceJarBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FILL, 0));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FILL);
    }

    /** Банка из инвентаря сразу показывает свой уровень. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        JarData d = ctx.getItemInHand().get(Reg.JAR_DATA.get());
        return defaultBlockState().setValue(FILL, d == null ? 0 : JarMath.fillStep(d.amount()));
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
        return new EssenceJarBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof EssenceJarBlockEntity jar)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player.isShiftKeyDown()) {
            var label = jar.toggleLabel();
            player.displayClientMessage(label == null ? Component.translatable("message.arcanum.jar_unlabeled")
                    : Component.translatable("message.arcanum.jar_labeled", Essences.name(label)), true);
        } else {
            player.displayClientMessage(describe(jar.data()), true);
        }
        return InteractionResult.CONSUME;
    }

    /** «Пламя 120/250 · ярлык» или «пусто». */
    public static Component describe(JarData d) {
        Component what = d.isEmpty() ? Component.translatable("tooltip.arcanum.jar.empty")
                : Component.translatable("tooltip.arcanum.jar.contents", Essences.name(d.essence().get()), d.amount(), JarMath.CAPACITY);
        if (d.label().isEmpty()) return what;
        return Component.translatable("tooltip.arcanum.jar.labeled", what, Essences.name(d.label().get()));
    }
}
