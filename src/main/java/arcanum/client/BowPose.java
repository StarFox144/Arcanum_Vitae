package arcanum.client;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.model.GeoModel;

/**
 * Натяжение Призматитового лука (п. 4.111, 4.122): как у ванильного лука — четыре кадра, покой и три ступени.
 * Кадры лежат в модели костями {@code pull_0 … pull_3} (tools/GenPixelGear.py), видна одна. Натяжение считается как
 * у ванили ({@link BowItem#getPowerForTime}): у того, кто сейчас рисуется (от третьего лица), или у своего игрока.
 */
public final class BowPose {
    private BowPose() {}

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
        int frame = p <= 0.02f ? 0 : p < 0.65f ? 1 : p < 0.9f ? 2 : 3; // пороги ванильного лука
        for (int i = 0; i < 4; i++) {
            boolean hidden = i != frame;
            model.getBone("pull_" + i).ifPresent(b -> b.setHidden(hidden));
        }
    }
}
