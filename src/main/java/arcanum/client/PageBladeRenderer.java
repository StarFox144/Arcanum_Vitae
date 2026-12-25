package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.PageBlade;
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
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Страница-лезвие (п. 4.140): лист бумаги летит ребром вперёд и кувыркается вокруг пути. */
public class PageBladeRenderer extends EntityRenderer<PageBlade> {
    private static final ResourceLocation TEXTURE = ArcanumMod.rl("textures/entity/page_blade.png");
    private static final float HALF = 0.3f;

    public PageBladeRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(PageBlade page) {
        return TEXTURE;
    }

    @Override
    public void render(PageBlade page, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        Vec3 v = page.getDeltaMovement();
        pose.pushPose();
        pose.translate(0, page.getBbHeight() / 2, 0);
        pose.mulPose(Axis.YP.rotationDegrees((float) (Mth.atan2(v.x, v.z) * Mth.RAD_TO_DEG)));
        pose.mulPose(Axis.XP.rotationDegrees((float) (-Mth.atan2(v.y, v.horizontalDistance()) * Mth.RAD_TO_DEG)));
        pose.mulPose(Axis.ZP.rotationDegrees((page.tickCount + partial) * 24f + page.getId() * 57f));
        light = LightTexture.pack(Math.max(13, LightTexture.block(light)), LightTexture.sky(light)); // исписана эфиром и в темноте видна
        VertexConsumer buf = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        PoseStack.Pose at = pose.last();
        // лист чуть выгнут: три полосы, у каждой свой наклон — иначе с торца он пропадал бы целиком
        for (int i = 0; i < 3; i++) {
            float x0 = -HALF + 2 * HALF * i / 3f, x1 = x0 + 2 * HALF / 3f;
            float y0 = bend(x0), y1 = bend(x1), nx = (y0 - y1) / (x1 - x0);
            vertex(buf, at, x0, y0, -HALF, i / 3f, 0, nx, light);
            vertex(buf, at, x0, y0, HALF, i / 3f, 1, nx, light);
            vertex(buf, at, x1, y1, HALF, (i + 1) / 3f, 1, nx, light);
            vertex(buf, at, x1, y1, -HALF, (i + 1) / 3f, 0, nx, light);
        }
        pose.popPose();
        super.render(page, yaw, partial, pose, buffers, light);
    }

    private static float bend(float x) {
        return 0.1f * (1 - x * x / (HALF * HALF));
    }

    private static void vertex(VertexConsumer buf, PoseStack.Pose at, float x, float y, float z, float u, float v, float nx, int light) {
        buf.addVertex(at, x, y, z).setColor(-1).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(at, nx, 1, 0);
    }
}
