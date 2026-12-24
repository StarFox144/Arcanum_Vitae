package arcanum.golem;

import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Пустая оболочка голема (16.1): ставится из материала тела. ПКМ ядром — вставить ядро (пустой рукой — вынуть),
 * ПКМ Пылью прозрения по оболочке с ядром — голем оживает на этом месте, и оно становится его «домом».
 */
public class GolemShellBlock extends Block {
    public static final MapCodec<GolemShellBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.xmap(GolemMaterial::byId, m -> m.id).fieldOf("material").forGetter(b -> b.material),
            propertiesCodec()).apply(i, GolemShellBlock::new));
    /** 0 — ядра нет, иначе номер ядра в {@link GolemCore} + 1. */
    public static final IntegerProperty CORE = IntegerProperty.create("core", 0, GolemCore.values().length);
    private static final VoxelShape SHAPE = Block.box(2, 0, 3, 14, 16, 13);

    public final GolemMaterial material;

    public GolemShellBlock(GolemMaterial material, Properties properties) {
        super(properties);
        this.material = material;
        registerDefaultState(stateDefinition.any().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH).setValue(CORE, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HorizontalDirectionalBlock.FACING, CORE);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Nullable
    public static GolemCore core(BlockState state) {
        int c = state.getValue(CORE);
        return c == 0 ? null : GolemCore.values()[c - 1];
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof GolemCoreItem item) {
            if (core(state) != null) {
                if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.arcanum.golem_has_core"), true);
                return ItemInteractionResult.CONSUME;
            }
            if (!level.isClientSide) {
                level.setBlockAndUpdate(pos, state.setValue(CORE, item.core.ordinal() + 1));
                stack.consume(1, player);
                level.playSound(null, pos, SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.BLOCKS, 0.8f, 1.2f);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.is(Reg.INSIGHT_DUST.get())) {
            if (level instanceof ServerLevel server) {
                if (awaken(server, pos, state, player)) stack.consume(1, player);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        GolemCore core = core(state);
        if (core == null) return InteractionResult.PASS;
        if (!level.isClientSide) {
            level.setBlockAndUpdate(pos, state.setValue(CORE, 0));
            ItemStack item = new ItemStack(Reg.GOLEM_CORES.get(core).get());
            if (!player.addItem(item)) player.drop(item, false);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /**
     * Оживить: нужна оболочка с ядром и свободное место в лимите golem.maxPerPlayer. Оболочка исчезает, голем встаёт
     * на её место лицом туда же, куда смотрела оболочка.
     */
    public static boolean awaken(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player) {
        if (!(state.getBlock() instanceof GolemShellBlock shell)) return false;
        GolemCore core = core(state);
        if (core == null) {
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.golem_no_core"), true);
            return false;
        }
        GolemIndex index = GolemIndex.get(level.getServer());
        if (player != null && !index.canOwnMore(player.getUUID())) {
            player.displayClientMessage(Component.translatable("message.arcanum.golem_limit",
                    arcanum.core.Config.GOLEM_MAX_PER_PLAYER.get()), true);
            return false;
        }
        GolemEntity golem = Reg.GOLEM.get().create(level);
        if (golem == null) return false;
        float yaw = state.getValue(HorizontalDirectionalBlock.FACING).toYRot();
        golem.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, yaw, 0f);
        golem.setYHeadRot(yaw);
        golem.setYBodyRot(yaw);
        golem.setup(shell.material, core, player == null ? null : player.getUUID(), pos);
        level.removeBlock(pos, false);
        level.addFreshEntity(golem);
        golem.wake();
        if (player != null) index.add(player.getUUID(), golem.getUUID());
        arcanum.core.Milestones.award(player, "golem");
        arcanum.core.Milestones.step(player, "all_golems", core.id);
        level.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 40, 0.4, 0.6, 0.4, 0.6);
        level.playSound(null, pos, arcanum.core.Reg.sfx("entity.golem.activate"), SoundSource.BLOCKS, 1f, 0.8f);
        return true;
    }
}
