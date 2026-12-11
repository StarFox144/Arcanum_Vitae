package arcanum.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Публикуется на сервере, когда игрок полностью изучил запись журнала (раздел 23.2 плана). */
public class ResearchCompletedEvent extends PlayerEvent {
    private final ResourceLocation entry;

    public ResearchCompletedEvent(Player player, ResourceLocation entry) {
        super(player);
        this.entry = entry;
    }

    public ResourceLocation getEntry() {
        return entry;
    }
}
