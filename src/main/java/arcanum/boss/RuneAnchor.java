package arcanum.boss;

import arcanum.boss.logic.BossMath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Кристалл-якорь (19.1, фаза 2): пока хоть один цел, Страж Порога неуязвим. Разбивается тремя ударами игрока
 * (рукой, оружием, стрелой); всё остальное ему не страшно.
 */
public class RuneAnchor extends Entity {
    private int hits = BossMath.ANCHOR_HITS;

    public RuneAnchor(EntityType<? extends RuneAnchor> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved() || !(source.getEntity() instanceof Player)) return false;
        hits--;
        ServerLevel level = (ServerLevel) level();
        level.sendParticles(arcanum.core.Fx.spark(0xB0E8FF, 1.2f), getX(), getY() + 0.8, getZ(), 12, 0.3, 0.4, 0.3, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.HOSTILE, 1.2f, 0.8f);
        if (hits <= 0) {
            arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.SHATTER, position().add(0, 0.4, 0), Vec3.ZERO, 0x9A6CE0, 1f);
            level.playSound(null, blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 1.5f, 0.6f);
            discard();
        }
        return true;
    }

    public int hits() {
        return hits;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && random.nextInt(4) == 0) {
            level().addParticle(arcanum.core.Reg.ESSENCE_PARTICLE.get(), getX() + (random.nextDouble() - 0.5), getY() + 0.4 + random.nextDouble(),
                    getZ() + (random.nextDouble() - 0.5), 0, 0.02, 0);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        hits = tag.contains("Hits") ? tag.getInt("Hits") : BossMath.ANCHOR_HITS;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Hits", hits);
    }
}
