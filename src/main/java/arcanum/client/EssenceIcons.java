package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.essence.EssenceArt;
import arcanum.essence.Essences;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import javax.annotation.Nullable;

/**
 * Знаки эссенций (веха «Арт», п. 4.33): 9×9 из атласа {@code textures/font/essences.png}.
 * В GUI рисуются блитом, в тексте — символом шрифта {@code arcanum:essences}. {@code null} — «неизвестная эссенция».
 */
public final class EssenceIcons {
    private EssenceIcons() {}

    public static final ResourceLocation ATLAS = ArcanumMod.rl("textures/font/essences.png");
    public static final ResourceLocation FONT = ArcanumMod.rl("essences");
    public static final int SIZE = EssenceArt.CELL;
    private static final int W = EssenceArt.CELL * EssenceArt.COLUMNS, H = EssenceArt.CELL * EssenceArt.ROWS;

    public static int index(@Nullable ResourceLocation id) {
        return id == null ? EssenceArt.UNKNOWN : EssenceArt.index(id.getNamespace(), id.getPath());
    }

    private static int color(ResourceLocation id) {
        var level = Minecraft.getInstance().level;
        return level == null ? 0x808080 : Essences.color(level.registryAccess(), id);
    }

    /** Знак 9×9 с левым верхним углом в (x, y). */
    public static void draw(GuiGraphics g, @Nullable ResourceLocation id, int x, int y) {
        int i = index(id);
        if (i < 0) {
            g.fill(x + 1, y + 1, x + 8, y + 8, 0xFF3B2F20);
            g.fill(x + 2, y + 2, x + 7, y + 7, 0xFF000000 | color(id));
            return;
        }
        g.blit(ATLAS, x, y, (i % EssenceArt.COLUMNS) * SIZE, (i / EssenceArt.COLUMNS) * SIZE, SIZE, SIZE, W, H);
    }

    /** Знак для текста: символ шрифта эссенций; у эссенций без своего знака — цветной «■». */
    public static MutableComponent glyph(@Nullable ResourceLocation id) {
        int i = index(id);
        if (i < 0) {
            int color = color(id);
            return Component.literal("■").withStyle(s -> s.withColor(color));
        }
        return Component.literal(String.valueOf(EssenceArt.glyph(i))).withStyle(s -> s.withFont(FONT).withColor(0xFFFFFF));
    }
}
