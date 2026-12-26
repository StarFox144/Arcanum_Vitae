package arcanum.client;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import arcanum.ArcanumMod;
import arcanum.angling.FlyingCarpet;
import arcanum.angling.logic.CarpetMath;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Ковёр-самолёт (п. 4.146): живая ткань — сетка 12×20 клеток по два пикселя, волна бежит от переднего края к заднему, по углам
 * качаются кисти. Только что расстеленный раскатывается из рулона.
 */
final class CarpetRenderer extends EntityRenderer<FlyingCarpet> {
    private static final ResourceLocation CLOTH = ArcanumMod.rl("textures/entity/flying_carpet.png"), TRIM = ArcanumMod.rl("textures/entity/flying_carpet_trim.png");
    private static final int NX = 12, NZ = 20, W = 24, L = 40;
    /** Полтолщины ткани, в блоках. */
    private static final float THICK = 0.028f;

    CarpetRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public ResourceLocation getTextureLocation(FlyingCarpet c) {
        return CLOTH;
    }

    @Override
    public void render(FlyingCarpet c, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float t = c.tickCount + partial, pace = Mth.lerp(partial, c.paceO, c.pace), bank = Mth.lerp(partial, c.bankO, c.bank), open = Mth.lerp(partial, c.unrolledO, c.unrolled),
                rest = Mth.lerp(partial, c.restO, c.rest);
        pose.pushPose();
        pose.translate(0, 0.05, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partial, c.xRotO, c.getXRot()) * 0.6f));
        pose.mulPose(Axis.ZP.rotationDegrees(bank));
        Vector3f[][] p = cloth(t, pace, open * open * (3 - 2 * open));
        Vector3f[][] n = normals(p);
        PoseStack.Pose last = pose.last();
        sheet(buffers.getBuffer(RenderType.entityCutoutNoCull(CLOTH)), last, p, n, 0xFF000000 | c.color().getTextureDiffuseColor(), light, 0, true);
        VertexConsumer trim = buffers.getBuffer(RenderType.entityCutoutNoCull(TRIM));
        sheet(trim, last, p, n, -1, light, 0.003f, false);
        for (int i = 0; i < 4; i++) {
            Vector3f at = p[i % 2 == 0 ? 0 : NX][i < 2 ? 1 : NZ - 1];
            pose.pushPose();
            pose.translate(at.x, at.y, at.z);
            float swing = 48 * pace + 7 * Mth.sin(t * (0.11f + 0.25f * pace) + i * 1.7f), sway = -bank * 0.8f + 6 * Mth.sin(t * 0.09f + i * 2.3f);
            pose.mulPose(Axis.YP.rotationDegrees((i % 2 == 0 ? -1 : 1) * (i < 2 ? 1 : -1) * 28 * rest)); // на земле — врозь от угла и почти плашмя
            pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(rest, swing, i < 2 ? -70 : 70)));
            pose.mulPose(Axis.ZP.rotationDegrees(sway * (1 - rest)));
            tassel(buffers.getBuffer(RenderType.entityCutoutNoCull(TRIM)), pose.last(), light);
            pose.popPose();
        }
        pose.popPose();
        super.render(c, yaw, partial, pose, buffers, light);
    }

    /** Узлы ткани в блоках: x поперёк, z вдоль (перед — плюс); что ещё не раскатано, накручено в рулон. */
    private static Vector3f[][] cloth(float t, float pace, float open) {
        Vector3f[][] p = new Vector3f[NX + 1][NZ + 1];
        float len = L / 16f, flat = open * (len + 0.05f);
        for (int j = 0; j <= NZ; j++) {
            float s = j * 2 / 16f, u = Mth.clamp((j * 2 - 2) / 36f, 0, 1), over = Math.max(0, Math.abs(s - len / 2) - 36 / 32f);
            float z = len / 2 - Math.min(s, flat), up = 0;
            if (s > flat) { // виток тем туже, чем дальше от края
                float a = 0, left = s - flat, r = 0.05f + 0.075f * Mth.sqrt(Math.max(0, len - flat));
                float cz = z, cy = r;
                while (left > 0) {
                    float step = Math.min(left, 0.03f);
                    a += step / r;
                    r = Math.max(0.03f, r - step * 0.03f);
                    left -= step;
                }
                z = cz - Mth.sin(a) * r;
                up = cy - Mth.cos(a) * r;
            }
            for (int i = 0; i <= NX; i++) {
                float v = i / (float) NX;
                float wave = (float) CarpetMath.wave(u, v, t, pace) * open;
                p[i][j] = new Vector3f((v - 0.5f) * W / 16f, wave + up - over * 0.35f * open, z);
            }
        }
        return p;
    }

    private static Vector3f[][] normals(Vector3f[][] p) {
        Vector3f[][] n = new Vector3f[NX + 1][NZ + 1];
        for (int i = 0; i <= NX; i++) for (int j = 0; j <= NZ; j++) {
            Vector3f a = new Vector3f(p[Math.min(NX, i + 1)][j]).sub(p[Math.max(0, i - 1)][j]), b = new Vector3f(p[i][Math.min(NZ, j + 1)]).sub(p[i][Math.max(0, j - 1)]);
            Vector3f c = a.cross(b);
            n[i][j] = c.lengthSquared() < 1e-9f ? new Vector3f(0, 1, 0) : c.normalize();
        }
        return n;
    }

    /** Верх, изнанка и боковые кромки. */
    private static void sheet(VertexConsumer to, PoseStack.Pose last, Vector3f[][] p, Vector3f[][] n, int argb, int light, float lift, boolean edges) {
        for (int side = 1; side >= -1; side -= 2)
            for (int i = 0; i < NX; i++) for (int j = 0; j < NZ; j++) {
                float o = side * (THICK + lift);
                put(to, last, p[i][j], n[i][j], o, side, i * 2, j * 2, argb, light);
                put(to, last, p[i][j + 1], n[i][j + 1], o, side, i * 2, j * 2 + 2, argb, light);
                put(to, last, p[i + 1][j + 1], n[i + 1][j + 1], o, side, i * 2 + 2, j * 2 + 2, argb, light);
                put(to, last, p[i + 1][j], n[i + 1][j], o, side, i * 2 + 2, j * 2, argb, light);
            }
        if (!edges) return;
        for (int i = 0; i <= NX; i += NX) for (int j = 1; j < NZ - 1; j++) {
            Vector3f out = new Vector3f(i == 0 ? -1 : 1, 0, 0);
            float u = i == 0 ? 1.2f : W - 1.2f;
            edge(to, last, p[i][j], n[i][j], THICK, out, u, j * 2, argb, light);
            edge(to, last, p[i][j + 1], n[i][j + 1], THICK, out, u, j * 2 + 2, argb, light);
            edge(to, last, p[i][j + 1], n[i][j + 1], -THICK, out, u + 0.6f, j * 2 + 2, argb, light);
            edge(to, last, p[i][j], n[i][j], -THICK, out, u + 0.6f, j * 2, argb, light);
        }
    }

    private static void put(VertexConsumer to, PoseStack.Pose last, Vector3f p, Vector3f n, float off, int side, float u, float v, int argb, int light) {
        to.addVertex(last, p.x + n.x * off, p.y + n.y * off, p.z + n.z * off).setColor(argb).setUv(u / W, v / L).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(last, n.x * side, n.y * side, n.z * side);
    }

    private static void edge(VertexConsumer to, PoseStack.Pose last, Vector3f p, Vector3f n, float off, Vector3f out, float u, float v, int argb, int light) {
        to.addVertex(last, p.x + n.x * off, p.y + n.y * off, p.z + n.z * off).setColor(argb).setUv(u / W, v / L).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(last, out.x, out.y, out.z);
    }

    /** Золотая кисть: узелок и расходящаяся книзу метёлка. */
    private static void tassel(VertexConsumer to, PoseStack.Pose last, int light) {
        frustum(to, last, 0.042f, 0.042f, 0.02f, -0.055f, 16.5f, false, light);
        frustum(to, last, 0.034f, 0.062f, -0.055f, -0.235f, 0, true, light);
    }

    /** Четырёхгранник от верха (полширины a на высоте y0) к низу; цвета — из золотой кромки рисунка, у метёлки — из бахромы, с прорехами. */
    private static void frustum(VertexConsumer to, PoseStack.Pose last, float a, float b, float y0, float y1, float v, boolean strands, int light) {
        float[][] s = {{-1, -1, 1, -1, 0, -1}, {1, -1, 1, 1, 1, 0}, {1, 1, -1, 1, 0, 1}, {-1, 1, -1, -1, -1, 0}};
        for (int i = 0; i < 4; i++) {
            float[] q = s[i];
            float v0 = strands ? L - 3 : v + i * 1.7f, u0 = strands ? 3 + i * 3 : 0.1f, u1 = strands ? u0 + 3 : 0.9f;
            vert(to, last, q[0] * a, y0, q[1] * a, u0, v0, q, light);
            vert(to, last, q[2] * a, y0, q[3] * a, u1, v0, q, light);
            vert(to, last, q[2] * b, y1, q[3] * b, u1, v0 + 3, q, light);
            vert(to, last, q[0] * b, y1, q[1] * b, u0, v0 + 3, q, light);
        }
        if (strands) return;
        for (float y : new float[]{y0, y1}) {
            float k = y == y0 ? a : b;
            float[] q = {0, 0, 0, 0, 0, 0};
            vert(to, last, -k, y, -k, 0.1f, v, q, light);
            vert(to, last, k, y, -k, 0.9f, v, q, light);
            vert(to, last, k, y, k, 0.9f, v + 1, q, light);
            vert(to, last, -k, y, k, 0.1f, v + 1, q, light);
        }
    }

    private static void vert(VertexConsumer to, PoseStack.Pose last, float x, float y, float z, float u, float v, float[] q, int light) {
        to.addVertex(last, x, y, z).setColor(-1).setUv(u / W, v / L).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(last, q[4], q[4] == 0 && q[5] == 0 ? 1 : 0.2f, q[5]);
    }
}
