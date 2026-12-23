package arcanum.client;

import arcanum.core.Reg;
import arcanum.gate.GateBlockEntity;
import arcanum.gate.logic.GateMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Искры и звуки Врат (п. 4.124): пыль и стук вставших камней, свет, стекающийся к проёму, и дымка у завесы. */
public final class GateFx {
    private GateFx() {}

    /** Точка арки (px от середины порога, z — назад) в мире. */
    private static Vec3 at(BlockPos pos, float yRot, double x, double y, double z) {
        double a = -yRot * Mth.DEG_TO_RAD, c = Math.cos(a), s = Math.sin(a);
        return new Vec3(pos.getX() + 0.5 + (x * c + z * s) / 16, pos.getY() + y / 16, pos.getZ() + 0.5 + (z * c - x * s) / 16);
    }

    public static void tick(Level l, BlockPos pos, GateBlockEntity be) {
        if (!(l instanceof ClientLevel level) || Minecraft.getInstance().player == null) return;
        if (Minecraft.getInstance().player.distanceToSqr(Vec3.atCenterOf(pos)) > 64 * 64) return;
        RandomSource rnd = level.random;
        float yRot = switch (be.facing()) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
        float born = be.bornAge(0);
        if (born <= GateMath.ASSEMBLE) {
            for (int i = 0; i < GateRenderer.STONES; i++) {
                int land = (int) Math.ceil(GateMath.ASSEMBLE * (0.72f * i / GateRenderer.STONES + 0.28f));
                if ((int) born == land) land(level, pos, yRot, i, be.color(), rnd);
            }
            return;
        }
        if (!be.whole()) return;
        int age = (int) be.phaseAge(0);
        switch (be.phase()) {
            case IDLE -> {
                if (be.ether() > 1 && rnd.nextInt(40) == 0) {
                    Vec3 p = at(pos, yRot, rnd.nextGaussian() * 3, 72 + rnd.nextGaussian() * 3, rnd.nextBoolean() ? -9.5 : 9.5);
                    MagicLight.glow(level, be.color(), p.x, p.y, p.z, 0, 0.008, 0, 0.6f);
                }
            }
            case OPENING -> {
                for (int i = 0; i < 3; i++) { // свет стекается к середине
                    double a = rnd.nextDouble() * Math.PI * 2, r = 20 + rnd.nextDouble() * 14;
                    Vec3 p = at(pos, yRot, r * Math.cos(a), 33.5 + r * Math.sin(a), rnd.nextGaussian() * 5), v = at(pos, yRot, 0, 33.5, 0).subtract(p).scale(0.075);
                    MagicLight.glow(level, be.targetColor(), p.x, p.y, p.z, v.x, v.y, v.z, 0.9f);
                }
            }
            case OPEN -> {
                if (age == 1) for (int i = 0; i < 40; i++) {
                    double a = i * Math.PI / 20;
                    Vec3 mid = at(pos, yRot, 0, 33.5, 0), v = at(pos, yRot, Math.cos(a) * 2.6, 33.5 + Math.sin(a) * 2.6, rnd.nextGaussian() * 0.8).subtract(mid);
                    MagicLight.glow(level, be.targetColor(), mid.x, mid.y, mid.z, v.x, v.y, v.z, 1.1f);
                }
                if (rnd.nextInt(2) == 0) { // дымка сочится по обе стороны
                    double x = (rnd.nextDouble() * 2 - 1) * 21, y = 5 + rnd.nextDouble() * 50;
                    double out = rnd.nextBoolean() ? 1 : -1;
                    if (GateMath.inside(x, y, 2)) {
                        Vec3 p = at(pos, yRot, x, y, out * 2), v = at(pos, yRot, x, y, out * 2.35).subtract(p);
                        MagicLight.glow(level, rnd.nextInt(4) == 0 ? 0xFFFFFF : be.targetColor(), p.x, p.y, p.z, v.x, 0.004, v.z, 0.75f);
                    }
                }
                if (age % 38 == 4) level.playLocalSound(pos.above(2), Reg.sfx("block.gate.hum"), SoundSource.BLOCKS, 0.7f, 0.96f + rnd.nextFloat() * 0.08f, false);
            }
            case CLOSING -> {
                Vec3 p = at(pos, yRot, rnd.nextGaussian() * 6, 33.5 + rnd.nextGaussian() * 8, 0);
                MagicLight.glow(level, be.targetColor(), p.x, p.y, p.z, 0, -0.02, 0, 0.8f);
            }
        }
    }

    /** Камень встал на место: стук, крошка, искра. */
    private static void land(ClientLevel level, BlockPos pos, float yRot, int i, int color, RandomSource rnd) {
        double x, y;
        if (i < 3) {
            x = i == 0 ? 0 : i == 1 ? -16 : 16;
            y = 2;
        } else if (i < 13) {
            x = (i - 3) % 2 == 0 ? -32 : 32;
            y = new double[]{3, 10, 18, 26, 35}[(i - 3) / 2];
        } else {
            double a = Math.toRadians(10 + 20 * new int[]{8, 0, 7, 1, 6, 2, 5, 3, 4}[i - 13]);
            x = 31 * Math.cos(a);
            y = 40 + 31 * Math.sin(a);
        }
        for (int k = 0; k < 5; k++) {
            Vec3 p = at(pos, yRot, x + rnd.nextGaussian() * 4, y - 3, rnd.nextBoolean() ? -8 : 8);
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.CALCITE.defaultBlockState()), p.x, p.y, p.z, 0, 0.02, 0);
            if (k < 3) MagicLight.glow(level, color, p.x, p.y, p.z, rnd.nextGaussian() * 0.01, 0.02, rnd.nextGaussian() * 0.01, 0.7f);
        }
        Vec3 p = at(pos, yRot, x, y, 0);
        level.playLocalSound(p.x, p.y, p.z, Reg.sfx("block.gate.stone"), SoundSource.BLOCKS, i == 21 ? 1f : 0.55f, i == 21 ? 0.8f : 1.15f - 0.012f * i + rnd.nextFloat() * 0.1f, false);
    }
}
