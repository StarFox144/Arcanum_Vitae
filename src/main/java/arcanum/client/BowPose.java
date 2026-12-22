package arcanum.client;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.model.GeoModel;

/**
 * Натяжение Призматитового лука (п. 4.111): плечи {@code limb_t}/{@code limb_b} гнутся назад вокруг рукояти,
 * тетива из двух половин ({@code string_t}/{@code string_b} — дети плеч, от кончика к середине) поворачивается
 * и тянется к ушку стрелы, стрела ({@code arrow}) появляется и уходит назад вместе с тетивой. Натяжение — как у ванили
 * ({@link BowItem#getPowerForTime}), у того, кто сейчас рисуется (от третьего лица) или у своего игрока.
 * <p>Счёт — в осях модели (GenArt: рукоять в начале, плечи по ±y, стрела смотрит в +x, тетива позади, x &lt; 0);
 * GeckoLib зеркалит x, поэтому поворот вокруг z и сдвиг по x уходят в кость с обратным знаком.
 */
public final class BowPose {
    private BowPose() {}

    /** Точки модели (пиксели): верх и низ рукояти (оси плеч), кончики плеч, тетива в покое. Пишет GenArt (prism_bow_parts). */
    public static final float PIVOT_Y = 2.2f, TIP_X = -3.6f, TIP_Y = 14.6f, DRAW = 6.0f, BEND = 17f;
    /** Отладка (сцена weapons): натяжение заморожено (−1 — нет). */
    public static float debugPull = -1f;

    public static float pull(ItemStack stack, float partial) {
        if (debugPull >= 0f) return debugPull;
        Minecraft mc = Minecraft.getInstance();
        LivingEntity holder = HandAnimations.rendering();
        if (holder == null) holder = mc.player;
        if (holder == null || stack == null || !holder.isUsingItem() || holder.getUseItem() != stack) return 0f;
        float t = (holder.getTicksUsingItem() + partial) / 20f;
        return Mth.clamp((t * t + t * 2f) / 3f, 0f, 1f);
    }

    static void apply(GeoModel<?> model, ItemStack stack, double partial) {
        float p = pull(stack, (float) partial);
        float phi = BEND * p * Mth.DEG_TO_RAD;                         // плечо — назад (к лучнику, −x)
        float nockX = TIP_X - DRAW * p;
        // кончик верхнего плеча после поворота вокруг (0, PIVOT_Y) на phi (против часовой: +y уходит в −x)
        float rx = TIP_X, ry = TIP_Y - PIVOT_Y;
        float tx = rx * Mth.cos(phi) - ry * Mth.sin(phi), ty = rx * Mth.sin(phi) + ry * Mth.cos(phi) + PIVOT_Y;
        float dx = nockX - tx, dy = -ty, len = Mth.sqrt(dx * dx + dy * dy);
        float alpha = (float) Math.atan2(dy, dx);                     // куда смотрит тетива от кончика
        float theta = alpha + Mth.HALF_PI - phi;                       // в покое половина тетивы смотрит в −y
        float stretch = len / TIP_Y;
        model.getBone("limb_t").ifPresent(b -> b.setRotZ(-phi));
        model.getBone("limb_b").ifPresent(b -> b.setRotZ(phi));
        model.getBone("string_t").ifPresent(b -> {
            b.setRotZ(-theta);
            b.setScaleY(stretch);
        });
        model.getBone("string_b").ifPresent(b -> {
            b.setRotZ(theta);
            b.setScaleY(stretch);
        });
        model.getBone("arrow").ifPresent(b -> {
            b.setHidden(p <= 0.02f);
            b.setPosX(DRAW * p);                                       // назад вместе с ушком (знак x — у GeckoLib обратный)
        });
    }
}
