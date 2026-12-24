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

    /**
     * Тест начинается, когда вокруг его площадки всё уже обновляется (п. 4.138). Место прогона случайно, и край площадки
     * часто оказывается краем чанка: сущность, отлетев на блок, застывала, если соседний чанк не успел загрузиться.
     * Чанки грузятся в реальном времени, а такты тут идут без пауз, поэтому на быстрой машине GitHub не успевало чаще.
     */
    private static TestFunction settled(TestFunction t) {
        return new TestFunction(t.batchName(), t.testName(), t.structureName(), t.rotation(), t.maxTicks(), t.setupTicks(), t.required(), t.manualOnly(),
                t.maxAttempts(), t.requiredSuccesses(), t.skyAccess(), helper -> {
            var box = helper.getBounds().inflate(12);
            for (int cx = (int) Math.floor(box.minX) >> 4; cx <= (int) Math.floor(box.maxX) >> 4; cx++)
                for (int cz = (int) Math.floor(box.minZ) >> 4; cz <= (int) Math.floor(box.maxZ) >> 4; cz++)
                    ArcanumGameTests.hold(helper.getLevel(), cx, cz, true);
            t.run(helper);
        });
    }

    /** Мир уже грузится, а пакеты тестов сервер ещё не собрал. */
    @SubscribeEvent
    @SuppressWarnings("unchecked")
    static void onLoad(LevelEvent.Load event) throws ReflectiveOperationException {
        String want = System.getProperty("arcanum.gameTests", "").toLowerCase(Locale.ROOT), part = System.getProperty("arcanum.gameTestsPart", "");
        if (done || !(event.getLevel().getServer() instanceof GameTestServer server)) return;
        done = true;
        var field = GameTestServer.class.getDeclaredField("testFunctions");
        field.setAccessible(true);
        List<TestFunction> all = (List<TestFunction>) field.get(server);
        all.replaceAll(TestFilter::settled);
        if (want.isBlank() && part.isBlank()) return;
        int before = all.size();
        if (!want.isBlank()) all.removeIf(t -> java.util.Arrays.stream(want.split(",")).noneMatch(w -> t.testName().toLowerCase(Locale.ROOT).contains(w) || t.batchName().toLowerCase(Locale.ROOT).contains(w)));
        if (!part.isBlank()) all.removeIf(t -> t.batchName().equals("defaultBatch") != part.equals("shared"));
        ArcanumMod.LOG.info("[тесты] отобрано {} из {} по «{}» {}", all.size(), before, want, part);
    }
}
