package arcanum.client;

import arcanum.ArcanumMod;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Страница бестиария в журнале (п. 4.43): {"entity": "ns:id"} — живая 3D-модель существа в сумеречной витрине
 * на каменном постаменте, медленно поворачивается и двигается (idle-анимации идут по времени), справа — имя
 * и характеристики (здоровье, броня, урон) со значками. Существо создаётся на клиенте один раз и в мир
 * не добавляется.
 */
final class BestiaryPage {
    static final int HEIGHT = 70;
    private static final int WINDOW = 66;
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_INK_SOFT = 0xFF6B5B45;
    private static final ResourceLocation FRAME = ArcanumMod.rl("bestiary_frame");
    private static final ResourceLocation PLINTH = ArcanumMod.rl("bestiary_plinth");
    private static final ResourceLocation HEART = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation ARMOR = ResourceLocation.withDefaultNamespace("hud/armor_full");
    private static final Map<ResourceLocation, LivingEntity> CACHE = new HashMap<>();

    private BestiaryPage() {}

    /** Рисует страницу и возвращает новую координату y. */
    static int draw(GuiGraphics g, ResourceLocation id, int x, int y, int w) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        LivingEntity mob = mob(mc, id);
        g.blitSprite(FRAME, x, y, WINDOW, WINDOW);
        g.blitSprite(PLINTH, x + 9, y + WINDOW - 18, 48, 12);
        if (mob != null) {
            float t = Util.getMillis() / 1000f;
            float spin = 180f + 35f * (float) Math.sin(t * 0.6f);
            mob.tickCount = (int) (Util.getMillis() / 50L);
            mob.yBodyRot = mob.yBodyRotO = spin;
            mob.setYRot(spin);
            mob.yHeadRot = mob.yHeadRotO = spin;
            mob.setXRot(0f);
            mob.xRotO = 0f;
            float h = Math.max(mob.getBbHeight(), 0.4f), bw = Math.max(mob.getBbWidth(), 0.4f);
            float scale = Math.min(42f / h, 32f / bw);
            Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI);
            Quaternionf tilt = new Quaternionf().rotateX(-0.22f);
            pose.mul(tilt);
            tilt.conjugate();
            UiMotion.scissor(g, x + 3, y + 3, x + WINDOW - 3, y + WINDOW - 3);
            // Ноги — на верхней площадке постамента.
            InventoryScreen.renderEntityInInventory(g, x + WINDOW / 2f, y + WINDOW - 13f, scale,
                    new Vector3f(0f, 0f, 0f), pose, tilt, mob);
            g.disableScissor();
        }

        int tx = x + WINDOW + 8, tw = w - WINDOW - 8, ty = y + 3;
        g.drawString(font, Component.translatable("gui.arcanum.bestiary").withStyle(ChatFormatting.ITALIC), tx, ty, COL_INK_SOFT, false);
        ty += 11;
        Component name = Component.translatable(mob != null ? mob.getType().getDescriptionId() : "entity." + id.toLanguageKey())
                .withStyle(ChatFormatting.BOLD);
        for (FormattedCharSequence line : font.split(name, tw)) {
            g.drawString(font, line, tx, ty, COL_INK, false);
            ty += 10;
        }
        PaperUi.divider(g, tx, ty + 3, Math.min(tw, 90));
        ty += 9;
        if (mob != null) {
            g.blitSprite(HEART, tx, ty, 9, 9);
            g.drawString(font, Component.translatable("gui.arcanum.bestiary.health", num(mob.getMaxHealth())), tx + 12, ty + 1, COL_INK, false);
            ty += 11;
            if (mob.getArmorValue() > 0) {
                g.blitSprite(ARMOR, tx, ty, 9, 9);
                g.drawString(font, Component.translatable("gui.arcanum.bestiary.armor", mob.getArmorValue()), tx + 12, ty + 1, COL_INK, false);
                ty += 11;
            }
            if (mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) && mob.getAttributeValue(Attributes.ATTACK_DAMAGE) > 0) {
                g.pose().pushPose();
                g.pose().translate(tx - 0.5f, ty - 0.5f, 0f);
                g.pose().scale(0.625f, 0.625f, 1f);
                g.renderItem(new ItemStack(Items.IRON_SWORD), 0, 0);
                g.pose().popPose();
                g.drawString(font, Component.translatable("gui.arcanum.bestiary.attack",
                        num((float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE))), tx + 12, ty + 1, COL_INK, false);
            }
        }
        return y + HEIGHT;
    }

    private static String num(float v) {
        return v == Math.round(v) ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    private static LivingEntity mob(Minecraft mc, ResourceLocation id) {
        if (mc.level == null) return null;
        if (CACHE.containsKey(id)) {
            LivingEntity cached = CACHE.get(id);
            if (cached == null || cached.level() == mc.level) return cached;
        }
        LivingEntity mob = null;
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
        if (type != null) {
            try {
                Entity e = type.create(mc.level);
                if (e instanceof LivingEntity living) mob = living;
            } catch (RuntimeException ex) {
                ArcanumMod.LOG.warn("Бестиарий: не удалось создать {}", id, ex);
            }
        }
        CACHE.put(id, mob);
        return mob;
    }
}
