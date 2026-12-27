package arcanum.staff;

import arcanum.ArcanumMod;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Печати, которые длятся (п. 4.68): волна Каменных шипов, Воронка. Живут только в памяти сервера — несколько секунд,
 * в мире не сохраняются; тикают в конце тика своего мира.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class SigilFields {
    private SigilFields() {}

    /** Действие печати во времени: false — закончилось. */
    public interface Field {
        boolean tick(ServerLevel level);
    }

    private static final Map<ServerLevel, List<Field>> FIELDS = new WeakHashMap<>();

    public static void add(ServerLevel level, Field field) {
        FIELDS.computeIfAbsent(level, k -> new ArrayList<>()).add(field);
    }

    /** Сколько печатей сейчас действует в мире (для тестов). */
    public static int active(ServerLevel level) {
        List<Field> list = FIELDS.get(level);
        return list == null ? 0 : list.size();
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return; // /tick freeze держит и печати
        List<Field> list = FIELDS.get(level);
        if (list == null || list.isEmpty()) return;
        // новые действия, начатые во время тика, ждут следующего
        List<Field> now = new ArrayList<>(list);
        list.clear();
        for (Field f : now) {
            if (f.tick(level)) list.add(f);
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        FIELDS.clear();
        BattleSigils.forget(); // вышли из мира посреди печати: иначе в следующем она считается всё ещё идущей (п. 4.148)
        UtilitySigils.forget();
    }
}
