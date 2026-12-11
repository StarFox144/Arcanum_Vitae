package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.RuneAnchor;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Рендеры Порога (веха «Арт», п. 4.37): кристалл-якорь — медленно вращающийся кластер Шардита Хаоса.
 * Сам Страж и его стражи с п. 4.50 — на GeckoLib ({@link BossGeoRenderer}).
 */
public final class BossRenderers {
    private BossRenderers() {}


    public static final class AnchorRenderer extends EntityRenderer<RuneAnchor> {
        private final ItemRenderer items;
        private final ItemStack crystal = new ItemStack(arcanum.core.Reg.SHARDITE.get("chaos").get());

        public AnchorRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.items = ctx.getItemRenderer();
            this.shadowRadius = 0.4f;
        }

        @Override
        public void render(RuneAnchor entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            pose.pushPose();
            float t = entity.tickCount + partialTick;
            pose.translate(0, 0.8 + Math.sin(t * 0.08) * 0.1, 0);
            pose.mulPose(Axis.YP.rotationDegrees(t * 3));
            pose.scale(1.8f, 1.8f, 1.8f);
            items.renderStatic(crystal, ItemDisplayContext.GROUND, 0xF000F0, OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId());
            pose.popPose();
            super.render(entity, yaw, partialTick, pose, buffers, light);
        }

        @Override
        public ResourceLocation getTextureLocation(RuneAnchor entity) {
            return TextureAtlas.LOCATION_BLOCKS;
        }
    }
}
