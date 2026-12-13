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
            float g = entity.isEgg() ? 0.72f : 1f; // яйцо Плодовитой (п. 4.95) — розоватая плёнка
            film(vc, p, -1f, -1f, 0f, 1f, g);
            film(vc, p, 1f, -1f, 1f, 1f, g);
            film(vc, p, 1f, 1f, 1f, 0f, g);
            film(vc, p, -1f, 1f, 0f, 0f, g);
            pose.popPose();
        }

        private static void film(VertexConsumer vc, PoseStack.Pose p, float x, float y, float u, float v, float g) {
            vc.addVertex(p, x, y, 0f).setColor(1f, g, 0.5f + 0.5f * g, 1f).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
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

    /**
     * п. 4.94: камень Стража в полёте — настоящие блоки. Валун — глыба из нескольких кусков (колотый сланец, сланец,
     * туф, кусок плитки пола и светящийся кристалл аметиста), плита — пластина полированного сланца с жилой
     * Эфирного камня (светится). Кувыркаются по своей оси.
     */
    public static final class BoulderRenderer extends EntityRenderer<arcanum.boss.GuardianBoulder> {
        /** Кусок глыбы: блок, смещение, масштаб, повороты (градусы), светится ли. */
        private record Piece(net.minecraft.world.level.block.state.BlockState block, float x, float y, float z, float sx, float sy, float sz,
                             float rx, float ry, boolean glow) {}

        private static final Piece[] BOULDER = {
                new Piece(net.minecraft.world.level.block.Blocks.COBBLED_DEEPSLATE.defaultBlockState(), 0, 0, 0, 1.3f, 1.2f, 1.3f, 0, 0, false),
                new Piece(net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState(), 0.38f, 0.22f, -0.2f, 0.95f, 0.9f, 0.9f, 25, 35, false),
                new Piece(net.minecraft.world.level.block.Blocks.TUFF.defaultBlockState(), -0.42f, -0.12f, 0.3f, 0.85f, 0.8f, 0.85f, -20, 50, false),
                new Piece(net.minecraft.world.level.block.Blocks.DEEPSLATE_TILES.defaultBlockState(), 0.05f, -0.5f, -0.3f, 1.0f, 0.4f, 0.8f, 10, -15, false),
                new Piece(net.minecraft.world.level.block.Blocks.COBBLED_DEEPSLATE.defaultBlockState(), -0.15f, 0.5f, -0.35f, 0.7f, 0.6f, 0.7f, 40, 20, false),
                new Piece(net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK.defaultBlockState(), 0.25f, 0.55f, 0.4f, 0.42f, 0.5f, 0.42f, 30, 45, true),
                new Piece(net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK.defaultBlockState(), -0.55f, 0.3f, -0.1f, 0.3f, 0.36f, 0.3f, -35, 10, true)};
        private static final Piece[] PLATE = {
                new Piece(net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState(), 0, 0, 0, 1.3f, 0.3f, 1.0f, 0, 0, false),
                new Piece(arcanum.core.Reg.ETHER_STONE.get().defaultBlockState(), 0, 0.02f, 0, 0.7f, 0.34f, 0.5f, 0, 0, true),
                new Piece(net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE.defaultBlockState(), 0, -0.04f, 0, 1.4f, 0.18f, 1.1f, 0, 0, false)};

        public BoulderRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
            this.shadowRadius = 0.7f;
        }

        @Override
        public void render(arcanum.boss.GuardianBoulder entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            var blocks = net.minecraft.client.Minecraft.getInstance().getBlockRenderer();
            float t = entity.tickCount + partialTick;
            boolean plate = entity.plate();
            pose.pushPose();
            pose.translate(0, plate ? 0.3 : 0.6, 0);
            pose.mulPose(Axis.YP.rotationDegrees(entity.getId() * 47 % 360 + t * (plate ? 21 : 6)));
            pose.mulPose(Axis.XP.rotationDegrees(t * (plate ? 9 : 14)));
            for (Piece p : plate ? PLATE : BOULDER) {
                pose.pushPose();
                pose.translate(p.x(), p.y(), p.z());
                pose.mulPose(Axis.YP.rotationDegrees(p.ry()));
                pose.mulPose(Axis.XP.rotationDegrees(p.rx()));
                pose.scale(p.sx(), p.sy(), p.sz());
                pose.translate(-0.5, -0.5, -0.5);
                blocks.renderSingleBlock(p.block(), pose, buffers, p.glow() ? 0xF000F0 : light, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            pose.popPose();
            super.render(entity, yaw, partialTick, pose, buffers, light);
        }

        @Override
        public ResourceLocation getTextureLocation(arcanum.boss.GuardianBoulder entity) {
            return TextureAtlas.LOCATION_BLOCKS;
        }
    }
}
