package arcanum.hive;

import arcanum.boss.logic.HiveMath;
import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Дымарь (п. 4.125): глиняный горшок с тлеющими травами. Коснитесь рукой — и десять секунд он дымит: в дыму стражи улья
 * засыпают, а восковой покров Королевы плавится. Потом угли долго разгораются заново.
 */
public class HiveCenserBlock extends BaseEntityBlock {
    public static final MapCodec<HiveCenserBlock> CODEC = simpleCodec(HiveCenserBlock::new);
    public static final EnumProperty<Phase> PHASE = EnumProperty.create("phase", Phase.class);
    private static final VoxelShape SHAPE = Shapes.or(Block.box(3, 0, 3, 13, 3, 13), Block.box(2, 3, 2, 14, 13, 14));

    public enum Phase implements StringRepresentable {
        READY, SMOKING, ASH;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public HiveCenserBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PHASE, Phase.READY));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PHASE);
    }

    /** Стоит ли точка в дыму горящего дымаря (клубы поднимаются над ним на четыре блока). */
    public static boolean smoky(ServerLevel level, Vec3 at) {
        int r = (int) Math.ceil(HiveMath.SMOKE_RADIUS);
        BlockPos c = BlockPos.containing(at);
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -4, -r), c.offset(r, 1, r))) {
            BlockState s = level.getBlockState(p);
            if (s.is(Reg.HIVE_CENSER.get()) && s.getValue(PHASE) == Phase.SMOKING
                    && Math.hypot(p.getX() + 0.5 - at.x, p.getZ() + 0.5 - at.z) <= HiveMath.SMOKE_RADIUS) return true;
        }
        return false;
    }

    /** Раздуть угли; {@code false}, если дымарь уже дымит или остывает. */
    public static boolean light(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!s.is(Reg.HIVE_CENSER.get()) || s.getValue(PHASE) != Phase.READY || !(level.getBlockEntity(pos) instanceof HiveCenserBlockEntity be)) return false;
        level.setBlockAndUpdate(pos, s.setValue(PHASE, Phase.SMOKING));
        be.start(HiveMath.SMOKE_TICKS);
        level.playSound(null, pos, Reg.sfx("block.hive_censer.light"), SoundSource.BLOCKS, 1.4f, 0.95f + level.random.nextFloat() * 0.1f);
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (state.getValue(PHASE) == Phase.SMOKING) return InteractionResult.PASS;
        if (level instanceof ServerLevel server && !light(server, pos)) player.displayClientMessage(Component.translatable("message.arcanum.censer_ash"), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(PHASE) == Phase.READY && random.nextInt(3) == 0)
            level.addParticle(arcanum.core.Fx.mote(0xFF9A3C, 0.5f), pos.getX() + 0.35 + random.nextDouble() * 0.3, pos.getY() + 0.85, pos.getZ() + 0.35 + random.nextDouble() * 0.3, 0, 0.02, 0);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HiveCenserBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (state.getValue(PHASE) == Phase.READY) return null;
        return createTickerHelper(type, Reg.HIVE_CENSER_BE.get(), level.isClientSide ? HiveCenserBlockEntity::clientTick : HiveCenserBlockEntity::serverTick);
    }
}
