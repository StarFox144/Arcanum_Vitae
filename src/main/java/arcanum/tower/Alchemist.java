package arcanum.tower;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import com.google.common.collect.ImmutableSet;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/** Житель-алхимик (п. 4.123): рабочее место — тигель, товары пяти уровней, свой дом в деревнях пяти видов. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Alchemist {
    private Alchemist() {}

    public static final DeferredRegister<PoiType> POIS = DeferredRegister.create(Registries.POINT_OF_INTEREST_TYPE, ArcanumMod.ID);
    public static final DeferredRegister<VillagerProfession> PROFESSIONS = DeferredRegister.create(Registries.VILLAGER_PROFESSION, ArcanumMod.ID);

    public static final DeferredHolder<PoiType, PoiType> POI = POIS.register("alchemist",
            () -> new PoiType(ImmutableSet.copyOf(Reg.CRUCIBLE.get().getStateDefinition().getPossibleStates()), 1, 1));
    public static final DeferredHolder<VillagerProfession, VillagerProfession> ALCHEMIST = PROFESSIONS.register("alchemist",
            () -> new VillagerProfession("alchemist", p -> p.is(POI.getKey()), p -> p.is(POI.getKey()), ImmutableSet.of(), ImmutableSet.of(), Reg.sfx("block.crucible.bubble")));

    public static final List<String> STYLES = List.of("plains", "desert", "savanna", "snowy", "taiga");
    /** Сколько «билетов» дома в пуле каждого вида: пулы и число дворов разные, цель одна — алхимик примерно в каждой второй-третьей деревне. */
    private static final java.util.Map<String, Integer> WEIGHT = java.util.Map.of("plains", 3, "desert", 4, "savanna", 5, "snowy", 6, "taiga", 4);

    public static void register(IEventBus bus) {
        POIS.register(bus);
        PROFESSIONS.register(bus);
    }

    private static Item mod(String id) {
        return BuiltInRegistries.ITEM.get(ArcanumMod.rl(id));
    }

    @SubscribeEvent
    public static void onTrades(VillagerTradesEvent event) {
        if (event.getType() != ALCHEMIST.get()) return;
        var t = event.getTrades();
        t.get(1).addAll(List.of(buy(1, mod("salt"), 10, 16), buy(1, Items.GLASS_BOTTLE, 9, 12), sell(1, mod("quicksilver"), 1, 2, 12), sell(1, mod("essence_jar"), 1, 4, 8)));
        t.get(2).addAll(List.of(buy(2, Items.AMETHYST_SHARD, 12, 12), buy(2, mod("quicksilver"), 3, 12), sell(2, mod("purifying_salt"), 2, 4, 12), sell(2, mod("insight_dust"), 1, 3, 12), sell(2, mod("throwing_flask"), 4, 2, 12)));
        t.get(3).addAll(List.of(buy(3, mod("amber"), 3, 12), sell(3, mod("essence_tube"), 4, 3, 12), sell(3, mod("mage_lamp"), 1, 2, 12), sell(3, mod("alchemical_fertilizer"), 4, 3, 12), sell(3, mod("elixir_honeyward"), 1, 5, 8), sell(3, mod("flask_bounce"), 2, 5, 8)));
        t.get(4).addAll(List.of(buy(4, mod("living_page"), 3, 12), sell(4, mod("clear_mind_draught"), 1, 9, 6), sell(4, mod("night_bloom"), 2, 4, 8), sell(4, mod("elixir_truesight"), 1, 7, 6), ArcanistTrades.shard()));
        t.get(5).addAll(List.of(sell(5, mod("starsilver_ingot"), 1, 8, 6), sell(5, mod("ether_battery"), 1, 14, 3), sell(5, mod("star_fragment"), 1, 16, 3), sell(5, mod("elixir_phoenix"), 1, 20, 2)));
    }

    /** Опыт жителя за сделку растёт с уровнем, как у ванильных мастеров. */
    private static VillagerTrades.ItemListing sell(int level, Item item, int n, int emeralds, int uses) {
        int xp = new int[]{1, 5, 10, 15, 30}[level - 1];
        return (trader, random) -> new MerchantOffer(new ItemCost(Items.EMERALD, emeralds), new ItemStack(item, n), uses, xp, 0.05f);
    }

    private static VillagerTrades.ItemListing buy(int level, Item item, int n, int uses) {
        int xp = new int[]{2, 10, 20, 30, 30}[level - 1];
        return (trader, random) -> new MerchantOffer(new ItemCost(item, n), new ItemStack(Items.EMERALD), uses, xp, 0.05f);
    }

    /** Дом алхимика — в пулы домов всех видов деревень: пулы ванильные, поэтому дописываются при запуске сервера. */
    @SubscribeEvent
    public static void onServerStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        HolderLookup.RegistryLookup<StructureProcessorList> processors = server.registryAccess().lookupOrThrow(Registries.PROCESSOR_LIST);
        for (String style : STYLES) {
            boolean moss = style.equals("plains") || style.equals("taiga");
            inject(server, processors, "village/" + style + "/houses", style, moss ? "mossify_10_percent" : "empty");
            inject(server, processors, "village/" + style + "/zombie/houses", style, "zombie_" + style);
        }
    }

    private static void inject(MinecraftServer server, HolderLookup.RegistryLookup<StructureProcessorList> processors, String pool, String style, String processor) {
        StructureTemplatePool p = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL).get(ResourceLocation.withDefaultNamespace(pool));
        var list = processors.get(ResourceKey.create(Registries.PROCESSOR_LIST, ResourceLocation.withDefaultNamespace(processor)));
        if (p == null || list.isEmpty()) {
            ArcanumMod.LOG.warn("Arcanum: дом алхимика не добавлен — нет {} или {}", pool, processor);
            return;
        }
        Holder<StructureProcessorList> h = list.get();
        StructurePoolElement house = StructurePoolElement.legacy(ArcanumMod.rl("village/" + style + "_alchemist").toString(), h).apply(StructureTemplatePool.Projection.RIGID);
        int weight = WEIGHT.get(style);
        for (int i = 0; i < weight; i++) p.templates.add(house);
        List<Pair<StructurePoolElement, Integer>> raw = new java.util.ArrayList<>(p.rawTemplates);
        raw.add(Pair.of(house, weight));
        p.rawTemplates = raw;
    }
}
