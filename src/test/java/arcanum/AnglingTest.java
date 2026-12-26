package arcanum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arcanum.angling.logic.CarpetMath;
import arcanum.angling.logic.FishMath;
import arcanum.angling.logic.FishMath.Fight;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.angling.logic.FishMath.Haunt;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class AnglingTest {
    /** Каждый вид где-нибудь да клюёт, а в обычной воде днём без дождя дивных рыб нет. */
    @Test
    void everyFishHasItsHaunt() {
        var seen = EnumSet.noneOf(Fish.class);
        for (Haunt h : Haunt.values()) for (int k = 0; k < 4; k++) seen.addAll(FishMath.school(h, (k & 1) != 0, (k & 2) != 0));
        assertEquals(EnumSet.allOf(Fish.class), seen);
        assertTrue(FishMath.school(Haunt.WATER, false, false).isEmpty());
        assertNull(FishMath.pick(List.of(), 0, new Random(1)));
        for (Fish f : Fish.values()) assertEquals(f, Fish.byId(f.id));
    }

    @Test
    void sizesStayInRangeAndLuckHelps() {
        var rnd = new Random(5);
        for (Fish f : Fish.values()) {
            double plain = 0, lucky = 0;
            int trophies = 0;
            for (int i = 0; i < 4000; i++) {
                int a = FishMath.size(f, 0, rnd), b = FishMath.size(f, 3, rnd);
                assertTrue(a >= f.min && a <= f.max && b >= f.min && b <= f.max, f + ": " + a + ", " + b);
                plain += a;
                lucky += b;
                if (a >= f.trophy()) trophies++;
            }
            assertTrue(lucky > plain, f + ": удача не помогла");
            assertTrue(trophies > 40 && trophies < 400, f + ": трофеев " + trophies + " из 4000");
        }
        var school = FishMath.school(Haunt.VOID_ASH, false, false);
        int plain = 0, lucky = 0;
        for (int i = 0; i < 6000; i++) {
            if (FishMath.pick(school, 0, rnd) == Fish.VOID_STURGEON) plain++;
            if (FishMath.pick(school, 3, rnd) == Fish.VOID_STURGEON) lucky++;
        }
        assertTrue(plain > 600 && lucky > plain * 1.4, plain + " → " + lucky);
    }

    private static int play(Fish f, long seed, int style) {
        var rnd = new Random(seed);
        Fight fight = new Fight(f.power, rnd);
        for (int t = 1; t < 4000; t++) {
            boolean reel = switch (style) {
                case 0 -> !fight.bursting() && !fight.warning() && fight.tension < 0.8f; // внимательный
                case 1 -> true;                                                       // тянет не глядя
                default -> false;                                                     // забыл про удочку
            };
            int r = fight.tick(reel);
            if (r != 0) return r > 0 ? t : r;
        }
        return 0;
    }

    /** Внимательный вытянет любую за 4…40 секунд, тянущий без оглядки рвёт леску на сильной, зевака рыбу теряет. */
    @Test
    void patienceWinsTheFight() {
        for (Fish f : Fish.values()) {
            int snapped = 0;
            for (int s = 0; s < 200; s++) {
                int t = play(f, s, 0);
                assertTrue(t >= 60 && t <= 1000, f + ": " + t + " тиков, сила " + f.power);
                if (play(f, s, 1) == -2) snapped++;
                assertEquals(-1, play(f, s, 2), f + ": сошла");
            }
            assertTrue(f.power < 0.4f || snapped > 190, f + ": лопнула " + snapped + " раз из 200");
        }
    }

    @Test
    void biteWaitsFitTheRod() {
        var rnd = new Random(9);
        for (int i = 0; i < 2000; i++) {
            int plain = FishMath.patience(0, false, rnd), lured = FishMath.patience(3, true, rnd);
            assertTrue(plain >= 100 && plain <= 420 && lured >= 40 && lured <= 140, plain + ", " + lured);
        }
    }

    /** Ковёр: в обычном мире быстрее, чем в Изнанке; над истощённой землёй садится; дальние перелёты по карману чанкам. */
    @Test
    void carpetFeedsOnTheLand() {
        assertTrue(CarpetMath.speed(false, false) > CarpetMath.speed(true, false));
        assertTrue(CarpetMath.speed(false, true) < CarpetMath.speed(false, false));
        assertTrue(CarpetMath.fed(CarpetMath.SPARE + 1) && !CarpetMath.fed(CarpetMath.SPARE - 1));
        double chunk = 16 / CarpetMath.speed(false, false) / CarpetMath.SIP_TICKS * CarpetMath.SIP;
        assertTrue(chunk < 2, "за чанк уходит " + chunk);
        double y = 0;
        for (int i = 0; i <= 20; i++) y = Math.max(y, Math.abs(CarpetMath.wave(i / 20.0, 0.5, 100, 1)));
        assertTrue(y > 0.03 && y < 0.25, "волна " + y);
    }
}
