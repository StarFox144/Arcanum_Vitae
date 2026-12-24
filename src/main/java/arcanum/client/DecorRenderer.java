package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.decor.DecorBlockEntity;
import arcanum.decor.MovingBlock;
import arcanum.decor.ShowBlock;
import arcanum.decor.ShowBlockEntity;
import arcanum.decor.TelescopeBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Подвижные части мебели (п. 4.128): свечи с огоньками, кольцо люстры, сфера, труба телескопа, вещи на витрине и полке. */
final class DecorRenderer {
    private DecorRenderer() {}

    /** Модели, которых нет ни у блока, ни у предмета: их зовёт только этот рендер. */
    private static final String[] PARTS = {"floating_candle", "ether_chandelier_ring", "ether_chandelier_ring_dim", "armillary_equator", "armillary_meridian",
            "armillary_ecliptic", "armillary_sun", "armillary_moon", "telescope_tube"};

    static void registerModels(ModelEvent.RegisterAdditional event) {
        for (String s : PARTS) event.register(id(s));
    }

    private static ModelResourceLocation id(String name) {
        return ModelResourceLocation.standalone(ArcanumMod.rl("block/" + name));
    }

    /** Мягкий свет: нормали тянутся вверх, и боковые грани не сереют — воск просвечивает. */
    private record Soft(VertexConsumer to) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            float ny = y * 0.45f + 1, k = Mth.invSqrt(x * x * 0.2f + ny * ny + z * z * 0.2f);
            to.setNormal(x * 0.45f * k, ny * k, z * 0.45f * k);
            return this;
        }
    }

    /** Модель-часть в текущей позе (блоки, начало — угол блока). */
    private static void part(String name, BlockState state, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        var model = mc.getModelManager().getModel(id(name));
        for (RenderType t : model.getRenderTypes(state, RandomSource.create(42), ModelData.EMPTY))
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderTypeHelper.getEntityRenderType(t, false)), state, model,
                    1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, t);
    }

    // ---------- свечи ----------

    /** Места свечей (пиксели от середины, низ свечи) для одной, двух, трёх и четырёх. */
    private static final float[][][] CANDLES = {
            {{0, 5, 0}},
            {{-2.7f, 6.2f, -1.1f}, {2.5f, 4.1f, 1.3f}},
            {{-3.1f, 5.4f, 1.6f}, {0.5f, 7.3f, -2.9f}, {2.9f, 3.9f, 1.9f}},
            {{-3.4f, 5.1f, 0.6f}, {-0.3f, 7.6f, -3.2f}, {3.3f, 5.9f, -0.5f}, {0.6f, 3.5f, 3.2f}}};

    static void candles(DecorBlockEntity be, DeviceFx.F f) {
        BlockState s = be.getBlockState();
        float[][] places = CANDLES[s.getValue(MovingBlock.FloatingCandles.CANDLES) - 1];
        for (int i = 0; i < places.length; i++) {
            float[] p = places[i];
            float bob = Mth.sin(f.t * 0.9f + i * 1.9f) * 0.55f, x = 8 + p[0], y = p[1] + bob, z = 8 + p[2];
            f.pose.pushPose();
            f.pose.translate(x, y, z);
            f.pose.mulPose(Axis.YP.rotationDegrees(i * 67 + Mth.sin(f.t * 0.5f + i) * 8));
            f.pose.translate(-8, 0, -8);
            f.pose.scale(16, 16, 16);
            part("floating_candle", s, f.pose, t -> new Soft(f.buffers.getBuffer(t)), f.light);
            f.pose.popPose();
            if (!s.getValue(MovingBlock.LIT)) continue;
            float flick = 1 + 0.10f * Mth.sin(f.t * 11 + i * 2.3f) + 0.06f * Mth.sin(f.t * 17.3f + i);
            flame(f, x, y + 6.35f, z, 1.15f, 1.5f * flick);
            f.halo(0xFFB45A, 0.34f * flick, x, y + 6.6f, z, 5.2f);
        }
    }

    /** Огонёк: ванильный язычок пламени лицом к камере, вертикально. */
    private static void flame(DeviceFx.F f, float x, float y, float z, float w, float h) {
        TextureAtlasSprite sp = ((TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES))
                .getSprite(ResourceLocation.withDefaultNamespace("flame"));
        f.pose.pushPose();
        f.pose.translate(x, y, z);
        f.pose.mulPose(Axis.YP.rotationDegrees(180 - Minecraft.getInstance().gameRenderer.getMainCamera().getYRot()));
        VertexConsumer vc = f.buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_PARTICLES));
        var last = f.pose.last();
        float[][] c = {{-w, 0, sp.getU0(), sp.getV1()}, {w, 0, sp.getU1(), sp.getV1()}, {w, 2 * h, sp.getU1(), sp.getV0()}, {-w, 2 * h, sp.getU0(), sp.getV0()}};
        for (float[] v : c)
            vc.addVertex(last, v[0], v[1], 0).setColor(-1).setUv(v[2], v[3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(last, 0, 1, 0);
        f.pose.popPose();
    }

    // ---------- люстра ----------

    static void chandelier(DecorBlockEntity be, DeviceFx.F f) {
        BlockState s = be.getBlockState();
        boolean lit = s.getValue(MovingBlock.LIT);
        float deg = lit ? f.t * 14 : 0, bob = lit ? Mth.sin(f.t * 0.8f) * 0.35f : -0.6f;
        f.pose.pushPose();
        f.pose.translate(8, bob, 8);
        f.pose.mulPose(Axis.YP.rotationDegrees(deg));
        f.pose.translate(-8, 0, -8);
        if (lit) for (int i = 0; i < 6; i++) {
            float a = i * Mth.TWO_PI / 6;
            f.halo(0x9ADFFF, 0.30f + 0.06f * Mth.sin(f.t * 2 + i), 8 + 5.6f * Mth.cos(a), 5.2f, 8 + 5.6f * Mth.sin(a), 4.2f);
        }
        f.pose.scale(16, 16, 16);
        part(lit ? "ether_chandelier_ring" : "ether_chandelier_ring_dim", s, f.pose, f.buffers, lit ? LightTexture.FULL_BRIGHT : f.light);
        f.pose.popPose();
        if (lit) f.halo(0xBFEFFF, 0.42f, 8, 6.4f, 8, 7.5f);
    }

    // ---------- армиллярная сфера ----------

    private static final float CY = 9.6f;

    private static void ring(DeviceFx.F f, BlockState s, String name, float yaw, float tilt, float spin, int light) {
        f.pose.pushPose();
        f.pose.translate(8, CY, 8);
        f.pose.mulPose(Axis.YP.rotationDegrees(yaw));
        f.pose.mulPose(Axis.ZP.rotationDegrees(tilt));
        f.pose.mulPose(Axis.YP.rotationDegrees(spin));
        f.pose.translate(-8, -8, -8);
        f.pose.scale(16, 16, 16);
        part(name, s, f.pose, f.buffers, light);
        f.pose.popPose();
    }

    static void sphere(DecorBlockEntity be, DeviceFx.F f) {
        BlockState s = be.getBlockState();
        float slow = f.t * 6;
        ring(f, s, "armillary_meridian", slow, 90, 0, f.light);
        ring(f, s, "armillary_equator", slow, 0, 0, f.light);
        ring(f, s, "armillary_ecliptic", slow * 1.7f, 23.5f, slow * 2, f.light);
        // солнце и луна на своём круге: где они на небе, там и здесь (восток — +x)
        float a = f.level.getTimeOfDay(0) * Mth.TWO_PI;
        orb(f, s, "armillary_sun", a, 0xFFD070, 0.5f, 1f);
        float phase = Math.abs(4 - f.level.getMoonPhase()) / 4f;  // 1 — полнолуние
        orb(f, s, "armillary_moon", a + Mth.PI, 0xBFD8FF, 0.12f + 0.3f * phase, 0.75f + 0.25f * phase);
    }

    private static void orb(DeviceFx.F f, BlockState s, String name, float a, int rgb, float k, float size) {
        float x = 8 - Mth.sin(a) * 4.9f, y = CY + Mth.cos(a) * 4.9f;
        f.halo(rgb, k, x, y, 8, 3.4f);
        f.pose.pushPose();
        f.pose.translate(x, y, 8);
        f.pose.scale(size, size, size);
        f.pose.mulPose(Axis.YP.rotationDegrees(f.t * 30));
        f.pose.translate(-8, -8, -8);
        f.pose.scale(16, 16, 16);
        part(name, s, f.pose, f.buffers, LightTexture.FULL_BRIGHT);
        f.pose.popPose();
    }

    // ---------- телескоп ----------

    static void telescope(DecorBlockEntity be, DeviceFx.F f) {
        BlockState s = be.getBlockState();
        float want = Float.isNaN(be.aim()) ? s.getValue(TelescopeBlock.FACING).toYRot() : be.aim();
        if (Float.isNaN(be.shownAim)) be.shownAim = want;
        be.shownAim += Mth.wrapDegrees(want - be.shownAim) * 0.03f;
        f.pose.pushPose();
        f.pose.translate(8, 12.2f, 8);
        f.pose.mulPose(Axis.YP.rotationDegrees(f.yRot - be.shownAim)); // поворот блока DeviceFx уже сделал — снять
        f.pose.mulPose(Axis.XP.rotationDegrees(58));
        f.pose.translate(-8, -8, -8);
        f.pose.scale(16, 16, 16);
        part("telescope_tube", s, f.pose, f.buffers, f.light);
        f.pose.popPose();
    }

    /** Одна мебель — одна отрисовка: по блоку. */
    static void moving(DecorBlockEntity be, DeviceFx.F f) {
        var b = be.getBlockState().getBlock();
        if (b instanceof MovingBlock.FloatingCandles) candles(be, f);
        else if (b instanceof MovingBlock.Chandelier) chandelier(be, f);
        else if (b instanceof MovingBlock.ArmillarySphere) sphere(be, f);
        else if (b instanceof TelescopeBlock) telescope(be, f);
    }

    static void movingTick(DecorBlockEntity be, DeviceFx.F f, RandomSource rnd) {
        BlockState s = be.getBlockState();
        if (s.getBlock() instanceof MovingBlock.Chandelier && s.getValue(MovingBlock.LIT) && rnd.nextInt(26) == 0) {
            double a = rnd.nextDouble() * Math.PI * 2;
            f.glow(0x9ADFFF, 8 + (float) Math.cos(a) * 5.6f, 3.6f, 8 + (float) Math.sin(a) * 5.6f, 0, -0.012, 0, 0.5f);
        }
    }

    // ---------- вещи напоказ ----------

    static final class Show implements BlockEntityRenderer<ShowBlockEntity> {
        @Override
        public void render(ShowBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            if (be.getLevel() == null) return;
            BlockState s = be.getBlockState();
            boolean shelf = s.getBlock() instanceof ShowBlock.WallShelf;
            float t = be.getLevel().getGameTime() + partial;
            for (int i = 0; i < be.items().size(); i++) {
                ItemStack item = be.item(i);
                if (item.isEmpty()) continue;
                pose.pushPose();
                if (shelf) {
                    Direction d = s.getValue(ShowBlock.WallShelf.FACING);
                    pose.translate(0.5, 0, 0.5);
                    pose.mulPose(Axis.YP.rotationDegrees(180 - d.toYRot()));
                    boolean solid = Minecraft.getInstance().getItemRenderer().getModel(item, be.getLevel(), null, 0).isGui3d();
                    // вещь стоит на доске: объёмный блок ниже плоского значка
                    pose.translate(0.5 - (i + 0.5) / 3, solid ? 0.475 : 0.52, 0.27);
                    if (!solid) pose.mulPose(Axis.XP.rotationDegrees(-8));
                    pose.scale(solid ? 0.42f : 0.3f, solid ? 0.42f : 0.3f, solid ? 0.42f : 0.3f);
                } else {
                    pose.translate(0.5, 0.60 + Mth.sin(t / 14) * 0.02, 0.5);
                    pose.mulPose(Axis.YP.rotationDegrees(t * 1.4f));
                    pose.scale(0.46f, 0.46f, 0.46f);
                }
                Minecraft.getInstance().getItemRenderer().renderStatic(item, ItemDisplayContext.FIXED, light, overlay, pose, buffers, be.getLevel(), i);
                pose.popPose();
            }
        }

        @Override
        public AABB getRenderBoundingBox(ShowBlockEntity be) {
            return new AABB(be.getBlockPos()).inflate(0.4);
        }
    }

    static void register(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Reg.DECOR_BE.get(), ctx -> new DeviceFx.Renderer<>(DecorRenderer::moving, DecorRenderer::movingTick));
        event.registerBlockEntityRenderer(Reg.SHOW_BE.get(), ctx -> new Show());
        event.registerEntityRenderer(Reg.SEAT.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
    }
}
