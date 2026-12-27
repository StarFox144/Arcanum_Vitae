package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.event.EtherStorm;
import arcanum.event.FallingStar;
import arcanum.event.WorldEvents;
import arcanum.event.logic.EventMath;
import arcanum.event.logic.EventMath.Kind;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Небо событий мира (п. 4.142). Буря: лиловый купол и медленные полотнища сияния. Звездопад: росчерки по всему небу.
 * Багровая ночь: красный купол, красная луна вместо обычной, багровый туман. Всё проявляется и гаснет за {@link EventMath#FADE}
 * тактов; к небу — свой гул и свои огоньки в воздухе.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class EventSky {
    private EventSky() {}

    private static final ResourceLocation MOON = ArcanumMod.rl("textures/environment/crimson_moon.png");
    /**
     * Радиус неба. Близко, чтобы облака некоторых наборов шейдеров (они рисуют их сами и прячут всё, что дальше) не вырезали в нём дыру
     * над головой; размеры ниже заданы для ста блоков, их пересчитывает {@link #K}.
     */
    private static final float R = 24, K = R / 100;
    /** Сетка купола: по кругу и по высоте. */
    private static final int AROUND = 28;
    private static final float[] RISE = {-14, -3, 6, 16, 30, 48, 68, 90};

    private static Kind kind; // то, что на небе; после конца события остаётся, пока не погаснет
    private static boolean on;
    private static long started;
    private static float power, was, flash;
    private static ClientLevel world;

    /** Росчерк: откуда, куда (в градусах неба) и когда. */
    private record Streak(float az, float el, float dAz, float dEl, long born, int life, float width) {}

    private static final List<Streak> STREAKS = new ArrayList<>();
    private static int next;

    // ---------- Состояние ----------

    public static void on(Net.WorldEvent p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        on = p.kind() >= 0 && p.kind() < Kind.values().length;
        WorldEvents.clientStorm = on && Kind.values()[p.kind()] == Kind.STORM;
        if (!on) return;
        Kind k = Kind.values()[p.kind()];
        if (k != kind) power = was = 0;
        kind = k;
        started = level.getGameTime() - p.age();
        if (p.age() > EventMath.FADE) power = was = 1; // вошли в мир посреди события
    }

    /** Сила события вида k на небе 0…1. */
    public static float power(Kind k, float partial) {
        return k == kind ? Mth.lerp(partial, was, power) : 0;
    }

    /** Молния осветила небо. */
    static void flash(float strength) {
        flash = Math.max(flash, strength);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != world) {
            world = mc.level;
            if (world == null || world.dimension() != Level.OVERWORLD) {
                on = WorldEvents.clientStorm = false;
                kind = null;
                power = was = 0;
            }
            STREAKS.clear();
            BOLTS.clear();
            COMETS.clear();
        }
        if (world == null || mc.isPaused()) return;
        ribbonsTick();
        if (kind == null) return;
        long now = world.getGameTime();
        was = power;
        float want = on ? (float) EventMath.strength(now - started, kind.length) : 0;
        power += Mth.clamp(want - power, -1f / 60, 1f / 60);
        flash = Math.max(0, flash - 0.09f);
        if (!on && power <= 0 && was <= 0) {
            kind = null;
            STREAKS.clear();
            return;
        }
        if (kind == Kind.STARFALL) {
            STREAKS.removeIf(s -> now - s.born > s.life);
            if (power > 0.3f && --next <= 0) {
                RandomSource r = world.random;
                next = 1 + r.nextInt(Math.max(1, (int) (11 - 6 * power)));
                float side = r.nextBoolean() ? 1 : -1;
                STREAKS.add(new Streak(r.nextFloat() * 360, 26 + r.nextFloat() * 52, side * (18 + r.nextFloat() * 30), -(11 + r.nextFloat() * 18), now, 16 + r.nextInt(16), 0.4f + r.nextFloat() * r.nextFloat() * 0.85f));
            }
        }
        motes(mc);
        loop(mc);
    }

    // ---------- Воздух ----------

    /** Огоньки вокруг камеры, только под открытым небом и не вплотную к глазам. */
    private static void motes(Minecraft mc) {
        if (power < 0.25f) return;
        RandomSource r = world.random;
        Vec3 c = mc.gameRenderer.getMainCamera().getPosition();
        for (int i = 0; i < (kind == Kind.STARFALL ? 1 : 2); i++) {
            if (r.nextFloat() > power * 0.7f) continue;
            double a = r.nextDouble() * Mth.TWO_PI, d = 5 + r.nextDouble() * 15;
            double x = c.x + Math.cos(a) * d, z = c.z + Math.sin(a) * d, y = c.y - 4 + r.nextDouble() * 11;
            BlockPos p = BlockPos.containing(x, y, z);
            if (!world.getBlockState(p).isAir() || world.getBrightness(LightLayer.SKY, p) < 13) continue;
            switch (kind) {
                case STORM -> MagicLight.glow(world, r.nextInt(3) == 0 ? 0x9BE8FF : EtherStorm.COLOR, x, y, z, 0.03, 0.012, 0.02, 0.8f);
                case STARFALL -> MagicLight.glow(world, 0xCFE4FF, x, y, z, 0, -0.03, 0, 0.55f);
                case CRIMSON -> MagicLight.glow(world, r.nextInt(3) == 0 ? 0xFF7A4A : 0xD0283C, x, y, z, (r.nextDouble() - 0.5) * 0.02, 0.03, (r.nextDouble() - 0.5) * 0.02, 0.6f);
            }
        }
    }

    private static Loop hum;

    private static void loop(Minecraft mc) {
        if (kind == Kind.STARFALL || power <= 0 || hum != null && !hum.isStopped() && hum.of == kind && mc.getSoundManager().isActive(hum)) return;
        if (hum != null && hum.of == kind && world.getGameTime() - hum.born < 40) return; // звук ещё не начался или громкость выключена
        hum = new Loop(kind, world.getGameTime());
        mc.getSoundManager().play(hum);
    }

    /** Гул события: громкость — по силе неба, под землёй почти не слышен. */
    private static final class Loop extends AbstractTickableSoundInstance {
        private final Kind of;
        private final long born;
        private float open = 1;

        private Loop(Kind of, long born) {
            super(Reg.sfx("event." + of.id + ".loop"), SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.of = of;
            this.born = born;
            looping = true;
            delay = 0;
            relative = true;
            attenuation = Attenuation.NONE;
            volume = 0.01f;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (kind != of || mc.level == null || mc.player == null) {
                stop();
                return;
            }
            float sky = mc.level.getBrightness(LightLayer.SKY, mc.player.blockPosition()) / 15f;
            open += Mth.clamp(0.15f + 0.85f * sky - open, -0.04f, 0.04f);
            volume = Math.max(0.001f, 0.5f * power * open);
        }
    }

    // ---------- Туман ----------

    @SubscribeEvent
    static void onFog(ViewportEvent.ComputeFogColor event) {
        if (kind == null || event.getCamera().getFluidInCamera() != FogType.NONE || Minecraft.getInstance().level != world) return;
        float p = Mth.lerp((float) event.getPartialTick(), was, power), k;
        float r, g, b;
        switch (kind) {
            case STORM -> {
                r = 0.42f + 0.3f * flash;
                g = 0.36f + 0.32f * flash;
                b = 0.66f + 0.3f * flash;
                k = 0.62f * p;
            }
            case CRIMSON -> {
                r = 0.22f;
                g = 0.035f;
                b = 0.065f;
                k = 0.85f * p;
            }
            default -> {
                r = 0.05f;
                g = 0.07f;
                b = 0.16f;
                k = 0.3f * p;
            }
        }
        event.setRed(Mth.lerp(k, event.getRed(), r));
        event.setGreen(Mth.lerp(k, event.getGreen(), g));
        event.setBlue(Mth.lerp(k, event.getBlue(), b));
    }

    // ---------- Небо ----------

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || kind == null || world == null) return;
        Camera camera = event.getCamera();
        if (camera.getFluidInCamera() != FogType.NONE || camera.getEntity() instanceof net.minecraft.world.entity.LivingEntity e && (e.hasEffect(MobEffects.BLINDNESS) || e.hasEffect(MobEffects.DARKNESS))) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false), p = Mth.lerp(partial, was, power);
        if (p <= 0.003f) return;
        float t = (world.getGameTime() - started) + partial;
        Matrix4f m = event.getModelViewMatrix();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        switch (kind) {
            case STORM -> {
                dome(m, p);
                additive();
                auroras(m, p, t);
            }
            case STARFALL -> {
                dome(m, p);
                additive();
                BufferBuilder b = soft();
                for (Streak s : STREAKS) streak(b, m, s, p, world.getGameTime() + partial);
                var mesh = b.build();
                if (mesh != null) BufferUploader.drawWithShader(mesh);
            }
            case CRIMSON -> {
                dome(m, p);
                moon(m, p, partial);
            }
        }
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    /** Свет прибавляется к фону; сила — в самом цвете: ванильный шейдер выбрасывает всё, что прозрачнее 10 %, и мягкий край обрезало бы. */
    private static void additive() {
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
    }

    private static Vec3 dir(double az, double el) {
        double a = Math.toRadians(az), e = Math.toRadians(el), c = Math.cos(e);
        return new Vec3(Math.sin(a) * c * R, Math.sin(e) * R, -Math.cos(a) * c * R);
    }

    /**
     * Небо, которое мод рисует сам: цвета и прозрачность лежат в картинке и сглаживаются ею. Цвет вершин наборы шейдеров часто не
     * смешивают — купол распадался на плоские куски, а сияние на зубцы (п. 4.148). Рисунок занимает только левый край: всё, что уже
     * 1100 точек, шейдеры принимают за листы частиц — тёмное бледнят вдвое, красное раскаляют, и по небу шла дуга.
     */
    private static final class Canvas {
        private static final int WIDE = 1120;
        private final int w, h;
        private final DynamicTexture tex;
        private long drawn = Long.MIN_VALUE;

        private Canvas(int w, int h) {
            this.w = w;
            this.h = h;
            tex = new DynamicTexture(WIDE, h, true);
        }

        /** Пора ли рисовать заново: раз в такт. */
        private boolean stale() {
            if (drawn == world.getGameTime()) return false;
            drawn = world.getGameTime();
            return true;
        }

        /** Место на картинке: столбец рисунка, считая от середины нулевого. */
        private float u(double column) {
            return (float) (column + 0.5) / WIDE;
        }

        private void set(int x, int y, float r, float g, float b, float a) {
            tex.getPixels().setPixelRGBA(x, y, FastColor.ABGR32.color(b255(a), b255(b), b255(g), b255(r)));
        }

        private static int b255(float v) {
            return Math.round(255 * Mth.clamp(v, 0, 1));
        }

        private void upload() {
            tex.upload();
            tex.setFilter(true, false);
        }

        private BufferBuilder begin() {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, tex.getId());
            return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        }
    }

    private static Canvas domeArt, auroraArt;
    /** Сколько столбцов рисунка на весь круг неба. */
    private static final int ROUND = 64;
    /** Полотнище сияния на картинке: строк на каждое и строка самой яркой полосы. */
    private static final int VEIL = 16, CREST = 4;

    /** Купол: цвет меняется от горизонта к зениту и медленно плывёт пятнами. */
    private static void dome(Matrix4f m, float p) {
        if (domeArt == null) domeArt = new Canvas(ROUND + 1, 52); // последний столбец повторяет первый: круг замкнут
        Canvas c = domeArt;
        float lo = RISE[0], hi = RISE[RISE.length - 1];
        if (c.stale()) {
            float t = world.getGameTime() - started;
            for (int y = 0; y < c.h; y++) for (int x = 0; x < c.w; x++) paint(c, x, y, 360f * x / ROUND, Mth.lerp(y / (c.h - 1f), lo, hi), t);
            c.upload();
        }
        BufferBuilder b = c.begin();
        for (int j = 0; j + 1 < RISE.length; j++)
            for (int i = 0; i < AROUND; i++) {
                corner(b, m, i, RISE[j]);
                corner(b, m, i + 1, RISE[j]);
                corner(b, m, i + 1, RISE[j + 1]);
                corner(b, m, i, RISE[j + 1]);
            }
        RenderSystem.setShaderColor(1, 1, 1, p);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private static void at(BufferBuilder b, Matrix4f m, Vec3 p, float u, float w) {
        b.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setUv(u, w);
    }

    private static void corner(BufferBuilder b, Matrix4f m, int i, float el) {
        float lo = RISE[0], hi = RISE[RISE.length - 1], row = (el - lo) / (hi - lo) * (domeArt.h - 1);
        at(b, m, dir(360f * i / AROUND, el), domeArt.u(ROUND * i / (double) AROUND), (row + 0.5f) / domeArt.h);
    }

    private static void paint(Canvas c, int x, int y, float az, float el, float t) {
        double a = Math.toRadians(az);
        // три медленные волны разной длины: пятна не повторяются и не складываются в полосы
        float n = (float) (Math.sin(a * 2 + t * 0.004 + el * 0.05) + Math.sin(a * 3 - t * 0.0027 + 1.7) * Math.cos(el * 0.07 + t * 0.003) + Math.sin(a + el * 0.09 - t * 0.0035)) / 3f;
        float up = Mth.clamp(el / 90f, 0, 1), low = Mth.clamp((el + 14) / 14f, 0, 1);
        switch (kind) {
            case STORM -> c.set(x, y, Mth.lerp(up, 0.52f, 0.25f) + 0.1f * n + 0.5f * flash, Mth.lerp(up, 0.42f, 0.17f) + 0.06f * n + 0.5f * flash, Mth.lerp(up, 0.80f, 0.50f) + 0.08f * n + 0.4f * flash,
                    low * (0.58f + 0.14f * up + 0.1f * n));
            case STARFALL -> c.set(x, y, 0.10f + 0.03f * n, 0.16f + 0.05f * n, 0.42f + 0.06f * n, low * (0.34f - 0.14f * up + 0.06f * n));
            case CRIMSON -> c.set(x, y, Mth.lerp(up, 0.38f, 0.11f) + 0.07f * n, Mth.lerp(up, 0.045f, 0.01f), Mth.lerp(up, 0.085f, 0.05f) + 0.015f * n, low * (0.84f - 0.10f * up + 0.08f * n));
        }
    }

    /** Полотнища сияния: ленты по небу, снизу яркие, кверху тают; складки медленно идут вдоль них. */
    private static void auroras(Matrix4f m, float p, float t) {
        if (auroraArt == null) auroraArt = new Canvas(64, 4 * VEIL);
        Canvas c = auroraArt;
        if (c.stale()) {
            for (int i = 0; i < 4; i++) {
                // у каждого полотнища свой цвет: от бирюзы к лиловому
                float cr = i % 2 == 0 ? 0.35f : 0.62f, cg = i % 2 == 0 ? 0.85f : 0.45f;
                for (int x = 0; x < c.w; x++) {
                    double u = x / (c.w - 1.0);
                    float glow = (float) (Math.sin(Math.PI * u) * (0.62 + 0.38 * Math.sin(u * 9 + t * 0.013 + i * 2.2))) * (0.5f + 0.35f * flash);
                    for (int y = 0; y < VEIL; y++) {
                        float k = y <= CREST ? 0 : (y - CREST) / (VEIL - 1f - CREST), a = y <= CREST ? y / (float) CREST : 1 - k;
                        a *= glow;
                        c.set(x, i * VEIL + y, Mth.lerp(k, cr, 0.6f) * a, Mth.lerp(k, cg, 0.25f) * a, Mth.lerp(k, 1f, 0.95f) * a, 1);
                    }
                }
            }
            c.upload();
        }
        BufferBuilder b = c.begin();
        for (int i = 0; i < 4; i++) aurora(b, m, i, t);
        RenderSystem.setShaderColor(p, p, p, 1);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private static void aurora(BufferBuilder b, Matrix4f m, int i, float t) {
        int n = 48;
        double from = i * 97 + t * 0.006 * (i % 2 == 0 ? 1 : -1), span = 104 + 22 * Math.sin(i * 2.4);
        float[] row = {(i * VEIL + 0.5f) / auroraArt.h, (i * VEIL + CREST + 0.5f) / auroraArt.h, (i * VEIL + VEIL - 0.5f) / auroraArt.h};
        Vec3[] was = null;
        for (int k = 0; k <= n; k++) {
            double u = k / (double) n, az = from + span * u;
            double el = 25 + i * 7 + 7 * Math.sin(u * 5 + i * 1.9 + t * 0.006) + 3 * Math.sin(u * 13 - t * 0.011 + i);
            double h = 15 + 5 * Math.sin(u * 7 + t * 0.008 + i * 3);
            Vec3[] now = {dir(az, el), dir(az + 1.5, el + h * 0.2), dir(az + 5, el + h)};
            float u1 = auroraArt.u(u * (auroraArt.w - 1)), u0 = auroraArt.u((k - 1.0) / n * (auroraArt.w - 1));
            if (was != null) for (int j = 0; j < 2; j++) {
                at(b, m, was[j], u0, row[j]);
                at(b, m, now[j], u1, row[j]);
                at(b, m, now[j + 1], u1, row[j + 1]);
                at(b, m, was[j + 1], u0, row[j + 1]);
            }
            was = now;
        }
    }

    /** Росчерк: яркая голова и тающий хвост. */
    private static void streak(BufferBuilder b, Matrix4f m, Streak s, float p, float now) {
        float age = (now - s.born) / s.life;
        if (age < 0 || age > 1) return;
        float head = Mth.clamp(age * 1.35f, 0, 1), tail = Mth.clamp(age * 1.35f - 0.5f, 0, 1), fade = Math.min(1, (1 - age) * 3) * p;
        Vec3 h = dir(s.az + s.dAz * head, s.el + s.dEl * head), e = dir(s.az + s.dAz * tail, s.el + s.dEl * tail);
        Vec3 along = h.subtract(e);
        if (along.lengthSqr() < 1e-4) return;
        Vec3 side = along.cross(h).normalize().scale(s.width * K), on = along.normalize().scale(s.width * K);
        for (int k = 0; k < 2; k++) { // голубое сияние и белая сердцевина: ярче всего ось, к краям и к хвосту гаснет
            double w = k == 0 ? 2.6 : 0.75;
            float r = k == 0 ? 0.45f : 1, g = k == 0 ? 0.7f : 1, a = (k == 0 ? 0.55f : 1f) * fade;
            Vec3 sw = side.scale(w), tip = h.add(on.scale(w));
            tailPart(b, m, e, h, sw, 0, 0.75f, r, g, a);
            tailPart(b, m, h, tip, sw, 0.75f, 1, r, g, a); // голова скруглена
        }
    }

    private static void tailPart(BufferBuilder b, Matrix4f m, Vec3 from, Vec3 to, Vec3 side, float u0, float u1, float r, float g, float a) {
        vt(b, m, from.subtract(side), u0, 0.5f, r, g, 1, a);
        vt(b, m, to.subtract(side), u1, 0.5f, r, g, 1, a);
        vt(b, m, to.add(side), u1, 1, r, g, 1, a);
        vt(b, m, from.add(side), u0, 1, r, g, 1, a);
    }

    /** Красная луна поверх обычной и её зарево. */
    private static void moon(Matrix4f view, float p, float partial) {
        PoseStack pose = new PoseStack();
        pose.mulPose(view);
        pose.mulPose(Axis.YP.rotationDegrees(-90));
        pose.mulPose(Axis.XP.rotationDegrees(world.getTimeOfDay(partial) * 360));
        Matrix4f m = pose.last().pose();
        additive();
        BufferBuilder b = soft();
        float glow = 58 * K, up = -99 * K;
        vt(b, m, new Vec3(-glow, up, -glow), 0.5f, 0, 0.88f, 0.11f, 0.095f, 0.5f * p);
        vt(b, m, new Vec3(glow, up, -glow), 1, 0, 0.88f, 0.11f, 0.095f, 0.5f * p);
        vt(b, m, new Vec3(glow, up, glow), 1, 0.5f, 0.88f, 0.11f, 0.095f, 0.5f * p);
        vt(b, m, new Vec3(-glow, up, glow), 0.5f, 0.5f, 0.88f, 0.11f, 0.095f, 0.5f * p);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, MOON);
        RenderSystem.setShaderColor(1, 1, 1, p);
        float s = 17 * K, far = -98 * K;
        BufferBuilder q = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        q.addVertex(m, -s, far, s).setUv(1, 1);
        q.addVertex(m, s, far, s).setUv(0, 1);
        q.addVertex(m, s, far, -s).setUv(0, 0);
        q.addVertex(m, -s, far, -s).setUv(1, 0);
        BufferUploader.drawWithShader(q.buildOrThrow());
    }

    // ---------- Ленты: молния и падающая звезда ----------

    /**
     * Мягкий свет: вверху слева полоса, что гаснет поперёк, справа круг, внизу росчерк с круглой головой. Мягкость из рисунка, а не из цвета вершин — его наборы шейдеров
     * часто не смешивают, и от ленты остались бы треугольники (п. 4.148).
     */
    private static final ResourceLocation SOFT = ArcanumMod.rl("textures/environment/soft.png");
    private static final float LINE = 0.22f, MID = 0.25f, RIM = 0.5f;

    /** Точка света силой a (см. {@link #additive}). */
    private static void vt(BufferBuilder b, Matrix4f m, Vec3 p, float u, float w, float r, float g, float bl, float a) {
        float k = Mth.clamp(a, 0, 1);
        b.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setUv(u, w).setColor(r * k, g * k, bl * k, 1f);
    }

    private static BufferBuilder soft() {
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, SOFT);
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
    }

    /** Кусок полосы от края e до середины c: у края рисунок пуст. */
    private static void half(BufferBuilder b, Matrix4f m, Vec3 e0, Vec3 e1, Vec3 c0, Vec3 c1, float edge, float a0, float a1, float r, float g, float bl) {
        vt(b, m, e0, LINE, edge, r, g, bl, a0);
        vt(b, m, e1, LINE, edge, r, g, bl, a1);
        vt(b, m, c1, LINE, MID, r, g, bl, a1);
        vt(b, m, c0, LINE, MID, r, g, bl, a0);
    }

    private static final int STAR = 0xBFE0FF;

    /** Молния: излом от земли до неба, ветви и время жизни. */
    private record SkyBolt(Vec3 at, Vec3 top, long seed, long born, float strength, int color) {}

    /** Падающая звезда: сама сущность исчезает при ударе, а хвост ещё догоняет её. */
    private static final class Comet {
        private final FallingStar star;
        private int age;

        private Comet(FallingStar star) {
            this.star = star;
        }
    }

    private static final List<SkyBolt> BOLTS = new ArrayList<>();
    private static final List<Comet> COMETS = new ArrayList<>();
    /** Сколько тактов живёт молния и на сколько тактов отстаёт хвост звезды. */
    private static final int BOLT_LIFE = 11, TAIL = 15;

    /** Сколько тактов летит последняя звезда; 0 — ни одной. */
    static int flight() {
        return COMETS.isEmpty() ? 0 : COMETS.get(COMETS.size() - 1).age;
    }

    private static void ribbonsTick() {
        BOLTS.removeIf(b -> world.getGameTime() - b.born > (long) BOLT_LIFE * FxParticles.Bolt.hold);
        COMETS.removeIf(c -> ++c.age > EventMath.STAR_FLIGHT + TAIL);
    }

    /** Искры за падающей звездой; саму её рисует {@link #comet}. */
    public static void trail(FallingStar s) {
        if (!(s.level() instanceof ClientLevel level)) return;
        if (COMETS.stream().noneMatch(c -> c.star == s)) COMETS.add(new Comet(s));
        Vec3 a = s.at(s.tickCount - 1), b = s.at(s.tickCount);
        RandomSource r = level.random;
        MagicLight.glow(level, STAR, b.x, b.y, b.z, 0, 0, 0, 1.4f);
        for (int i = 0; i < 5; i++) WorldFx.spawn(level, Reg.SPARK_FX.get(), i == 0 ? 0xFFF3C4 : STAR, a.lerp(b, r.nextDouble()).add(WorldFx.jitter(r, 0.35)), WorldFx.jitter(r, 0.05).add(0, -0.03, 0), 1f);
    }

    @SubscribeEvent
    static void onRibbons(RenderLevelStageEvent event) {
        // до частиц: искры пишут глубину, и лента за ними вышла бы в чёрную крапину
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS || world == null || BOLTS.isEmpty() && COMETS.isEmpty()) return;
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        additive();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        BufferBuilder b = soft();
        Matrix4f m = new Matrix4f(); // поворот камеры уже в общей матрице
        for (SkyBolt s : BOLTS) skyBolt(b, m, s, cam, partial);
        for (Comet c : COMETS) comet(b, m, c, cam, partial);
        var mesh = b.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
    }

    /**
     * Лента лицом к камере: посередине ярко, к краям гаснет. Соседние звенья делят общие точки, поэтому на изломах нет ни щелей,
     * ни двойных пятен. Края держатся общего направления ленты: на колене, что идёт вбок или прямо на камеру, она иначе
     * выворачивалась бы. Точки — относительно камеры; у каждой своя ширина и яркость.
     */
    private static void ribbon(BufferBuilder b, Matrix4f m, Vec3[] at, float[] wide, float[] glow, int rgb) {
        float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, bl = (rgb & 255) / 255f;
        Vec3 l0 = null, r0 = null, axis = at[at.length - 1].subtract(at[0]);
        for (int i = 0; i < at.length; i++) {
            Vec3 along = at[Math.min(at.length - 1, i + 1)].subtract(at[Math.max(0, i - 1)]);
            Vec3 main = axis.cross(at[i]).normalize(), own = along.cross(at[i]).normalize();
            Vec3 side = main.add(own.scale(0.8 * Math.max(0, main.dot(own)))).normalize().scale(wide[i]);
            Vec3 l1 = at[i].add(side), r1 = at[i].subtract(side);
            if (i > 0) {
                half(b, m, l0, l1, at[i - 1], at[i], 0, glow[i - 1], glow[i], r, g, bl);
                half(b, m, r0, r1, at[i - 1], at[i], RIM, glow[i - 1], glow[i], r, g, bl);
            }
            l0 = l1;
            r0 = r1;
        }
    }

    /** Мягкий огонёк лицом к камере. */
    private static void orb(BufferBuilder b, Matrix4f m, Vec3 at, float size, int rgb, float alpha) {
        float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, bl = (rgb & 255) / 255f;
        Vec3 u = at.cross(new Vec3(0, 1, 0));
        u = u.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : u.normalize();
        Vec3 w = u.cross(at).normalize().scale(size);
        u = u.scale(size);
        vt(b, m, at.subtract(u).subtract(w), 0.5f, 0, r, g, bl, alpha);
        vt(b, m, at.add(u).subtract(w), 1, 0, r, g, bl, alpha);
        vt(b, m, at.add(u).add(w), 1, RIM, r, g, bl, alpha);
        vt(b, m, at.subtract(u).add(w), 0.5f, RIM, r, g, bl, alpha);
    }

    /** Молния: ствол в тридцать колен, три ветви; дрожит и гаснет. Чем ближе камера, тем тоньше, иначе она закрыла бы экран. */
    private static void skyBolt(BufferBuilder b, Matrix4f m, SkyBolt s, Vec3 cam, float partial) {
        float hold = FxParticles.Bolt.hold, age = (world.getGameTime() - s.born + partial) / (BOLT_LIFE * hold);
        if (age < 0 || age > 1) return;
        int beat = (int) ((world.getGameTime() - s.born) / (2 * hold));
        RandomSource shape = RandomSource.create(s.seed), shake = RandomSource.create(s.seed * 31 + beat);
        float fade = (1 - age * age) * (0.72f + 0.28f * shake.nextFloat());
        int n = 30;
        Vec3 span = s.top.subtract(s.at);
        double len = span.length();
        Vec3[] trunk = new Vec3[n + 1];
        Vec3 off = Vec3.ZERO;
        for (int i = 0; i <= n; i++) {
            // излом копится от земли вверх и тянется назад к прямой; поверх — мелкая дрожь
            off = i == 0 ? Vec3.ZERO : off.scale(0.86).add(WorldFx.jitter(shape, len * 0.024)).add(WorldFx.jitter(shake, len * 0.005));
            trunk[i] = s.at.add(span.scale(i / (double) n)).add(off).subtract(cam);
        }
        float close = (float) Mth.clamp((trunk[0].length() - 3) / 22, 0.25, 1);
        limb(b, m, trunk, 1.5f * s.strength * close, 1f, fade, s.color);
        for (int k = 0; k < 3; k++) { // ветви в стороны; до земли не достают
            int from = 7 + k * 6 + shape.nextInt(4), joints = 9;
            double turn = shape.nextDouble() * Mth.TWO_PI, reach = 7 + shape.nextDouble() * 9;
            Vec3 way = new Vec3(Math.cos(turn) * reach, -reach * 0.6, Math.sin(turn) * reach);
            Vec3[] twig = new Vec3[joints];
            Vec3 bend = Vec3.ZERO;
            for (int i = 0; i < joints; i++) {
                bend = i == 0 ? Vec3.ZERO : bend.scale(0.8).add(WorldFx.jitter(shape, reach * 0.09)).add(WorldFx.jitter(shake, reach * 0.015));
                twig[i] = trunk[from].add(way.scale(i / (joints - 1.0))).add(bend);
            }
            limb(b, m, twig, 0.8f * s.strength, 0f, fade * 0.8f, s.color);
        }
        orb(b, m, trunk[0].add(0, 0.3, 0), 3.4f * s.strength * (0.7f + 0.3f * close), s.color, 0.55f * fade);
        orb(b, m, trunk[0].add(0, 0.3, 0), 1.2f * s.strength, 0xFFFFFF, 0.9f * fade);
    }

    /** Три слоя: широкое сияние, яркий цвет и белая жила; end — доля ширины и света на дальнем конце. */
    private static void limb(BufferBuilder b, Matrix4f m, Vec3[] at, float wide, float end, float fade, int rgb) {
        float[] w = new float[at.length], g = new float[at.length];
        for (int k = 0; k < 3; k++) {
            float kw = k == 0 ? 1f : k == 1 ? 0.36f : 0.15f, kg = k == 0 ? 0.3f : k == 1 ? 0.75f : 1f;
            for (int i = 0; i < at.length; i++) {
                float u = Mth.lerp(i / (at.length - 1f), 1, end);
                w[i] = wide * kw * (0.35f + 0.65f * u);
                g[i] = fade * kg * u;
            }
            ribbon(b, m, at, w, g, k == 2 ? 0xFFFFFF : rgb);
        }
    }

    /** Звезда: белая голова с ореолом и хвост, что сужается и тает. */
    private static void comet(BufferBuilder b, Matrix4f m, Comet c, Vec3 cam, float partial) {
        float now = c.age + partial;
        int n = 14;
        Vec3[] at = new Vec3[n];
        float[] w = new float[n], g = new float[n];
        Vec3 head = c.star.at(Math.max(0, now)).subtract(cam);
        for (int i = 0; i < n; i++) at[i] = c.star.at(Math.max(0, now - TAIL * i / (n - 1f))).subtract(cam);
        if (at[0].distanceToSqr(at[n - 1]) < 0.01) return;
        float far = (float) Mth.clamp(head.length() / 40, 1, 2.2); // издали не теряется
        for (int k = 0; k < 3; k++) {
            float kw = k == 0 ? 1.15f : k == 1 ? 0.5f : 0.2f, kg = k == 0 ? 0.28f : k == 1 ? 0.6f : 0.95f;
            for (int i = 0; i < n; i++) {
                float u = 1 - i / (n - 1f);
                w[i] = kw * far * (0.12f + 0.88f * u);
                g[i] = kg * u * u;
            }
            ribbon(b, m, at, w, g, k == 0 ? 0x6FA8FF : k == 1 ? STAR : 0xFFFFFF);
        }
        if (c.star.isRemoved()) return;
        orb(b, m, head, 3f * far, 0x6FA8FF, 0.4f);
        orb(b, m, head, 1.35f * far, STAR, 0.8f);
        orb(b, m, head, 0.6f * far, 0xFFFFFF, 1f);
    }

    /** Звезда долетела: вспышка, два кольца, комья земли веером, искры столбом. */
    static void landed(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        flash(0.5f);
        FxParticles.flare(level, STAR, at.x, at.y + 0.6, at.z, 6.5f * s);
        FxParticles.flare(level, 0xFFFFFF, at.x, at.y + 0.6, at.z, 3f * s);
        for (int i = 0; i < 2; i++) WorldFx.spawn(level, Reg.RING_FX.get(), i == 0 ? c : STAR, at.add(0, 0.3 + 0.05 * i, 0), new Vec3((i == 0 ? 7.5 : 4.5) * s, 0, 0));
        var dirt = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COARSE_DIRT.defaultBlockState());
        for (int i = 0; i < 70; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = 0.6 + r.nextDouble() * 2.6, up = 0.25 + r.nextDouble() * 0.5;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a)), p = at.add(out.scale(d)).add(0, 0.5, 0);
            var clod = net.minecraft.client.Minecraft.getInstance().particleEngine.createParticle(dirt, p.x, p.y, p.z, 0, 0, 0);
            if (clod != null) clod.scale(1.6f).setParticleSpeed(out.x * (0.1 + r.nextDouble() * 0.22), up, out.z * (0.1 + r.nextDouble() * 0.22)); // свою скорость блочная частица забывает
            if (i % 2 == 0) WorldFx.spawn(level, Reg.SPARK_FX.get(), i % 4 == 0 ? c : STAR, p, out.scale(0.16 + r.nextDouble() * 0.2).add(0, up, 0), 1.6f);
            if (i % 5 == 0) MagicLight.glow(level, i % 10 == 0 ? c : STAR, at.x + out.x * 0.5, at.y + 0.4, at.z + out.z * 0.5, out.x * 0.02, 0.08 + r.nextDouble() * 0.12, out.z * 0.02, 1.6f);
            if (i % 6 == 0) WorldFx.spawn(level, Reg.PUFF_FX.get(), 0x8A8078, p, out.scale(0.09).add(0, 0.03, 0), 1.5f);
        }
        WorldFx.shake(at, 0.85f, 8, 70);
    }

    // ---------- Молния ----------

    /** Молния с неба: лента с ветвями; на земле вспышка, кольцо и искры веером. */
    static void bolt(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        BOLTS.add(new SkyBolt(at, at.add((r.nextDouble() - 0.5) * 34, 84, (r.nextDouble() - 0.5) * 34), r.nextLong(), level.getGameTime(), s, c));
        WorldFx.spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.08, 0), new Vec3(3.4 * s, 0, 0));
        for (int i = 0; i < 26; i++) {
            double t = r.nextDouble() * Mth.TWO_PI, k = 0.12 + r.nextDouble() * 0.25;
            WorldFx.spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : c, at.add(0, 0.15, 0), new Vec3(Math.cos(t) * k, 0.08 + r.nextDouble() * 0.3, Math.sin(t) * k), 1.5f);
        }
        flash(0.9f * s);
        WorldFx.shake(at, 0.45f * s, 6, 48);
    }
}
