package arcanum.decor;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.jetbrains.annotations.Nullable;

/** Мебель с движущимися частями (п. 4.128): их рисует DecorRenderer, неподвижную основу — модель блока. */
public abstract class MovingBlock extends BaseEntityBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    protected MovingBlock(Properties p) {
        super(p);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DecorBlockEntity(pos, state);
    }

    /** Зажечь и погасить щелчком. */
    static InteractionResult toggle(BlockState state, Level level, BlockPos pos, Player player) {
        if (!player.mayBuild()) return InteractionResult.PASS;
        if (!level.isClientSide) {
            boolean lit = !state.getValue(LIT);
            level.setBlock(pos, state.setValue(LIT, lit), Block.UPDATE_ALL);
            level.playSound(null, pos, lit ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.CANDLE_EXTINGUISH, SoundSource.BLOCKS, 0.6f, lit ? 1.13f : 1f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Парящие свечи: от одной до четырёх в блоке, опора не нужна. */
    public static class FloatingCandles extends MovingBlock {
        public static final MapCodec<FloatingCandles> CODEC = simpleCodec(FloatingCandles::new);
        public static final IntegerProperty CANDLES = BlockStateProperties.CANDLES;
        private static final VoxelShape SHAPE = box(3, 2, 3, 13, 14, 13);

        public FloatingCandles(Properties p) {
            super(p);
            registerDefaultState(stateDefinition.any().setValue(CANDLES, 1).setValue(LIT, true));
        }

        public static int light(BlockState s) {
            return s.getValue(LIT) ? 6 + 2 * s.getValue(CANDLES) : 0;
        }

        @Override
        protected MapCodec<FloatingCandles> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(CANDLES, LIT);
        }

        @Override
        protected boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
            return !ctx.isSecondaryUseActive() && ctx.getItemInHand().is(asItem()) && state.getValue(CANDLES) < 4 || super.canBeReplaced(state, ctx);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            BlockState s = ctx.getLevel().getBlockState(ctx.getClickedPos());
            return s.is(this) ? s.cycle(CANDLES) : defaultBlockState();
        }

        /** Свечами по свечам — добавить ещё одну, а не погасить. */
        @Override
        protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            return stack.is(asItem()) ? net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
                    : net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            return toggle(state, level, pos, player);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Override
        protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return net.minecraft.world.phys.shapes.Shapes.empty();
        }
    }

    /** Свечи можно оставить прямо в воздухе перед собой. */
    public static class FloatingItem extends DecorItem {
        public FloatingItem(Block block, Properties p) {
            super(block, p);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.pick(player.blockInteractionRange(), 1f, false).getType() != HitResult.Type.MISS) return InteractionResultHolder.pass(stack);
            Vec3 at = player.getEyePosition().add(player.getLookAngle().scale(2.6));
            BlockPos pos = BlockPos.containing(at);
            InteractionResult r = useOn(new UseOnContext(player, hand, new BlockHitResult(at, player.getDirection().getOpposite(), pos, true)));
            return new InteractionResultHolder<>(r, player.getItemInHand(hand));
        }
    }

    /** Армиллярная сфера: кольца идут по кругу, солнце и луна стоят, как на небе; компаратор — час суток. */
    public static class ArmillarySphere extends MovingBlock {
        public static final MapCodec<ArmillarySphere> CODEC = simpleCodec(ArmillarySphere::new);
        private static final VoxelShape SHAPE = box(3, 0, 3, 13, 15, 13);

        public ArmillarySphere(Properties p) {
            super(p);
        }

        @Override
        protected MapCodec<ArmillarySphere> codec() {
            return CODEC;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        /** Щелчок раскручивает кольца (п. 4.139): просто красиво, солнце и луна остаются на своих местах. */
        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!level.isClientSide) {
                level.blockEvent(pos, this, 1, 0);
                level.playSound(null, pos, arcanum.core.Reg.sfx("block.mirror.turn"), SoundSource.BLOCKS, 0.5f, 0.95f + level.random.nextFloat() * 0.1f);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        /** 0 — рассвет, 7–8 — закат, 15 — перед рассветом. */
        public static int hour(long dayTime) {
            return (int) (Math.floorMod(dayTime, 24000L) * 16 / 24000);
        }

        @Override
        protected boolean hasAnalogOutputSignal(BlockState state) {
            return true;
        }

        @Override
        protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
            return hour(level.getDayTime());
        }

        @Nullable
        @Override
        public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
                Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
            // компаратор сам о времени не узнаёт: раз в час суток (1500 тактов) — напомнить
            return level.isClientSide ? null : (l, pos, s, be) -> {
                if (l.getDayTime() % 1500 == 0) l.updateNeighbourForOutputSignal(pos, s.getBlock());
            };
        }
    }

    /** Эфирная люстра: латунная чаша на цепи, под ней плывёт кольцо кристаллов. */
    public static class Chandelier extends MovingBlock {
        public static final MapCodec<Chandelier> CODEC = simpleCodec(Chandelier::new);
        private static final VoxelShape SHAPE = box(2, 1, 2, 14, 16, 14);

        public Chandelier(Properties p) {
            super(p);
            registerDefaultState(stateDefinition.any().setValue(LIT, true));
        }

        @Override
        protected MapCodec<Chandelier> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(LIT);
        }

        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return Block.canSupportCenter(level, pos.above(), Direction.DOWN);
        }

        @Override
        protected BlockState updateShape(BlockState s, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos from) {
            return dir == Direction.UP && !canSurvive(s, level, pos) ? Blocks.AIR.defaultBlockState() : s;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            return toggle(state, level, pos, player);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }
    }
}
