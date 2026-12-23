package arcanum.hive;

import arcanum.boss.logic.HiveMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Счёт дымаря (п. 4.125): сколько ещё дымить или остывать; на клиенте — сами клубы. */
public class HiveCenserBlockEntity extends BlockEntity {
    private int left;

    public HiveCenserBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.HIVE_CENSER_BE.get(), pos, state);
    }

    void start(int ticks) {
        left = ticks;
        setChanged();
    }

    public int left() {
        return left;
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, HiveCenserBlockEntity be) {
        boolean smoking = state.getValue(HiveCenserBlock.PHASE) == HiveCenserBlock.Phase.SMOKING;
        if (smoking && be.left % 40 == 0) level.playSound(null, pos, Reg.sfx("block.hive_censer.smoke"), SoundSource.BLOCKS, 0.9f, 1f);
        if (--be.left > 0) return;
        if (smoking) be.start(HiveMath.ASH_TICKS);
        level.setBlockAndUpdate(pos, state.setValue(HiveCenserBlock.PHASE, smoking ? HiveCenserBlock.Phase.ASH : HiveCenserBlock.Phase.READY));
    }

    /** Густые медленные клубы: столб из горшка расходится кругом того же радиуса, в котором дым действует. */
    static void clientTick(Level level, BlockPos pos, BlockState state, HiveCenserBlockEntity be) {
        RandomSource r = level.random;
        double x = pos.getX() + 0.5, y = pos.getY() + 0.9, z = pos.getZ() + 0.5;
        if (state.getValue(HiveCenserBlock.PHASE) != HiveCenserBlock.Phase.SMOKING) {
            if (r.nextInt(14) == 0) level.addParticle(Fx.puff(0xB8AFA2, 0.35f), x, y, z, 0, 0.03, 0);
            return;
        }
        level.addParticle(Fx.puff(r.nextInt(3) == 0 ? 0xF2E6CC : 0xD9D0C2, 0.9f), x, y, z, (r.nextDouble() - 0.5) * 0.05, 0.09, (r.nextDouble() - 0.5) * 0.05);
        for (int i = 0; i < 2; i++) {
            double a = r.nextDouble() * Math.PI * 2, d = Math.sqrt(r.nextDouble()) * HiveMath.SMOKE_RADIUS;
            level.addParticle(Fx.puff(r.nextInt(4) == 0 ? 0xF2E6CC : 0xCFC6B8, 1.3f), x + Math.cos(a) * d, pos.getY() + 0.2 + r.nextDouble() * 2.6, z + Math.sin(a) * d,
                    -Math.sin(a) * 0.012, 0.012, Math.cos(a) * 0.012);
        }
        if (r.nextInt(3) == 0) level.addParticle(Fx.mote(0xFFB04A, 0.6f), x, y, z, (r.nextDouble() - 0.5) * 0.08, 0.1, (r.nextDouble() - 0.5) * 0.08);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Left", left);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        left = tag.getInt("Left");
    }
}
