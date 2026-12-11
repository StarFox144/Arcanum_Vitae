package arcanum.staff;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Огонёк печати «Фонарь» (раздел 8.3): светящаяся сущность на 10 минут (× сила). Свет даёт невидимый
 * ванильный блок minecraft:light уровня 15 в той же клетке — он ставится только в воздух и убирается,
 * когда огонёк гаснет. Если клетку за это время заняли, огонёк ничего не трогает.
 */
public class WispLight extends Entity {
    public static final int LIFETIME = 12000;

    private int lifetime = LIFETIME;
    private boolean placedLight;

    public WispLight(EntityType<? extends WispLight> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        setNoGravity(true);
    }

    public static WispLight create(Level level, double x, double y, double z, float power) {
        WispLight wisp = new WispLight(Reg.WISP.get(), level);
        wisp.moveTo(x, y, z, 0f, 0f);
        wisp.lifetime = Math.round(LIFETIME * power);
        return wisp;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            // п. 4.61: вокруг огонька кружат две тёплые искорки
            if (tickCount % 2 == 0) {
                for (int i = 0; i < 2; i++) {
                    double a = tickCount * 0.21 + i * Math.PI;
                    level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.SPARK_FX.get(), 0x70000000 | 0xFFE6A0),
                            true, getX() + Math.cos(a) * 0.45, getY() + 0.2 + Math.sin(a * 0.7) * 0.15, getZ() + Math.sin(a) * 0.45, 0, 0.01, 0);
                }
            }
            return;
        }
        if (tickCount == 1 || tickCount % 100 == 0) ensureLight();
        if (tickCount >= lifetime) discard();
    }

    private void ensureLight() {
        BlockPos pos = blockPosition();
        BlockState state = level().getBlockState(pos);
        if (state.isAir()) {
            level().setBlock(pos, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15), 3);
            placedLight = true;
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && placedLight && reason.shouldDestroy()) {
            BlockPos pos = blockPosition();
            if (level().getBlockState(pos).is(Blocks.LIGHT)) level().removeBlock(pos, false);
        }
        super.remove(reason);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        lifetime = tag.getInt("lifetime");
        tickCount = tag.getInt("age");
        placedLight = tag.getBoolean("placed_light");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("lifetime", lifetime);
        tag.putInt("age", tickCount);
        tag.putBoolean("placed_light", placedLight);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }
}
