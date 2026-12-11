package arcanum.staff;

import arcanum.ArcanumMod;
import net.minecraft.resources.ResourceLocation;

/** Компоненты посоха тиров 1–3 (раздел 8.1 плана; ёмкость кости поднята до 50 — п. 2.4 v1.1). */
public final class StaffParts {
    private StaffParts() {}

    /** Порядок значений важен: номер древка выбирает слой модели посоха (свойство {@code arcanum:shaft}). */
    public enum Shaft {
        OAK("oak", 25f, 0f), BONE("bone", 50f, 0f), SILVERWOOD("silverwood", 75f, 0.25f), STARSILVER("starsilver", 120f, 0f),
        ETHER_STEEL("ether_steel", 250f, 0f),
        /** Пустотная материя (8.1, тир 4): 500 эфира, «чинит себя за счёт Скверны вокруг» — ест Скверну чанка, отдаёт эфир. */
        VOID("void", 500f, 0f),
        /** Ткацкое древко из Нити Мироздания — Посох Ткача (19.4): 1000 эфира, в руке тянет 0.5 эфира в секунду из ауры. */
        WEAVER("weaver", 1000f, 0.5f);

        public final String id;
        public final float capacity;
        /** Сколько эфира в секунду древко само берёт из ауры чанка, пока посох в руке (Серебрянник — 8.1). */
        public final float handCharge;

        Shaft(String id, float capacity, float handCharge) {
            this.id = id;
            this.capacity = capacity;
            this.handCharge = handCharge;
        }

        /** Эфирная сталь «не ломается от сбоев» (8.1): пустой посох просто не срабатывает, без отката. Древки выше — тоже. */
        public boolean steady() {
            return this == ETHER_STEEL || this == VOID || this == WEAVER;
        }

        /** Древко ест Скверну чанка (Пустотная материя): 0.1 в секунду за 1 эфир. */
        public boolean feedsOnCorruption() {
            return this == VOID;
        }

        public static Shaft byId(String id) {
            for (Shaft s : values()) if (s.id.equals(id)) return s;
            return OAK;
        }
    }

    /** Порядок значений важен: номер навершия выбирает слой модели посоха (свойство {@code arcanum:cap}). */
    public enum Cap {
        COPPER("copper", 0.0, 0), GOLD("gold", 0.10, 0), STARSILVER("starsilver", 0.20, 0), ETHER_STEEL("ether_steel", 0.30, 1),
        /** Безмолвное (8.1, тир 4): −40 % эфира, слот модификатора, «печати не дают Скверну». */
        SILENT("silent", 0.40, 1);

        public final String id;
        public final double discount;
        /** Дополнительные слоты модификаторов печати (8.3: «2 + бонус навершия», Фокус-кузня). */
        public final int bonusSlots;

        Cap(String id, double discount, int bonusSlots) {
            this.id = id;
            this.discount = discount;
            this.bonusSlots = bonusSlots;
        }

        public static Cap byId(String id) {
            for (Cap c : values()) if (c.id.equals(id)) return c;
            return COPPER;
        }
    }

    /** Пустотное древко: сколько Скверны в секунду съедает и сколько эфира за неё даёт. */
    public static final float VOID_FEED_CORRUPTION = 0.1f;
    public static final float VOID_FEED_ETHER = 1f;

    /** Сердечник: id первичной эссенции (кристалл) или BALANCED. */
    public static final String BALANCED = "arcanum:balanced";
    /** Сердечник из Ядра узла (8.1): посох сам заряжается от ауры, где бы ни лежал. */
    public static final String NODE_CORE = "arcanum:node_core";
    /** Сколько эфира в секунду берёт посох с Ядром узла. */
    public static final float NODE_CORE_CHARGE = 1f;

    /** Как печать тратит эфир: разово, за каждый блок или каждую секунду удержания ПКМ (8.3: «5 / сек»). */
    public enum Mode { ONCE, PER_BLOCK, CHANNEL }

