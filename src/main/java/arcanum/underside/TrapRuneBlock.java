package arcanum.underside;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.AABB;

/**
 * Руна-ловушка в полу лабиринта: когда на неё встаёт игрок, тлеет секунду и бьёт всех рядом (5 урона магией,
 * замедление на 3 сек). Потом 3 сек гаснет и снова взводится. Неразрушима, как кладка вокруг.
 */
public class TrapRuneBlock extends Block {
    public static final MapCodec<TrapRuneBlock> CODEC = simpleCodec(TrapRuneBlock::new);
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final int FUSE = 20;
    public static final int REARM = 60;
    public static final float DAMAGE = 5f;

    public TrapRuneBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    /** Пока у руны запланирован тик (тлеет или остывает), она не взводится. */
    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!(level instanceof ServerLevel server) || state.getValue(LIT)) return;
        if (!(entity instanceof Player p) || p.isSpectator() || p.getAbilities().invulnerable) return;
        if (server.getBlockTicks().hasScheduledTick(pos, this)) return;
        level.setBlock(pos, state.setValue(LIT, true), 3);
        level.playSound(null, pos, arcanum.core.Reg.sfx("block.trap_rune.trigger"), SoundSource.BLOCKS, 0.6f, 0.6f);
        level.scheduleTick(pos, this, FUSE);
    }

    /** Тлеющая руна вспыхивает и гаснет; следующий тик — конец остывания (ничего не делает). */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) return;
        burst(level, pos);
        level.setBlock(pos, state.setValue(LIT, false), 3);
        level.scheduleTick(pos, this, REARM);
    }

    public static void burst(ServerLevel level, BlockPos pos) {
        AABB area = new AABB(pos.above()).inflate(1.5, 1.0, 1.5);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, area)) {
            if (e instanceof Player p && (p.isSpectator() || p.getAbilities().invulnerable)) continue;
            e.hurt(level.damageSources().magic(), DAMAGE);
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
        }
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 30, 0.6, 0.2, 0.6, 0.02);
        level.playSound(null, pos, SoundEvents.SOUL_ESCAPE.value(), SoundSource.BLOCKS, 1f, 0.7f);
    }
}
