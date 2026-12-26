package arcanum.tower;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.research.PlayerKnowledge;
import arcanum.tower.logic.TowerMath;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

/** События Башни мага (п. 4.123): покой вокруг проснувшегося сердца и награда за пробуждение. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Towers {
    private Towers() {}

    /** Наблюдений за пробуждение: сердце показывает хозяину, как течёт эфир. */
    static final int INSIGHT = 5;

    static void awakened(ServerPlayer player, BlockPos pos) {
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (!arcanum.core.Milestones.has(player, "tower_awake")) { // повторное пробуждение (п. 4.142) очков не даёт
            k.addPoints(ArcanumMod.rl("basics"), "observation", INSIGHT);
            k.addPoints(ArcanumMod.rl("basics"), "theory", 1);
        }
        Net.syncKnowledge(player);
        player.displayClientMessage(Component.translatable("message.arcanum.tower_heart.woke"), false);
        arcanum.core.Milestones.award(player, "tower_awake");
    }

    /** Монстры не появляются сами в пределах покровительства сердца; рассадники и яйца работают. */
    @SubscribeEvent
    static void onSpawnCheck(MobSpawnEvent.PositionCheck event) {
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return;
        if (event.getEntity().getType().getCategory() != MobCategory.MONSTER) return;
        if (TowerHeartBlockEntity.near(event.getLevel().getLevel(), event.getEntity().blockPosition(), TowerMath.REACH) != null)
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }
}
