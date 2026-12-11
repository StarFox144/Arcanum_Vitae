package arcanum.gear;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;

/**
 * Оружие, инструменты и броня на GeckoLib (п. 4.51): у каждого предмета одна петля «idle» — кольца знаков вокруг
 * клинка, парящие кристаллы, искры, ореол над шлемом, плащ и набедренник покачиваются. Ключевые кадры —
 * {@code animations/item|armor/<имя>.animation.json} из {@code tools/GenGeo.py}; рисует {@code GearRenderers}.
 * Петля идёт по часам клиента (так GeckoLib анимирует предметы), поэтому у всех экземпляров синхронно.
 */
public final class GearAnims {
    private GearAnims() {}

    public static void register(GeoItem item, AnimatableManager.ControllerRegistrar controllers, String name) {
        RawAnimation idle = RawAnimation.begin().thenLoop("animation." + name + ".idle");
        controllers.add(new AnimationController<>(item, "main", 0, state -> state.setAndContinue(idle)));
    }

    /**
     * Броня (п. 4.59): кроме idle — петля walk, пока носитель идёт: плащ развевается, набедренники, кисти, крылья и
     * плавники машут. Носителя GeckoLib даёт рендеру брони (DataTickets.ENTITY); состояние — своё у каждого носителя.
     */
    public static void registerArmor(GeoItem item, AnimatableManager.ControllerRegistrar controllers, String name) {
        register(item, controllers, name);
        RawAnimation walk = RawAnimation.begin().thenLoop("animation." + name + ".walk");
        controllers.add(new AnimationController<>(item, "move", 5, state -> {
            if (state.getData(software.bernie.geckolib.constant.DataTickets.ENTITY) instanceof net.minecraft.world.entity.LivingEntity e
                    && e.walkAnimation.speed() > 0.15f) return state.setAndContinue(walk);
            return software.bernie.geckolib.animation.PlayState.STOP;
        }));
    }

    /** Имя модели оружия и инструмента — его id (ether_steel_sword и т. д.). */
    public static String name(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getPath();
    }
}
