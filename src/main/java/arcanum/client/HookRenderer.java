package arcanum.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import arcanum.ArcanumMod;
import arcanum.angling.SilverRod;
import arcanum.angling.FishItem;
import arcanum.angling.StarHook;
import arcanum.angling.logic.FishMath.Fish;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Звёздный поплавок (п. 4.146): сам поплавок, леска к вершинке удочки — провисает, когда слабая, краснеет, когда вот-вот лопнет, —
 * и рыба на крючке: ходит под водой, на рывке выпрыгивает, пойманная летит дугой в руки.
 */
final class HookRenderer extends EntityRenderer<StarHook> {
    static final ModelResourceLocation FLOAT = ModelResourceLocation.standalone(ArcanumMod.rl("block/star_float"));
    private static final float SIZE = 1.05f;

    HookRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public ResourceLocation getTextureLocation(StarHook h) {
        return TextureAtlas.LOCATION_BLOCKS;
    }

    @Override
    public void render(StarHook h, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        Player p = h.angler();
        if (p == null) return;
        Vec3 at = h.getPosition(partial), tip = tip(p, partial, h.state()).subtract(at);
        float t = h.age + partial;
        Vec3 eye = new Vec3(0, 0.62 * SIZE, 0);   // куда привязана леска
        Fish f = h.fish();
        switch (h.state()) {
            case StarHook.FIGHT -> {
                if (f != null) eye = fight(h, f, tip, t, partial, pose, buffers, lit(h, light));
                else star(h, pose, buffers, light, 20 * Mth.sin(t * 0.5f), t);
            }
            case StarHook.LAND -> eye = land(h, f, tip, t, pose, buffers, lit(h, light));
            case StarHook.BITE -> star(h, pose, buffers, light, 24 * Mth.sin(t * 1.3f), t);
            case StarHook.FLY -> star(h, pose, buffers, light, t * 34, t);
            case StarHook.STUCK -> star(h, pose, buffers, light, 72, t);
            default -> star(h, pose, buffers, light, 5 * Mth.sin(t * 0.12f), t);
        }
        line(pose, buffers, eye, tip, h, t);
    }

    /** В пустоте темно, и рыба, и поплавок там светятся сами. */
    private static int lit(StarHook h, int light) {
        return h.overVoid() ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT : FishArt.lit(light);
    }

