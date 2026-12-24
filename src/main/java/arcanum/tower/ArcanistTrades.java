package arcanum.tower;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.staff.StaffParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Товары странствующего арканиста (п. 4.123): три ступени — всем, знакомым и своим. */
public final class ArcanistTrades {
    private ArcanistTrades() {}

    public static final TagKey<Structure> ON_MAPS = TagKey.create(Registries.STRUCTURE, ArcanumMod.rl("on_mage_tower_maps"));
    /** Как далеко искать башню для карты — в клетках сетки структуры (36 чанков): до трёх с половиной тысяч блоков. */
    private static final int MAP_REACH = 6;

    private static Item mod(String id) {
        return BuiltInRegistries.ITEM.get(ArcanumMod.rl(id));
    }

    static VillagerTrades.ItemListing sell(ItemLike item, int n, int emeralds, int uses) {
        return (trader, random) -> new MerchantOffer(new ItemCost(Items.EMERALD, emeralds), new ItemStack(item, n), uses, 6, 0.05f);
    }

    static VillagerTrades.ItemListing buy(ItemLike item, int n, int emeralds, int uses) {
        return (trader, random) -> new MerchantOffer(new ItemCost(item, n), new ItemStack(Items.EMERALD, emeralds), uses, 4, 0.05f);
    }

    /** Случайная печать не выше ступени tier; цена растёт со ступенью. */
    static VillagerTrades.ItemListing sigil(int lo, int hi) {
        return (trader, random) -> {
            List<StaffParts.Sigil> pool = new ArrayList<>();
            for (StaffParts.Sigil s : StaffParts.Sigil.values()) if (s.tier >= lo && s.tier <= hi && Reg.ADV_SIGILS.containsKey(s)) pool.add(s);
            if (pool.isEmpty()) return null;
            StaffParts.Sigil s = pool.get(random.nextInt(pool.size()));
            return new MerchantOffer(new ItemCost(Items.EMERALD, 8 + 8 * s.tier + random.nextInt(5)), Optional.of(new ItemCost(mod("insight_dust"), s.tier)),
                    new ItemStack(Reg.ADV_SIGILS.get(s).get()), 1, 15, 0.05f);
        };
    }

    static VillagerTrades.ItemListing shard() {
        return (trader, random) -> {
            String e = List.of("ignis", "aqua", "terra", "ventus", "ordo", "chaos").get(random.nextInt(6));
            return new MerchantOffer(new ItemCost(Items.EMERALD, 5), new ItemStack(Reg.SHARDS.get(e).get(), 3), 6, 5, 0.05f);
        };
    }

    /** Карта к ближайшей ещё не найденной башне мага. */
    static MerchantOffer map(Entity trader) {
        if (!(trader.level() instanceof ServerLevel level) || !level.getServer().getWorldData().worldGenOptions().generateStructures()) return null;
        long t0 = System.nanoTime();
        BlockPos at = level.findNearestMapStructure(ON_MAPS, trader.blockPosition(), MAP_REACH, true);
        ArcanumMod.LOG.debug("Arcanum: карта к башне — {} за {} мс", at, (System.nanoTime() - t0) / 1000000);
        if (at == null) return null;
        ItemStack map = MapItem.create(level, at.getX(), at.getZ(), (byte) 2, true, true);
        MapItem.renderBiomePreviewMap(level, map);
        MapItemSavedData.addTargetDecoration(map, at, "+", MapDecorationTypes.WOODLAND_MANSION);
        map.set(DataComponents.ITEM_NAME, Component.translatable("filled_map.arcanum.mage_tower"));
        return new MerchantOffer(new ItemCost(Items.EMERALD, 14), Optional.of(new ItemCost(Items.COMPASS)), map, 1, 12, 0.05f);
    }

    private static List<List<VillagerTrades.ItemListing>> pools() {
        return List.of(
                List.of(shard(), shard(), sell(mod("insight_dust"), 2, 5, 6), sell(mod("journal_scraps"), 1, 7, 3), sell(mod("purifying_salt"), 2, 5, 6),
                        sell(mod("essence_jar"), 1, 4, 4), sell(mod("mage_lamp"), 2, 3, 8), sell(mod("parchment"), 6, 2, 8), sell(mod("bond_charm"), 1, 12, 2),
                        sell(mod("path_rune"), 2, 6, 4),
                        buy(mod("amber"), 3, 1, 12), buy(mod("quicksilver"), 2, 1, 12), buy(mod("salt"), 8, 1, 12)),
                List.of(sell(mod("prismatite"), 2, 9, 4), sell(mod("storm_quartz"), 2, 8, 4), sell(mod("starsilver_ingot"), 1, 7, 5), sell(mod("ether_battery"), 1, 12, 2),
                        sell(mod("arcane_shingles"), 16, 4, 8), sell(mod("night_bloom"), 2, 4, 4), sell(mod("music_disc_wanderer_song"), 1, 10, 1), sigil(1, 1), sigil(1, 2), buy(mod("living_page"), 4, 2, 8)),
                List.of(sell(mod("star_fragment"), 1, 15, 3), sell(mod("star_chart"), 1, 20, 2), sell(mod("ether_steel_ingot"), 1, 18, 3), sell(mod("clear_mind_draught"), 1, 10, 2),
                        sigil(2, 3), sigil(3, 3), buy(mod("frost_antler"), 1, 5, 4)));
    }

    /** Сколько случайных товаров каждой ступени (карта к башне — сверх того, во второй). */
    private static final int[] COUNT = {6, 4, 3};

    /** Наполнить прилавок; возвращает, сколько товаров до конца каждой ступени. */
    public static int[] fill(Entity trader, MerchantOffers out, RandomSource random) {
        List<List<VillagerTrades.ItemListing>> pools = pools();
        int[] tiers = new int[pools.size()];
        for (int t = 0; t < tiers.length; t++) {
            if (t == 1) {
                MerchantOffer map = map(trader);
                if (map != null) out.add(map);
            }
            List<VillagerTrades.ItemListing> pool = new ArrayList<>(pools.get(t));
            for (int left = COUNT[t]; left > 0 && !pool.isEmpty(); ) {
                MerchantOffer o = pool.remove(random.nextInt(pool.size())).getOffer(trader, random);
                if (o == null || out.stream().anyMatch(x -> ItemStack.isSameItem(x.getResult(), o.getResult()) && !o.getResult().is(Items.EMERALD))) continue;
                out.add(o);
                left--;
            }
            tiers[t] = out.size();
        }
        return tiers;
    }
}
