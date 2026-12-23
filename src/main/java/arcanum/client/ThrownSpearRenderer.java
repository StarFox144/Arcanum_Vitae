package arcanum.client;

import arcanum.gear.ThrownSpear;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Quaternionf;

/**
 * Брошенное копьё (п. 4.111): та же 3D-модель, что в руке (GeckoLib через предмет), повёрнутая остриём по полёту
 * (yRot/xRot стрелы: yRot = atan2(x, z), xRot = atan2(y, гориз.)); остриё — чуть впереди точки сущности, так что
 * воткнувшееся копьё сидит в блоке наконечником.
 */
final class ThrownSpearRenderer extends EntityRenderer<ThrownSpear> {
    /** Масштаб модели (как в руке от третьего лица) и где остриё (пиксели модели от рукояти). */
    static final float SCALE = 0.6f, TIP_PX = 42f, SINK_PX = 4f;

    ThrownSpearRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(ThrownSpear spear, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        // только что брошенное копьё ещё у самых глаз бросившего — как снежок, оно видно со второго тика
        if (spear.tickCount < 2 && entityRenderDispatcher.camera.getEntity().distanceToSqr(spear) < 12.25) return;
        float y = Mth.lerp(partial, spear.yRotO, spear.getYRot()) * Mth.DEG_TO_RAD;
        float x = Mth.lerp(partial, spear.xRotO, spear.getXRot()) * Mth.DEG_TO_RAD;
        float dx = Mth.sin(y) * Mth.cos(x), dy = Mth.sin(x), dz = Mth.cos(y) * Mth.cos(x);
        pose.pushPose();
        pose.mulPose(new Quaternionf().rotationTo(0f, 1f, 0f, dx, dy, dz));
        pose.scale(SCALE, SCALE, SCALE);
        pose.translate(0f, -(TIP_PX - SINK_PX) / 16f, 0f);
        Minecraft.getInstance().getItemRenderer().renderStatic(spear.spearItem(), ItemDisplayContext.NONE, light,
                OverlayTexture.NO_OVERLAY, pose, buffers, spear.level(), spear.getId());
        pose.popPose();
        super.render(spear, yaw, partial, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(ThrownSpear spear) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
