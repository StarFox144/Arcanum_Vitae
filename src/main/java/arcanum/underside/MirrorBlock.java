package arcanum.underside;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Призма «Зеркального зала» (18.4): диагональное зеркало на постаменте. {@link #SLASH} — «/» (с запада на восток
 * луч уходит на север), иначе «\». ПКМ поворачивает. Неразрушима, как кладка вокруг.
 */
public class MirrorBlock extends Block {
    public static final MapCodec<MirrorBlock> CODEC = simpleCodec(MirrorBlock::new);
    public static final BooleanProperty SLASH = BooleanProperty.create("slash");
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 14, 14);

    public MirrorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SLASH, true));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SLASH);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide) {
            level.setBlock(pos, state.cycle(SLASH), 3);
            level.playSound(null, pos, arcanum.core.Reg.sfx("block.mirror.turn"), SoundSource.BLOCKS, 1f, state.getValue(SLASH) ? 0.8f : 1.2f);
            if (player instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, Labyrinths.PUZZLES_RESEARCH);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
