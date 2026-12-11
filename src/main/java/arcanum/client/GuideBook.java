package arcanum.client;

import arcanum.ArcanumMod;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * Текст Путеводителя арканиста (п. 4.69): {@code assets/arcanum/guide/<язык>.json}, без своего — английский. Глава —
 * id, значок, заголовок и содержимое: строки — абзацы, {"h"} — подзаголовок, {"items"} — ряд предметов,
 * {"tip"} — совет в рамке. В тексте **так** — выделение красными чернилами.
 */
final class GuideBook {
    static final int RED_INK = 0x7A2418;

    record Chapter(String id, ItemStack icon, String title, JsonArray content) {}

    final String title, subtitle, intro, contents, help;
    final List<Chapter> chapters;

    private GuideBook(String title, String subtitle, String intro, String contents, String help, List<Chapter> chapters) {
        this.help = help;
        this.title = title;
        this.subtitle = subtitle;
        this.intro = intro;
        this.contents = contents;
        this.chapters = chapters;
    }

    static GuideBook load() {
        Minecraft mc = Minecraft.getInstance();
        String lang = mc.getLanguageManager().getSelected();
        for (String code : lang.equals("en_us") ? List.of("en_us") : List.of(lang, "en_us")) {
            var res = mc.getResourceManager().getResource(ArcanumMod.rl("guide/" + code + ".json"));
            if (res.isEmpty()) continue;
            try (Reader r = res.get().openAsReader()) {
                return parse(JsonParser.parseReader(r).getAsJsonObject());
            } catch (Exception e) {
                ArcanumMod.LOG.warn("Arcanum: guide {} is broken: {}", code, e.toString());
            }
        }
        return new GuideBook("?", "", "", "", "", List.of());
    }

    static GuideBook parse(JsonObject o) {
        List<Chapter> chapters = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("chapters")) {
            JsonObject c = e.getAsJsonObject();
            chapters.add(new Chapter(c.get("id").getAsString(), item(c.get("icon").getAsString()), c.get("title").getAsString(),
                    c.getAsJsonArray("content")));
        }
        return new GuideBook(o.get("title").getAsString(), o.get("subtitle").getAsString(), o.get("intro").getAsString(),
                o.get("contents").getAsString(), o.has("help") ? o.get("help").getAsString() : "", chapters);
    }

    static ItemStack item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        var item = rl == null ? Items.BARRIER : BuiltInRegistries.ITEM.get(rl);
        return new ItemStack(item == Items.AIR ? Items.BARRIER : item);
    }

    /** «текст **выделение** текст» → компонент: выделенное — жирным, красными чернилами. */
    static MutableComponent markup(String text) {
        MutableComponent out = Component.empty();
        String[] parts = text.split("\\*\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) continue;
            out.append(i % 2 == 1 ? Component.literal(parts[i]).withStyle(Style.EMPTY.withBold(true).withColor(RED_INK))
                    : Component.literal(parts[i]));
        }
        return out;
    }

    static MutableComponent heading(String text) {
        return Component.literal(text).withStyle(ChatFormatting.BOLD).withColor(RED_INK);
    }
}
