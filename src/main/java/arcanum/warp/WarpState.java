package arcanum.warp;

import arcanum.warp.logic.WarpMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Помутнение игрока (раздел 14.1): три слоя и два счётчика в секундах — до убывания временного и до проверки события.
 * Хранится в знаниях игрока ({@link arcanum.research.PlayerKnowledge#warp}), поэтому сохраняется, переживает смерть
 * и уходит клиенту вместе с ними.
 */
public final class WarpState {
    public int temporary;
    public int sticky;
    public int permanent;
    /** Секунд с последнего убывания временного. */
    public int decay;
    /** Секунд с последней проверки события. */
    public int timer;
    /** Накопленная половинка временного Помутнения под Безмолвным амулетом (0 или 1). */
    public int half;

    public static final Codec<WarpState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("temporary", 0).forGetter(w -> w.temporary),
            Codec.INT.optionalFieldOf("sticky", 0).forGetter(w -> w.sticky),
            Codec.INT.optionalFieldOf("permanent", 0).forGetter(w -> w.permanent),
            Codec.INT.optionalFieldOf("decay", 0).forGetter(w -> w.decay),
            Codec.INT.optionalFieldOf("timer", 0).forGetter(w -> w.timer),
            Codec.INT.optionalFieldOf("half", 0).forGetter(w -> w.half)
    ).apply(i, WarpState::new));

    public WarpState() {}

    public WarpState(int temporary, int sticky, int permanent, int decay, int timer) {
        this(temporary, sticky, permanent, decay, timer, 0);
    }

    public WarpState(int temporary, int sticky, int permanent, int decay, int timer, int half) {
        this.half = Math.max(0, Math.min(1, half));
        this.temporary = Math.max(0, temporary);
        this.sticky = Math.max(0, sticky);
        this.permanent = Math.max(0, permanent);
        this.decay = Math.max(0, decay);
        this.timer = Math.max(0, timer);
    }

    public int total() {
        return WarpMath.total(temporary, sticky, permanent);
    }

    public WarpState copy() {
        return new WarpState(temporary, sticky, permanent, decay, timer, half);
    }

    /** Слои по имени (для требований журнала и команды): temporary, sticky, permanent; иначе — общее. */
    public int layer(String name) {
        return switch (name) {
            case "temporary" -> temporary;
            case "sticky" -> sticky;
            case "permanent" -> permanent;
            default -> total();
        };
    }
}
