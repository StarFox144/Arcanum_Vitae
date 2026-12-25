package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.Music;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.SelectMusicEvent;

/**
 * Темы боёв (19, «Все боссы»): пока на экране полоса босса с музыкой, играет тема этого босса. Какой — по цвету
 * видимой полосы (старшая — жёлтая): зелёная — Матерь Слизи, белая — Безмолвный Хор, жёлтая — Ткач Миров, красная — Королева Улья, иначе — Страж Порога. В Энде
 * музыку не трогаем — там своя тема у дракона.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class BossMusic {
    private BossMusic() {}

    private static Music threshold, mother, choir, weaver, hive, mage;
    /** Когда (игровой тик) последний раз видели полосу каждого цвета: при эхо боссов на экране несколько полос. */
    private static final java.util.EnumMap<BossEvent.BossBarColor, Long> seen = new java.util.EnumMap<>(BossEvent.BossBarColor.class);

    @SubscribeEvent
    static void onBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        var mc = Minecraft.getInstance();
        if (event.getBossEvent().shouldPlayBossMusic() && mc.level != null) seen.put(event.getBossEvent().getColor(), mc.level.getGameTime());
    }

    @SubscribeEvent
    static void onSelectMusic(SelectMusicEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.dimension() == Level.END || !mc.gui.getBossOverlay().shouldPlayMusic()) return;
        if (threshold == null) {
            threshold = new Music(Reg.MUSIC_THRESHOLD, 0, 0, true);
            mother = new Music(Reg.MUSIC_MOTHER, 0, 0, true);
            choir = new Music(Reg.MUSIC_CHOIR, 0, 0, true);
            weaver = new Music(Reg.MUSIC_WEAVER, 0, 0, true);
            hive = new Music(Reg.MUSIC_HIVE, 0, 0, true);
            mage = new Music(Reg.MUSIC_MAGE, 0, 0, true);
        }
        // Ткач важнее своего эха: из видимых недавно полос берём самую «старшую».
        long now = mc.level.getGameTime();
        java.util.function.Predicate<BossEvent.BossBarColor> recent = c -> seen.containsKey(c) && now - seen.get(c) < 40;
        event.setMusic(recent.test(BossEvent.BossBarColor.YELLOW) ? weaver : recent.test(BossEvent.BossBarColor.GREEN) ? mother
                : recent.test(BossEvent.BossBarColor.WHITE) ? choir : recent.test(BossEvent.BossBarColor.RED) ? hive
                : recent.test(BossEvent.BossBarColor.PINK) ? mage : threshold);
    }
}
