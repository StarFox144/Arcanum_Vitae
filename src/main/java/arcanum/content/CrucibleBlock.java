package arcanum.content;

import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/** Тигель (раздел 9 плана): котёл, превращённый Пылью прозрения. */
public class CrucibleBlock extends BaseEntityBlock {
    public static final MapCodec<CrucibleBlock> CODEC = simpleCodec(CrucibleBlock::new);
    /** Видимый уровень воды: 0 — пусто, 3 — полный. */
    public static final IntegerProperty LEVEL = IntegerProperty.create("level", 0, 3);
    public static final BooleanProperty BOILING = BooleanProperty.create("boiling");

    private static final VoxelShape SHAPE = Shapes.join(Shapes.block(), Shapes.or(
            box(0, 0, 4, 16, 3, 12), box(4, 0, 0, 12, 3, 16), box(2, 0, 2, 14, 3, 14), box(2, 4, 2, 14, 16, 14)),
            BooleanOp.ONLY_FIRST);

    public CrucibleBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LEVEL, 0).setValue(BOILING, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEVEL, BOILING);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.block();
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CrucibleBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Reg.CRUCIBLE_BE.get(), CrucibleBlockEntity::serverTick);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof CrucibleBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (be.brew() != null) return drawBrew(stack, be, level, pos, player, hand);
        if (stack.is(Items.WATER_BUCKET)) {
            if (be.water() >= CrucibleBlockEntity.MAX_WATER) return ItemInteractionResult.CONSUME;
            if (!level.isClientSide) {
                be.addWater(CrucibleBlockEntity.MAX_WATER);
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.BUCKET)));
                level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1f, 1f);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.is(Items.POTION) && stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS) != null
                && stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS).is(net.minecraft.world.item.alchemy.Potions.WATER)) {
            if (be.water() >= CrucibleBlockEntity.MAX_WATER) return ItemInteractionResult.CONSUME;
            if (!level.isClientSide) {
                be.addWater(CrucibleBlockEntity.MAX_WATER / 3 + 1);
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                level.playSound(null, pos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 1f, 1f);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    /** Настой (п. 4.126): склянкой — эликсир, метательной колбой — колба; всё прочее подождёт, пока Тигель не опустеет. */
    private static ItemInteractionResult drawBrew(ItemStack stack, CrucibleBlockEntity be, Level level, BlockPos pos, Player player, InteractionHand hand) {
        boolean bottle = stack.is(Items.GLASS_BOTTLE), flask = stack.is(arcanum.core.Reg.THROWING_FLASK.get());
        if (!bottle && !flask) {
            if (stack.is(Items.WATER_BUCKET) || stack.is(Items.POTION)) {
                if (!level.isClientSide) player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.arcanum.brew_busy"), true);
                return ItemInteractionResult.CONSUME;
            }
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            arcanum.brew.Brew b = be.draw();
            ItemStack full = new ItemStack(bottle ? arcanum.core.Reg.ELIXIRS.get(b).get() : arcanum.core.Reg.FLASKS.get(b).get());
            player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, full));
            level.playSound(null, pos, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 1f, bottle ? 1f : 0.85f);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Shift + ПКМ пустой рукой — слить раствор: все эссенции превращаются в Скверну ×0.5 (раздел 9.5). */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (!(level.getBlockEntity(pos) instanceof CrucibleBlockEntity be) || be.total() == 0 && be.brew() == null) return InteractionResult.PASS;
        if (!level.isClientSide) be.dump(player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(BOILING)) return;
        double surface = pos.getY() + 0.375 + state.getValue(LEVEL) * 0.1875;
        for (int i = 0; i < 2; i++) {
            level.addParticle(ParticleTypes.BUBBLE_POP, pos.getX() + 0.25 + random.nextDouble() * 0.5, surface,
                    pos.getZ() + 0.25 + random.nextDouble() * 0.5, 0, 0.02, 0);
        }
        if (random.nextInt(12) == 0) {
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, arcanum.core.Reg.sfx("block.crucible.bubble"),
                    SoundSource.BLOCKS, 0.25f, 0.9f + random.nextFloat() * 0.3f, false);
        }
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(Items.CAULDRON);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof CrucibleBlockEntity be) {
            be.spillOnBreak();
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
