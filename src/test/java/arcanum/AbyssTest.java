package arcanum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arcanum.abyss.logic.AbyssLayout;
import arcanum.abyss.logic.AbyssLayout.Room;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Master;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

/** Бездонный лабиринт (п. 4.145): этажи проходимы, печатей ровно столько, сколько держит люк, труднее с каждым этажом. */
class AbyssTest {
    @Test
    void everyFloorIsPassable() {
        for (long seed = 0; seed < 40; seed++) for (int floor = 1; floor <= 34; floor++) {
            if (AbyssMath.master(floor)) continue;
            AbyssLayout l = AbyssLayout.generate(seed, floor);
            String at = "зерно " + seed + ", этаж " + floor;
            for (int i = 0; i < l.count(); i++) {
                assertTrue(l.distance(i) >= 0, at + ": до комнаты " + i + " не дойти");
                for (int d : new int[]{1, 2, 4, 8}) {
                    if ((l.doors(i) & d) == 0) continue;
                    int n = l.neighbor(i, d);
                    assertTrue(n >= 0 && (l.doors(n) & AbyssLayout.opposite(d)) != 0, at + ": проём в никуда");
                }
            }
            assertEquals(1, l.all(Room.ENTRANCE).size(), at);
            assertEquals(1, l.all(Room.EXIT).size(), at);
            assertEquals(AbyssMath.seals(floor), l.all(Room.SEAL).size(), at + ": печати");
            assertTrue(l.all(Room.TREASURE).size() >= 1, at + ": сокровищница");
            assertEquals(AbyssMath.shrine(floor) ? 1 : 0, l.all(Room.SHRINE).size(), at + ": алтарь");
            assertTrue(l.distance(l.exit()) >= l.cols - 1, at + ": люк слишком близко");
        }
    }

    @Test
    void masterFloorsAreOneArena() {
        AbyssLayout small = AbyssLayout.generate(1, 5), grand = AbyssLayout.generate(1, 10);
        assertEquals(1, small.all(Room.ARENA).size());
        assertEquals(9, grand.all(Room.ARENA).size());
        for (AbyssLayout l : List.of(small, grand)) {
            assertEquals(Room.ENTRANCE, l.room(l.entrance()));
            assertEquals(Room.EXIT, l.room(l.exit()));
            assertEquals(l.row(l.entrance()), l.row(l.exit()), "вход и люк напротив");
            assertEquals(Room.ARENA, l.room(l.neighbor(l.entrance(), AbyssLayout.E)));
            assertEquals(Room.ARENA, l.room(l.neighbor(l.exit(), AbyssLayout.W)));
        }
    }

    @Test
    void sameSeedSameFloor() {
        AbyssLayout a = AbyssLayout.generate(77, 12), b = AbyssLayout.generate(77, 12);
        int other = 0;
        AbyssLayout c = AbyssLayout.generate(77, 13);
        for (int i = 0; i < a.count(); i++) {
            assertEquals(a.room(i), b.room(i));
            assertEquals(a.doors(i), b.doors(i));
            if (a.doors(i) != c.doors(i)) other++;
        }
        assertTrue(other > 0, "этажи одного спуска одинаковы");
        assertEquals(AbyssMath.curses(5, 12), AbyssMath.curses(5, 12));
    }

    @Test
    void harderWithEveryFloor() {
        for (int f = 1; f < 60; f++) {
            assertTrue(AbyssMath.health(f + 1) > AbyssMath.health(f) && AbyssMath.damage(f + 1) > AbyssMath.damage(f));
            assertTrue(AbyssMath.crowd(f + 1, 1, false) >= AbyssMath.crowd(f, 1, false));
            assertTrue(AbyssMath.crowd(f, 4, true) <= 12, "толпа не помещается в комнату");
            assertEquals(AbyssMath.curseCount(f), new HashSet<>(AbyssMath.curses(9, f)).size());
        }
        assertEquals(0, AbyssMath.curseCount(2));
        assertEquals(3, AbyssMath.curseCount(21));
    }

    @Test
    void mastersTakeTurns() {
        assertEquals(List.of(Master.DAUGHTER, Master.GUARDIAN, Master.VOICE, Master.QUEEN, Master.DAUGHTER, Master.MAGE),
                java.util.stream.IntStream.rangeClosed(1, 6).mapToObj(i -> AbyssMath.masterOf(i * 5)).toList());
        assertEquals(1, AbyssMath.coil(10));
        assertEquals(5, AbyssMath.coil(90));
    }

    @Test
    void boonsStackAndHelp() {
        assertEquals(3, new HashSet<>(AbyssMath.offer(3, 6)).size());
        assertNotEquals(AbyssMath.offer(3, 6), AbyssMath.offer(3, 8));
        assertTrue(AbyssMath.taken(3, false) > 0.7f && AbyssMath.taken(3, false) < 0.75f);
        assertTrue(AbyssMath.taken(30, false) > 0, "кожа не делает неуязвимым");
        assertTrue(AbyssMath.etherCost(1, true) > 1 && AbyssMath.etherCost(3, true) < 1);
    }

    @Test
    void startsAfterMasters() {
        assertEquals(List.of(1), AbyssMath.starts(0));
        assertEquals(List.of(1, 6, 11), AbyssMath.starts(10));
        assertEquals(6, AbyssMath.nextStart(1, 10));
        assertEquals(1, AbyssMath.nextStart(11, 10));
        assertEquals(1, AbyssMath.nextStart(16, 0), "чужой этаж — к началу");
    }
}
