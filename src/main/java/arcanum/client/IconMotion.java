package arcanum.client;

import arcanum.ArcanumMod;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteTicker;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.List;

/**
 * Живые значки без лишней работы (п. 4.113). У мода больше полутора сотен мерцающих значков; ванилла каждый тик смешивает
 * кадры и заливает в атлас все, даже когда ни одного не видно, — на слабой видеокарте это десятые доли секунды на тик.
 * Здесь значок, который никто не рисовал последние {@link #KEEP} тиков, стоит на своём кадре и ничего не стоит; показался —
 * пошёл дальше с того же места. Отметку «нарисован» ставит {@code ItemRendererMixin}, обёртку — {@code SpriteContentsMixin}.
 * С Sodium и Embeddium выключено: у них своя такая же экономия и своя отрисовка предметов.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class IconMotion {
    private IconMotion() {}

    /** Сколько тиков после последнего кадра с этим значком он ещё движется. */
    static final int KEEP = 10;
    private static final boolean OTHERS = LoadingModList.get().getModFileById("sodium") != null || LoadingModList.get().getModFileById("embeddium") != null;
    /** Для замера в отладочной сцене {@code atlas}. */
    static boolean off;
    private static long now;
    static int moved, still;

    /** У спрайта (SpriteContents): когда его последний раз рисовали предметом. */
    public interface Seen {
        void arcanum$see(long tick);

        long arcanum$seen();
    }

    public static boolean applies(String namespace, String path) {
        return !OTHERS && namespace.equals("arcanum") && path.startsWith("item/");
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        now++;
    }

    public static void see(List<BakedQuad> quads) {
        Object last = null;
        for (BakedQuad quad : quads) {
            var sprite = quad.getSprite();
            if (sprite == last || sprite == null) continue;
            last = sprite;
            ((Seen) sprite.contents()).arcanum$see(now);
        }
    }

    public record Ticker(SpriteTicker inner, Seen sprite) implements SpriteTicker {
        @Override
        public void tickAndUpload(int x, int y) {
            if (!off && now - sprite.arcanum$seen() > KEEP) {
                still++;
                return;
            }
            moved++;
            inner.tickAndUpload(x, y);
        }

        @Override
        public void close() {
            inner.close();
        }
    }
}
