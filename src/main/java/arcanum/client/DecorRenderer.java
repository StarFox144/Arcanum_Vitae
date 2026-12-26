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

/** Подвижные части мебели (п. 4.128, движения — п. 4.139): свечи с огоньками, кольцо люстры, сфера, труба телескопа, вещи на витрине и полке. */
final class DecorRenderer {
    private DecorRenderer() {}

    /** Модели, которых нет ни у блока, ни у предмета: их зовёт только этот рендер. */
    private static final String[] PARTS = {"floating_candle", "ether_chandelier_ring", "ether_chandelier_ring_dim", "armillary_equator", "armillary_meridian",
            "armillary_ecliptic", "armillary_sun", "armillary_moon", "telescope_tube"};

    static void registerModels(ModelEvent.RegisterAdditional event) {
        for (String s : PARTS) event.register(id(s));
        event.register(HookRenderer.FLOAT);
    }

    private static ModelResourceLocation id(String name) {
        return ModelResourceLocation.standalone(ArcanumMod.rl("block/" + name));
    }

    /** Плавные переходы одной мебели (п. 4.139): насколько разгорелась, на сколько повернулась, когда переключили. */
    private static final class Motion {
        /** 0 — погашена, 1 — горит вовсю. */
        float power;
        /** Накопленный поворот, градусы. */
        float turn;
        /** Тактов с последнего переключения. */
        float since = 1000;
        private boolean on;
        private double seen;

        /** Шаг к состоянию on; возвращает, сколько тактов прошло с прошлого кадра. */
        float step(double now, boolean on, float ticks) {
            float dt = (float) Mth.clamp(now - seen, 0, 5);
            seen = now;
            if (on != this.on) since = 0;
            else since = Math.min(1000, since + dt);
            this.on = on;
            power = Mth.clamp(power + (on ? dt : -dt) / ticks, 0, 1);
            return dt;
        }
    }

    private static final java.util.Map<net.minecraft.world.level.block.entity.BlockEntity, Motion> MOTION = new java.util.WeakHashMap<>();

    /** Мебель, которую видят впервые, уже стоит в своём состоянии: разгорается только то, что переключили на глазах. */
    private static Motion motion(net.minecraft.world.level.block.entity.BlockEntity be, double now, boolean on) {
        return MOTION.computeIfAbsent(be, k -> {
            Motion m = new Motion();
            m.power = on ? 1 : 0;
            m.on = on;
            m.seen = now;
            return m;
        });
    }

