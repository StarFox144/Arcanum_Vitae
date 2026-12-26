package arcanum.client;

import arcanum.essence.Essences;
import arcanum.garden.EssenceFlowerBlockEntity;
import arcanum.garden.Garden;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/** Магический сад на клиенте (п. 4.143): цвет лепестков, полёт пыльцы, пылинки под светочем. */
public final class GardenFx {
    private GardenFx() {}

    /** Цвет эссенции для лепестков (0) и для их светлых кончиков (1). */
    static int shade(int rgb, int tint) {
        int c = Garden.readable(rgb);
        if (tint == 0) return c;
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return (r + (255 - r) * 11 / 20) << 16 | (g + (255 - g) * 11 / 20) << 8 | b + (255 - b) * 11 / 20;
    }

    static int tint(@Nullable BlockAndTintGetter level, @Nullable BlockPos pos, int tint) {
        Level world = net.minecraft.client.Minecraft.getInstance().level;
        if (tint < 0 || tint > 1 || level == null || pos == null || world == null || !(level.getBlockEntity(pos) instanceof EssenceFlowerBlockEntity be)) return 0xFFFFFF;
        return shade(Essences.color(world.registryAccess(), be.essence()), tint);
    }

    /** Пыльца летит дугой от цветка к грядке: россыпь огоньков, каждый чуть своей дорогой, и кольцо там, где взойдёт росток. */
    static void pollen(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        for (int i = 0; i < 18; i++) {
            double k = r.nextDouble() * 0.85, w = r.nextGaussian() * 0.12;
            Vec3 p = at.add(dir.scale(k)).add(side.scale(w)).add(0, 1.6 * k * (1 - k) + r.nextGaussian() * 0.05, 0);
            Vec3 v = dir.scale(0.022).add(0, 0.05 * (0.6 - k), 0);
            MagicLight.glow(level, i % 4 == 0 ? 0xFFFFFF : shade(c, 0), p.x, p.y, p.z, v.x, v.y, v.z, 0.5f + 0.3f * r.nextFloat());
        }
        Vec3 bed = at.add(dir);
        for (int i = 0; i < 10; i++) {
            double a = Mth.TWO_PI * i / 10;
            MagicLight.glow(level, shade(c, i % 2), bed.x + 0.34 * Math.cos(a), bed.y + 0.05, bed.z + 0.34 * Math.sin(a), -0.012 * Math.cos(a), 0.02, -0.012 * Math.sin(a), 0.6f);
        }
    }

    /** Под горящим светочем в воздухе плывут золотые пылинки. */
    public static void sun(Level world, BlockPos pos) {
        RandomSource r = world.random;
        if (!(world instanceof ClientLevel level) || r.nextInt(6) != 0) return;
        MagicLight.glow(level, r.nextInt(3) == 0 ? 0xFFF6D0 : 0xFFD36A, pos.getX() + 0.5 + (r.nextDouble() - 0.5) * 3, pos.getY() + 0.4 + (r.nextDouble() - 0.7) * 2, pos.getZ() + 0.5 + (r.nextDouble() - 0.5) * 3, 0, -0.006, 0, 0.5f);
    }
}
