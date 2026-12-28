package arcanum.client;

import arcanum.abyss.Abyss;
import arcanum.underside.Underside;
import net.minecraft.world.level.Level;

import java.util.function.BooleanSupplier;

/**
 * Включён ли набор шейдеров (Iris и его ответвления), п. 4.148. Мод от них не зависит, поэтому спрашивает через их открытый API
 * по имени; если его нет — шейдеров нет.
 */
public final class Shaders {
    /** Во сколько раз гасить цвет огоньков при шейдерах: полный свет те умножают ещё раз, и цветное пятно выгорало в белый шар. */
    static final float DIM = 0.4f;
    /** Чуть прозрачнее целого: непрозрачное цветное пятно шейдеры принимают за частицу Края и раскаляют. */
    static final float SOLID = 0.98f;

    /** Рассеянный свет Изнанки и Бездны для шейдеров — долей ночного зрения (п. 4.149); подобран по сцене {@code gloom}, которая его и меняет. */
    static float gloom = 0.3f;

    private static final BooleanSupplier PACK = find();

    private Shaders() {}

    static boolean on() {
        return PACK.getAsBoolean();
    }

    /** Сколько ночного зрения показать набору шейдеров в этом измерении; 0 — ничего не менять. */
    public static float gloom(Level level) {
        return level.dimension() == Underside.LEVEL || level.dimension() == Abyss.LEVEL ? gloom : 0f;
    }

    private static BooleanSupplier find() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object iris = api.getMethod("getInstance").invoke(null);
            var used = api.getMethod("isShaderPackInUse");
            return () -> {
                try {
                    return (boolean) used.invoke(iris);
                } catch (ReflectiveOperationException e) {
                    return false;
                }
            };
        } catch (ReflectiveOperationException | LinkageError e) {
            return () -> false;
        }
    }
}
