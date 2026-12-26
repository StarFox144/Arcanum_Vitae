package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Рендер узла силы (раздел 24 плана): несколько вращающихся билбордов с аддитивным смешиванием,
 * цвет — смесь эссенций узла. Без Монокля узел не рисуется совсем (раздел 25.3).
 */
public class AuraNodeRenderer extends EntityRenderer<AuraNode> {
    private static final ResourceLocation TEXTURE = ArcanumMod.rl("textures/entity/aura_node.png");

    /** Слои: размер, скорость вращения (°/тик), яркость. */
    private static final float[][] LAYERS = {{1.6f, 0.8f, 0.45f}, {1.0f, -1.7f, 0.8f}, {0.55f, 3.1f, 1.0f}};

    public AuraNodeRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0f;
    }

    @Override
    public boolean shouldRender(AuraNode node, Frustum frustum, double x, double y, double z) {
        return (AuraNode.clientCanSee.getAsBoolean() || node.charged()) && super.shouldRender(node, frustum, x, y, z);
    }

    @Override
    public void render(AuraNode node, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        int color = node.color();
        // Аддитивное смешивание: тёмные эссенции (Тьма, Пустота) не должны пропадать — поднимаем яркость.
        float r = lift(((color >> 16) & 0xFF) / 255f), g = lift(((color >> 8) & 0xFF) / 255f), b = lift((color & 0xFF) / 255f);
        float size = 0.55f * node.brightness().multiplier * switch (node.nodeType()) {
            case BRIGHT -> 1.35f;
            case DIM -> 0.8f;
            default -> 1.0f;
        };
        float intensity = node.nodeType() == NodeType.SILENT ? 0.35f : node.nodeType() == NodeType.DIM && !node.isFed() ? 0.45f : 1f;
        if (node.charged()) { // п. 4.142: после молнии ярче и крупнее
            size *= 1.3f;
            intensity = 1f;
            r = Math.min(1, r + 0.2f);
            g = Math.min(1, g + 0.2f);
            b = Math.min(1, b + 0.25f);
        }
        float time = (node.tickCount + partialTick) * (node.charged() ? 2.2f : 1f);
        float pulse = 1f + 0.06f * (float) Math.sin(time * 0.15f);

        pose.pushPose();
        pose.translate(0, node.getBbHeight() / 2f, 0);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        VertexConsumer vc = buffers.getBuffer(RenderType.eyes(TEXTURE));
        for (float[] layer : LAYERS) {
            pose.pushPose();
            pose.mulPose(Axis.ZP.rotationDegrees(time * layer[1]));
            float s = size * layer[0] * pulse;
            pose.scale(s, s, s);
            float k = layer[2] * intensity;
            quad(vc, pose.last(), r * k, g * k, b * k);
            pose.popPose();
        }
        pose.popPose();
        super.render(node, yaw, partialTick, pose, buffers, light);
    }

    private static float lift(float c) {
        return 0.35f + 0.65f * c;
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose pose, float r, float g, float b) {
        vertex(vc, pose, -0.5f, -0.5f, 0f, 1f, r, g, b);
        vertex(vc, pose, 0.5f, -0.5f, 1f, 1f, r, g, b);
        vertex(vc, pose, 0.5f, 0.5f, 1f, 0f, r, g, b);
        vertex(vc, pose, -0.5f, 0.5f, 0f, 0f, r, g, b);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float u, float v, float r, float g, float b) {
        vc.addVertex(pose, x, y, 0f).setColor(r, g, b, 1f).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f);
    }

    @Override
    public ResourceLocation getTextureLocation(AuraNode node) {
        return TEXTURE;
    }
}
