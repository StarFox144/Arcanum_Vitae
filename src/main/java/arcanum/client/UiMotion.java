package arcanum.client;

import arcanum.core.Reg;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Движение интерфейса (п. 4.55): окно появляется мягко — лист «ложится» из чуть меньшего и ниже за 0,22 с,
 * затемнение фона проявляется вместе с ним, но не двигается; кнопки и страницы звучат своими звуками.
 * На ввод анимация не влияет: щелчок в первые доли секунды попадает туда, где элемент будет стоять.
 * <p>Как подключить к экрану: поле {@code opened = Util.getMillis()}; в {@code render} — {@link #begin} … {@link #end};
 * {@code renderMenuBackground} — через {@link #flat}; ножницы — через {@link #scissor}.
 */
public final class UiMotion {
    private UiMotion() {}

    /** Длительность появления окна, мс. */
    public static final int OPEN_MS = 220;
    /** Замедление всех анимаций интерфейса — только для покадровых снимков (DebugShots), в игре 1. */
    public static float slow = 1f;
    /** Матрица до сдвига окна: фон рисуется в ней (во весь экран). */
    private static final Matrix4f BASE = new Matrix4f();

    /** 0→1 за ms миллисекунд от start, с мягким торможением в конце (ease-out, куб). */
    public static float ease(long start, int ms) {
        float t = Mth.clamp((Util.getMillis() - start) / (ms * slow), 0f, 1f);
        float u = 1f - t;
        return 1f - u * u * u;
    }

    /** Начало кадра окна: пока оно появляется — масштаб 0,93→1 и подъём на 10 px к центру экрана. Парный {@link #end}. */
    public static void begin(GuiGraphics g, Screen screen, long opened) {
        BASE.set(g.pose().last().pose());
        g.pose().pushPose();
        float k = ease(opened, OPEN_MS);
        if (k >= 1f) return;
        float scale = 0.93f + 0.07f * k, cx = screen.width / 2f, cy = screen.height / 2f;
        g.pose().translate(cx, cy + (1f - k) * 10f, 0f);
        g.pose().scale(scale, scale, 1f);
        g.pose().translate(-cx, -cy, 0f);
    }

    public static void end(GuiGraphics g) {
        g.pose().popPose();
    }

    /** Затемнение фона: во весь экран без сдвига, проявляется вместе с окном. */
    public static void flat(GuiGraphics g, long opened, Runnable draw) {
        g.pose().pushPose();
        g.pose().last().pose().set(BASE);
        g.setColor(1f, 1f, 1f, ease(opened, OPEN_MS));
        draw.run();
        g.setColor(1f, 1f, 1f, 1f);
        g.pose().popPose();
    }

    /** Ножницы с учётом текущего сдвига и масштаба (в 1.21.1 {@code enableScissor} их не учитывает). */
    public static void scissor(GuiGraphics g, int x0, int y0, int x1, int y1) {
        Matrix4f m = g.pose().last().pose();
        Vector3f a = m.transformPosition(new Vector3f(x0, y0, 0)), b = m.transformPosition(new Vector3f(x1, y1, 0));
        g.enableScissor(Mth.floor(Math.min(a.x, b.x)), Mth.floor(Math.min(a.y, b.y)), Mth.ceil(Math.max(a.x, b.x)), Mth.ceil(Math.max(a.y, b.y)));
    }

    public static void sound(String name, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(Reg.sfx(name), pitch, volume));
    }

    /** Шелест страницы — каждый раз чуть другой высоты. */
    public static void page() {
        sound("ui.page", 0.92f + (float) Math.random() * 0.16f, 0.7f);
    }
}