    /** Поплавок: наклон по качке. */
    private static void star(StarHook h, PoseStack pose, MultiBufferSource buffers, int light, float tilt, float t) {
        pose.pushPose();
        pose.translate(0, 0.1, 0);
        pose.mulPose(Axis.YP.rotationDegrees(h.getId() * 37 % 360 + t * (h.overVoid() ? 2f : 0.6f)));
        pose.mulPose(Axis.XP.rotationDegrees(tilt));
        pose.scale(SIZE, SIZE, SIZE);
        pose.translate(-0.5, -0.2, -0.5);
        Minecraft mc = Minecraft.getInstance();
        var model = mc.getModelManager().getModel(FLOAT);
        var state = Blocks.AIR.defaultBlockState();
        for (RenderType type : model.getRenderTypes(state, RandomSource.create(42), ModelData.EMPTY))
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderTypeHelper.getEntityRenderType(type, false)), state, model, 1f, 1f, 1f,
                    lit(h, light), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
        pose.popPose();
    }

    /** Рыба на леске; возвращает, где у неё рот. */
    private static Vec3 fight(StarHook h, Fish f, Vec3 tip, float t, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float len = FishArt.length((f.min + f.max) / 2), wild = h.wild > 0 ? h.wild + partial : 0;
        float toShore = (float) (Mth.atan2(tip.x, tip.z) * Mth.RAD_TO_DEG);
        // на рывке рыба разворачивается прочь и выпрыгивает
        float turn = Mth.clamp(wild / 5f, 0, 1), span = 15f, k = wild > 0 ? (wild % (span + 7)) / span : 2;
        float leap = k < 1 ? Mth.sin(k * Mth.PI) * (0.7f + 0.9f * f.power) : 0, pitch = k < 1 ? 58 * Mth.cos(k * Mth.PI) : 0;
        float yaw = toShore + 28 * Mth.sin(t * 0.13f) + turn * 105 * (h.getId() % 2 == 0 ? 1 : -1);
        float y = (h.overVoid() ? 0 : -0.16f) + leap;
        pose.pushPose();
        pose.translate(0, y, 0);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(-pitch));
        pose.mulPose(Axis.ZP.rotationDegrees(k < 1 ? 40 * Mth.sin(k * Mth.TWO_PI) : 8 * Mth.sin(t * 0.2f)));
        FishArt.draw(pose, buffers, f, len, t * (0.45f + 0.5f * turn), 0.7f + 0.3f * turn, 0.35f * Mth.sin(t * 0.13f), light);
        pose.popPose();
        Vec3 nose = Vec3.directionFromRotation(-pitch, -yaw).scale(len * 0.47);
        return new Vec3(nose.x, y + nose.y, nose.z);
    }

    /** Улов летит дугой к рыбаку; возвращает, где он сейчас. */
    private static Vec3 land(StarHook h, Fish f, Vec3 tip, float t, PoseStack pose, MultiBufferSource buffers, int light) {
        float k = Mth.clamp(t / StarHook.LAND_TICKS, 0, 1), e = k * k * (3 - 2 * k), high = 1.1f + 0.10f * (float) tip.length();
        Vec3 to = tip.scale(0.86).subtract(0, 0.45, 0);
        Vec3 at = to.scale(e).add(0, Mth.sin(k * Mth.PI) * high, 0);
        float yaw = (float) (Mth.atan2(tip.x, tip.z) * Mth.RAD_TO_DEG), small = 1 - 0.45f * k * k;
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        if (f != null) {
            int cm = h.prize().isEmpty() ? (f.min + f.max) / 2 : FishItem.size(h.prize());
            pose.mulPose(Axis.XP.rotationDegrees(-55 * Mth.cos(k * Mth.PI)));
            pose.mulPose(Axis.ZP.rotationDegrees(25 * Mth.sin(t * 0.9f)));
            FishArt.draw(pose, buffers, f, FishArt.length(cm) * small, t * 1.5f, 1f, 0, light);
        } else {
            pose.mulPose(Axis.YP.rotationDegrees(t * 22));
            pose.scale(0.7f * small, 0.7f * small, 0.7f * small);
            Minecraft.getInstance().getItemRenderer().renderStatic(h.prize(), ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, pose, buffers, h.level(), h.getId());
        }
        pose.popPose();
        return at;
    }

    // ---------- леска ----------

    private static void line(PoseStack pose, MultiBufferSource buffers, Vec3 a, Vec3 b, StarHook h, float t) {
        float tension = h.state() == StarHook.FIGHT ? h.tension() : h.state() == StarHook.LAND ? 0.9f : h.state() == StarHook.FLY ? 0.35f : 0.12f;
        int rgb = tint(h.state() == StarHook.FIGHT ? h.tension() : 0);
        double len = a.distanceTo(b), sag = Math.min(0.9, len * 0.075) * (1 - Mth.clamp(tension * 1.6f, 0, 1));
        float shake = h.state() == StarHook.FIGHT && tension > 0.55f ? (tension - 0.55f) * 0.05f : 0;
        VertexConsumer to = buffers.getBuffer(RenderType.lines());
        int n = 20;
        Vec3 was = a;
        for (int i = 1; i <= n; i++) {
            float k = i / (float) n;
            Vec3 now = a.lerp(b, k).add(Mth.sin(t * 5 + i * 2.1f) * shake * Mth.sin(k * Mth.PI), -sag * 4 * k * (1 - k), Mth.cos(t * 6 + i * 1.3f) * shake * Mth.sin(k * Mth.PI));
            Vec3 d = now.subtract(was).normalize();
            to.addVertex(pose.last(), was.toVector3f()).setColor(0xFF000000 | rgb).setNormal(pose.last(), (float) d.x, (float) d.y, (float) d.z);
            to.addVertex(pose.last(), now.toVector3f()).setColor(0xFF000000 | rgb).setNormal(pose.last(), (float) d.x, (float) d.y, (float) d.z);
            was = now;
        }
    }

    /** Слабая — серебряная, тугая — янтарная, на пределе — красная. */
    static int tint(float tension) {
        return tension < 0.5f ? mix(0xDCE8FA, 0xF6C860, tension * 2) : mix(0xF6C860, 0xF0403C, Mth.clamp((tension - 0.5f) / 0.38f, 0, 1));
    }

    static int mix(int a, int b, float k) {
        int r = Math.round(Mth.lerp(k, a >> 16 & 255, b >> 16 & 255)), g = Math.round(Mth.lerp(k, a >> 8 & 255, b >> 8 & 255)), l = Math.round(Mth.lerp(k, a & 255, b & 255));
        return r << 16 | g << 8 | l;
    }

    /** Вершинка удочки в мире: от первого лица — по месту на экране, со стороны — у вытянутой руки. */
    private static Vec3 tip(Player p, float partial, int state) {
        Minecraft mc = Minecraft.getInstance();
        boolean right = p.getMainArm() == HumanoidArm.RIGHT == p.getMainHandItem().getItem() instanceof SilverRod;
        int side = right ? 1 : -1;
        boolean bent = state == StarHook.FIGHT || state == StarHook.BITE;
        if (p == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
            Camera cam = mc.gameRenderer.getMainCamera();
            double tan = Math.tan(mc.options.fov().get() * Mth.DEG_TO_RAD / 2), far = 0.8, swing = Mth.sin(Mth.sqrt(p.getAttackAnim(partial)) * Mth.PI);
            Vec3 look = new Vec3(cam.getLookVector()), up = new Vec3(cam.getUpVector()), left = new Vec3(cam.getLeftVector());
            double x = bent ? 0.89 : 0.99, y = bent ? -0.35 : -0.13;
            return cam.getPosition().add(look.scale(far)).add(left.scale(-side * (x - 0.5 * swing) * tan * far)).add(up.scale((y - 0.25 * swing) * tan * far));
        }
        float yaw = Mth.lerp(partial, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD, size = p.getScale();
        double sin = Mth.sin(yaw), cos = Mth.cos(yaw), out = 0.33 * side * size, on = (bent ? 0.80 : 0.86) * size;
        return p.getEyePosition(partial).add(-cos * out - sin * on, (p.isCrouching() ? -0.19 : 0) - (bent ? 0.66 : 0.43) * size, -sin * out + cos * on);
    }
}
