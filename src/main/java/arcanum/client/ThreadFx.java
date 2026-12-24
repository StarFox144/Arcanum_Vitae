package arcanum.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Эфирная нить (п. 4.133): тонкий шнур с провисом, синий по бокам и светлый сверху — так он виден и на небе, и ночью; по нему бегут огоньки. */
final class ThreadFx {
    private ThreadFx() {}

    /** Точка нити: t — доля пути, sag — провис посередине (в единицах текущей позы). */
    static Vec3 at(Vec3 a, Vec3 b, double sag, double t) {
        return a.lerp(b, t).subtract(0, sag * 4 * t * (1 - t), 0);
    }

    /** half — полутолщина, flow — бег огоньков (растёт со временем; 0 — нить спит), power 0…1 — сила света. */
    static void draw(PoseStack pose, MultiBufferSource buffers, Vec3 a, Vec3 b, double sag, int pieces, float half, int rgb, float flow, float power) {
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(DeviceFx.WHITE));
        PoseStack.Pose p = pose.last();
        double waves = Math.min(pieces * 0.55, a.distanceTo(b) * 1.9); // у стана нить задана в пикселях модели, а не в блоках
        for (int pass = 0; pass < 2; pass++) {
            float h = pass == 0 ? half : half * 1.9f;
            Vec3 from = a;
            for (int i = 1; i <= pieces; i++) {
                double t = i / (double) pieces;
                Vec3 to = at(a, b, sag, t);
                float wave = flow == 0 ? 0 : Mth.sin((float) (t * waves) - flow);
                float k = Math.max(0, wave);
                k *= k * k;
                float lit = 0.8f * k * power;
                int body = DeviceFx.mix(pass == 0 ? DeviceFx.mix(rgb, 0x3558B8, 0.66f) : rgb, 0xFFFFFF, lit), top = DeviceFx.mix(rgb, 0xFFFFFF, Math.max(0.35f, lit));
                int alpha = pass == 0 ? (int) (205 + 50 * power) : (int) (70 * k * power);
                float near = Mth.clamp(p.pose().transformPosition(to.toVector3f()).length() / 2.6f, 0.22f, 1f); // у самой камеры нить не превращается в балку
                if (alpha > 3) piece(p, vc, from, to, h * near * (1 + 0.5f * k * power), alpha << 24 | body & 0xFFFFFF, alpha << 24 | top & 0xFFFFFF);
                from = to;
            }
        }
    }

    /** Четырёхгранный брусок от a до b: верхняя грань своего цвета. */
    private static void piece(PoseStack.Pose p, VertexConsumer vc, Vec3 a, Vec3 b, float h, int body, int top) {
        Vec3 d = b.subtract(a);
        double len = d.length();
        if (len < 1e-5) return;
        d = d.scale(1 / len);
        Vec3 side = (Math.abs(d.y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).cross(d).normalize().scale(h), up = d.cross(side);
        Vec3[] ring = {side.add(up), side.subtract(up), side.scale(-1).subtract(up), up.subtract(side)};
        Vec3 e = d.scale(h * 0.4); // куски чуть заходят друг на друга: на сгибе нет щели
        Vec3 a1 = a.subtract(e), b1 = b.add(e);
        for (int i = 0; i < 4; i++) {
            int argb = i == 3 ? top : body;
            Vec3 r = ring[i], q = ring[(i + 1) % 4], n = new Vec3(0, 1, 0); // светится сама: тени сторон ей не нужны
            put(p, vc, a1.add(r), argb, 0, 0, n);
            put(p, vc, a1.add(q), argb, 0, 1, n);
            put(p, vc, b1.add(q), argb, 1, 1, n);
            put(p, vc, b1.add(r), argb, 1, 0, n);
        }
    }

    private static void put(PoseStack.Pose p, VertexConsumer vc, Vec3 v, int argb, float u, float w, Vec3 n) {
        vc.addVertex(p, (float) v.x, (float) v.y, (float) v.z).setColor(argb).setUv(u, w).setOverlay(OverlayTexture.NO_OVERLAY).setLight(DeviceFx.FULL)
                .setNormal(p, (float) n.x, (float) n.y, (float) n.z);
    }
}
