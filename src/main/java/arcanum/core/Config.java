package arcanum.core;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Конфиг-множители (раздел 21.4 плана). Пока только то, что используется в MVP. */
public final class Config {
    private Config() {}

    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    public static final ModConfigSpec.DoubleValue SPEED_MULTIPLIER;
    public static final ModConfigSpec.IntValue SCAN_TICKS;
    public static final ModConfigSpec.EnumValue<arcanum.weave.logic.WeaveMath.Difficulty> WEAVE_DIFFICULTY;
    public static final ModConfigSpec.BooleanValue SKIP_WEAVE;
    public static final ModConfigSpec.BooleanValue GIVE_GUIDE;
    public static final ModConfigSpec.IntValue CRUCIBLE_CAPACITY;
    public static final ModConfigSpec.DoubleValue CORRUPTION_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue CORRUPTION_BLOCK_SPREAD;
    public static final ModConfigSpec.BooleanValue CORRUPTION_MOBS;
    public static final ModConfigSpec.BooleanValue CORRUPTION_BIOME_SPREAD;
    public static final ModConfigSpec.DoubleValue AURA_BASE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue AURA_REGEN_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue AURA_TICK_BUDGET_MS;
    public static final ModConfigSpec.DoubleValue AUTOCALC_LOSS;
    public static final ModConfigSpec.BooleanValue WARP_EVENTS;
    public static final ModConfigSpec.BooleanValue WORLD_EVENTS, CRIMSON_NIGHT, STAR_CRATERS;
    public static final ModConfigSpec.DoubleValue WORLD_EVENT_FREQUENCY;
    public static final ModConfigSpec.BooleanValue STAFF_AURA_DRAW;
    public static final ModConfigSpec.IntValue GOLEM_MAX_PER_PLAYER;
    public static final ModConfigSpec.DoubleValue BOSS_HEALTH_MULTIPLIER;
    public static final ModConfigSpec.IntValue LABYRINTH_RESET_MINUTES;

    static {
        B.push("progression");
        SPEED_MULTIPLIER = B.comment("Множитель всех получаемых очков знаний")
                .defineInRange("speedMultiplier", 1.0, 0.1, 10.0);
        SCAN_TICKS = B.comment("Сколько тиков нужно смотреть на блок или моба, чтобы изучить его (20 тиков = 1 сек)")
                .defineInRange("scanTicks", 30, 5, 200);
        GIVE_GUIDE = B.comment("Выдавать Путеводитель арканиста при первом входе в мир (п. 4.69)")
                .define("giveGuideBook", true);
        B.pop();

        B.push("research");
        WEAVE_DIFFICULTY = B.comment("Сложность Плетения: EASY — без пустот, якоря ближе; NORMAL; HARD — искажённые клетки с тира 2")
                .defineEnum("weaveDifficulty", arcanum.weave.logic.WeaveMath.Difficulty.NORMAL);
        SKIP_WEAVE = B.comment("Для модпаков: заменить Плетение оплатой Теорией (1 очко за якорь, не меньше 2)")
                .define("skipWeave", false);
        B.pop();

        B.push("crucible");
        CRUCIBLE_CAPACITY = B.comment("Максимум раствора в тигле; излишек превращается в Скверну")
                .defineInRange("capacity", 500, 50, 10000);
        B.pop();

        B.push("aura");
        AURA_BASE_MULTIPLIER = B.comment("Множитель естественной базы ауры всех чанков (применяется к чанкам при первом расчёте)")
                .defineInRange("baseMultiplier", 1.0, 0.1, 10.0);
        AURA_REGEN_MULTIPLIER = B.comment("Множитель скорости восстановления эфира")
                .defineInRange("regenMultiplier", 1.0, 0.0, 10.0);
        AURA_TICK_BUDGET_MS = B.comment("Бюджет тика ауры на измерение, мс; необработанные чанки переносятся на следующий тик")
                .defineInRange("tickBudgetMs", 0.5, 0.05, 20.0);
        B.pop();

        B.push("corruption");
        CORRUPTION_MULTIPLIER = B.comment("Множитель всей выделяемой Скверны")
                .defineInRange("generationMultiplier", 1.0, 0.0, 10.0);
        CORRUPTION_BLOCK_SPREAD = B.comment("Скверна портит траву, листву и брёвна, а порченые блоки заражают соседние")
                .define("blockSpread", true);
        CORRUPTION_MOBS = B.comment("Порченые мобы: звери из животных, ползучие слизи, Шепчущие (раздел 13.4)")
                .define("mobs", true);
        CORRUPTION_BIOME_SPREAD = B.comment("«Прорыв» превращает чанк в биом «Пустошь Скверны», а «Рана» умножает Скверну соседей (раздел 13.2–13.3)")
                .define("biomeSpread", true);
        B.pop();

        B.push("warp");
        WARP_EVENTS = B.comment("События Помутнения (шёпот, тени, видения…). Выключение не убирает само Помутнение")
                .define("events", true);
        B.pop();

        B.push("worldEvents");
        WORLD_EVENTS = B.comment("События мира (п. 4.142): эфирная буря, звездопад, багровая ночь. Идут, только если включено и правило игры doWeatherCycle")
                .define("enabled", true);
        WORLD_EVENT_FREQUENCY = B.comment("Множитель частоты событий; при 1 событие случается в среднем раз в 3–4 дня")
                .defineInRange("frequency", 1.0, 0.0, 10.0);
        CRIMSON_NIGHT = B.comment("Багровая ночь: порченые осаждают проснувшуюся башню. Выключите, чтобы оставить бурю и звездопад")
                .define("crimsonNight", true);
        STAR_CRATERS = B.comment("Упавшая звезда выбивает кратер в природной земле (ещё нужно правило игры mobGriefing); иначе просто ложится сверху")
                .define("starCraters", true);
        B.pop();

        B.push("staff");
        STAFF_AURA_DRAW = B.comment("С тира 2 посох досасывает недостающий эфир из ауры чанка (0.2 Скверны за единицу); если и аура пуста — откат")
                .define("auraDraw", true);
        B.pop();

        B.push("boss");
        BOSS_HEALTH_MULTIPLIER = B.comment("Множитель здоровья боссов (раздел 19); +50 % за каждого лишнего игрока рядом считается отдельно")
                .defineInRange("healthMultiplier", 1.0, 0.1, 10.0);
        B.pop();

        B.push("underside");
        LABYRINTH_RESET_MINUTES = B.comment("Через сколько минут реального времени пройденный лабиринт закрывается и Ключ ищет новый (раздел 18.2)")
                .defineInRange("labyrinthResetMinutes", 60, 1, 10080);
        B.pop();

        B.push("golem");
        GOLEM_MAX_PER_PLAYER = B.comment("Сколько големов может оживить один игрок (раздел 16.6); 0 — без ограничения")
                .defineInRange("maxPerPlayer", 32, 0, 1024);
        B.pop();

        B.push("essences");
        AUTOCALC_LOSS = B.comment("Доля эссенций, которая сохраняется при автоматическом расчёте состава по рецепту")
                .defineInRange("autoCalcLoss", 0.75, 0.1, 1.0);
        B.pop();
    }

    public static final ModConfigSpec SPEC = B.build();
}
