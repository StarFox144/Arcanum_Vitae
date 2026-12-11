package arcanum.client;

import arcanum.core.Net;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

import java.util.HashMap;
import java.util.Map;

/**
 * Единственная точка, через которую общий код обращается к клиенту. Сигнатуры методов не содержат
 * клиентских типов, поэтому ссылки на этот класс безопасны и на выделенном сервере.
 */
public final class ClientHooks {
    private ClientHooks() {}

    /** Знания игрока на клиенте (копия с сервера). */
    public static PlayerKnowledge knowledge = new PlayerKnowledge();
    public static float auraEther, auraBase, auraCorruption;
    public static long auraTime = Long.MIN_VALUE;

    public static void onCompositions(Net.SyncCompositions payload) {
        Map<Item, EssenceList> map = new HashMap<>();
        payload.items().forEach((id, list) -> {
            if (BuiltInRegistries.ITEM.containsKey(id)) map.put(BuiltInRegistries.ITEM.get(id), list);
        });
        Compositions.setClientItems(map);
    }

    public static void onKnowledge(Net.SyncKnowledge payload) {
        knowledge = payload.knowledge();
        if (Minecraft.getInstance().screen instanceof JournalScreen journal) journal.refresh();
    }

    public static void onResearch(Net.SyncResearch payload) {
        ResearchManager.setClient(payload.json());
        if (Minecraft.getInstance().screen instanceof JournalScreen journal) journal.refresh();
    }

    /** Аксессуары игрока (п. 4.63): своя копия — для действия на клиенте и вкладки, чужая — для отрисовки на персонаже. */
    public static void onAccessories(Net.AccessorySync payload) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (level.getEntity(payload.entity()) instanceof net.minecraft.world.entity.player.Player player) {
            arcanum.accessory.Accessories.of(player).setAll(payload.items());
        }
    }

    public static void onAura(Net.AuraInfo payload) {
        auraEther = payload.ether();
        auraBase = payload.base();
        auraCorruption = payload.corruption();
        Minecraft mc = Minecraft.getInstance();
        auraTime = mc.level == null ? Long.MIN_VALUE : mc.level.getGameTime();
    }

    public static void openJournal() {
        Minecraft.getInstance().setScreen(new JournalScreen());
    }

    public static void openGuide() {
        Minecraft.getInstance().setScreen(new GuideScreen());
    }

    public static void openWeave(net.minecraft.core.BlockPos table) {
        WeaveScreen.open(table);
    }
}
