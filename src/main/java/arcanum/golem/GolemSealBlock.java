package arcanum.golem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;

/**
 * Печать-метка (16.4): тонкая пластина на любой стороне блока. Отправка, приём и запрос работают с контейнером,
 * к которому приклеены; зона — с местом, где стоит. Цвет (ПКМ красителем) — канал. Настройка — «Посохом голема».
 */
public class GolemSealBlock extends BaseEntityBlock {
    public static final MapCodec<GolemSealBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.xmap(GolemSealBlock::kindById, k -> k.id).fieldOf("kind").forGetter(b -> b.kind),
            propertiesCodec()).apply(i, GolemSealBlock::new));
    /** Сторона, куда смотрит лицо печати; приклеена она к блоку с обратной стороны. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final IntegerProperty COLOR = IntegerProperty.create("color", 0, 15);
    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Map.of(
            Direction.UP, Block.box(2, 0, 2, 14, 1, 14),
            Direction.DOWN, Block.box(2, 15, 2, 14, 16, 14),
            Direction.NORTH, Block.box(2, 2, 15, 14, 14, 16),
            Direction.SOUTH, Block.box(2, 2, 0, 14, 14, 1),
            Direction.EAST, Block.box(0, 2, 2, 1, 14, 14),
            Direction.WEST, Block.box(15, 2, 2, 16, 14, 14)));

    public final SealKind kind;

    public GolemSealBlock(SealKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(COLOR, 0));
    }

    private static SealKind kindById(String id) {
        for (SealKind k : SealKind.values()) if (k.id.equals(id)) return k;
        return SealKind.SEND;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, COLOR);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return net.minecraft.world.phys.shapes.Shapes.empty();
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState().setValue(FACING, context.getClickedFace());
        return state.canSurvive(context.getLevel(), context.getClickedPos()) ? state : null;
    }

    /** Блок, к которому приклеена печать. */
    public static BlockPos attached(BlockPos pos, BlockState state) {
        return pos.relative(state.getValue(FACING).getOpposite());
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockState on = level.getBlockState(attached(pos, state));
        return !on.isAir() && !(on.getBlock() instanceof GolemSealBlock);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (dir == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, dir, neighbor, level, pos, neighborPos);
    }

    /** Контейнер под печатью (со стороны, на которой она висит), или null. */
    @Nullable
    public static IItemHandler container(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof GolemSealBlock)) return null;
        return level.getCapability(Capabilities.ItemHandler.BLOCK, attached(pos, state), state.getValue(FACING));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GolemSealBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player && level.getBlockEntity(pos) instanceof GolemSealBlockEntity be) {
            be.setOwner(player.getUUID());
        }
    }

    // ---------- Индекс каналов: блок-сущности при onPlace ещё нет, поэтому новая печать пишется с хозяином NOBODY,
    // а setOwner переносит её к игроку. ----------

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!(level instanceof ServerLevel server)) return;
        if (old.is(this) && old.getValue(COLOR).equals(state.getValue(COLOR))) return;
        SealIndex.get(server).add(owner(level, pos), state.getValue(COLOR), kind, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (level instanceof ServerLevel server && !(next.is(this) && next.getValue(COLOR).equals(state.getValue(COLOR)))) {
            SealIndex.get(server).remove(owner(level, pos), state.getValue(COLOR), kind, pos);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    private static java.util.UUID owner(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof GolemSealBlockEntity be ? be.owner() : SealIndex.NOBODY;
    }

    /** Краситель меняет канал (цвет) печати. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(stack.getItem() instanceof DyeItem dye)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        int color = dye.getDyeColor().getId();
        if (state.getValue(COLOR) == color) return ItemInteractionResult.CONSUME;
        if (!level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof GolemSealBlockEntity be && !be.mayEdit(player)) return ItemInteractionResult.FAIL;
            level.setBlockAndUpdate(pos, state.setValue(COLOR, color));
            stack.consume(1, player);
            level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1f, 1f);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
}