    private static float smooth(float k) {
        k = Mth.clamp(k, 0, 1);
        return k * k * (3 - 2 * k);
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
        boolean lit = s.getValue(MovingBlock.LIT);
        double now = f.clock * 20.0;
        Motion m = motion(be, now, lit);
        m.step(now, lit, 22);
        for (int i = 0; i < places.length; i++) {
            float[] p = places[i];
            float on = smooth(m.power * 2.2f - i * 0.4f);   // загораются одна за другой, погасшие опускаются
            float bob = Mth.sin(f.t * 0.9f + i * 1.9f) * (0.25f + 0.3f * on) - 0.9f * (1 - on), x = 8 + p[0], y = p[1] + bob, z = 8 + p[2];
            f.pose.pushPose();
            f.pose.translate(x, y, z);
            f.pose.mulPose(Axis.YP.rotationDegrees(i * 67 + Mth.sin(f.t * 0.5f + i) * 8));
            f.pose.translate(-8, 0, -8);
            f.pose.scale(16, 16, 16);
            part("floating_candle", s, f.pose, t -> new Soft(f.buffers.getBuffer(t)), f.light);
            f.pose.popPose();
            if (on < 0.03f) continue;
            float flare = lit ? 0.45f * Mth.sin(Mth.PI * Mth.clamp((m.since - i * 4) / 12f, 0, 1)) : 0;   // вспыхивает чуть выше обычного
            float flick = 1 + 0.10f * Mth.sin(f.t * 11 + i * 2.3f) + 0.06f * Mth.sin(f.t * 17.3f + i) + flare;
            flame(f, x, y + 6.35f, z, 1.15f * (0.4f + 0.6f * on), 1.5f * flick * on);
            f.halo(0xFFB45A, 0.34f * flick * on, x, y + 6.6f, z, 5.2f);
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
        double now = f.clock * 20.0;
        Motion m = motion(be, now, lit);
        float dt = m.step(now, lit, 34), k = smooth(m.power);
        m.turn = (m.turn + dt * 0.7f * k) % 360f;
        // щелчок качнул кольцо; разгораясь, оно всплывает и раскручивается, погаснув — оседает
        float sway = 7f * (float) Math.exp(-m.since * 0.045f) * Mth.sin(m.since * 0.28f), bob = Mth.lerp(k, -0.6f, Mth.sin(f.t * 0.8f) * 0.35f);
        f.pose.pushPose();
        f.pose.translate(8, 14, 8);
        f.pose.mulPose(Axis.ZP.rotationDegrees(sway));
        f.pose.translate(0, bob - 14, 0);
        f.pose.mulPose(Axis.YP.rotationDegrees(m.turn));
        f.pose.translate(-8, 0, -8);
        if (k > 0.02f) for (int i = 0; i < 6; i++) {
            float a = i * Mth.TWO_PI / 6;
            f.halo(0x9ADFFF, (0.30f + 0.06f * Mth.sin(f.t * 2 + i)) * k, 8 + 5.55f * Mth.cos(a), 5.0f, 8 + 5.55f * Mth.sin(a), 4.2f);
        }
        f.pose.scale(16, 16, 16);
        boolean bright = k > 0.35f;
        part(bright ? "ether_chandelier_ring" : "ether_chandelier_ring_dim", s, f.pose, f.buffers, bright ? LightTexture.FULL_BRIGHT : f.light);
        f.pose.popPose();
        if (k > 0.02f) f.halo(0xBFEFFF, 0.42f * k + (lit ? 0.35f * Mth.sin(Mth.PI * Mth.clamp((m.since - 14) / 20f, 0, 1)) : 0), 8, 6.4f, 8, 7.5f);
    }

    // ---------- армиллярная сфера ----------

    private static final float CY = 10f;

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
        // раскрученная рукой сфера летит быстро и плавно возвращается к своему ходу
        double now = f.clock * 20.0;
        Motion m = motion(be, now, false);
        float dt = m.step(now, false, 60), push = be.push(f.level.getGameTime());
        m.turn = (m.turn + dt * 14f * push * push) % 3600f;   // 3600 делится на оба хода колец без скачка
        float slow = f.t * 6 + m.turn;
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
        part(name, s, f.pose, t -> new Soft(f.buffers.getBuffer(t)), LightTexture.FULL_BRIGHT); // светится сам: боковые грани не сереют
        f.pose.popPose();
    }

    // ---------- телескоп ----------

