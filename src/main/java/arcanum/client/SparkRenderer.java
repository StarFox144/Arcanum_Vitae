package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.SigilArt;
import arcanum.staff.SparkProjectile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Летящая искра (п. 4.131): клубящийся огненный шар, кадр за кадром; хвост за ним рисует {@link SigilFx#sparkTrail}. */
final class SparkRenderer extends EntityRenderer<SparkProjectile> {
    private static final ResourceLocation[] BALL = new ResourceLocation[SigilArt.FLIPS.get("ball")];

    static {
        for (int i = 0; i < BALL.length; i++) BALL[i] = ArcanumMod.rl("textures/particle/sigil/ball_" + i + ".png");
    }

    SparkRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        shadowRadius = 0f;
    }

    @Override
    public void render(SparkProjectile e, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float t = e.tickCount + partial, half = 0.36f * Mth.clamp(t / 2f, 0.3f, 1f); // у самых глаз — мельче
        pose.pushPose();
        pose.translate(0, e.getBbHeight() / 2f, 0);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(getTextureLocation(e)));
        PoseStack.Pose p = pose.last();
        vertex(vc, p, -half, -half, 0, 1);
        vertex(vc, p, half, -half, 1, 1);
        vertex(vc, p, half, half, 1, 0);
        vertex(vc, p, -half, half, 0, 0);
        pose.popPose();
        super.render(e, yaw, partial, pose, buffers, light);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose p, float x, float y, float u, float v) {
        vc.addVertex(p, x, y, 0f).setColor(1f, 1f, 1f, 1f).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p, 0f, 1f, 0f);
    }

    @Override
    public ResourceLocation getTextureLocation(SparkProjectile e) {
        return BALL[e.tickCount / 2 % BALL.length];
    }
}
