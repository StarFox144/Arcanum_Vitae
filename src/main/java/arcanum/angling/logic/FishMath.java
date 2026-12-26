package arcanum.angling.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** Дивные рыбы и вываживание (п. 4.146): где кто водится, какого размера, как тянет. Без Minecraft — проверяется тестами. */
public final class FishMath {
    private FishMath() {}

    /** Где ловят. */
    public enum Haunt {
        /** Вода медового леса. */
        HONEY,
        /** Любая другая вода обычного мира. */
        WATER,
        /** Вода Пустоши Скверны. */
        BLIGHT,
        /** Пустота под островами Изнанки: по одному виду на каждый край. */
        VOID_ISLES, VOID_VEIL, VOID_MIRE, VOID_SPIRES, VOID_ASH;

        public boolean isVoid() {
            return ordinal() >= VOID_ISLES.ordinal();
        }
    }

    /** Когда клюёт. */
    public enum Hour { ANY, NIGHT, RAIN }

    /** Вид рыбы: вес в улове, размеры в сантиметрах, сила (0…1) и цвет для эффектов. */
    public enum Fish {
        HONEY_CARP(10, 25, 60, 0.3f, 0xF2A93B),
        AMBER_PERCH(6, 15, 40, 0.45f, 0xFF8A2A),
        MOON_MINNOW(8, 8, 22, 0.15f, 0xBFD8FF),
        STORM_EEL(8, 60, 140, 0.75f, 0x7FD0FF),
        STAR_PIKE(3, 50, 120, 0.65f, 0xF4E08A),
        BLIGHT_BARB(10, 20, 45, 0.5f, 0xB04A9A),
        MOSS_TENCH(10, 30, 70, 0.35f, 0x7FBF6A),
        VEILTAIL(10, 12, 34, 0.25f, 0x9A8CFF),
        JELLY_GOBY(10, 14, 36, 0.3f, 0x7FE0A0),
        PRISM_CRUCIAN(10, 18, 42, 0.5f, 0xE6A8FF),
        ASH_ANGLER(10, 40, 90, 0.7f, 0xFF7A4A),
        VOID_STURGEON(2, 120, 280, 1f, 0x8A6BFF);

        public final String id = name().toLowerCase();
        public final int weight, min, max, color;
        public final float power;

        Fish(int weight, int min, int max, float power, int color) {
            this.weight = weight;
            this.min = min;
            this.max = max;
            this.power = power;
            this.color = color;
        }

        /** С этого размера рыба — трофейная. */
        public int trophy() {
            return Math.round(min + (max - min) * TROPHY);
        }

        public static Fish byId(String id) {
            for (Fish f : values()) if (f.id.equals(id)) return f;
            return null;
        }
    }

    public static final float TROPHY = 0.86f;
    /** Сколько из ста поклёвок — не рыба, а находка; каждая ступень удачи добавляет ещё. */
    public static final float TREASURE = 0.08f, TREASURE_LUCK = 0.03f;
    /** В обычной воде вперемешку с дивными клюёт и обычная рыба: столько поклёвок из ста — её. */
    public static final float COMMON = 0.45f;

    /** Кто клюёт в этом месте в этот час. */
    public static List<Fish> school(Haunt at, boolean night, boolean rain) {
        List<Fish> out = new ArrayList<>();
        switch (at) {
            case HONEY -> {
                out.add(Fish.HONEY_CARP);
                out.add(Fish.AMBER_PERCH);
            }
            case BLIGHT -> out.add(Fish.BLIGHT_BARB);
            case VOID_ISLES -> out.add(Fish.MOSS_TENCH);
            case VOID_VEIL -> out.add(Fish.VEILTAIL);
            case VOID_MIRE -> out.add(Fish.JELLY_GOBY);
            case VOID_SPIRES -> out.add(Fish.PRISM_CRUCIAN);
            case VOID_ASH -> out.add(Fish.ASH_ANGLER);
            default -> {}
        }
        if (at.isVoid()) out.add(Fish.VOID_STURGEON);
        else {
            if (night) {
                out.add(Fish.MOON_MINNOW);
                out.add(Fish.STAR_PIKE);
            }
            if (rain) out.add(Fish.STORM_EEL);
        }
        return out;
    }

    /** Условие вида — для подсказки в книге улова. */
    public static Hour hour(Fish f) {
        return switch (f) {
            case MOON_MINNOW, STAR_PIKE -> Hour.NIGHT;
            case STORM_EEL -> Hour.RAIN;
            default -> Hour.ANY;
        };
    }

    /** Кого вытянет: редких удача делает чаще. null — здесь дивных рыб нет. */
    public static Fish pick(List<Fish> school, float luck, RandomGenerator rnd) {
        float total = 0;
        for (Fish f : school) total += share(f, luck);
        if (total <= 0) return null;
        float at = rnd.nextFloat() * total;
        for (Fish f : school) if ((at -= share(f, luck)) < 0) return f;
        return school.get(school.size() - 1);
    }

    private static float share(Fish f, float luck) {
        return f.weight + (f.weight < 5 ? Math.max(0, luck) * 0.7f : 0);
    }

    /** Размер: чаще средний, удача подталкивает к большому. */
    public static int size(Fish f, float luck, RandomGenerator rnd) {
        float k = (rnd.nextFloat() + rnd.nextFloat()) / 2;
        k = Math.min(1, k + Math.max(0, luck) * 0.04f * rnd.nextFloat());
        return Math.round(f.min + (f.max - f.min) * k);
    }

    /** Сколько ждать поклёвки, в тиках. */
    public static int patience(int lure, boolean rain, RandomGenerator rnd) {
        int t = 100 + rnd.nextInt(320) - lure * 80;
        return Math.max(40, rain ? t * 3 / 4 : t);
    }

    /**
     * Вываживание. Держишь — леска подтягивает рыбу и натягивается; отпустил — слабнет, а рыба отходит. На рывке тянуть
     * опасно: перетянешь — порвётся. За несколько тиков до рывка поплавок вздрагивает.
     */
    public static final class Fight {
        public static final int WARN = 9;
        public final float power;
        public float tension = 0.3f, progress = 0.32f;
        private int calm, burst;
        private final RandomGenerator rnd;

        public Fight(float power, RandomGenerator rnd) {
            this.power = power;
            this.rnd = rnd;
            calm = 26 + rnd.nextInt(14);
        }

        public boolean bursting() {
            return calm <= 0;
        }

        /** Сейчас рванёт. */
        public boolean warning() {
            return calm > 0 && calm <= WARN;
        }

        /** Один тик; 0 — борьба идёт, 1 — поймал, −1 — сошла, −2 — леска лопнула. */
        public int tick(boolean reel) {
            boolean wild = bursting();
            if (reel) {
                tension += wild ? 0.016f + 0.05f * power : 0.004f + 0.014f * power;
                progress += wild ? 0.002f : 0.0125f - 0.005f * power;
            } else {
                tension -= wild ? 0.022f : 0.04f;
                progress -= wild ? 0.0015f + 0.0035f * power : 0.0012f;
            }
            tension = Math.max(0, tension);
            if (wild) {
                if (--burst <= 0) calm = Math.round(44 - 16 * power) + rnd.nextInt(14);
            } else if (--calm <= 0) burst = Math.round(10 + 10 * power) + rnd.nextInt(6);
            return tension >= 1 ? -2 : progress >= 1 ? 1 : progress <= 0 ? -1 : 0;
        }
    }
}
