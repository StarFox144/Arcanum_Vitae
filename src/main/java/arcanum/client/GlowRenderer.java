package arcanum.client;

import arcanum.ArcanumMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

/** Светящийся билборд для сущностей печатей: Искра, огонёк Фонаря. Та же текстура, что у узлов. */
public class GlowRenderer<T extends Entity> extends EntityRenderer<T> {
    private static final ResourceLocation TEXTURE = ArcanumMod.rl("textures/entity/aura_node.png");

    private final float r, g, b, size;

    public GlowRenderer(EntityRendererProvider.Context ctx, int color, float size) {
        super(ctx);
        this.r = ((color >> 16) & 0xFF) / 255f;
        this.g = ((color >> 8) & 0xFF) / 255f;
        this.b = (color & 0xFF) / 255f;
        this.size = size;
        this.shadowRadius = 0f;
    }

    @Override
    public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        float time = entity.tickCount + partialTick;
        float s = size * (1f + 0.08f * (float) Math.sin(time * 0.3f));
        pose.pushPose();
        pose.translate(0, entity.getBbHeight() / 2f, 0);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        pose.mulPose(Axis.ZP.rotationDegrees(time * 4f));
        pose.scale(s, s, s);
        VertexConsumer vc = buffers.getBuffer(RenderType.eyes(TEXTURE));
        PoseStack.Pose p = pose.last();
        vertex(vc, p, -0.5f, -0.5f, 0f, 1f);
        vertex(vc, p, 0.5f, -0.5f, 1f, 1f);
        vertex(vc, p, 0.5f, 0.5f, 1f, 0f);
        vertex(vc, p, -0.5f, 0.5f, 0f, 0f);
        pose.popPose();
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    private void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float u, float v) {
        vc.addVertex(pose, x, y, 0f).setColor(r, g, b, 1f).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f);
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return TEXTURE;
    }
}
