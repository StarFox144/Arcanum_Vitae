package arcanum.world.places;

import arcanum.core.Fx;
import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Пюпитр безумца (п. 4.140) посреди зала Склепа. На нём лежит гримуар, в котором спит Безумный маг: пыль прозрения будит его.
 * После победы пюпитр пуст; книга с пером снова становится гримуаром. Не ломается.
 */
public class MadLecternBlock extends BaseEntityBlock {
    public static final MapCodec<MadLecternBlock> CODEC = simpleCodec(MadLecternBlock::new);
    public static final BooleanProperty BOOK = BooleanProperty.create("book");
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 15, 14);

    public MadLecternBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BOOK, true).setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BOOK, FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        boolean book = state.getValue(BOOK);
        if (book ? !stack.is(Reg.INSIGHT_DUST.get()) : !stack.is(Items.WRITABLE_BOOK)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof MadLecternBlockEntity be) {
            if (book) {
                if (level.getDifficulty() == Difficulty.PEACEFUL) {
                    player.displayClientMessage(Component.translatable("message.arcanum.lectern.peaceful"), true);
                    return ItemInteractionResult.CONSUME;
                }
                if (be.wake(server) != null) stack.consume(1, player);
            } else if (be.bind(server)) {
                stack.consume(1, player);
                player.displayClientMessage(Component.translatable("message.arcanum.lectern.bound"), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof MadLecternBlockEntity be) {
            if (be.mageAlive(server)) return InteractionResult.PASS;
            player.displayClientMessage(Component.translatable(state.getValue(BOOK) ? "message.arcanum.lectern.asleep" : "message.arcanum.lectern.empty"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(BOOK)) return;
        double x = pos.getX() + 0.2 + random.nextDouble() * 0.6, z = pos.getZ() + 0.2 + random.nextDouble() * 0.6;
        level.addParticle(Fx.mote(arcanum.boss.MadMage.VIOLET, 0.6f), x, pos.getY() + 1.15, z, 0, 0.012 + random.nextDouble() * 0.015, 0);
        if (random.nextInt(30) == 0) level.playLocalSound(pos, Reg.sfx("block.mad_lectern.whisper"), SoundSource.BLOCKS, 0.7f, 0.9f + random.nextFloat() * 0.15f, false);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MadLecternBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || state.getValue(BOOK) ? null : createTickerHelper(type, Reg.MAD_LECTERN_BE.get(), MadLecternBlockEntity::serverTick);
    }
}
