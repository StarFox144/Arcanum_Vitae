package arcanum;

import arcanum.boss.logic.BossMath;
import arcanum.boss.logic.HiveMath;
import arcanum.boss.logic.MageMath;
import arcanum.boss.logic.MageMath.Move;
import arcanum.boss.logic.MageMath.Spell;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Безумный маг (п. 4.140): выбор ударов, кража печати, двойники и Хоровод печатей. */
class MageTest {
    @Test
    void standsBetweenQueenAndGuardian() {
        assertTrue(MageMath.HEALTH > HiveMath.HEALTH && MageMath.HEALTH < BossMath.GUARDIAN_HEALTH, "маг — на полпути до Изнанки");
        assertTrue(MageMath.REWARD_THEORY > HiveMath.REWARD_THEORY);
        assertTrue(MageMath.ROAM < MageMath.ARENA && MageMath.DOUBLES_RING < MageMath.ARENA);
    }

    @Test
    void movesFollowPhases() {
        assertEquals(1, MageMath.phase(300, 300));
        assertEquals(2, MageMath.phase(180, 300));
        assertEquals(3, MageMath.phase(90, 300));
        Random r = new Random(4140);
        for (int phase = 1; phase <= 3; phase++) {
            Set<Move> seen = EnumSet.noneOf(Move.class);
            Move last = null;
            for (int i = 0; i < 6000; i++) {
                int cards = i % (MageMath.CARDS_MAX + 1);
                boolean doubles = phase > 1 && i % 5 == 0;
                Move m = MageMath.next(phase, last, cards, doubles, r::nextInt);
                assertNotEquals(last, m, "один и тот же удар подряд");
                if (cards == 0) assertNotEquals(Move.CAST, m, "колдовать нечем — печатей нет");
                if (cards == MageMath.CARDS_MAX) assertNotEquals(Move.THEFT, m, "руки полны — красть некуда");
                if (doubles) assertTrue(m != Move.DOUBLES && m != Move.ROUND, "пока живы двойники, новых сцен нет");
                seen.add(m);
                last = m;
            }
            assertEquals(phase >= 2, seen.contains(Move.DOUBLES), "двойники — со второй фазы");
            assertEquals(phase == 3, seen.contains(Move.ROUND), "Хоровод — только в третьей");
            assertEquals(4 + phase, seen.size(), "в фазе " + phase + " идут все удары");
        }
    }

    @Test
    void threadBreaks() {
        assertTrue(MageMath.holds(8, 0, 0));
        assertFalse(MageMath.holds(MageMath.THEFT_RANGE + 0.1, 0, 0), "далеко — нить рвётся");
        assertFalse(MageMath.holds(8, MageMath.THEFT_BLIND, 0), "за столбом — рвётся");
        assertFalse(MageMath.holds(8, 0, MageMath.THEFT_BREAK), "от удара по магу — рвётся");
        assertTrue(MageMath.THEFT_BLIND < MageMath.THEFT_TICKS / 2, "за столб успевают спрятаться и к концу нити");
    }

    /** Любая печать посоха становится каким-нибудь заклинанием, а в книге мага есть все шесть. */
    @Test
    void everySigilBecomesSpell() {
        Set<Spell> stolen = EnumSet.noneOf(Spell.class);
        for (String id : new String[]{"spark", "rift", "gust", "lantern", "exchange", "stasis", "wind_step", "ward", "chain_lightning", "raise", "transfer",
                "frost_lance", "mend", "stone_spikes", "vortex", "wind_blades", "quake", "drain", "meteor", "growth", "ore_sense", "levitate", "ether_bridge"}) {
            assertNotNull(arcanum.core.SigilArt.of(id), id);
            stolen.add(MageMath.spell(id));
        }
        assertEquals(EnumSet.allOf(Spell.class), stolen, "из печатей игрока складываются все заклинания");
        Set<Spell> book = EnumSet.noneOf(Spell.class);
        for (String id : MageMath.BOOK) book.add(MageMath.spell(id));
        assertEquals(EnumSet.allOf(Spell.class), book, "в книге — по одной на заклинание");
        assertEquals(Spell.VORTEX, MageMath.spell("нет такой"));
        for (Spell s : Spell.values()) assertTrue(s.warn >= 16 && s.damage <= 10, s + ": метку видно заранее, и удар не смертельный");
    }

    @Test
    void doublesStandApart() {
        for (int phase = 2; phase <= 3; phase++) {
            int n = MageMath.doubles(phase) + 1;
            for (int i = 0; i < n; i++) {
                double[] a = MageMath.ring(i, n, 0.7), b = MageMath.ring((i + 1) % n, n, 0.7);
                assertEquals(MageMath.DOUBLES_RING, Math.hypot(a[0], a[1]), 1e-6);
                assertTrue(Math.hypot(a[0] - b[0], a[1] - b[1]) > MageMath.SHATTER_RADIUS * 2, "осколки одного не задевают стоящего у другого");
            }
        }
    }

    /** До следующего безопасного сектора можно дойти шагом, и он никогда не тот же самый. */
    @Test
    void roundCanBeDanced() {
        for (int s = 0; s < MageMath.SECTORS; s++) {
            double a = MageMath.angle(s);
            assertEquals(s, MageMath.sector(Math.cos(a) * 6, Math.sin(a) * 6), "середина сектора — в нём самом");
        }
        assertEquals(-1, MageMath.sector(0.5, 0.5), "в середине не отсидеться");
        assertEquals(3, MageMath.steps(0));
        assertEquals(5, MageMath.steps(9));
        Random r = new Random(41);
        Set<Integer> first = new HashSet<>();
        double walk = 4.3 / 20 * MageMath.BEAT_EVERY;
        for (int i = 0; i < 500; i++) {
            int[] q = MageMath.sequence(MageMath.steps(i % 4), r::nextInt);
            first.add(q[0]);
            for (int k = 1; k < q.length; k++) {
                assertNotEquals(q[k - 1], q[k]);
                double a = MageMath.angle(q[k - 1]), b = MageMath.angle(q[k]), at = 4;
                assertTrue(Math.hypot(Math.cos(a) - Math.cos(b), Math.sin(a) - Math.sin(b)) * at <= walk, "не добежать");
            }
        }
        assertEquals(MageMath.SECTORS, first.size());
        for (int n = 3; n <= 5; n++) {
            assertTrue(MageMath.beatAt(0, n) > MageMath.showAt(n - 1) + MageMath.SHOW_EVERY, "сначала показ, потом удары");
            for (int i = 1; i < n; i++) assertEquals(MageMath.BEAT_EVERY, MageMath.beatAt(i, n) - MageMath.beatAt(i - 1, n));
            assertTrue(MageMath.roundTicks(n) > MageMath.beatAt(n - 1, n));
        }
    }
}
