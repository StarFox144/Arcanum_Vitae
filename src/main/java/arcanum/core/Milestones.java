package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.api.ResearchCompletedEvent;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import org.jetbrains.annotations.Nullable;

/**
 * Достижения за события, которых ваниль не видит (п. 4.127): пробуждённая башня, проход вратами, гибель босса рядом, приручение.
 * Само дерево — данные из tools/GenAdvancements.py; такие достижения там с триггером {@code minecraft:impossible}.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Milestones {
    /** Условие достижения, у которого оно одно. */
    public static final String DONE = "done";

    private Milestones() {}

    public static void award(@Nullable Entity who, String id) {
        step(who, id, DONE);
    }

    /** Один шаг достижения из нескольких: приручён ещё один вид, создан ещё один голем. */
    public static void step(@Nullable Entity who, String id, String criterion) {
        if (!(who instanceof ServerPlayer player)) return;
        AdvancementHolder a = player.server.getAdvancements().get(ArcanumMod.rl(id));
        if (a != null) player.getAdvancements().award(a, criterion);
    }

    public static boolean has(ServerPlayer player, String id) {
        AdvancementHolder a = player.server.getAdvancements().get(ArcanumMod.rl(id));
        return a != null && player.getAdvancements().getOrStartProgress(a).isDone();
    }

    @SubscribeEvent
    static void onResearch(ResearchCompletedEvent event) {
        Player p = event.getEntity();
        award(p, "first_entry");
        switch (event.getEntry().getPath()) {
            case "basics/adept" -> award(p, "adept");
            case "basics/master" -> award(p, "master");
            default -> {}
        }
    }
}
