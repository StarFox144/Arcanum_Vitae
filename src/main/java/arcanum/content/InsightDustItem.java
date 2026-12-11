package arcanum.content;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Пыль прозрения: ПКМ по котлу превращает его в Тигель (раздел 9.1 плана). */
public class InsightDustItem extends Item {
    public InsightDustItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        int water;
        if (state.is(Blocks.CAULDRON)) {
            water = 0;
        } else if (state.is(Blocks.WATER_CAULDRON)) {
            int lvl = state.getValue(LayeredCauldronBlock.LEVEL);
            water = lvl >= 3 ? CrucibleBlockEntity.MAX_WATER : lvl * CrucibleBlockEntity.MAX_WATER / 3;
        } else {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel server) {
            level.setBlockAndUpdate(pos, Reg.CRUCIBLE.get().defaultBlockState()
                    .setValue(CrucibleBlock.LEVEL, CrucibleBlockEntity.levelFor(water)));
            if (level.getBlockEntity(pos) instanceof CrucibleBlockEntity be) {
                Player player = context.getPlayer();
                be.init(water, player == null ? null : player.getUUID());
            }
            server.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 30, 0.3, 0.3, 0.3, 0.5);
            level.playSound(null, pos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 1f, 1.1f);
            context.getItemInHand().shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
