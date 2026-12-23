package arcanum.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

import arcanum.ArcanumMod;

/**
 * Рисование поверх экрана в дробных координатах (п. 4.119): части спрайтов, круги, дуги и гибкие линии с мягким краем.
 * {@link GuiGraphics} умеет только целые прямоугольники — отсюда были ступеньки у шкал и прямые углы у связей журнала.
 */
public final class UiShapes {
    private UiShapes() {}

    /** Ширина мягкого края у дуг и линий, в единицах окна. */
    private static final float SOFT = 0.45f;

    private static TextureAtlasSprite sprite(String name) {
        return Minecraft.getInstance().getGuiSprites().getSprite(ArcanumMod.rl(name));
    }

    private static BufferBuilder start(VertexFormat.Mode mode, VertexFormat format) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        return Tesselator.getInstance().begin(mode, format);
    }

    private static void finish(BufferBuilder b) {
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static BufferBuilder textured(TextureAtlasSprite s, VertexFormat.Mode mode) {
        RenderSystem.setShaderTexture(0, s.atlasLocation());
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        return start(mode, DefaultVertexFormat.POSITION_TEX_COLOR);
    }

    private static BufferBuilder plain(VertexFormat.Mode mode) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        return start(mode, DefaultVertexFormat.POSITION_COLOR);
    }

    /** Спрайт целиком, с окраской и прозрачностью. */
    public static void image(GuiGraphics g, String name, float x, float y, float w, float h, int argb) {
        part(g, name, x, y, w, h, 0f, 0f, 1f, 1f, argb);
    }

    /** Часть спрайта: u0…u1, v0…v1 — доли от 0 до 1. */
    public static void part(GuiGraphics g, String name, float x, float y, float w, float h, float u0, float v0, float u1, float v1, int argb) {
        if (w <= 0f || h <= 0f || (argb >>> 24) == 0) return;
        TextureAtlasSprite s = sprite(name);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = textured(s, VertexFormat.Mode.QUADS);
        b.addVertex(m, x, y, 0f).setUv(s.getU(u0), s.getV(v0)).setColor(argb);
        b.addVertex(m, x, y + h, 0f).setUv(s.getU(u0), s.getV(v1)).setColor(argb);
        b.addVertex(m, x + w, y + h, 0f).setUv(s.getU(u1), s.getV(v1)).setColor(argb);
        b.addVertex(m, x + w, y, 0f).setUv(s.getU(u1), s.getV(v0)).setColor(argb);
        finish(b);
    }

    /** Сектор круглого спрайта от вершины по часовой стрелке: from и to — доли оборота. */
    public static void sector(GuiGraphics g, String name, float cx, float cy, float size, float from, float to, int argb) {
        if (to <= from) return;
        TextureAtlasSprite s = sprite(name);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = textured(s, VertexFormat.Mode.TRIANGLE_FAN);
        b.addVertex(m, cx, cy, 0f).setUv(s.getU(0.5f), s.getV(0.5f)).setColor(argb);
        int n = Math.max(2, Mth.ceil((to - from) * 48));
        for (int i = 0; i <= n; i++) {
            float a = (from + (to - from) * i / n) * Mth.TWO_PI, dx = Mth.sin(a) * 0.5f, dy = -Mth.cos(a) * 0.5f;
            b.addVertex(m, cx + dx * size, cy + dy * size, 0f).setUv(s.getU(0.5f + dx), s.getV(0.5f + dy)).setColor(argb);
        }
        finish(b);
    }

    /** Жидкость в круглом сосуде: диск-спрайт, срезанный сверху волной. level — 0…1, wave — высота волны, phase — её ход. */
    public static void liquid(GuiGraphics g, String name, float x, float y, float size, float level, float wave, float phase, int argb) {
        if (level <= 0f || (argb >>> 24) == 0) return;
        TextureAtlasSprite s = sprite(name);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = textured(s, VertexFormat.Mode.TRIANGLE_STRIP);
        int n = 24;
        for (int i = 0; i <= n; i++) {
            float u = (float) i / n;
            float top = Mth.clamp(1f - level + wave / size * (Mth.sin(u * 8f + phase) + 0.5f * Mth.sin(u * 15f - phase * 1.7f)), 0f, 1f);
            b.addVertex(m, x + u * size, y + top * size, 0f).setUv(s.getU(u), s.getV(top)).setColor(argb);
            b.addVertex(m, x + u * size, y + size, 0f).setUv(s.getU(u), s.getV(1f)).setColor(argb);
        }
        finish(b);
    }

    /** Дуга или кольцо: r0 и r1 — внутренний и внешний радиус, from и to — доли оборота от вершины по часовой стрелке. */
    public static void arc(GuiGraphics g, float cx, float cy, float r0, float r1, float from, float to, int argb) {
        if (to <= from || (argb >>> 24) == 0) return;
        Matrix4f m = g.pose().last().pose();
        int clear = argb & 0xFFFFFF, n = Math.max(3, Mth.ceil((to - from) * Math.max(20, r1 * 3)));
        float[] r = {Math.max(0f, r0 - SOFT), r0, Math.max(r0, r1 - SOFT), r1 + SOFT * 0.5f};
        int[] c = {r0 <= 0f ? argb : clear, argb, argb, clear};
        BufferBuilder b = plain(VertexFormat.Mode.TRIANGLES);
        for (int i = 0; i < n; i++) {
            float a = (from + (to - from) * i / n) * Mth.TWO_PI, e = (from + (to - from) * (i + 1) / n) * Mth.TWO_PI;
            float sa = Mth.sin(a), ca = -Mth.cos(a), se = Mth.sin(e), ce = -Mth.cos(e);
            for (int k = 0; k < 3; k++) {
                if (r[k + 1] <= r[k]) continue;
                b.addVertex(m, cx + sa * r[k], cy + ca * r[k], 0f).setColor(c[k]);
                b.addVertex(m, cx + sa * r[k + 1], cy + ca * r[k + 1], 0f).setColor(c[k + 1]);
                b.addVertex(m, cx + se * r[k + 1], cy + ce * r[k + 1], 0f).setColor(c[k + 1]);
                b.addVertex(m, cx + sa * r[k], cy + ca * r[k], 0f).setColor(c[k]);
                b.addVertex(m, cx + se * r[k + 1], cy + ce * r[k + 1], 0f).setColor(c[k + 1]);
                b.addVertex(m, cx + se * r[k], cy + ce * r[k], 0f).setColor(c[k]);
            }
        }
        finish(b);
    }

    public static void dot(GuiGraphics g, float cx, float cy, float r, int argb) {
        arc(g, cx, cy, 0f, r, 0f, 1f, argb);
    }

    /** Гибкая линия по точкам (x, y, x, y…) толщиной width с мягким краем. */
    public static void line(GuiGraphics g, float[] pts, float width, int argb) {
        int n = pts.length / 2;
        if (n < 2 || (argb >>> 24) == 0) return;
        Matrix4f m = g.pose().last().pose();
        int clear = argb & 0xFFFFFF;
        float[] off = {-width / 2 - SOFT, -width / 2, width / 2, width / 2 + SOFT};
        int[] c = {clear, argb, argb, clear};
        float[] nx = new float[n], ny = new float[n];
        for (int i = 0; i < n; i++) {
            int p = Math.max(0, i - 1), q = Math.min(n - 1, i + 1);
            float dx = pts[q * 2] - pts[p * 2], dy = pts[q * 2 + 1] - pts[p * 2 + 1], len = Math.max(1e-4f, Mth.sqrt(dx * dx + dy * dy));
            nx[i] = -dy / len;
            ny[i] = dx / len;
        }
        BufferBuilder b = plain(VertexFormat.Mode.QUADS);
        for (int i = 0; i + 1 < n; i++) {
            float x0 = pts[i * 2], y0 = pts[i * 2 + 1], x1 = pts[i * 2 + 2], y1 = pts[i * 2 + 3];
            for (int k = 0; k < 3; k++) {
                b.addVertex(m, x0 + nx[i] * off[k], y0 + ny[i] * off[k], 0f).setColor(c[k]);
                b.addVertex(m, x0 + nx[i] * off[k + 1], y0 + ny[i] * off[k + 1], 0f).setColor(c[k + 1]);
                b.addVertex(m, x1 + nx[i + 1] * off[k + 1], y1 + ny[i + 1] * off[k + 1], 0f).setColor(c[k + 1]);
                b.addVertex(m, x1 + nx[i + 1] * off[k], y1 + ny[i + 1] * off[k], 0f).setColor(c[k]);
            }
        }
        finish(b);
    }

    /** Путь «по строке, затем по столбцу» со скруглённым углом: точки для {@link #line}. */
    public static float[] elbow(float x0, float y0, float x1, float y1, float radius) {
        float dx = x1 - x0, dy = y1 - y0, r = Math.min(radius, Math.min(Math.abs(dx), Math.abs(dy)));
        if (r < 1f) return new float[]{x0, y0, (x0 + x1) / 2, (y0 + y1) / 2, x1, y1};
        float sx = Math.signum(dx), sy = Math.signum(dy);
        int n = 8;
        float[] p = new float[(n + 3) * 2];
        p[0] = x0;
        p[1] = y0;
        for (int i = 0; i <= n; i++) {
            float a = Mth.HALF_PI * i / n;
            p[2 + i * 2] = x1 - sx * r + sx * r * Mth.sin(a);
            p[3 + i * 2] = y0 + sy * r - sy * r * Mth.cos(a);
        }
        p[(n + 2) * 2] = x1;
        p[(n + 2) * 2 + 1] = y1;
        return p;
    }

    /** Точка пути на доле t его длины. */
    public static float[] along(float[] pts, float t) {
        float total = 0f;
        int n = pts.length / 2;
        for (int i = 0; i + 1 < n; i++) total += len(pts, i);
        float left = Mth.clamp(t, 0f, 1f) * total;
        for (int i = 0; i + 1 < n; i++) {
            float l = len(pts, i);
            if (left <= l || i + 2 == n) {
                float k = l <= 0f ? 0f : Math.min(1f, left / l);
                return new float[]{Mth.lerp(k, pts[i * 2], pts[i * 2 + 2]), Mth.lerp(k, pts[i * 2 + 1], pts[i * 2 + 3])};
            }
            left -= l;
        }
        return new float[]{pts[0], pts[1]};
    }

    private static float len(float[] p, int i) {
        float dx = p[i * 2 + 2] - p[i * 2], dy = p[i * 2 + 3] - p[i * 2 + 1];
        return Mth.sqrt(dx * dx + dy * dy);
    }

    /**
     * Стеклянная трубка-шкала 9 единиц высотой: заполнение слева (value) и, если нужно, встречное справа (other). По
     * жидкости медленно идёт рябь.
     */
    public static void vial(GuiGraphics g, int x, int y, int w, float value, int color, float other, int otherColor) {
        vial(g, x, y, w, value, color, other, otherColor, 0f, 0);
    }

    /** То же и второй слой жидкости слева поверх первого: сколько налито сверх меры. */
    public static void vial(GuiGraphics g, int x, int y, int w, float value, int color, float other, int otherColor, float over, int overColor) {
        ResourceLocation back = ArcanumMod.rl("hud_vial_back"), glass = ArcanumMod.rl("hud_vial");
        RenderSystem.enableBlend();
        g.blitSprite(back, x, y, w, 9);
        float in = 3f, full = w - in * 2, t = (Util.getMillis() % 60_000L) / 1000f;
        fill(g, x + in, y + 2f, full * Mth.clamp(value, 0f, 1f), t * 5f, color);
        float back2 = full * Mth.clamp(other, 0f, 1f);
        fill(g, x + in + full - back2, y + 2f, back2, -t * 5f, otherColor);
        fill(g, x + in, y + 2f, full * Mth.clamp(over, 0f, 1f), t * 8f, overColor);
        RenderSystem.enableBlend();
        g.blitSprite(glass, x, y, w, 9);
        RenderSystem.disableBlend();
    }

    private static void fill(GuiGraphics g, float x, float y, float w, float shift, int color) {
        float at = 0f, start = ((shift % 32f) + 32f) % 32f;
        while (at < w) { // полоса 32 единицы повторяется, начало сдвинуто на shift
            float u = (start + at) % 32f, run = Math.min(w - at, 32f - u);
            if (run < 0.01f) run = Math.min(w - at, 0.01f);
            part(g, "hud_vial_fill", x + at, y, run, 5f, u / 32f, 0f, (u + run) / 32f, 1f, color);
            at += run;
        }
    }

    /** Цвет с другой прозрачностью (0…1). */
    public static int alpha(int rgb, float a) {
        return FastColor.ARGB32.color(Mth.clamp((int) (a * 255f), 0, 255), rgb);
    }

    /** Плавное значение: догоняет цель, а «след» (lag) — медленнее: видно, сколько только что потрачено. */
    public static final class Glide {
        public float value, lag;
        private long last;

        public void to(float target) {
            long now = Util.getMillis();
            float dt = last == 0 || now - last > 1000 ? 100f : (now - last) / 1000f;
            last = now;
            value += (target - value) * (1f - (float) Math.exp(-dt * 12f / UiMotion.slow));
            if (Math.abs(target - value) < 1e-4f) value = target;
            lag = lag < value ? value : lag + (value - lag) * (1f - (float) Math.exp(-dt * 2.6f / UiMotion.slow));
        }
    }
}
