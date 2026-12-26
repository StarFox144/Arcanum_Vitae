package arcanum.client;

import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import arcanum.ArcanumMod;
import arcanum.angling.logic.FishMath.Fish;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Дивная рыба объёмом (п. 4.146): рисунок сбоку надут, как подушка, — чем дальше от края, тем толще; плавники остаются
 * тонкими. Тело изгибается волной от головы к хвосту. Нос смотрит на +Z, верх — +Y.
 */
final class FishArt {
    private FishArt() {}

    private static final int W = 48, H = 24, CELL = 2, NX = W / CELL, NY = H / CELL;

    /** Разобранный рисунок: полутолщина в узлах сетки, непустые клетки, где хвост и нос. */
    private record Body(float[][] half, boolean[][] full, float tail, float nose, float mid) {}

    private static final Map<Fish, Body> BODIES = new EnumMap<>(Fish.class);

    static ResourceLocation texture(Fish f) {
        return ArcanumMod.rl("textures/entity/fish/" + f.id + ".png");
    }

    static void forget() {
        BODIES.clear();
    }

    private static Body read(Fish f) {
        boolean[][] solid = new boolean[W][H];
        try (InputStream in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(texture(f)).open(); NativeImage im = NativeImage.read(in)) {
            for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) solid[x][y] = (im.getPixelRGBA(x, y) >>> 24) > 100;
        } catch (java.io.IOException e) {
            ArcanumMod.LOG.warn("Нет рисунка рыбы {}", f.id, e);
        }
        int x0 = W, x1 = 0, y0 = H, y1 = 0;
        for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) if (solid[x][y]) {
            x0 = Math.min(x0, x);
            x1 = Math.max(x1, x + 1);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y + 1);
        }
        float[][] half = new float[NX + 1][NY + 1];
        for (int i = 0; i <= NX; i++) for (int j = 0; j <= NY; j++) {
            float px = i * CELL, py = j * CELL, near = 100;
            for (int x = -1; x <= W; x++) for (int y = -1; y <= H; y++) {
                if (x >= 0 && y >= 0 && x < W && y < H && solid[x][y]) continue;
                float dx = Math.max(0, Math.abs(x + 0.5f - px) - 0.5f), dy = Math.max(0, Math.abs(y + 0.5f - py) - 0.5f);
                near = Math.min(near, dx * dx + dy * dy);
            }
            float k = Math.min(1, Mth.sqrt(near) / 6.5f);
            half[i][j] = 0.12f + 3.5f * k * k * (3 - 2 * k);
        }
        boolean[][] full = new boolean[NX][NY];
        for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) if (solid[x][y]) full[x / CELL][y / CELL] = true;
        return new Body(half, full, x0, Math.max(x1, x0 + 1), (y0 + y1) / 2f);
    }

    /**
     * Рыба длиной len блоков, середина — в начале координат. phase — фаза волны, power — размах (0…1), turn — изгиб в сторону
     * поворота (−1…1).
     */
    static void draw(PoseStack pose, MultiBufferSource buffers, Fish f, float len, float phase, float power, float turn, int light) {
        Body b = BODIES.computeIfAbsent(f, FishArt::read);
        VertexConsumer to = buffers.getBuffer(RenderType.entityCutoutNoCull(texture(f)));
        PoseStack.Pose last = pose.last();
        float long_ = b.nose - b.tail, s = len / long_;
        // сдвиг вбок зависит только от места вдоль тела — посчитать по столбцам один раз
        float[] shift = new float[NX + 1];
        for (int i = 0; i <= NX; i++) {
            float u = Mth.clamp((b.nose - i * CELL) / long_, 0, 1);
            shift[i] = Mth.sin(u * 4.2f - phase) * power * (0.015f + 0.13f * u * Mth.sqrt(u)) * len + turn * u * u * 0.3f * len;
        }
        for (int side = -1; side <= 1; side += 2)
            for (int i = 0; i < NX; i++) for (int j = 0; j < NY; j++) {
                if (!b.full[i][j]) continue;
                node(to, last, b, shift, i, j, side, s, light);
                node(to, last, b, shift, i + 1, j, side, s, light);
                node(to, last, b, shift, i + 1, j + 1, side, s, light);
                node(to, last, b, shift, i, j + 1, side, s, light);
            }
    }

    private static void node(VertexConsumer to, PoseStack.Pose last, Body b, float[] shift, int i, int j, int side, float s, int light) {
        float px = i * CELL, py = j * CELL, h = b.half[i][j];
        float dz = (b.half[Math.min(NX, i + 1)][j] - b.half[Math.max(0, i - 1)][j]) / (2 * CELL), dy = (b.half[i][Math.max(0, j - 1)] - b.half[i][Math.min(NY, j + 1)]) / (2 * CELL);
        float n = Mth.invSqrt(1 + dz * dz + dy * dy);
        to.addVertex(last, side * h * s + shift[i], (b.mid - py) * s, (px - (b.nose + b.tail) / 2) * s).setColor(-1).setUv(px / W, py / H)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, side * n, -dy * n + 0.25f, -dz * n);
    }

    /** Дивная рыба видна и в темноте: сама чуть светится. */
    static int lit(int light) {
        return LightTexture.pack(Math.max(LightTexture.block(light), 9), LightTexture.sky(light));
    }

    /** Длина в мире: настоящая в сантиметрах, но великаны ужаты, а мелочь подросла — чтобы было что разглядывать. */
    static float length(int cm) {
        return 0.24f + 0.075f * Mth.sqrt(cm);
    }
}
