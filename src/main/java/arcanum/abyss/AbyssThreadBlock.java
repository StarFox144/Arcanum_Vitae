package arcanum.abyss;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Нить домой (п. 4.145): золотая нить у входа и рядом с поверженным хозяином. Взяться за неё — вернуться к колодцу. */
public class AbyssThreadBlock extends AbyssMarkBlock {
    private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 16, 11);

    public AbyssThreadBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer p) {
            level.playSound(null, pos, Reg.sfx("abyss.thread"), SoundSource.BLOCKS, 1f, 1f);
            Abyss.leave(p);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
