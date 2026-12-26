package arcanum.client;

import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineKind;
import arcanum.machine.logic.MachineMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Крошка, искры, дым и звуки больших машин (п. 4.132). */
public final class MachineFx {
    private MachineFx() {}

    private static void sound(ClientLevel level, Vec3 p, String name, float volume, float pitch) {
        level.playLocalSound(p.x, p.y, p.z, Reg.sfx(name), SoundSource.BLOCKS, volume, pitch, false);
    }

    private static ItemStack raw(MachineBlockEntity be) {
        for (int i = 0; i < be.input().getSlots(); i++) if (!be.input().getStackInSlot(i).isEmpty()) return be.input().getStackInSlot(i);
        return ItemStack.EMPTY;
    }

    public static void tick(MachineBlockEntity be) {
        if (!(be.getLevel() instanceof ClientLevel level) || Minecraft.getInstance().player == null) return;
        if (Minecraft.getInstance().player.distanceToSqr(Vec3.atCenterOf(be.getBlockPos())) > 40 * 40) return;
        RandomSource r = level.random;
        float born = be.bornAge(0);
        if (born <= MachineMath.ASSEMBLE) {
            merge(level, be, (int) born + arcanum.machine.logic.BuildPlan.MERGE, r);
            if (born >= 0) assemble(level, be, (int) born, r);
            return;
        }
        long beat = level.getGameTime() + Math.floorMod(be.getBlockPos().asLong(), 40);
        if (be.power < 0.05f) return;
        switch (be.kind()) {
            case MILLSTONES -> mill(level, be, r, beat);
            case FURNACE -> furnace(level, be, r, beat);
            case ASSEMBLY -> stand(level, be, r, beat);
            case CALLER -> well(level, be, r, beat);
            case REAPER -> reap(level, be, r, beat);
        }
        if (be.helped() && r.nextInt(5) == 0) { // помощница капля за каплей уходит в машину
            Vec3 p = be.point(-20, 14.5, -4), to = be.point(0, be.kind() == MachineKind.FURNACE ? 24 : 32, 14).subtract(p).scale(0.05);
            MagicLight.glow(level, arcanum.essence.Essences.color(level.registryAccess(), be.helper()), p.x, p.y, p.z, to.x, to.y + 0.02, to.z, 0.8f);
        }
    }

