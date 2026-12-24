package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.content.CrucibleBlock;
import arcanum.content.CrucibleBlockEntity;
import arcanum.content.WideTable;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.logistics.DistillerBlockEntity;
import arcanum.logistics.EssenceJarBlock;
import arcanum.logistics.EssenceJarBlockEntity;
import arcanum.logistics.FilterColumnBlockEntity;
import arcanum.logistics.SiphonBlockEntity;
import arcanum.ritual.PedestalBlockEntity;
import arcanum.ritual.RitualMatrixBlockEntity;
import arcanum.staff.AuralStandBlockEntity;
import arcanum.ward.AbsorberTotemBlockEntity;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Живые устройства и столы (п. 4.53): движущиеся детали поверх запечённых моделей и частицы.
 * <ul>
 *   <li>общие детали — из {@code fx/<модель>.json} (их пишет GenArt и убирает из неподвижной модели): искры кружат
 *       вокруг устройства и покачиваются, кольца знаков вращаются, кристаллы и ядра крутятся и парят;</li>
 *   <li>свои детали у каждого устройства (гироскоп Матрицы, волшебное письмо на столе, голограмма рун на верстаке,
 *       пар в сифоне, струйки Скверны у тотема…), их скорость и яркость зависят от состояния (кипит, работает,
 *       идёт ритуал, полон);</li>
 *   <li>частицы — раз в тик, пока устройство рисуется (то есть видно): пар, пламя, руны, эссенция, Скверна.</li>
 * </ul>
 * Координаты — пиксели модели (0…16, у широких столов x до 32 — вторая половина справа), как в GenArt.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class DeviceFx {
    private DeviceFx() {}

    static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    static final ResourceLocation VIOLET = ArcanumMod.rl("block/arcane_violet"), CYAN = ArcanumMod.rl("block/arcane_cyan"),
            GOLD = ArcanumMod.rl("block/arcane_gold"), BRASS = ArcanumMod.rl("block/crucible_brass");
    static final int FULL = 0xF000F0;
    /** п. 4.76: ореол (мягкий свет) и рунный круг — свои текстуры, рисуются аддитивно (RenderType.eyes). */
    static final ResourceLocation HALO = ArcanumMod.rl("textures/fx/halo.png"), RUNE_CIRCLE = ArcanumMod.rl("textures/fx/rune_circle.png"),
            RIPPLE = ArcanumMod.rl("textures/fx/ripple.png");

    // ---------- детали из fx/<модель>.json ----------

    record Part(String kind, ResourceLocation sprite, float[] from, float[] to, boolean rot45, boolean glow,
                float y, float r, float t, float cx, float cz) {}

    private static final Map<String, List<Part>> PARTS = new HashMap<>();

    static List<Part> parts(String model) {
        return PARTS.computeIfAbsent(model, DeviceFx::load);
    }

    private static List<Part> load(String model) {
        var res = Minecraft.getInstance().getResourceManager().getResource(ArcanumMod.rl("fx/" + model + ".json"));
        if (res.isEmpty()) return List.of();
        List<Part> out = new ArrayList<>();
        try (Reader reader = res.get().openAsReader()) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            for (JsonElement el : root.getAsJsonArray("fx")) {
                JsonObject o = el.getAsJsonObject();
                String kind = o.get("kind").getAsString();
                ResourceLocation sprite = ResourceLocation.parse(o.get("sprite").getAsString());
                if (kind.equals("ring")) {
                    var c = o.getAsJsonArray("c");
                    out.add(new Part(kind, sprite, null, null, false, true, o.get("y").getAsFloat(), o.get("r").getAsFloat(),
                            o.get("t").getAsFloat(), c.get(0).getAsFloat(), c.get(1).getAsFloat()));
                } else {
                    out.add(new Part(kind, sprite, vec(o, "from"), vec(o, "to"), o.get("rot45").getAsBoolean(),
                            !o.has("glow") || o.get("glow").getAsBoolean(), 0, 0, 0, 0, 0));
                }
            }
        } catch (Exception e) {
            ArcanumMod.LOG.warn("fx/{}.json: {}", model, e.toString());
        }
        return out;
    }

    private static float[] vec(JsonObject o, String key) {
        var a = o.getAsJsonArray(key);
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    @SubscribeEvent
    static void onReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) rm -> PARTS.clear());
    }

    // ---------- кадр: поза в пикселях модели, время, свет ----------

    public static final class F {
        final PoseStack pose;
        final MultiBufferSource buffers;
        final int light;
        /** Секунды (с долей тика) и сдвиг фазы, чтобы соседние устройства не двигались в такт. */
        final float t;
        final Level level;
        final BlockPos pos;
        /** Поворот модели по горизонтали (градусы, как y в blockstate). */
        final float yRot;

        F(PoseStack pose, MultiBufferSource buffers, int light, Level level, BlockPos pos, float partial, float yRot) {
            this.pose = pose;
            this.buffers = buffers;
            this.light = light;
            this.level = level;
            this.pos = pos;
            this.yRot = yRot;
            this.t = (level.getGameTime() + partial) / 20f + (Mth.murmurHash3Mixer((int) pos.asLong()) & 1023) / 97f;
        }

        static TextureAtlasSprite sprite(ResourceLocation id) {
            return Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(id);
        }

        /** Брусок с текстурой из атласа блоков: центр, полуразмеры, поворот вокруг своей вертикали. */
        void box(ResourceLocation sprite, float cx, float cy, float cz, float hx, float hy, float hz, float spinY, boolean glow) {
            if (hx <= 0.01f || hy <= 0.01f) return;
            TextureAtlasSprite s = sprite(sprite);
            pose.pushPose();
            pose.translate(cx, cy, cz);
            if (spinY != 0f) pose.mulPose(Axis.YP.rotationDegrees(spinY));
            cube(pose.last(), buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS)), -hx, -hy, -hz, hx, hy, hz,
                    s.getU0(), s.getV0(), s.getU1(), s.getV1(), -1, glow ? FULL : light);
            pose.popPose();
        }

        /** Светящийся полупрозрачный брусок цвета argb (эссенция, ореол, пар). */
        void tint(int argb, float cx, float cy, float cz, float hx, float hy, float hz, float spinY) {
            if (hx <= 0.01f || hy <= 0.01f || (argb >>> 24) == 0) return;
            pose.pushPose();
            pose.translate(cx, cy, cz);
            if (spinY != 0f) pose.mulPose(Axis.YP.rotationDegrees(spinY));
            cube(pose.last(), buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE)), -hx, -hy, -hz, hx, hy, hz, 0, 0, 1, 1, argb, FULL);
            pose.popPose();
        }

        /** Искра-знак: светящийся кубик с гранями «искры» нужного цвета, повёрнутый на 45° и крутящийся. */
        void mote(ResourceLocation sprite, float x, float y, float z, float size) {
            box(sprite, x, y, z, size / 2, size / 2, size / 2, 45f + t * 90f, true);
        }

        /** п. 4.106: круглое кольцо из звеньев в плоскости xz вокруг текущего начала координат (вместо квадратной рамки). */
        void roundRing(ResourceLocation sprite, float r, float th, boolean glow) {
            int n = Math.max(12, (int) (r * 2.6f));
            float h = th / 2, seg = r * (float) Math.tan(Math.PI / n) + 0.04f;
            for (int k = 0; k < n; k++) {
                float a = k * Mth.TWO_PI / n;
                box(sprite, (r - h) * Mth.cos(a), 0, (r - h) * Mth.sin(a), h, h, seg, -a * Mth.RAD_TO_DEG, glow);
            }
        }

        /** Квадратная рамка (как arcane_ring) в плоскости xz вокруг текущего начала координат. */
        void squareRing(ResourceLocation sprite, float r, float th, boolean glow) {
            float h = th / 2;
            box(sprite, 0, 0, -r + h, r, h, h, 0, glow);
            box(sprite, 0, 0, r - h, r, h, h, 0, glow);
            box(sprite, -r + h, 0, 0, h, h, r - th, 0, glow);
            box(sprite, r - h, 0, 0, h, h, r - th, 0, glow);
        }

        /**
         * Ореол (п. 4.76): мягкий свет, обращённый к камере, — цвет прибавляется к фону (как свечение в темноте).
         * k — сила 0…1 (яркость — в самом цвете: смешивание сложением), size — радиус в пикселях модели.
         */
        void halo(int rgb, float k, float x, float y, float z, float size) {
            if (k <= 0.01f || size <= 0.01f) return;
            pose.pushPose();
            pose.translate(x, y, z);
            pose.mulPose(Axis.YP.rotationDegrees(yRot)); // снять поворот широкого стола — к камере
            pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
            flat(pose.last(), buffers.getBuffer(RenderType.eyes(HALO)), size, scaled(rgb, k));
            pose.popPose();
        }

        /**
         * Ореол в плоскости стены xy (п. 4.124), лицом к стороне side (−1 — к −z): повёрнутый к камере резался бы о завесу
         * врат, что пишет глубину, — поперёк неё шла видимая граница.
         */
        void wall(int rgb, float k, float x, float y, float z, float size, float side) {
            if (k <= 0.01f || size <= 0.01f) return;
            pose.pushPose();
            pose.translate(x, y, z);
            if (side < 0) pose.mulPose(Axis.YP.rotationDegrees(180));
            flat(pose.last(), buffers.getBuffer(RenderType.eyes(HALO)), size, scaled(rgb, k));
            pose.popPose();
        }

        /** Рунный круг на полу (п. 4.76): плоскость xz на высоте y, повёрнут на deg; r — радиус в пикселях. */
        void circle(int rgb, float k, float cx, float y, float cz, float r, float deg) {
            if (k <= 0.01f) return;
            pose.pushPose();
            pose.translate(cx, y, cz);
            pose.mulPose(Axis.YP.rotationDegrees(deg));
            pose.mulPose(Axis.XP.rotationDegrees(90));
            flat(pose.last(), buffers.getBuffer(RenderType.eyes(RUNE_CIRCLE)), r, scaled(rgb, k));
            pose.popPose();
        }

        /** Отсвет на полу (п. 4.132): мягкое пятно радиуса r на плоскости xz. */
        void pool(int rgb, float k, float cx, float y, float cz, float r) {
            if (k <= 0.01f || r <= 0.05f) return;
            pose.pushPose();
            pose.translate(cx, y, cz);
            pose.mulPose(Axis.XP.rotationDegrees(90));
            flat(pose.last(), buffers.getBuffer(RenderType.eyes(HALO)), r, scaled(rgb, k));
            pose.popPose();
        }

        /** Рябь (п. 4.106): мягкое кольцо радиуса r на плоскости xz на высоте y. */
        void ripple(int rgb, float k, float cx, float y, float cz, float r) {
            if (k <= 0.01f || r <= 0.05f) return;
            pose.pushPose();
            pose.translate(cx, y, cz);
            pose.mulPose(Axis.XP.rotationDegrees(90));
            flat(pose.last(), buffers.getBuffer(RenderType.eyes(RIPPLE)), r, scaled(rgb, k));
            pose.popPose();
        }

        /** Огонёк (аддитивная частица) в пикселях модели. */
        void glow(int rgb, float x, float y, float z, double vx, double vy, double vz, float size) {
            Vec3 p = world(x, y, z);
            MagicLight.glow((net.minecraft.client.multiplayer.ClientLevel) level, rgb, p.x, p.y, p.z, vx, vy, vz, size);
        }

        /** Пиксели модели → мир (с поворотом широких столов). */
        Vec3 world(float x, float y, float z) {
            float dx = x - 8, dz = z - 8, a = yRot * Mth.DEG_TO_RAD;
            float wx = dx * Mth.cos(a) - dz * Mth.sin(a), wz = dx * Mth.sin(a) + dz * Mth.cos(a);
            return new Vec3(pos.getX() + (wx + 8) / 16.0, pos.getY() + y / 16.0, pos.getZ() + (wz + 8) / 16.0);
        }

        void particle(ParticleOptions type, float x, float y, float z, double vx, double vy, double vz) {
            Vec3 p = world(x, y, z);
            level.addParticle(type, p.x, p.y, p.z, vx, vy, vz);
        }
    }

    /** Цвет, умноженный на силу (для сложения цветов яркость — в самом цвете). */
    static int scaled(int rgb, float k) {
        k = Mth.clamp(k, 0f, 1f);
        int r = (int) (((rgb >> 16) & 255) * k), g = (int) (((rgb >> 8) & 255) * k), b = (int) ((rgb & 255) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Квадрат 2s×2s в плоскости xy (обе стороны) с полной текстурой. */
    static void flat(PoseStack.Pose p, VertexConsumer vc, float s, int argb) {
        quad(p, vc, argb, FULL, 0, 0, 1, 0, 0, 1, 1, -s, s, 0, -s, -s, 0, s, -s, 0, s, s, 0);
        quad(p, vc, argb, FULL, 0, 0, -1, 0, 0, 1, 1, s, s, 0, s, -s, 0, -s, -s, 0, -s, s, 0);
    }

    static void cube(PoseStack.Pose p, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1,
                     float u0, float v0, float u1, float v1, int argb, int light) {
        quad(p, vc, argb, light, 0, 1, 0, u0, v0, u1, v1, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        quad(p, vc, argb, light, 0, -1, 0, u0, v0, u1, v1, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
        quad(p, vc, argb, light, 0, 0, -1, u0, v0, u1, v1, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
        quad(p, vc, argb, light, 0, 0, 1, u0, v0, u1, v1, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
        quad(p, vc, argb, light, -1, 0, 0, u0, v0, u1, v1, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
        quad(p, vc, argb, light, 1, 0, 0, u0, v0, u1, v1, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
    }

    private static void quad(PoseStack.Pose p, VertexConsumer vc, int argb, int light, float nx, float ny, float nz,
                             float u0, float v0, float u1, float v1, float... v) {
        float[][] uv = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        for (int i = 0; i < 4; i++) {
            vc.addVertex(p, v[i * 3], v[i * 3 + 1], v[i * 3 + 2]).setColor(argb).setUv(uv[i][0], uv[i][1])
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, nx, ny, nz);
        }
    }

    // ---------- общие детали: искры кружат, кольца вращаются, кристаллы крутятся ----------

    /** speed — темп (1 — покой, больше — устройство работает). */
    static void animateParts(F f, String model, float speed) {
        List<Part> parts = parts(model);
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            switch (p.kind()) {
                case "mote" -> {
                    float cx = (p.from()[0] + p.to()[0]) / 2, cy = (p.from()[1] + p.to()[1]) / 2, cz = (p.from()[2] + p.to()[2]) / 2;
                    float size = p.to()[0] - p.from()[0];
                    float r = Mth.sqrt((cx - 8) * (cx - 8) + (cz - 8) * (cz - 8));
                    float dir = i % 2 == 0 ? 1 : -1;
                    float a = (float) Math.atan2(cz - 8, cx - 8) + dir * f.t * speed * Mth.TWO_PI / 11f;
                    float y = cy + Mth.sin(f.t * 1.3f * speed + i * 1.7f) * 0.9f;
                    f.mote(p.sprite(), 8 + r * Mth.cos(a), y, 8 + r * Mth.sin(a), size);
                }
                case "ring" -> {
                    f.pose.pushPose();
                    f.pose.translate(p.cx(), p.y() + p.t() / 2 + Mth.sin(f.t * 0.9f + i) * 0.35f, p.cz());
                    f.pose.mulPose(Axis.YP.rotationDegrees(f.t * 18f * speed * (i % 2 == 0 ? 1 : -1)));
                    f.roundRing(p.sprite(), p.r(), p.t(), true);
                    f.pose.popPose();
                }
                case "spin" -> {
                    float cx = (p.from()[0] + p.to()[0]) / 2, cy = (p.from()[1] + p.to()[1]) / 2, cz = (p.from()[2] + p.to()[2]) / 2;
                    float hx = (p.to()[0] - p.from()[0]) / 2, hy = (p.to()[1] - p.from()[1]) / 2, hz = (p.to()[2] - p.from()[2]) / 2;
                    // фаза покачивания — по оси детали: ярусы одного кристалла (п. 4.106) качаются вместе
                    float bob = Mth.sin(f.t * 1.1f * speed + cx * 0.7f + cz * 1.3f) * 0.45f;
                    f.box(p.sprite(), cx, cy + bob, cz, hx, hy, hz, (p.rot45() ? 45f : 0f) + f.t * 28f * speed, p.glow());
                }
                default -> {}
            }
        }
    }

    /** Искры, поднимающиеся спиралью от (cx, y0, cz) на высоту h; n штук, период в секундах. */
    static void spiral(F f, ResourceLocation sprite, float cx, float y0, float cz, float r, float h, int n, float period, float size) {
        for (int i = 0; i < n; i++) {
            float p = ((f.t / period + (float) i / n) % 1f + 1f) % 1f;
            float a = p * 5f + i * Mth.TWO_PI / n;
            float s = size * Mth.sin(p * Mth.PI);
            f.mote(sprite, cx + r * Mth.cos(a), y0 + p * h, cz + r * Mth.sin(a), s);
        }
    }

    /** То же цветными крупинками (п. 4.126): дымка настоя и раствора — их собственного цвета. */
    static void spiral(F f, int rgb, float cx, float y0, float cz, float r, float h, int n, float period, float size) {
        for (int i = 0; i < n; i++) {
            float p = ((f.t / period + (float) i / n) % 1f + 1f) % 1f, a = p * 5f + i * Mth.TWO_PI / n;
            float s = size * Mth.sin(p * Mth.PI);
            f.tint(argb(0xC8, i % 2 == 0 ? rgb : mix(rgb, 0xFFFFFF, 0.45f)), cx + r * Mth.cos(a), y0 + p * h, cz + r * Mth.sin(a), s, s, s, 45f + f.t * 90f);
        }
    }

    /** Кольцо из n знаков на высоте y радиуса r, вращается (угловая скорость — оборотов в секунду). */
    static void glyphRing(F f, ResourceLocation sprite, float cx, float y, float cz, float r, int n, float rps, float size) {
        for (int i = 0; i < n; i++) {
            float a = f.t * rps * Mth.TWO_PI + i * Mth.TWO_PI / n;
            f.mote(sprite, cx + r * Mth.cos(a), y + Mth.sin(f.t * 2f + i) * 0.2f, cz + r * Mth.sin(a), size);
        }
    }

    static int argb(int alpha, int rgb) {
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }

    // ---------- устройства ----------

    /** п. 4.106: высота жидкости в круглом котле по уровню (как в GenArt) и радиус её зеркала. */
    static final float[] CRUCIBLE_SURFACE = {0f, 8f, 10.5f, 13.5f}, CRUCIBLE_RADIUS = {0f, 6.2f, 6.2f, 4.7f};

    /** Цвет раствора: смесь эссенций (как оттенок воды), чуть светлее — для свечения. */
    static int solutionColor(CrucibleBlockEntity be, F f) {
        if (be.brew() != null) return mix(be.brew().color, 0xFFFFFF, 0.2f);
        if (be.total() <= 0) return 0x5AB0F0;
        return mix(Essences.mixColor(f.level.registryAccess(), be.solution(), 40), 0xFFFFFF, 0.25f);
    }

    static void crucible(CrucibleBlockEntity be, F f) {
        BlockState state = be.getBlockState();
        boolean boiling = state.getValue(CrucibleBlock.BOILING);
        animateParts(f, "crucible", boiling ? 1.8f : 1f);
        int level = state.getValue(CrucibleBlock.LEVEL);
        float pulse = 0.5f + 0.5f * Mth.sin(f.t * (boiling ? 5f : 1.6f));
        boolean essences = be.total() > 0 || be.brew() != null;
        int col = solutionColor(be, f);
        // огоньки пояса дышат, при кипении — ярче и быстрее
        for (int i = 0; i < 8; i++) {
            float a = (i * 45 + 22.5f) * Mth.DEG_TO_RAD;
            float k = (boiling ? 0.16f : 0.07f) * (0.6f + 0.4f * Mth.sin(f.t * (boiling ? 4f : 1.4f) + i * 0.8f));
            f.halo(essences ? col : 0xB070F0, k, 8 + 8.1f * Mth.cos(a), 8.8f, 8 - 8.1f * Mth.sin(a), 1.8f);
        }
        if (boiling) f.halo(0xFF8A3A, 0.22f + 0.08f * pulse, 8, 2.2f, 8, 7f);   // жар под днищем
        if (level == 0) return;
        float surface = CRUCIBLE_SURFACE[level], r = CRUCIBLE_RADIUS[level];
        f.halo(col, (essences ? 0.3f : 0.12f) + (boiling ? 0.16f : 0.06f) * pulse, 8, surface + 1.2f, 8, 9f);
        // рябь: кольца расходятся от середины к стенкам и тают
        int rings = boiling ? 3 : 2;
        for (int i = 0; i < rings; i++) {
            float p = ((f.t / (boiling ? 1.1f : 2.4f) + (float) i / rings) % 1f + 1f) % 1f;
            f.ripple(col, (essences ? 0.4f : 0.22f) * (1 - p) * (1 - p), 8, surface + 0.06f + i * 0.01f, 8, 0.6f + p * (r - 0.4f));
        }
        if (essences) {
            // водоворот: искры раствора по спирали к середине
            for (int i = 0; i < 7; i++) {
                float p = ((f.t / 3.2f + i / 7f) % 1f + 1f) % 1f;
                float a = f.t * 1.4f + i * Mth.TWO_PI / 7f + p * 3f, rr = (r - 0.8f) * (1 - p) + 0.3f;
                float sz = 0.32f * Mth.sin(p * Mth.PI) + 0.08f;
                f.tint(argb(0xC0, col), 8 + rr * Mth.cos(a), surface + 0.2f, 8 + rr * Mth.sin(a), sz, sz * 0.5f, sz, f.t * 90f);
            }
            // растворённые эссенции поднимаются над котлом дымкой их цвета
            spiral(f, col, 8, surface, 8, 2.2f, 10, 5, boiling ? 1.6f : 2.6f, 0.32f);
        }
        if (boiling) {
            // пузыри: вздуваются куполом и лопаются, на месте лопнувшего — маленькая рябь
            for (int i = 0; i < 6; i++) {
                float p = ((f.t / 0.9f + i * 0.37f) % 1f + 1f) % 1f;
                int cyc = (int) Math.floor(f.t / 0.9f + i * 0.37f);
                int h = Mth.murmurHash3Mixer(cyc * 31 + i * 977 + (int) f.pos.asLong());
                float a = (h & 1023) / 1023f * Mth.TWO_PI, rr = ((h >>> 10) & 1023) / 1023f * (r - 1.4f);
                float x = 8 + rr * Mth.cos(a), z = 8 + rr * Mth.sin(a);
                if (p < 0.8f) {
                    float s = 0.25f + 0.6f * (p / 0.8f);
                    f.tint(argb(0x70, col), x, surface + s * 0.35f, z, s, s * 0.7f, s, 0);
                    f.tint(argb(0xD0, 0xFFFFFF), x - s * 0.35f, surface + s * 0.75f, z - s * 0.35f, 0.09f, 0.09f, 0.09f, 0);
                } else {
                    f.ripple(mix(col, 0xFFFFFF, 0.4f), 0.5f * (1 - (p - 0.8f) / 0.2f), x, surface + 0.08f, z, 0.6f + (p - 0.8f) * 9f);
                }
            }
            if (essences) {
                f.circle(col, 0.32f + 0.12f * pulse, 8, 0.15f, 8, 22f, f.t * 14f);
                f.circle(mix(col, 0xFFFFFF, 0.5f), 0.2f, 8, 0.2f, 8, 13f, -f.t * 26f);
                if (be.brew() == null) glyphRing(f, VIOLET, 8, surface + 6.5f, 8, 5.5f, 6, 0.12f, 0.55f);  // знаки над кипящим раствором
                else spiral(f, col, 8, surface + 1, 8, 4.2f, 9, 6, 2.4f, 0.24f);
            }
        }
    }

    static void crucibleTick(CrucibleBlockEntity be, F f, RandomSource rnd) {
        BlockState state = be.getBlockState();
        int level = state.getValue(CrucibleBlock.LEVEL);
        if (level == 0) return;
        float surface = CRUCIBLE_SURFACE[level], r = CRUCIBLE_RADIUS[level] - 1f;
        boolean boiling = state.getValue(CrucibleBlock.BOILING);
        float a = rnd.nextFloat() * Mth.TWO_PI, rr = rnd.nextFloat() * r;
        float x = 8 + rr * Mth.cos(a), z = 8 + rr * Mth.sin(a);
        if (boiling) {
            if (rnd.nextInt(3) == 0) f.particle(ParticleTypes.BUBBLE_POP, x, surface + 0.3f, z, 0, 0.02, 0);
            if (rnd.nextInt(2) == 0) f.glow(mix(solutionColor(be, f), 0xFFFFFF, 0.6f), x, surface + 1.5f, z, 0, 0.04 + rnd.nextDouble() * 0.03, 0, 1.1f);
            if (rnd.nextInt(6) == 0) f.particle(ParticleTypes.SPLASH, x, surface + 0.4f, z, 0, 0.1, 0);
        }
        if (be.brew() != null && rnd.nextInt(2) == 0)
            f.glow(mix(be.brew().color, 0xFFFFFF, rnd.nextFloat() * 0.5f), x, surface + 1, z, 0, 0.03 + rnd.nextDouble() * 0.04, 0, 1.2f);
        if (be.total() <= 0 || rnd.nextInt(4) != 0) return;
        int col = solutionColor(be, f);
        f.particle(Reg.ESSENCE_PARTICLE.get(), x, surface + 0.5f, z, 0, 0.03, 0);
        f.glow(rnd.nextBoolean() ? col : mix(col, 0xFFFFFF, 0.5f), x, surface + 1, z, 0, 0.02 + rnd.nextDouble() * 0.02, 0, 0.8f);
    }

    static void jar(EssenceJarBlockEntity be, F f) {
        if (be.amount() <= 0 || be.essence() == null) return;
        int color = Essences.color(f.level.registryAccess(), be.essence());
        int fill = be.getBlockState().getValue(EssenceJarBlock.FILL);
        float top = 1.2f + fill * 0.95f;   // п. 4.106: как уровень жидкости в GenArt
        f.halo(color, 0.2f + 0.03f * fill + 0.06f * Mth.sin(f.t * 1.4f), 8, top * 0.6f + 1.5f, 8, 8f);
        // по зеркалу расходится рябь, со дна поднимаются пузырьки цвета эссенции
        float p0 = ((f.t / 2.8f) % 1f + 1f) % 1f;
        f.ripple(mix(color, 0xFFFFFF, 0.35f), 0.35f * (1 - p0), 8, top + 0.05f, 8, 0.4f + p0 * 4.3f);
        for (int i = 0; i < 4; i++) {
            float p = ((f.t / 2.2f + i * 0.29f) % 1f + 1f) % 1f;
            float a = i * 1.9f + Mth.sin(f.t * 0.7f + i) * 0.4f, rr = 1.2f + (i % 2) * 1.6f;
            float y = 1.4f + p * (top - 1.6f);
            if (y < top - 0.2f)
                f.tint(argb(0xB0, mix(color, 0xFFFFFF, 0.55f)), 8 + rr * Mth.cos(a), y, 8 + rr * Mth.sin(a), 0.16f, 0.16f, 0.16f, 0);
        }
        // над жидкостью кружат две капли эссенции её цвета, ядро светлее (не выше горла)
        for (int i = 0; i < 2; i++) {
            float a = f.t * 1.6f + i * Mth.PI;
            float x = 8 + 1.7f * Mth.cos(a), z = 8 + 1.7f * Mth.sin(a), y = Math.min(top + 1.3f, 10.2f) + Mth.sin(f.t * 2.3f + i * 2) * 0.4f;
            f.halo(color, 0.55f, x, y, z, 1.5f);   // капля — мягкий огонёк, а не кубик в кубике
            f.tint(argb(0xF0, mix(color, 0xFFFFFF, 0.5f)), x, y, z, 0.18f, 0.18f, 0.18f, f.t * 120f);
        }
    }

    static void pedestal(PedestalBlockEntity be, F f) {
        boolean item = !be.item().isEmpty();
        animateParts(f, "altar_pedestal", item ? 1.6f : 1f);
        if (item) {
            spiral(f, GOLD, 8, 12.5f, 8, 3.2f, 9, 3, 2.4f, 0.6f);
            float pulse = 0.5f + 0.5f * Mth.sin(f.t * 2f);
            f.halo(0xFFD870, 0.26f + 0.1f * pulse, 8, 18f, 8, 7f);
            f.circle(0xFFD870, 0.24f, 8, 0.15f, 8, 14f, f.t * 20f);
        }
    }

    static void pedestalTick(PedestalBlockEntity be, F f, RandomSource rnd) {
        if (be.item().isEmpty() || rnd.nextInt(5) != 0) return;
        // руны слетаются к предмету на пьедестале (частица летит от точки (x+dx…) к (x…))
        f.particle(Reg.RUNE_PARTICLE.get(), 8, 17, 8, (rnd.nextDouble() - 0.5) * 1.6, rnd.nextDouble() * 0.6 + 0.2, (rnd.nextDouble() - 0.5) * 1.6);
        float a = rnd.nextFloat() * Mth.TWO_PI;
        f.glow(0xFFD870, 8 + 5 * Mth.cos(a), 13, 8 + 5 * Mth.sin(a), -Mth.cos(a) * 0.01, 0.03, -Mth.sin(a) * 0.01, 0.7f);
    }

    static void matrix(RitualMatrixBlockEntity be, F f) {
        var phase = be.phase();
        boolean running = phase == RitualMatrixBlockEntity.Phase.RUNNING;
        boolean waiting = phase != RitualMatrixBlockEntity.Phase.IDLE && !running;
        float speed = running ? 1.6f + 2.4f * be.progress() : waiting ? 1.1f : 0.45f;
        animateParts(f, "ritual_matrix", speed);
        // гироскоп: две латунные рамки вокруг кристалла вращаются по разным осям
        for (int k = 0; k < 2; k++) {
            f.pose.pushPose();
            f.pose.translate(8, 8, 8);
            if (k == 0) {
                f.pose.mulPose(Axis.YP.rotationDegrees(f.t * 40f * speed));
                f.pose.mulPose(Axis.XP.rotationDegrees(90));
            } else {
                f.pose.mulPose(Axis.XP.rotationDegrees(f.t * 55f * speed));
                f.pose.mulPose(Axis.ZP.rotationDegrees(90));
            }
            f.roundRing(BRASS, k == 0 ? 4.6f : 3.9f, 0.45f, false);   // п. 4.106: кольца гироскопа круглые
            f.pose.popPose();
        }
        // ореол кристалла дышит; во время ритуала — ярче и чаще
        float pulse = 0.5f + 0.5f * Mth.sin(f.t * (running ? 6f : 2f));
        // (прежний полупрозрачный брусок-ореол читался фиолетовой коробкой вокруг кристалла — теперь мягкий свет)
        f.halo(0xE6D8FF, (running ? 0.45f : 0.22f) + 0.15f * pulse, 8, 8, 8, 4f);
        f.halo(0xC49CFF, (running ? 0.5f + 0.3f * be.progress() : 0.22f) + 0.12f * pulse, 8, 8, 8, running ? 13f : 9f);
        if (running || waiting) { // п. 4.76: рунный круг вокруг матрицы — ярче и быстрее с ходом ритуала
            float k = running ? 0.4f + 0.45f * be.progress() : 0.22f;
            f.circle(0xC49CFF, k, 8, 0.15f, 8, 34f, f.t * (running ? 24f : 8f));
            f.circle(0xFFD870, k * 0.7f, 8, 0.2f, 8, 20f, -f.t * (running ? 40f : 12f));
        }
        // круг ритуала на плите: знаки бегут по краю
        if (running || waiting) {
            glyphRing(f, VIOLET, 8, 1.9f, 8, 4.4f, 8, running ? 0.35f : 0.12f, 0.6f);
            glyphRing(f, GOLD, 8, 2.1f, 8, 2.7f, 4, running ? -0.5f : -0.18f, 0.45f);
        }
    }

    static void matrixTick(RitualMatrixBlockEntity be, F f, RandomSource rnd) {
        var phase = be.phase();
        if (phase == RitualMatrixBlockEntity.Phase.IDLE) return;
        Vec3 c = Vec3.atCenterOf(be.getBlockPos());
        int n = 0;
        // эссенции тянутся нитями от банок к кристаллу
        for (BlockPos src : be.sources()) {
            if (n++ >= 8) break;
            if (rnd.nextInt(phase == RitualMatrixBlockEntity.Phase.RUNNING ? 2 : 5) != 0) continue;
            Vec3 from = Vec3.atCenterOf(src).add(0, 0.3, 0);
            double k = 0.3 + rnd.nextDouble() * 0.7;
            f.level.addParticle(Reg.RUNE_PARTICLE.get(), c.x, c.y, c.z, (from.x - c.x) * k, (from.y - c.y) * k, (from.z - c.z) * k);
        }
        if (phase == RitualMatrixBlockEntity.Phase.RUNNING && rnd.nextInt(3) == 0) {
            f.particle(Reg.ESSENCE_PARTICLE.get(), 8 + (rnd.nextFloat() - 0.5f) * 6, 8, 8 + (rnd.nextFloat() - 0.5f) * 6, 0, 0.02, 0);
        }
        if (phase == RitualMatrixBlockEntity.Phase.RUNNING) { // огоньки поднимаются с рунного круга
            float a = rnd.nextFloat() * Mth.TWO_PI, rr = 10 + rnd.nextFloat() * 22;
            f.glow(rnd.nextBoolean() ? 0xC49CFF : 0xFFD870, 8 + rr * Mth.cos(a), 0.5f, 8 + rr * Mth.sin(a), 0, 0.03 + rnd.nextDouble() * 0.03, 0, 0.9f);
        }
    }

    static void forge(F f) {
        animateParts(f, "focus_forge", 1f);
        // линза на кронштейне светится и дышит
        float pulse = 0.5f + 0.5f * Mth.sin(f.t * 2.2f);
        f.halo(0xF0CC5A, 0.32f + 0.14f * pulse, 8, 15, 8, 8f);
        // п. 4.106: из линзы в гнездо бьёт тонкий луч, по гнезду бегут золотые круги, над наковальней — искры
        f.tint(argb((int) (70 + 60 * pulse), 0xFFE08A), 8, 12.6f, 8, 0.14f, 2.2f, 0.14f, f.t * 40f);
        for (int i = 0; i < 2; i++) {
            float p = ((f.t / 1.6f + i * 0.5f) % 1f + 1f) % 1f;
            f.ripple(0xF0CC5A, 0.5f * (1 - p), 8, 10.55f, 8, 0.6f + p * 3.2f);
        }
        for (int i = 0; i < 4; i++) {
            float p = ((f.t / 1.2f + i / 4f) % 1f + 1f) % 1f, a = i * 1.57f + f.t * 0.6f;
            float r = 0.8f + 2.6f * p, s = 0.12f * (1 - p) + 0.03f;
            f.tint(argb((int) (230 * (1 - p)), 0xFFD870), 8 + r * Mth.cos(a), 10.6f + p * 2.4f - p * p * 2.2f, 8 + r * Mth.sin(a), s, s, s, 0);
        }
    }

    static void forgeTick(F f, RandomSource rnd) {
        if (rnd.nextInt(8) != 0) return;
        f.particle(Reg.RUNE_PARTICLE.get(), 8, 11, 8, (rnd.nextDouble() - 0.5) * 0.8, rnd.nextDouble() * 0.4 + 0.2, (rnd.nextDouble() - 0.5) * 0.8);
        f.glow(0xF0CC5A, 6 + rnd.nextFloat() * 4, 15, 6 + rnd.nextFloat() * 4, 0, 0.015, 0, 0.6f);
    }

    static void filter(FilterColumnBlockEntity be, F f) {
        float fill = (float) Math.min(1.0, Math.max(0.0, be.fill()));
        animateParts(f, "filter_column", 0.8f + 1.4f * fill);
        f.halo(0x7FE0FF, 0.08f + 0.22f * fill, 8, 8, 8, 7f);
        if (!be.filters()) return;
        // п. 4.106: капли спиралью стекают в воронку, сито мерцает
        for (int i = 0; i < 6; i++) {
            float p = ((f.t / 2.4f + i / 6f) % 1f + 1f) % 1f;
            float a = i * 1.05f + p * 5f, r = 0.8f + 5.4f * (1 - p);
            float s = 0.16f + 0.1f * Mth.sin(p * Mth.PI);
            f.tint(argb((int) (210 * Mth.sin(p * Mth.PI)), 0x9CF0FF), 8 + r * Mth.cos(a), 15.3f - p * 3.4f, 8 + r * Mth.sin(a), s, s, s, f.t * 90f);
        }
        f.ripple(0x9CF0FF, 0.3f + 0.1f * Mth.sin(f.t * 2f), 8, 11.75f, 8, 3.6f + 0.4f * Mth.sin(f.t * 1.3f));
        // из крана капает: капля набухает на носике, срывается, на полу расходится кружок
        float q = ((f.t / 1.3f) % 1f + 1f) % 1f;
        if (q < 0.65f) {
            float s = 0.12f + 0.22f * q / 0.65f;
            f.tint(argb(0xE0, 0xB8F4FF), 8, 0.75f - s, 0.95f, s, s * 1.3f, s, 0);
        } else {
            float d = (q - 0.65f) / 0.35f;
            f.tint(argb(0xE0, 0xB8F4FF), 8, 0.4f - d * 0.4f, 0.95f, 0.3f, 0.4f, 0.3f, 0);
        }
        float w = ((f.t / 1.3f + 0.4f) % 1f + 1f) % 1f;
        f.ripple(0x9CF0FF, 0.45f * (1 - w), 8, 0.06f, 0.95f, 0.3f + w * 1.8f);
    }

    static void filterTick(FilterColumnBlockEntity be, F f, RandomSource rnd) {
        if (!be.filters() || rnd.nextInt(5) != 0) return;
        f.particle(Reg.ESSENCE_PARTICLE.get(), 7 + rnd.nextFloat() * 2, 5 + rnd.nextFloat() * 6, 7 + rnd.nextFloat() * 2, 0, 0.015, 0);
    }

    static void ward(F f) {
        animateParts(f, "purity_ward", 1f);
        f.pose.pushPose();
        f.pose.translate(8, 14.2f + Mth.sin(f.t * 1.3f) * 0.4f, 8);
        f.pose.mulPose(Axis.YP.rotationDegrees(-f.t * 30f + 45f));
        f.roundRing(CYAN, 4.6f, 0.4f, true);   // п. 4.106: кольцо над чашей круглое
        f.pose.popPose();
        float pulse = 0.5f + 0.5f * Mth.sin(f.t * 1.5f);
        f.halo(0x9CF0FF, 0.24f + 0.1f * pulse, 8, 14, 8, 8f);
        // снизу вверх по колонне поднимаются светлые кольца-волны, у кристаллов — искры
        float p = ((f.t / 2.2f) % 1f + 1f) % 1f;
        f.ripple(0x9CF0FF, 0.4f * (1 - p), 8, 0.06f, 8, 6.5f + p * 8f);
        for (int i = 0; i < 3; i++) {
            float q = ((f.t / 1.7f + i / 3f) % 1f + 1f) % 1f, a = i * 2.1f + f.t;
            f.tint(argb((int) (220 * Mth.sin(q * Mth.PI)), 0xD8F8FF), 8 + 2.2f * Mth.cos(a), 12.6f + q * 4.5f, 8 + 2.2f * Mth.sin(a),
                    0.12f, 0.12f, 0.12f, f.t * 90f);
        }
        f.circle(0x9CF0FF, 0.13f + 0.05f * pulse, 8, 0.15f, 8, 24f, -f.t * 10f);
    }

    static void totem(AbsorberTotemBlockEntity be, F f) {
        float load = Math.min(1f, be.stored() / 500f);
        animateParts(f, "absorber_totem", 1f + 2f * load);
        if (be.stored() <= 0) return;
        float pulse = 0.5f + 0.5f * Mth.sin(f.t * 2.4f);
        f.halo(0x8A3AC0, 0.1f + 0.2f * load, 8, 15.2f, 8, 9f);
        f.halo(0xD080FF, 0.12f + 0.22f * load * pulse, 8, 15.2f, 8, 4f);   // шар пустоты дышит
        // п. 4.106: струйки Скверны закручиваются и уходят в шар на макушке, по полу к тотему стягиваются кольца
        int n = 3 + (int) (load * 4);
        for (int i = 0; i < n; i++) {
            float p = ((f.t / 2.6f + (float) i / n) % 1f + 1f) % 1f;
            float r = 2.2f + 9.3f * (1 - p), a = i * Mth.TWO_PI / n + p * 4f;
            float s = 0.75f * Mth.sin(p * Mth.PI);
            float y = 15.2f + (1 - p) * (3f * Mth.sin(i * 1.7f) - 4f);
            f.tint(argb((int) (200 * Mth.sin(p * Mth.PI)), 0x3A1450), 8 + r * Mth.cos(a), y, 8 + r * Mth.sin(a), s, s, s, f.t * 90f);
        }
        float q = ((f.t / 3f) % 1f + 1f) % 1f;
        f.ripple(0x8A3AC0, 0.45f * load * q, 8, 0.06f, 8, 2f + (1 - q) * 10f);
    }

    static void totemTick(AbsorberTotemBlockEntity be, F f, RandomSource rnd) {
        if (be.stored() <= 0 || rnd.nextInt(4) != 0) return;
        float a = rnd.nextFloat() * Mth.TWO_PI, r = 18f;
        float x = 8 + r * Mth.cos(a), z = 8 + r * Mth.sin(a);
        f.particle(Reg.CORRUPTION_PARTICLE.get(), x, 10 + rnd.nextFloat() * 8, z, -Mth.cos(a) * 0.05, -0.01, -Mth.sin(a) * 0.05);
    }

    static void aural(AuralStandBlockEntity be, F f) {
        boolean staff = !be.staff().isEmpty();
        animateParts(f, "aural_stand", staff ? 1.5f : 1f);
        if (staff) {
            spiral(f, CYAN, 8, 4, 8, 3f, 20, 3, 3f, 0.55f);
            f.halo(0x7FE0FF, 0.18f + 0.06f * Mth.sin(f.t * 1.7f), 8, 22, 8, 7f);
            f.circle(0x7FE0FF, 0.2f, 8, 0.15f, 8, 13f, f.t * 16f);
        }
    }

    static void auralTick(AuralStandBlockEntity be, F f, RandomSource rnd) {
        if (be.staff().isEmpty() || rnd.nextInt(7) != 0) return;
        f.particle(Reg.ESSENCE_PARTICLE.get(), 6 + rnd.nextFloat() * 4, 10 + rnd.nextFloat() * 14, 6 + rnd.nextFloat() * 4, 0, 0.02, 0);
        f.glow(0x7FE0FF, 6 + rnd.nextFloat() * 4, 8 + rnd.nextFloat() * 16, 6 + rnd.nextFloat() * 4, 0, 0.015, 0, 0.6f);
    }

    static void lamp(F f) {
        animateParts(f, "ether_lamp", 1f);
        float pulse = 0.5f + 0.5f * Mth.sin(f.t * 1.8f);
        f.halo(0x66D4E4, 0.45f + 0.15f * pulse, 8, 7.1f, 8, 12f);
        f.halo(0xC0F4FF, 0.3f + 0.12f * pulse, 8, 7.1f, 8, 4.5f);
        // п. 4.106: внутри шара кружат три светлячка, на полу лежит круг света
        for (int i = 0; i < 3; i++) {
            float a = f.t * 1.3f + i * 2.094f, y = 7.1f + 1.5f * Mth.sin(f.t * 0.9f + i * 1.7f);
            f.tint(argb(0xE0, 0xD8FAFF), 8 + 2.7f * Mth.cos(a), y, 8 + 2.7f * Mth.sin(a), 0.16f, 0.16f, 0.16f, f.t * 90f);
        }
        f.ripple(0x66D4E4, 0.22f + 0.08f * pulse, 8, 0.05f, 8, 7.5f + pulse);
    }

    static void lampTick(F f, RandomSource rnd) {
        if (rnd.nextInt(6) == 0) f.glow(0x9CF0FF, 6 + rnd.nextFloat() * 4, 4 + rnd.nextFloat() * 6, 6 + rnd.nextFloat() * 4, 0, 0, 0, 0.5f);
        if (rnd.nextInt(14) != 0) return;
        f.particle(Reg.ESSENCE_PARTICLE.get(), 8, 15.2f, 8, (rnd.nextDouble() - 0.5) * 0.02, 0.015, (rnd.nextDouble() - 0.5) * 0.02);
    }

    // ---------- Сердце башни (п. 4.123) ----------

    /** Цвета шести осколков — по порядку TowerHeartBlockEntity.ELEMENTS. */
    private static final int[] SHARD_RGB = {0xFF7A3C, 0x4FA8FF, 0x7CCB5A, 0xBFE8FF, 0xFFF0B8, 0xB060E8};

    static void heart(arcanum.tower.TowerHeartBlockEntity be, F f) {
        boolean awake = be.awake();
        float wake = be.waking() > 0 ? 1f : 0f;
        for (int i = 0; i < SHARD_RGB.length; i++) {
            if ((be.shards() & 1 << i) == 0) continue;
            float a = (60 * i + 30) * Mth.DEG_TO_RAD, r = 5.35f, y = 4.6f, size = 0.62f;
            if (awake || wake > 0) { // осколки поднялись из гнёзд и кружат вокруг кристалла
                a += f.t * (awake ? 0.7f : 2.4f);
                r = awake ? 6.4f : 5.4f - 0.8f * Mth.sin(f.t * 2f);
                y = 9.5f + 2.2f * Mth.sin(f.t * 0.9f + i * 1.05f);
            } else y += 0.18f * Mth.sin(f.t * 1.5f + i);
            float x = 8 + r * Mth.cos(a), z = 8 - r * Mth.sin(a);
            shard(f, SHARD_RGB[i], x, y, z, size, f.t * 40f + i * 60f);
            f.halo(SHARD_RGB[i], 0.3f, x, y, z, 2.6f);
        }
        if (!awake) {
            if (wake > 0) {
                float k = 0.5f + 0.5f * Mth.sin(f.t * 9f);
                f.halo(0xB9A6FF, 0.5f + 0.4f * k, 8, 9, 8, 16f + 6f * k);
                f.circle(0xA98CFF, 0.6f, 8, 2.5f, 8, 14f, f.t * 60f);
            } else f.halo(0x7A6CC0, 0.12f + 0.05f * Mth.sin(f.t * 0.8f), 8, 9, 8, 8f); // спящее сердце едва дышит
            return;
        }
        animateParts(f, "tower_heart_lit", 1.1f);
        // удары сердца: два толчка и пауза
        float beat = (f.t * 0.55f) % 1f, k = Math.max(0, 1 - Math.abs(beat - 0.1f) * 12) + 0.6f * Math.max(0, 1 - Math.abs(beat - 0.3f) * 12);
        f.halo(0x8E78F0, 0.45f + 0.35f * k, 8, 10.4f, 8, 15f + 4f * k);
        f.halo(0xE4DCFF, 0.35f + 0.3f * k, 8, 10.4f, 8, 6f);
        f.circle(0x9C86FF, 0.4f, 8, 2.45f, 8, 13f, f.t * 14f);
        f.ripple(0xB9A6FF, 0.35f * (1 - beat), 8, 0.1f, 8, 6f + 26f * beat);
    }

    /** Осколок: гранёный ромб из пяти ярусов цвета rgb. */
    private static void shard(F f, int rgb, float x, float y, float z, float s, float deg) {
        float[][] tiers = {{0.3f, -1.5f, -1f}, {0.62f, -1f, -0.45f}, {0.85f, -0.45f, 0.45f}, {0.62f, 0.45f, 1f}, {0.3f, 1f, 1.5f}};
        for (float[] t : tiers) {
            boolean mid = t[0] > 0.8f;
            f.tint(argb(0xFF, mid ? mix(rgb, 0xFFFFFF, 0.35f) : rgb), x, y + (t[1] + t[2]) / 2 * s, z, t[0] * s, (t[2] - t[1]) / 2 * s, t[0] * s, deg);
        }
    }

    static void heartTick(arcanum.tower.TowerHeartBlockEntity be, F f, RandomSource rnd) {
        boolean waking = be.waking() > 0;
        if (!be.awake() && !waking) return;
        if (waking || rnd.nextInt(3) == 0) {
            float a = rnd.nextFloat() * Mth.TWO_PI, r = waking ? 22 : 10;
            f.glow(rnd.nextInt(3) == 0 ? 0xFFD98A : 0xA98CFF, 8 + r * Mth.cos(a), 3 + rnd.nextFloat() * 10, 8 + r * Mth.sin(a),
                    -Mth.cos(a) * 0.03, 0.02, -Mth.sin(a) * 0.03, 0.8f);
        }
        if (be.awake() && rnd.nextInt(24) == 0) f.particle(Reg.RUNE_PARTICLE.get(), 8, 12, 8, (rnd.nextDouble() - 0.5) * 1.2, 0.4, (rnd.nextDouble() - 0.5) * 1.2);
    }

    static void distiller(DistillerBlockEntity be, F f) {
        boolean working = be.status() == DistillerBlockEntity.Status.WORKING;
        animateParts(f, "distiller", working ? 1.8f : 1f);
        f.halo(0xFF8A3A, (working ? 0.3f : 0.12f) + 0.1f * Mth.sin(f.t * 9f) * Mth.sin(f.t * 3.1f), 8, 2.4f, 0.3f, 6f); // отсвет топки
        if (working) {
            // п. 4.106: колба-приёмник светится и дышит, по «лебединой шее» бегут светящиеся капли дистиллята
            float pulse = 0.5f + 0.5f * Mth.sin(f.t * 4f);
            f.halo(0xC49CFF, 0.22f + 0.14f * pulse, FLASK_X, 2.6f, FLASK_Z, 6f);
            f.ripple(0xC49CFF, 0.4f * (1 - pulse), FLASK_X, 3.15f, FLASK_Z, 0.4f + 1.0f * pulse);
            for (int i = 0; i < 3; i++) {
                float u = ((f.t / 1.8f + i / 3f) % 1f + 1f) % 1f;
                float a = (1 - u) * (1 - u) * (1 - u), b = 3 * u * (1 - u) * (1 - u), c = 3 * u * u * (1 - u), d = u * u * u;
                float s = a * 2.5f + b * 5.8f + c * 9.4f + d * 9.5f, y = a * 15f + b * 16.8f + c * 14.2f + d * 7.9f;
                float x = 8 + s * 0.7071f, z = 8 - s * 0.7071f;
                f.halo(0xC49CFF, 0.5f, x, y, z, 1.4f);
                f.tint(argb(0xF0, 0xE6D8FF), x, y, z, 0.2f, 0.2f, 0.2f, f.t * 100f);
            }
        }
    }

    static final float FLASK_X = 14.718f, FLASK_Z = 1.282f;

    static void distillerTick(DistillerBlockEntity be, F f, RandomSource rnd) {
        if (be.status() != DistillerBlockEntity.Status.WORKING) return;
        // пар — мягкие светлые клубы (ванильный белый дым вблизи читался пиксельной кляксой)
        if (rnd.nextInt(3) == 0) f.glow(0xEEF0F6, 7.4f + rnd.nextFloat() * 1.2f, 18.0f, 7.4f + rnd.nextFloat() * 1.2f, 0, 0.035, 0, 0.9f);
        if (rnd.nextInt(9) == 0) f.glow(0xEEF0F6, 3.9f, 14.2f, 8, -0.02, 0.04, 0, 0.7f);   // клапан стравливает пар
        if (rnd.nextInt(3) == 0) f.particle(ParticleTypes.SMALL_FLAME, 6.6f + rnd.nextFloat() * 2.8f, 1.2f + rnd.nextFloat() * 1.6f, 0.3f, 0, 0.005, 0);
        if (rnd.nextInt(5) == 0) f.glow(0xFF9A4A, 6.6f + rnd.nextFloat() * 2.8f, 1.5f, 0.2f, 0, 0.02, -0.01, 0.5f);
        if (rnd.nextInt(6) == 0) f.particle(ParticleTypes.BUBBLE_POP, FLASK_X, 7.6f, FLASK_Z, 0, 0.01, 0);
    }

    static void siphon(SiphonBlockEntity be, F f) {
        boolean working = be.status() == SiphonBlockEntity.Status.WORKING;
        float period = working ? 1.4f : 3.5f;
        f.halo(working ? 0xE0D0FF : 0xC8C8D8, working ? 0.26f : 0.1f, 8, 8, 8, 6f);
        // пар клубится в колбе: светлые клочья поднимаются по спирали
        for (int i = 0; i < 5; i++) {
            float p = ((f.t / period + i / 5f) % 1f + 1f) % 1f;
            float a = p * 6f + i * 1.3f, r = 2.6f - 1.2f * p;
            float s = 0.55f * Mth.sin(p * Mth.PI) + 0.1f;
            f.tint(argb((int) (150 * Mth.sin(p * Mth.PI)), working ? 0xE0D0FF : 0xC8C8D8), 8 + r * Mth.cos(a), 3.6f + p * 6.4f,
                    8 + r * Mth.sin(a), s, s, s, f.t * 60f);
        }
    }

    static void siphonTick(SiphonBlockEntity be, F f, RandomSource rnd) {
        if (be.status() != SiphonBlockEntity.Status.WORKING || rnd.nextInt(5) != 0) return;
        f.particle(ParticleTypes.WHITE_SMOKE, 8, 14.0f, 8, 0, 0.02, 0);
    }

    /** Стол исследований: шар на карнизе крутится, над раскрытой книгой поднимаются знаки, по пергаменту пишет руна. */
    static void researchTable(arcanum.weave.ResearchTableBlockEntity be, F f) {
        animateParts(f, "research_table", 1f);
        spiral(f, CYAN, 16 + 4.5f, 14.8f, 6f, 1.6f, 7f, 3, 2.4f, 0.6f);
        f.halo(0x7FE0FF, 0.16f + 0.06f * Mth.sin(f.t * 1.3f), 16 + 4.5f, 16f, 6f, 6f);
        if (!be.parchment().isEmpty() && !be.quill().isEmpty() && be.ink() > 0) {
            float line0 = (float) Math.floor(f.t / 2.2f) % 4f, q0 = (f.t / 2.2f) % 1f;
            f.halo(0x7FE0FF, 0.3f, 3.5f + q0 * 10.5f, 14.8f, 4f + line0 * 2.3f, 2.5f);
            // волшебное письмо: светящаяся точка ведёт строку по листу, за ней тает след
            float line = (float) Math.floor(f.t / 2.2f) % 4f, q = (f.t / 2.2f) % 1f;
            for (int k = 0; k < 7; k++) {
                float qk = q - k * 0.035f;
                if (qk < 0) continue;
                float x = 3.5f + qk * 10.5f, z = 4f + line * 2.3f + Mth.sin(qk * 40f) * 0.25f;
                float s = k == 0 ? 0.55f : 0.32f * (1 - k / 8f);
                f.mote(CYAN, x, 14.45f + (k == 0 ? 0.25f : 0f), z, s);
            }
        }
    }

    static void researchTableTick(arcanum.weave.ResearchTableBlockEntity be, F f, RandomSource rnd) {
        if (rnd.nextInt(10) == 0) f.particle(ParticleTypes.SMOKE, 16 + 12.75f, 18f, 2.75f, 0, 0.01, 0);
        if (rnd.nextInt(9) == 0) {
            Vec3 at = f.world(16 + 4.5f, 15.5f, 6);
            f.level.addParticle(Reg.RUNE_PARTICLE.get(), at.x, at.y, at.z, (rnd.nextDouble() - 0.5) * 0.6, 0.5 + rnd.nextDouble() * 0.4, (rnd.nextDouble() - 0.5) * 0.6);
        }
    }

    /** Рунический верстак: руна над стыком столешницы крутится, вокруг неё — два кольца знаков навстречу. */
    static void workbench(F f) {
        animateParts(f, "runic_workbench", 1f);
        glyphRing(f, CYAN, 15.25f, 16.4f, 7.75f, 4.2f, 6, 0.12f, 0.55f);
        glyphRing(f, VIOLET, 15.25f, 17.4f, 7.75f, 2.6f, 4, -0.2f, 0.4f);
        f.halo(0x7FE0FF, 0.24f + 0.08f * Mth.sin(f.t * 1.9f), 15.25f, 18.25f, 7.75f, 7f);
    }

    static void workbenchTick(F f, RandomSource rnd) {
        if (rnd.nextInt(8) != 0) return;
        Vec3 c = f.world(15.25f, 18.25f, 7.75f);
        f.level.addParticle(Reg.RUNE_PARTICLE.get(), c.x, c.y, c.z, (rnd.nextDouble() - 0.5) * 1.4, -0.2 - rnd.nextDouble() * 0.2, (rnd.nextDouble() - 0.5) * 1.4);
    }

    static int mix(int a, int b, float k) {
        int r = (int) Mth.lerp(k, (a >> 16) & 255, (b >> 16) & 255), g = (int) Mth.lerp(k, (a >> 8) & 255, (b >> 8) & 255),
                bl = (int) Mth.lerp(k, a & 255, b & 255);
        return (r << 16) | (g << 8) | bl;
    }

    // ---------- рендер: кадр в пикселях модели, частицы раз в тик ----------

    @FunctionalInterface
    interface Draw<T> {
        void draw(T be, F f);
    }

    @FunctionalInterface
    interface Tick<T> {
        void tick(T be, F f, RandomSource rnd);
    }

    private static final Map<BlockEntity, Long> LAST_TICK = new WeakHashMap<>();

    /** Вызов из рендера устройства: детали — в каждом кадре, частицы — раз в игровой тик. */
    static <T extends BlockEntity> void render(T be, float partial, PoseStack pose, MultiBufferSource buffers, int light,
                                               Draw<T> draw, Tick<T> tick) {
        Level level = be.getLevel();
        if (level == null) return;
        float yRot = 0f;
        BlockState state = be.getBlockState();
        if (state.hasProperty(WideTable.FACING)) yRot = switch (state.getValue(WideTable.FACING)) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        pose.mulPose(Axis.YP.rotationDegrees(-yRot));
        pose.translate(-0.5f, 0f, -0.5f);
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        F f = new F(pose, buffers, light, level, be.getBlockPos(), partial, yRot);
        draw.draw(be, f);
        pose.popPose();
        if (tick != null && !Minecraft.getInstance().isPaused()) {
            long now = level.getGameTime();
            Long last = LAST_TICK.put(be, now);
            if (last == null || last != now) tick.tick(be, f, level.getRandom());
        }
    }

    /** Рендер устройства без своего рендера: только движущиеся детали и частицы. */
    static final class Renderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
        private final Draw<T> draw;
        private final Tick<T> tick;

        Renderer(Draw<T> draw, Tick<T> tick) {
            this.draw = draw;
            this.tick = tick;
        }

        @Override
        public void render(T be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            DeviceFx.render(be, partialTick, pose, buffers, light, draw, tick);
        }

        @Override
        public AABB getRenderBoundingBox(T be) {
            BlockPos p = be.getBlockPos();
            return new AABB(p.getX() - 1.5, p.getY(), p.getZ() - 1.5, p.getX() + 2.5, p.getY() + 2.5, p.getZ() + 2.5);
        }
    }

    private static <T extends BlockEntity> void reg(EntityRenderersEvent.RegisterRenderers event, Supplier<? extends BlockEntityType<? extends T>> type,
                                                    Draw<T> draw, Tick<T> tick) {
        @SuppressWarnings("unchecked")
        BlockEntityType<T> t = (BlockEntityType<T>) type.get();
        event.registerBlockEntityRenderer(t, ctx -> new Renderer<>(draw, tick));
    }

    @SubscribeEvent
    static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
        reg(event, Reg.CRUCIBLE_BE, DeviceFx::crucible, DeviceFx::crucibleTick);
        reg(event, Reg.ESSENCE_JAR_BE, DeviceFx::jar, null);
        reg(event, Reg.RITUAL_MATRIX_BE, DeviceFx::matrix, DeviceFx::matrixTick);
        reg(event, Reg.FOCUS_FORGE_BE, (be, f) -> forge(f), (be, f, rnd) -> forgeTick(f, rnd));
        reg(event, Reg.FILTER_COLUMN_BE, DeviceFx::filter, DeviceFx::filterTick);
        reg(event, Reg.PURITY_WARD_BE, (be, f) -> ward(f), null);
        reg(event, Reg.ABSORBER_TOTEM_BE, DeviceFx::totem, DeviceFx::totemTick);
        reg(event, Reg.ETHER_LAMP_BE, (be, f) -> lamp(f), (be, f, rnd) -> lampTick(f, rnd));
        reg(event, Reg.TOWER_HEART_BE, DeviceFx::heart, DeviceFx::heartTick);
        reg(event, Reg.DISTILLER_BE, DeviceFx::distiller, DeviceFx::distillerTick);
        reg(event, Reg.SIPHON_BE, DeviceFx::siphon, DeviceFx::siphonTick);
        reg(event, Reg.RESEARCH_TABLE_BE, DeviceFx::researchTable, DeviceFx::researchTableTick);
        reg(event, Reg.RUNIC_WORKBENCH_BE, (be, f) -> workbench(f), (be, f, rnd) -> workbenchTick(f, rnd));
    }
}
