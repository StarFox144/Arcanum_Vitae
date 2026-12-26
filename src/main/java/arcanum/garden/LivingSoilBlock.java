package arcanum.garden;

import arcanum.aura.ChunkAura;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.TriState;

/**
 * Живая почва (п. 4.143): в неё сажают кристалл первичной эссенции, и он прорастает цветком. Обычные посевы на ней растут
 * вдвое быстрее, вода им не нужна, — пока в чанке есть лишний эфир.
 */
public class LivingSoilBlock extends Block {
    public static final MapCodec<LivingSoilBlock> CODEC = simpleCodec(LivingSoilBlock::new);
    /** Эфир за лишний такт роста обычного растения. */
    private static final float HURRY = 0.3f;

    public LivingSoilBlock(Properties p) {
        super(p);
    }

    @Override
    protected MapCodec<? extends LivingSoilBlock> codec() {
        return CODEC;
    }

    @Override
    public TriState canSustainPlant(BlockState state, BlockGetter level, BlockPos pos, Direction facing, BlockState plant) {
        Block b = plant.getBlock();
        return facing == Direction.UP && (b instanceof BushBlock && !(b instanceof WaterlilyBlock) || b instanceof SugarCaneBlock) ? TriState.TRUE : TriState.DEFAULT;
    }

    @Override
    public boolean isFertile(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    /** Подгоняет то, что растёт сверху; у эссенцвета свой счёт. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos up = pos.above();
        BlockState plant = level.getBlockState(up);
        if (plant.isAir() || plant.getBlock() instanceof EssenceFlowerBlock || !plant.isRandomlyTicking() || !(plant.getBlock() instanceof BushBlock || plant.getBlock() instanceof SugarCaneBlock)) return;
        if (ChunkAura.get(level, pos).ether() < HURRY + Garden.RESERVE) return;
        plant.randomTick(level, up, random);
        if (level.getBlockState(up) != plant) ChunkAura.drain(level, pos, HURRY);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        ResourceLocation essence = stack.is(Reg.ESSENCE_CRYSTAL.get()) ? EssenceCrystalItem.essenceOf(stack) : null;
        if (essence == null || hit.getDirection() != Direction.UP) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        BlockPos up = pos.above();
        if (!level.getBlockState(up).isAir()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel server) {
            if (Essences.tree(level.registryAccess()).tier(essence.toString()) != 1) {
                player.displayClientMessage(Component.translatable("message.arcanum.garden.composite", Essences.name(essence)).withStyle(ChatFormatting.GRAY), true);
                return ItemInteractionResult.CONSUME;
            }
            Garden.plant(level, up, essence, 1);
            Garden.pollen(server, up, essence, 8);
            level.playSound(null, up, Reg.sfx("block.essence_flower.sprout"), SoundSource.BLOCKS, 0.9f, 0.95f + level.random.nextFloat() * 0.15f);
            stack.consume(1, player);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
}
