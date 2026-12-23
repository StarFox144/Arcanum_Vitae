package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

/**
 * Кнопка в стиле «старая бумага + чернила» (п. 4.43): пергамент в чернильной рамке, при наведении — золотая рамка
 * и светлее, недоступная — выцветшая. Подпись чернилами без тени. Создаётся как обычная:
 * {@code Button.builder(...).bounds(...).build(PaperButton::new)}.
 * <p>П. 4.55: наведение проявляется плавно (0,12 с, гаснет за 0,18 с), нажатие на миг вдавливает кнопку,
 * звук — свой мягкий щелчок дерева по бумаге вместо ванильного.
 */
public class PaperButton extends Button {
    private static final ResourceLocation NORMAL = ArcanumMod.rl("button");
    private static final ResourceLocation HOVER = ArcanumMod.rl("button_hover");
    private static final ResourceLocation DISABLED = ArcanumMod.rl("button_disabled");
    private static final int INK = 0xFF3B2F20, INK_HOVER = 0xFF5A3A10, INK_FADED = 0xFF75624A;
    private static final int PRESS_MS = 140;

    /** Наведение 0…1. */
    private float hover;
    private long lastFrame, pressed = Long.MIN_VALUE / 2;

    /** Открытая вкладка (п. 4.119): не нажимается, но горит золотом и опущена к листу, а не выцветает. */
    private boolean selected;

    public PaperButton(Builder builder) {
        super(builder);
    }

    public PaperButton selected(boolean value) {
        selected = value;
        active = !value;
        return this;
    }

    @Override
    public void onPress() {
        pressed = Util.getMillis();
        super.onPress();
    }

    @Override
    public void playDownSound(SoundManager sounds) {
        sounds.play(SimpleSoundInstance.forUI(Reg.sfx("ui.click"), 0.95f + (float) Math.random() * 0.1f, 0.8f));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float dt = lastFrame == 0 ? 1f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean lit = active && isHoveredOrFocused();
        hover = lit ? Math.min(1f, hover + dt / (0.12f * UiMotion.slow)) : Math.max(0f, hover - dt / (0.18f * UiMotion.slow));
        float press = Mth.clamp(1f - (now - pressed) / (PRESS_MS * UiMotion.slow), 0f, 1f);
        int x = getX(), y = getY() + (selected ? 2 : 0), w = getWidth(), h = getHeight();
        if (selected) hover = 1f;
        float shade = 1f - 0.12f * press;
        g.setColor(shade, shade, shade, 1f);
        RenderSystem.enableBlend();
        if (!active && !selected) {
            g.blitSprite(DISABLED, x, y, w, h);
        } else {
            g.blitSprite(NORMAL, x, y, w, h);
            if (hover > 0f) {
                RenderSystem.enableBlend();
                g.setColor(shade, shade, shade, hover);
                g.blitSprite(HOVER, x, y, w, h);
                RenderSystem.disableBlend();
            }
        }
        g.setColor(1f, 1f, 1f, 1f);
        var font = Minecraft.getInstance().font;
        Component msg = getMessage();
        String text = font.plainSubstrByWidth(msg.getString(), w - 6);
        int color = !active && !selected ? INK_FADED : FastColor.ARGB32.lerp(hover, INK, INK_HOVER);
        int tx = x + (w - font.width(text)) / 2, ty = y + (h - 8) / 2 + (press > 0.3f ? 1 : 0);
        if (text.equals(msg.getString())) g.drawString(font, msg, tx, ty, color, false);
        else g.drawString(font, text, tx, ty, color, false);
    }
}