    /**
     * Печати тиров 1–3 (раздел 8.3; стихийные — п. 4.68). Сродство — эссенция, сердечник которой удешевляет и усиливает
     * печать. Новые печати — только в конец: номер печати нигде не хранится, но порядок задаёт ряд в творческой вкладке.
     *
     * @param cost     базовая стоимость в эфире (за выстрел, блок, секунду или применение)
     * @param cooldown перезарядка в тиках
     * @param tier     ступень (1 — Ученика, 2 — Адепта, 3 — Мастера): размер магического круга, печать на значке
     */
    public enum Sigil {
        SPARK("spark", "ignis", 2f, 10, Mode.ONCE, 1),
        RIFT("rift", "terra", 1f, 5, Mode.ONCE, 1),
        GUST("gust", "ventus", 3f, 20, Mode.ONCE, 1),
        LANTERN("lantern", "ordo", 2f, 20, Mode.ONCE, 1),
        EXCHANGE("exchange", "terra", 1f, 10, Mode.PER_BLOCK, 2),
        STASIS("stasis", "aqua", 5f, 0, Mode.CHANNEL, 2),
        WIND_STEP("wind_step", "ventus", 8f, 20, Mode.ONCE, 2),
        WARD("ward", "ordo", 4f, 0, Mode.CHANNEL, 2),
        CHAIN_LIGHTNING("chain_lightning", "ignis", 10f, 30, Mode.ONCE, 3),
        RAISE("raise", "terra", 1f, 10, Mode.PER_BLOCK, 3),
        TRANSFER("transfer", "chaos", 30f, 100, Mode.ONCE, 3),
        /** Ледяное копьё (п. 4.68): луч до 20 блоков — урон, замедление, вода на пути замерзает. */
        FROST_LANCE("frost_lance", "aqua", 6f, 25, Mode.ONCE, 2),
        /** Исцеление: лечит заклинателя, с Расширением — союзников рядом; нежить вокруг обжигает. */
        MEND("mend", "ordo", 8f, 60, Mode.ONCE, 2),
        /** Каменные шипы: волна шипов из земли по взгляду — урон и подброс. */
        STONE_SPIKES("stone_spikes", "terra", 7f, 30, Mode.ONCE, 2),
        /** Воронка: 4 секунды тянет существ и предметы в точку под прицелом, в конце — схлопывание. */
        VORTEX("vortex", "chaos", 14f, 80, Mode.ONCE, 3),
        // ---------- п. 4.80: боевые ----------
        /** Клинки ветра: веер серпов ветра режет врагов и траву на пути. */
        WIND_BLADES("wind_blades", "ventus", 6f, 20, Mode.ONCE, 2),
        /** Сотрясение: удар посохом о землю — волна по земле вокруг подбрасывает врагов. */
        QUAKE("quake", "saxum", 7f, 40, Mode.ONCE, 2),
        /** Иссушение: пока держите ПКМ — луч тянет жизнь из цели и лечит вас. */
        DRAIN("drain", "mors", 4f, 0, Mode.CHANNEL, 2),
        /** Звездопад: в точку под прицелом с неба падает пылающий камень. */
        METEOR("meteor", "lux", 18f, 100, Mode.ONCE, 3),
        // ---------- п. 4.80: печати странника ----------
        /** Цветение: посевы и саженцы вокруг точки под прицелом подрастают. */
        GROWTH("growth", "herba", 3f, 30, Mode.ONCE, 1),
        /** Чутьё недр: волна в землю — руды вокруг светятся сквозь камень. */
        ORE_SENSE("ore_sense", "metallum", 6f, 100, Mode.ONCE, 2),
        /** Парение: пока держите ПКМ — подъём; отпустили — мягкое падение. */
        LEVITATE("levitate", "motus", 3f, 0, Mode.CHANNEL, 2),
        /** Эфирный мост: мост из светящихся плит по взгляду; через 20 секунд тает. */
        ETHER_BRIDGE("ether_bridge", "iter", 0.5f, 20, Mode.PER_BLOCK, 2);

        public final String id;
        public final ResourceLocation affinity;
        public final float cost;
        public final int cooldown;
        public final Mode mode;
        public final int tier;

        Sigil(String id, String affinity, float cost, int cooldown, Mode mode, int tier) {
            this.id = id;
            this.affinity = ArcanumMod.rl(affinity);
            this.cost = cost;
            this.cooldown = cooldown;
            this.mode = mode;
            this.tier = tier;
        }

        public static Sigil byId(String id) {
            for (Sigil s : values()) if (s.id.equals(id)) return s;
            return null;
        }
    }
}
