package arcanum.garden;

import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.garden.logic.GardenMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Эссенцвет (п. 4.143): четыре стадии, шесть форм; какой он эссенции и сорта, помнит блок-сущность. Правила — в {@link Garden}. */
public class EssenceFlowerBlock extends BushBlock implements EntityBlock, BonemealableBlock {
    public static final MapCodec<EssenceFlowerBlock> CODEC = simpleCodec(EssenceFlowerBlock::new);
    public static final IntegerProperty AGE = BlockStateProperties.AGE_3, FORM = IntegerProperty.create("form", 0, 5);
    private static final VoxelShape[] SHAPES = {box(5, 0, 5, 11, 5, 11), box(3, 0, 3, 13, 9, 13), box(3, 0, 3, 13, 13, 13), box(2, 0, 2, 14, 15, 14)};

    public EssenceFlowerBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(AGE, 0).setValue(FORM, 0));
    }

    @Override
    protected MapCodec<? extends BushBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AGE, FORM);
    }

    /** Росток с формой цветка этой эссенции. */
    public static BlockState shaped(Level level, ResourceLocation essence) {
        return Reg.ESSENCE_FLOWER.get().defaultBlockState().setValue(FORM, GardenMath.form(Essences.tree(level.registryAccess()), essence.toString()));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        ResourceLocation essence = ctx.getItemInHand().get(Reg.ESSENCE_COMPONENT.get());
        BlockState s = essence == null ? defaultBlockState() : shaped(ctx.getLevel(), essence);
        return s.canSurvive(ctx.getLevel(), ctx.getClickedPos()) ? s : null;
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(Garden.SOIL);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[state.getValue(AGE)];
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EssenceFlowerBlockEntity(pos, state);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Garden.tick(level, pos, state, random);
    }

    // ---------- Руки и кисть ----------

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Items.BRUSH)) return Garden.ripe(state) && !stack.is(Items.BONE_MEAL) ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION : ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) Garden.brush(server, pos, state, sp, hand, stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!Garden.ripe(state)) return InteractionResult.PASS;
        if (level instanceof ServerLevel server) Garden.harvest(server, pos, state, player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Сломанный куст отдаёт семя своего сорта, раскрывшийся — ещё и кристаллы. Росток, что не успел прижиться, — только семя. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> out = new ArrayList<>();
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof EssenceFlowerBlockEntity be) {
            out.add(Garden.seed(be.essence(), be.quality()));
            if (Garden.ripe(state)) out.add(Garden.crystals(be, params.getLevel().random));
        }
        return out;
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return level.getBlockEntity(pos) instanceof EssenceFlowerBlockEntity be ? Garden.seed(be.essence(), be.quality()) : ItemStack.EMPTY;
    }

    // ---------- Костная мука и печать Роста: стадия за тот же эфир ----------

    @Override
    public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {
        return state.getValue(AGE) < GardenMath.RIPE;
    }

    @Override
    public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
        return random.nextFloat() < 0.35f;
    }

    @Override
    public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
        Garden.grow(level, pos, state, GreenhouseSunBlockEntity.covers(level, pos));
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!Garden.ripe(state) || random.nextInt(5) != 0 || !(level.getBlockEntity(pos) instanceof EssenceFlowerBlockEntity be)) return;
        level.addParticle(arcanum.core.Fx.mote(Essences.color(level.registryAccess(), be.essence()), 0.45f + 0.1f * be.quality()), pos.getX() + 0.2 + random.nextDouble() * 0.6, pos.getY() + 0.7 + random.nextDouble() * 0.3,
                pos.getZ() + 0.2 + random.nextDouble() * 0.6, (random.nextDouble() - 0.5) * 0.01, 0.012, (random.nextDouble() - 0.5) * 0.01);
    }
}
