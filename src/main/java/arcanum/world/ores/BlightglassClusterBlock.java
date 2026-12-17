package arcanum.world.ores;

import arcanum.warp.Warp;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Друза скверностекла (п. 4.108): прорастает в Пустоши Скверны (см. {@link arcanum.aura.Breach#growBlightglass}),
 * курится порчей; кто разбивает её голыми руками или обычной киркой, с шансом 1/4 ловит временное Помутнение.
 */
public class BlightglassClusterBlock extends AmethystClusterBlock {
    public static final float WARP_CHANCE = 0.25f;

    public BlightglassClusterBlock(Properties properties) {
        super(9f, 3f, properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(6) != 0) return;
        level.addParticle(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), pos.getX() + 0.3 + random.nextDouble() * 0.4,
                pos.getY() + 0.3 + random.nextDouble() * 0.4, pos.getZ() + 0.3 + random.nextDouble() * 0.4, 0, 0.02, 0);
    }

    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity be, ItemStack tool) {
        super.playerDestroy(level, player, pos, state, be, tool);
        if (player instanceof ServerPlayer sp && !player.isCreative()) taint(sp, tool, level.random.nextFloat());
    }

    /** Помутнение за разбитую друзу: roll ниже {@link #WARP_CHANCE} и без Шёлкового касания — +1 временного. */
    public static boolean taint(ServerPlayer player, ItemStack tool, float roll) {
        var silk = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        if (EnchantmentHelper.getItemEnchantmentLevel(silk, tool) > 0 || roll >= WARP_CHANCE) return false;
        Warp.add(player, Warp.Layer.TEMPORARY, 1);
        return true;
    }
}
