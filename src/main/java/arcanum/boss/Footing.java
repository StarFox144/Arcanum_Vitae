package arcanum.boss;

import arcanum.boss.logic.BossMath;
import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Где боссу можно встать (п. 4.120). Прыжок, Врата и призыв ставят существо прямо в точку, мимо обычных столкновений:
 * если цель стояла вплотную к колонне или за грудой слизи, босс оказывался внутри блоков и подолгу оттуда выбирался.
 */
public final class Footing {
    private Footing() {}

    /** Шаг поиска по высоте и сколько шагов вверх или вниз (три блока). */
    private static final double RISE = 0.125;
    private static final int RISES = 24;

    /** Ближайшее к to место, где body стоит целиком: ищем от to в сторону from; нигде — остаётся в from. */
    public static Vec3 near(Level level, Entity body, Vec3 from, Vec3 to) {
        return near(level, body, from, to, null);
    }

    /** То же, но место должно ещё и подойти: например, дуга прыжка туда не задевает потолок. */
    public static Vec3 near(Level level, Entity body, Vec3 from, Vec3 to, @Nullable java.util.function.Predicate<Vec3> also) {
        int n = Math.max(1, (int) Math.ceil(from.subtract(to).horizontalDistance() / 0.75));
        for (int i = 0; i < n; i++) {
            Vec3 at = stand(level, body, to.add((from.x - to.x) * i / n, 0, (from.z - to.z) * i / n));
            if (at != null && (also == null || also.test(at))) return at;
        }
        return from;
    }

    /** Опора в этом столбце, не дальше трёх блоков вверх или вниз; null — встать негде. */
    @Nullable
    public static Vec3 stand(Level level, Entity body, Vec3 at) {
        boolean free = fits(level, body, at);
        for (int i = 1; i <= RISES; i++) {
            Vec3 next = at.add(0, (free ? -i : i) * RISE, 0);
            if (fits(level, body, next) != free) return free ? next.add(0, RISE, 0) : next;
        }
        return null;
    }

    /** Свободна ли дуга высотой h от from до to. */
    public static boolean clear(Level level, Entity body, Vec3 from, Vec3 to, double h) {
        for (int i = 1; i < 8; i++) {
            if (!fits(level, body, from.lerp(to, i / 8.0).add(0, BossMath.arc(i / 8.0, h), 0))) return false;
        }
        return true;
    }

    public static boolean fits(Level level, Entity body, Vec3 at) {
        return level.noCollision(body, body.getBoundingBox().move(at.subtract(body.position())).deflate(0.05, 0.01, 0.05));
    }
}
