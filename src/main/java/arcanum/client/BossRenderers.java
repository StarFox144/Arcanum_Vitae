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


    /**
     * п. 4.88: пузырь Матери — опаловая плёнка-шар; поймав кого-то, раздувается вокруг него (до 2.3 раза, плавно), а
     * пустой — чуть дышит. Масштаб — вокруг середины шара (модель — блок высотой). Сама плёнка — спрайт к камере
     * (сложение, как отражение: кромка радужная, середина пустая, блик), в модели — только капли внутри: шар из
     * брусков читался кубом-телевизором. Изнутри (камера пойманного) плёнку не рисуем.
     */
    public static final class BubbleRenderer extends BossGeoRenderer<arcanum.boss.SlimeBubble> {
        private static final ResourceLocation FILM = ArcanumMod.rl("textures/entity/slime_bubble_film.png");

        public BubbleRenderer(EntityRendererProvider.Context ctx) {
            super(ctx, "slime_bubble", "slime_bubble", 1f, 0f);
            translucent(e -> -1);
        }

        @Override
        public void render(arcanum.boss.SlimeBubble entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            super.render(entity, yaw, partialTick, pose, buffers, light);
            float t = entity.tickCount + partialTick;
            float r = 0.52f * (1f + 1.3f * entity.inflate(partialTick));
            var c = entity.getPosition(partialTick).add(0, 0.5, 0);
            if (entityRenderDispatcher.camera.getPosition().distanceToSqr(c) < r * r * 1.1) return;
            float wob = 1f + 0.035f * Mth.sin(t * 0.21f);
            pose.pushPose();
            pose.translate(0, 0.5, 0);
            pose.mulPose(entityRenderDispatcher.cameraOrientation());
            pose.scale(r * wob, r / wob, r);
            VertexConsumer vc = buffers.getBuffer(net.minecraft.client.renderer.RenderType.eyes(FILM));
            PoseStack.Pose p = pose.last();
            film(vc, p, -1f, -1f, 0f, 1f);
            film(vc, p, 1f, -1f, 1f, 1f);
            film(vc, p, 1f, 1f, 1f, 0f);
            film(vc, p, -1f, 1f, 0f, 0f);
            pose.popPose();
        }

        private static void film(VertexConsumer vc, PoseStack.Pose p, float x, float y, float u, float v) {
            vc.addVertex(p, x, y, 0f).setColor(1f, 1f, 1f, 1f).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(0xF000F0).setNormal(p, 0f, 1f, 0f);
        }

        @Override
        public void preRender(PoseStack pose, arcanum.boss.SlimeBubble entity, software.bernie.geckolib.cache.object.BakedGeoModel model,
                              MultiBufferSource buffers, VertexConsumer buffer, boolean isReRender, float partialTick, int light, int overlay, int colour) {
            if (!isReRender) {
                float k = 1f + 1.3f * entity.inflate(partialTick);
                pose.translate(0, 0.5, 0);
                pose.scale(k, k, k);
                pose.translate(0, -0.5, 0);
            }
            super.preRender(pose, entity, model, buffers, buffer, isReRender, partialTick, light, overlay, colour);
        }
    }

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