    static void telescope(DecorBlockEntity be, DeviceFx.F f) {
        BlockState s = be.getBlockState();
        float want = Float.isNaN(be.aim()) ? s.getValue(TelescopeBlock.FACING).toYRot() : be.aim();
        if (Float.isNaN(be.shownAim)) be.shownAim = want;
        be.shownAim += Mth.wrapDegrees(want - be.shownAim) * 0.03f;
        // ночью труба медленно водит по небу, днём стоит
        double now = f.clock * 20.0;
        boolean night = f.level.getTimeOfDay(0) > 0.27f && f.level.getTimeOfDay(0) < 0.73f;
        Motion m = motion(be, now, night);
        m.step(now, night, 60);
        float look = smooth(m.power), yaw = 5f * look * Mth.sin(f.t * 0.23f), pitch = 4f * look * Mth.sin(f.t * 0.17f + 1);
        f.pose.pushPose();
        f.pose.translate(8, 12.2f, 8);
        f.pose.mulPose(Axis.YP.rotationDegrees(f.yRot - be.shownAim + yaw)); // поворот блока DeviceFx уже сделал — снять
        f.pose.mulPose(Axis.XP.rotationDegrees(58 + pitch));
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
        Motion m = MOTION.get(be);
        if (m != null && !m.on && m.since < 16 && s.getBlock() instanceof MovingBlock.FloatingCandles) { // погасили — над фитилями тянется дымок
            float[][] places = CANDLES[s.getValue(MovingBlock.FloatingCandles.CANDLES) - 1];
            float[] p = places[rnd.nextInt(places.length)];
            f.particle(net.minecraft.core.particles.ParticleTypes.SMOKE, 8 + p[0], p[1] + 6.4f, 8 + p[2], 0, 0.012, 0);
        }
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
            if (s.getBlock() instanceof arcanum.angling.AquariumBlock) {
                tank(be, s, partial, pose, buffers, light);
                return;
            }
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
                    pose.translate(0.5 - (i + 0.5) / 3, solid ? 0.4625 : 0.5075, 0.27);
                    if (!solid) pose.mulPose(Axis.XP.rotationDegrees(-8));
                    pose.scale(solid ? 0.42f : 0.3f, solid ? 0.42f : 0.3f, solid ? 0.42f : 0.3f);
                } else { // подойдёшь ближе — вещь приподнимется и закружится быстрее
                    double now = be.getLevel().getGameTime() % 720000L + partial;
                    boolean near = be.getLevel().hasNearbyAlivePlayer(be.getBlockPos().getX() + 0.5, be.getBlockPos().getY() + 0.5, be.getBlockPos().getZ() + 0.5, 2.6);
                    Motion m = motion(be, now, near);
                    float dt = m.step(now, near, 18), k = smooth(m.power), size = 0.46f + 0.05f * k;
                    m.turn = (m.turn + dt * (1.4f + 2f * k)) % 360f;
                    pose.translate(0.5, 0.60 + 0.03 * k + Mth.sin(t / 14) * 0.02, 0.5);
                    pose.mulPose(Axis.YP.rotationDegrees(m.turn));
                    pose.scale(size, size, size);
                }
                Minecraft.getInstance().getItemRenderer().renderStatic(item, ItemDisplayContext.FIXED, light, overlay, pose, buffers, be.getLevel(), i);
                pose.popPose();
            }
        }

        /** Аквариум (п. 4.146): каждая рыба ходит по своему кругу на своей глубине; где аквариумы срослись — заплывает к соседям. */
        private static void tank(ShowBlockEntity be, BlockState s, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            float t = be.getLevel().getGameTime() % 720000L + partial;
            long seed = be.getBlockPos().asLong() * 31;
            for (int i = 0; i < be.items().size(); i++) {
                if (!(be.item(i).getItem() instanceof arcanum.angling.FishItem f)) continue;
                float len = Math.min(0.62f, FishArt.length(arcanum.angling.FishItem.size(be.item(i))) * 0.52f), room = 0.40f - len * 0.30f, own = (seed >> i * 5 & 31) / 31f;
                float x0 = 0.5f - room, x1 = 0.5f + room, z0 = x0, z1 = x1;
                for (Direction d : Direction.Plane.HORIZONTAL)
                    if (s.getValue(arcanum.angling.AquariumBlock.JOINED.get(d))) switch (d) {
                        case WEST -> x0 -= 0.45f;
                        case EAST -> x1 += 0.45f;
                        case NORTH -> z0 -= 0.45f;
                        default -> z1 += 0.45f;
                    }
                float rx = (x1 - x0) / 2, rz = (z1 - z0) / 2, dir = (seed >> i * 7 & 1) == 0 ? 1 : -1;
                // то быстрее, то медленнее: фаза бежит неровно
                float a = own * Mth.TWO_PI + dir * (t * 0.018f / (0.6f + rx + rz) + 0.55f * Mth.sin(t * 0.011f + own * 9)), v = dir * (0.018f / (0.6f + rx + rz) + 0.55f * 0.011f * Mth.cos(t * 0.011f + own * 9));
                float x = (x0 + x1) / 2 + rx * Mth.cos(a), z = (z0 + z1) / 2 + rz * Mth.sin(a), y = 0.40f + 0.13f * i + 0.03f * Mth.sin(t * 0.04f + i * 2 + own * 5);
                float go = Math.signum(v) == 0 ? 1 : Math.signum(v), yaw = (float) (Mth.atan2(-rx * Mth.sin(a) * go, rz * Mth.cos(a) * go) * Mth.RAD_TO_DEG);
                pose.pushPose();
                pose.translate(x, y, z);
                pose.mulPose(Axis.YP.rotationDegrees(yaw));
                FishArt.draw(pose, buffers, f.fish, len, t * 0.32f + i * 2, 0.55f + 14 * Math.abs(v), go * 0.28f, FishArt.lit(light));
                pose.popPose();
            }
        }

        @Override
        public AABB getRenderBoundingBox(ShowBlockEntity be) {
            return new AABB(be.getBlockPos()).inflate(0.8);
        }
    }

    static void register(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Reg.DECOR_BE.get(), ctx -> new DeviceFx.Renderer<>(DecorRenderer::moving, DecorRenderer::movingTick));
        event.registerBlockEntityRenderer(Reg.SHOW_BE.get(), ctx -> new Show());
        event.registerEntityRenderer(Reg.SEAT.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
    }
}
