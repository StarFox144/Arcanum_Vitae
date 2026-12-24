package arcanum.test;

import arcanum.ArcanumMod;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.List;
import java.util.Locale;

/**
 * Только часть игровых тестов — для быстрых проверок по ходу работы (п. 4.121):
 * {@code gradlew runGameTestServer -PgameTests=familiar,charm} оставит те, у кого пакет или имя содержит одно из слов.
 * Без свойства идут все. {@code runGameTestsA runGameTestsB} делят их на общий пакет и тесты со своими пакетами (п. 4.133).
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
final class TestFilter {
    private TestFilter() {}

    private static boolean done;

    /**
     * Странствующий арканист приходит к игрокам по случаю, а у тестового игрока нет каналов модов: его приход
     * ронял сервер посреди прогона (п. 4.132). Приход проверяет свой тест, случайные — выключены.
     */
    @SubscribeEvent
    static void noRandomGuests(LevelEvent.Load event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level && level.getServer() instanceof GameTestServer server) {
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DO_TRADER_SPAWNING).set(false, server);
        }
    }

    /** Мир уже грузится, а пакеты тестов сервер ещё не собрал. */
    @SubscribeEvent
    @SuppressWarnings("unchecked")
    static void onLoad(LevelEvent.Load event) throws ReflectiveOperationException {
        String want = System.getProperty("arcanum.gameTests", "").toLowerCase(Locale.ROOT), part = System.getProperty("arcanum.gameTestsPart", "");
        if (done || want.isBlank() && part.isBlank() || !(event.getLevel().getServer() instanceof GameTestServer server)) return;
        done = true;
        var field = GameTestServer.class.getDeclaredField("testFunctions");
        field.setAccessible(true);
        List<TestFunction> all = (List<TestFunction>) field.get(server);
        int before = all.size();
        if (!want.isBlank()) all.removeIf(t -> java.util.Arrays.stream(want.split(",")).noneMatch(w -> t.testName().toLowerCase(Locale.ROOT).contains(w) || t.batchName().toLowerCase(Locale.ROOT).contains(w)));
        if (!part.isBlank()) all.removeIf(t -> t.batchName().equals("defaultBatch") != part.equals("shared"));
        ArcanumMod.LOG.info("[тесты] отобрано {} из {} по «{}» {}", all.size(), before, want, part);
    }
}