    /** Постройка складывается (п. 4.136): где блок сорвался с места, сыплется его крошка и вспыхивают искры. */
    private static void merge(ClientLevel level, MachineBlockEntity be, int age, RandomSource r) {
        boolean any = false;
        for (int y = 0; y < be.kind().height; y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            var s = be.husk(arcanum.machine.logic.BuildPlan.index(x, y, z));
            if (s == null) continue;
            any = true;
            if ((int) arcanum.machine.logic.BuildPlan.start(x, y, z) != age) continue;
            Vec3 c = be.point(x * 16, y * 16 + 8, z * 16);
            for (int i = 0; i < 7; i++) level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, s), c.x + r.nextGaussian() * 0.3, c.y + r.nextGaussian() * 0.3, c.z + r.nextGaussian() * 0.3, 0, 0.04, 0);
            for (int i = 0; i < 2; i++) MagicLight.glow(level, i == 0 ? 0xFFFFFF : be.kind().color, c.x + r.nextGaussian() * 0.35, c.y + r.nextGaussian() * 0.3, c.z + r.nextGaussian() * 0.35, 0, 0.035, 0, 0.8f);
            if ((x + z & 1) == 0) sound(level, c, "block.gate.stone", 0.35f, 0.95f + 0.09f * y + r.nextFloat() * 0.08f);
        }
        if (any && age == arcanum.machine.logic.BuildPlan.MERGE) sound(level, be.point(0, 16, 16), "block.machine.raise", 1.1f, be.kind() == MachineKind.FURNACE ? 0.9f : 1f);
    }

    /** Части встают одна за другой: пыль по кругу и стук. */
    private static void assemble(ClientLevel level, MachineBlockEntity be, int age, RandomSource r) {
        if (age % 6 != 3) return;
        double y = 3 + be.kind().height * 14.0 * age / MachineMath.ASSEMBLE, a0 = r.nextDouble() * Mth.TWO_PI;
        for (int i = 0; i < 9; i++) {
            double a = a0 + i * Mth.TWO_PI / 9;
            Vec3 p = be.point(21 * Math.sin(a), y, 16 + 21 * Math.cos(a));
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, (be.kind() == MachineKind.FURNACE ? Blocks.BRICKS : be.kind() == MachineKind.ASSEMBLY ? Blocks.DARK_OAK_PLANKS : Blocks.ANDESITE).defaultBlockState()), p.x, p.y, p.z, 0, 0.05, 0);
            if (i % 3 == 0) MagicLight.glow(level, be.kind().color, p.x, p.y, p.z, 0, 0.03, 0, 0.9f);
        }
        sound(level, be.point(0, y, 16), "block.gate.stone", 0.5f, 0.85f + 0.008f * age + r.nextFloat() * 0.06f);
    }

    private static void mill(ClientLevel level, MachineBlockEntity be, RandomSource r, long beat) {
        ItemStack raw = raw(be);
        float a = MachineRenderer.turn(be, 0);
        if (be.working() && !raw.isEmpty() && r.nextInt(2) == 0) { // крошка летит из-под катков
            double s = r.nextBoolean() ? 1 : -1, b = a + 0.45 * 1;
            Vec3 p = be.point(-s * 11 * Math.cos(b), 12.2, 16 - s * 11 * Math.sin(b));
            level.addParticle(new ItemParticleOption(ParticleTypes.ITEM, raw.copyWithCount(1)), p.x, p.y, p.z, r.nextGaussian() * 0.025, 0.07 + r.nextDouble() * 0.05, r.nextGaussian() * 0.025);
        }
        if (r.nextInt(9) == 0) {
            double b = r.nextDouble() * Mth.TWO_PI;
            Vec3 p = be.point(15 * Math.cos(b), 13, 16 + 15 * Math.sin(b));
            MagicLight.glow(level, be.kind().color, p.x, p.y, p.z, 0, 0.012, 0, 0.65f);
        }
        if (beat % 24 == 0) sound(level, be.point(0, 16, 16), "block.mill.roll", 0.42f * Math.min(1, be.power * 1.4f), (be.helped() ? 1.12f : 0.94f) + r.nextFloat() * 0.05f);
    }

    private static void furnace(ClientLevel level, MachineBlockEntity be, RandomSource r, long beat) {
        if (r.nextInt(3) == 0) { // искры из устья
            Vec3 p = be.point(r.nextGaussian() * 3.6, 9 + r.nextDouble() * 5, -2), v = be.point(0, 0, -1).subtract(be.point(0, 0, 0)).scale(0.12 + r.nextDouble() * 0.25);
            MagicLight.glow(level, r.nextInt(3) == 0 ? 0xFFD48A : 0xFF8A3C, p.x, p.y, p.z, v.x + r.nextGaussian() * 0.004, 0.018 + r.nextDouble() * 0.02, v.z + r.nextGaussian() * 0.004, 0.75f);
        }
        if (beat % 4 == 0) { // дымок выбивается из-под колпака во все стороны, с искрой
            double a = r.nextDouble() * Mth.TWO_PI;
            Vec3 p = be.point(7 * Math.cos(a), 55, 16 + 7 * Math.sin(a)), v = be.point(Math.cos(a), 0, Math.sin(a)).subtract(be.point(0, 0, 0)).scale(0.35);
            level.addParticle(Fx.puff(DeviceFx.mix(0x8A7A8C, 0xC9B6B0, r.nextFloat()), 0.7f), p.x, p.y, p.z, v.x, 0.035, v.z);
            if (r.nextInt(3) == 0) MagicLight.glow(level, 0xFF9A4A, p.x, p.y, p.z, r.nextGaussian() * 0.008, 0.06, r.nextGaussian() * 0.008, 0.7f);
        }
        if (beat % 40 == 0) sound(level, be.point(0, 14, 2), "block.furnace.roar", 0.5f * Math.min(1, be.power * 1.4f), 0.95f + r.nextFloat() * 0.08f);
        boolean now = Mth.sin(be.angle * 0.17f) > 0.6f, was = Mth.sin(be.lastAngle * 0.17f) > 0.6f;
        if (now && !was) sound(level, be.point(19, 6, -3), "block.furnace.bellows", 0.3f, 0.95f + r.nextFloat() * 0.1f);
    }

    /** Стан: искорки стежков в середине стола, стрекот катушки. */
    private static void stand(ClientLevel level, MachineBlockEntity be, RandomSource r, long beat) {
        float k = be.done(0);
        if (be.working() && k > arcanum.machine.logic.ArmMath.GATHER && r.nextInt(3) == 0) {
            double a = r.nextDouble() * Mth.TWO_PI, s = 1.5 + r.nextDouble() * 3;
            Vec3 p = be.point(s * Math.cos(a), 18.5 + r.nextDouble() * 3, 16 + s * Math.sin(a));
            MagicLight.glow(level, r.nextInt(3) == 0 ? 0xFFFFFF : be.kind().color, p.x, p.y, p.z, r.nextGaussian() * 0.006, 0.015 + r.nextDouble() * 0.015, r.nextGaussian() * 0.006, 0.42f);
        }
        if (beat % 14 == 0) sound(level, be.point(0, 24, 18), "block.stand.work", 0.32f * Math.min(1, be.power * 1.4f), (be.helped() ? 1.12f : 0.95f) + r.nextFloat() * 0.08f);
    }

    /** Рудный зов: огоньки поднимаются из колодца, у глыбы сыплется порода. */
    private static void well(ClientLevel level, MachineBlockEntity be, RandomSource r, long beat) {
        if (r.nextInt(3) == 0) {
            double a = r.nextDouble() * Mth.TWO_PI, s = 3 + r.nextDouble() * 6;
            Vec3 p = be.point(s * Math.cos(a), 6, 16 + s * Math.sin(a)), v = be.point(0, 30, 16).subtract(p).scale(0.03);
            MagicLight.glow(level, r.nextInt(4) == 0 ? 0xFFFFFF : be.kind().color, p.x, p.y, p.z, v.x, v.y, v.z, 0.5f);
        }
        float k = be.done(0);
        if (be instanceof arcanum.machine.OreCallerBlockEntity c && c.ore() != null && be.working() && k > arcanum.machine.logic.RigMath.RISE && r.nextInt(3) == 0) {
            Vec3 p = be.point(r.nextGaussian() * 3, -5 + 22 * arcanum.machine.logic.RigMath.rise(k), 16 + r.nextGaussian() * 3);
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, c.ore()), p.x, p.y, p.z, 0, -0.02, 0);
        }
        if (beat % 32 == 0) sound(level, be.point(0, 16, 16), "block.caller.hum", 0.4f * Math.min(1, be.power * 1.4f), (be.helped() ? 1.12f : 0.96f) + r.nextFloat() * 0.05f);
    }

    /** Жнец: пыльца над бутоном, свет за летящим серпом, срезанные листья в миг среза. */
    private static void reap(ClientLevel level, MachineBlockEntity be, RandomSource r, long beat) {
        int c = be.kind().color;
        if (r.nextInt(5) == 0) {
            double a = r.nextDouble() * Mth.TWO_PI, s = 3 + r.nextDouble() * 5;
            Vec3 p = be.point(s * Math.cos(a), 38 + r.nextDouble() * 5, 16 + s * Math.sin(a));
            MagicLight.glow(level, r.nextInt(4) == 0 ? 0xFFFFFF : c, p.x, p.y, p.z, r.nextGaussian() * 0.004, 0.012, r.nextGaussian() * 0.004, 0.45f);
        }
        if (be instanceof arcanum.machine.ReaperBlockEntity g && g.working() && g.target() != null) {
            float k = g.done(0), step = 1f / arcanum.machine.logic.ReaperMath.REAP_TICKS;
            float[] at = MachineRenderer.sickle(g, g.turn(), be.getLevel().getGameTime(), 0);
            Vec3 p = be.point(at[0], at[1], at[2]);
            if (r.nextInt(2) == 0) MagicLight.glow(level, g.sowing() ? 0xFFE6A0 : c, p.x + r.nextGaussian() * 0.08, p.y + r.nextGaussian() * 0.08, p.z + r.nextGaussian() * 0.08, 0, -0.004, 0, 0.5f);
            boolean cutting = k > arcanum.machine.logic.ReaperMath.THERE && k < arcanum.machine.logic.ReaperMath.CUT;
            var plant = level.getBlockState(g.target());
            if (cutting && !g.sowing() && !plant.isAir()) for (int i = 0; i < 2; i++)
                level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, plant), p.x, p.y, p.z, r.nextGaussian() * 0.06, 0.07, r.nextGaussian() * 0.06);
            if (k >= arcanum.machine.logic.ReaperMath.THERE && k - step < arcanum.machine.logic.ReaperMath.THERE) sound(level, p, g.sowing() ? "block.reaper.sow" : "block.reaper.cut", 0.45f, 0.93f + r.nextFloat() * 0.14f);
        }
        if (beat % 48 == 0) sound(level, be.point(0, 34, 16), "block.reaper.hum", 0.3f * Math.min(1, be.power * 1.4f), 0.96f + r.nextFloat() * 0.06f);
    }

    /** Порция готова. */
    public static void done(MachineBlockEntity be) {
        if (!(be.getLevel() instanceof ClientLevel level)) return;
        RandomSource r = level.random;
        if (be.kind() == MachineKind.MILLSTONES) {
            for (int i = 0; i < 7; i++) {
                Vec3 p = be.point(r.nextGaussian() * 2, 12, -4), v = be.point(0, 0, -1).subtract(be.point(0, 0, 0)).scale(0.7 + r.nextDouble() * 0.5);
                MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : be.kind().color, p.x, p.y, p.z, v.x + r.nextGaussian() * 0.01, 0.03, v.z + r.nextGaussian() * 0.01, 0.7f);
            }
            sound(level, be.point(0, 12, -4), "block.mill.done", 0.4f, 0.95f + r.nextFloat() * 0.1f);
        } else if (be.kind() == MachineKind.REAPER) { // урожай перелетел в лоток
            for (int i = 0; i < 8; i++) {
                Vec3 p = be.point(r.nextGaussian() * 3, 11 + r.nextDouble() * 3, -4 + r.nextGaussian() * 2);
                MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : be.kind().color, p.x, p.y, p.z, r.nextGaussian() * 0.01, 0.03, r.nextGaussian() * 0.01, 0.6f);
            }
        } else if (be.kind() == MachineKind.CALLER) {
            for (int i = 0; i < 10; i++) {
                double a = Mth.TWO_PI * i / 10;
                Vec3 p = be.point(4 * Math.cos(a), 19, 16 + 4 * Math.sin(a)), v = be.point(Math.cos(a), 0, Math.sin(a)).subtract(be.point(0, 0, 0)).scale(0.9);
                MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : be.kind().color, p.x, p.y, p.z, v.x, 0.015, v.z, 0.7f);
            }
            sound(level, be.point(0, 16, 14), "block.caller.done", 0.5f, 0.93f + r.nextFloat() * 0.12f);
        } else if (be.kind() == MachineKind.ASSEMBLY) {
            for (int i = 0; i < 10; i++) {
                double a = Mth.TWO_PI * i / 10;
                Vec3 p = be.point(2 * Math.cos(a), 20, 16 + 2 * Math.sin(a)), v = be.point(Math.cos(a), 0, Math.sin(a)).subtract(be.point(0, 0, 0)).scale(0.7);
                MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : be.kind().color, p.x, p.y, p.z, v.x, 0.02, v.z, 0.75f);
            }
            sound(level, be.point(0, 20, 12), "block.stand.done", 0.45f, 0.95f + r.nextFloat() * 0.1f);
        } else {
            for (int i = 0; i < 12; i++) {
                Vec3 p = be.point(r.nextGaussian() * 3, 12 + r.nextDouble() * 4, -3), v = be.point(0, 0, -1).subtract(be.point(0, 0, 0)).scale(0.5 + r.nextDouble() * 0.8);
                level.addParticle(Fx.spark(i % 3 == 0 ? 0xFFE6B0 : 0xFF9A4A, 0.7f), p.x, p.y, p.z, v.x + r.nextGaussian() * 0.03, 0.08 + r.nextDouble() * 0.08, v.z + r.nextGaussian() * 0.03);
            }
            sound(level, be.point(0, 12, -2), "block.furnace.done", 0.5f, 0.95f + r.nextFloat() * 0.08f);
        }
    }
}
