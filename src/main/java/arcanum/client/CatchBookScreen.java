package arcanum.client;

import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;

import arcanum.angling.CatchLog;
import arcanum.angling.logic.FishMath.Fish;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Книга улова (п. 4.146): двенадцать дивных рыб — пойманные красками, остальные тенью; наведёшь — где искать. */
public class CatchBookScreen extends Screen {
    private static final int COLS = 4, CW = 74, CH = 60, W = COLS * CW + 16, H = 3 * CH + 42, INK = 0xFF3B2F20, SOFT = 0xFF6B5B45, FADED = 0xFF8A7A60, GOLD = 0xFFB07A18;

    private final CatchLog log;
    private final long opened = Util.getMillis();
    private int left, top;

    public CatchBookScreen(CatchLog log) {
        super(Component.translatable("screen.arcanum.catch.title"));
        this.log = log;
    }

    public static void open(CatchLog log) {
        Minecraft.getInstance().setScreen(new CatchBookScreen(log));
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2 + 4;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int at(double mx, double my) {
        int cx = Mth.floor((mx - left - 8) / CW), cy = Mth.floor((my - top - 20) / CH);
        return cx < 0 || cy < 0 || cx >= COLS || cy >= 3 ? -1 : cy * COLS + cx;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.flat(g, opened, () -> super.renderBackground(g, mouseX, mouseY, partialTick));
        PaperUi.panel(g, left, top, W, H);
        PaperUi.ribbon(g, font, title, left - 2, top - 2);
        float t = Util.getMillis() / 1000f;
        int over = at(mouseX, mouseY);
        for (int i = 0; i < Fish.values().length; i++) {
            Fish f = Fish.values()[i];
            CatchLog.Entry e = log.of(f);
            boolean has = e.count() > 0;
            int x = left + 8 + i % COLS * CW, y = top + 20 + i / COLS * CH;
            PaperUi.inset(g, x + 2, y + 1, CW - 4, CH - 4);
            // рыба чуть покачивается, под курсором — плывёт
            float bob = Mth.sin(t * (i == over ? 4f : 1.3f) + i) * (i == over ? 1.6f : 0.7f);
            g.pose().pushPose();
            g.pose().translate(x + CW / 2f - 24, y + 4 + bob, 0);
            RenderSystem.enableBlend();
            if (!has) g.setColor(0.16f, 0.12f, 0.08f, 0.38f);
            g.blit(FishArt.texture(f), 0, 0, 0, 0, 48, 24, 48, 24);
            g.setColor(1, 1, 1, 1);
            g.pose().popPose();
            Component name = has ? Component.translatable("item.arcanum." + f.id) : Component.translatable("screen.arcanum.catch.unknown");
            int room = CW - 10;
            // длинное название — в две строки по словам: обрезанных имён в книге быть не должно
            String[] words = font.width(name) * 0.8f > room ? name.getString().split(" ", 2) : new String[]{name.getString()};
            for (int k = 0; k < words.length; k++) {
                Component word = Component.literal(words[k]);
                PaperUi.fitted(g, font, word, x + (CW - Math.min(room, font.width(word))) / 2, y + (words.length == 1 ? 32 : 28 + k * 9), room, has ? INK : FADED, false);
            }
            if (!has) continue;
            boolean trophy = e.best() >= f.trophy();
            Component best = Component.translatable("screen.arcanum.catch.best", e.best());
            int bw = font.width(best);
            PaperUi.fitted(g, font, best, x + (CW - bw) / 2, y + 46, room, trophy ? GOLD : SOFT, false);
            if (trophy) UiShapes.image(g, "divider_gem", x + (CW + bw) / 2f + 2, y + 47, 10, 5.3f, 0xFFFFFFFF);
        }
        Component kinds = Component.translatable("screen.arcanum.catch.kinds", log.kinds(), Fish.values().length);
        g.drawString(font, kinds, left + (W - font.width(kinds)) / 2, top + H - 16, SOFT, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
        int i = at(mouseX, mouseY);
        if (i < 0) return;
        Fish f = Fish.values()[i];
        CatchLog.Entry e = log.of(f);
        Component where = Component.translatable("fish.arcanum." + f.id + ".where").withStyle(ChatFormatting.GRAY);
        g.renderComponentTooltip(font, e.count() == 0 ? List.of(where)
                : List.of(Component.translatable("item.arcanum." + f.id).withStyle(s -> s.withColor(f.color)), where, Component.translatable("screen.arcanum.catch.count", e.count()).withStyle(ChatFormatting.DARK_GRAY)), mouseX, mouseY);
    }
}
