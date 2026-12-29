package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.ChunkAura;
import arcanum.aura.CorruptedBlocks;
import arcanum.aura.NodeFeature;
import arcanum.aura.PurifyingSaltItem;
import arcanum.runic.RunicRecipe;
import arcanum.runic.RunicWorkbenchBlock;
import arcanum.runic.RunicWorkbenchBlockEntity;
import arcanum.runic.RunicWorkbenchMenu;
import arcanum.staff.AuralStandBlock;
import arcanum.staff.AuralStandBlockEntity;
import arcanum.staff.SigilItem;
import arcanum.staff.SparkProjectile;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffPartItem;
import arcanum.staff.StaffParts;
import arcanum.staff.WispLight;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import arcanum.content.CrucibleBlock;
import arcanum.content.CrucibleBlockEntity;
import arcanum.content.CrucibleRecipe;
import arcanum.content.EssenceCrystalItem;
import arcanum.content.FertilizerItem;
import arcanum.content.InsightDustItem;
import arcanum.content.JournalItem;
import arcanum.content.MonocleItem;
import arcanum.essence.Essence;
import arcanum.research.PlayerKnowledge;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import arcanum.ritual.AltarRecipe;
import arcanum.ritual.PedestalBlock;
import arcanum.ritual.PedestalBlockEntity;
import arcanum.ritual.RitualMatrixBlock;
import arcanum.ritual.RitualMatrixBlockEntity;
import arcanum.logistics.DistillerBlock;
import arcanum.logistics.DistillerBlockEntity;
import arcanum.logistics.EssenceJarBlock;
import arcanum.logistics.EssenceJarBlockEntity;
import arcanum.logistics.EssenceJarItem;
import arcanum.logistics.FilterColumnBlock;
import arcanum.logistics.FilterColumnBlockEntity;
import arcanum.logistics.JarData;
import arcanum.logistics.FilterTubeBlock;
import arcanum.logistics.PumpBlock;
import arcanum.logistics.PumpBlockEntity;
import arcanum.logistics.SiphonBlock;
import arcanum.logistics.SiphonBlockEntity;
import arcanum.logistics.TubeBlock;
import arcanum.logistics.TubeBlockEntity;
import arcanum.logistics.ValveBlock;
import arcanum.ward.AbsorberTotemBlock;
import arcanum.ward.AbsorberTotemBlockEntity;
import arcanum.ward.AbsorberTotemItem;
import arcanum.ward.PurityWardBlock;
import arcanum.ward.PurityWardBlockEntity;
import arcanum.world.AuraBaseFilter;
import arcanum.world.Silverwood;
import arcanum.world.SilverwoodLog;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.material.MapColor;
import arcanum.world.SharditeBlock;
import arcanum.world.SharditeFeature;
import arcanum.world.logic.SharditeMath;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.block.DropExperienceBlock;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Все регистрации мода в одном месте. */
public final class Reg {
    private Reg() {}

    public static final ResourceKey<Registry<Essence>> ESSENCE_KEY = ResourceKey.createRegistryKey(ArcanumMod.rl("essence"));

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ArcanumMod.ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ArcanumMod.ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ArcanumMod.ID);
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ArcanumMod.ID);
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, ArcanumMod.ID);
    public static final DeferredRegister<RecipeType<?>> RECIPE_TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, ArcanumMod.ID);
    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, ArcanumMod.ID);
    public static final DeferredRegister<net.minecraft.sounds.SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, ArcanumMod.ID);
    // Звуки (tools/GenSounds.py — синтезированные заглушки до вехи «Арт»)
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_WASTELAND = SOUNDS.register("music.blight_wasteland",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.blight_wasteland")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> WHISPERER_AMBIENT = SOUNDS.register("entity.whisperer.ambient",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("entity.whisperer.ambient")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> TUMOR_PULSE = SOUNDS.register("entity.tumor.pulse",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("entity.tumor.pulse")));
    /** Тема боя со Стражем Порога (19: «музыкальная тема»). */
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_THRESHOLD = SOUNDS.register("music.threshold_guardian",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.threshold_guardian")));
    /** Темы боёв на аренах лабиринтов (19.2–19.3). */
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_MOTHER = SOUNDS.register("music.mother_of_slime",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.mother_of_slime")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_CHOIR = SOUNDS.register("music.silent_choir",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.silent_choir")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_WEAVER = SOUNDS.register("music.world_weaver",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.world_weaver")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_HIVE = SOUNDS.register("music.hive_queen",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.hive_queen")));
    public static final DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> MUSIC_MAGE = SOUNDS.register("music.mad_mage",
            () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music.mad_mage")));
    /** Музыка краёв (п. 4.127) — её называют биомы. */
    static {
        for (String s : java.util.List.of("honey_forest", "underside_isles", "underside_spires", "underside_ash"))
            SOUNDS.register("music." + s, () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music." + s)));
    }

    /** Пластинки (п. 4.127): что играет — data/arcanum/jukebox_song, пишет tools/GenAdvancements.py. */
    public static final java.util.Map<String, DeferredItem<Item>> DISCS = new java.util.LinkedHashMap<>();

    static {
        for (String s : java.util.List.of("honey_noon", "under_the_roots", "singing_spires", "ash_remembers", "wanderer_song")) {
            SOUNDS.register("music_disc." + s, () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl("music_disc." + s)));
            DISCS.put(s, ITEMS.registerSimpleItem("music_disc_" + s, new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)
                    .jukeboxPlayable(net.minecraft.resources.ResourceKey.create(Registries.JUKEBOX_SONG, ArcanumMod.rl(s)))));
        }
    }

    /** Свои звуки (веха «Арт», п. 4.39): синтез — tools/GenSounds.py, файлы и субтитры — sounds.json. */
    public static final java.util.Map<String, DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent>> SFX =
            new java.util.LinkedHashMap<>();

    static {
        for (String name : java.util.List.of(
            "block.fallen_star.cool",
            "event.crimson_night",
            "event.crimson_night.drain",
            "event.crimson_night.loop",
            "event.crimson_night.lost",
            "event.crimson_night.wave",
            "event.crimson_night.wave_done",
            "event.crimson_night.won",
            "event.ether_storm",
            "event.ether_storm.bolt",
            "event.ether_storm.loop",
            "event.starfall",
            "event.starfall.impact",
            "event.starfall.whistle",
            "item.crimson_horn.blow",
            "item.storm_bottle.fill",
            "item.storm_bottle.open",
            "block.crucible.bubble",
            "block.crucible.craft",
            "block.crucible.flux",
            "item.monocle.scan",
            "research.unlock",
            "weave.place",
            "weave.complete",
            "staff.cast",
            "staff.fizzle",
            "ritual.start",
            "ritual.success",
            "ritual.fail",
            "entity.aura_node.hum",
            "entity.aura_node.drain",
            "corruption.spread",
            "corruption.breach",
            "entity.golem.step",
            "entity.golem.hurt",
            "entity.golem.death",
            "entity.golem.activate",
            // магический сад (п. 4.143)
            "block.essence_flower.bloom",
            "block.essence_flower.sprout",
            "block.essence_flower.brush",
            "block.essence_flower.harvest",
            "block.greenhouse_sun.light",
            "block.greenhouse_sun.fade",
            "block.reaper.hum",
            "block.reaper.cut",
            "block.reaper.sow",
            "entity.corrupted_beast.ambient",
            "entity.corrupted_beast.hurt",
            "entity.corrupted_beast.death",
            "entity.whisperer.hurt",
            "entity.whisperer.death",
            "entity.tumor.hurt",
            "entity.tumor.death",
            // существа мира (п. 4.75)
            "entity.ether_moth.hurt",
            "entity.ether_moth.death",
            "entity.shardback.ambient",
            "entity.shardback.hurt",
            "entity.shardback.death",
            "entity.shardback.hide",
            "entity.storm_wisp.ambient",
            "entity.storm_wisp.charge",
            "entity.storm_wisp.zap",
            "entity.storm_wisp.hurt",
            "entity.storm_wisp.death",
            "entity.grove_keeper.ambient",
            "entity.grove_keeper.hurt",
            "entity.grove_keeper.death",
            "entity.grove_keeper.snare",
            "entity.void_ray.ambient",
            "entity.void_ray.hurt",
            "entity.void_ray.death",
            "entity.void_ray.dive",
            // обитатели Изнанки (п. 4.101)
            "entity.mossback.ambient",
            "entity.mossback.hurt",
            "entity.mossback.death",
            "entity.mossback.bellow",
            "entity.mossback.graze",
            "entity.mossback.shear",
            "entity.mossback.step",
            "entity.veil_stalker.ambient",
            "entity.veil_stalker.hurt",
            "entity.veil_stalker.death",
            "entity.veil_stalker.climb",
            "entity.veil_stalker.drop",
            "entity.veil_stalker.veil",
            "entity.prism_jelly.ambient",
            "entity.prism_jelly.hurt",
            "entity.prism_jelly.death",
            "entity.prism_jelly.charge",
            "entity.prism_jelly.shoot",
            "entity.prism_jelly.pulse",
            "entity.ash_revenant.ambient",
            "entity.ash_revenant.hurt",
            "entity.ash_revenant.death",
            "entity.ash_revenant.collapse",
            "entity.ash_revenant.reform",
            "entity.ash_revenant.swing",
            "entity.ash_revenant.slash",
            "entity.ash_revenant.cleave",
            "entity.ash_revenant.step",
            "entity.mire_lurker.ambient",
            "entity.mire_lurker.hurt",
            "entity.mire_lurker.death",
            "entity.mire_lurker.bubble",
            "entity.mire_lurker.submerge",
            "entity.mire_lurker.emerge",
            "entity.mire_lurker.tongue",
            "entity.mire_lurker.bite",
            "entity.mire_lurker.spit",
            "entity.mire_lurker.splat",
            "entity.mire_lurker.step",
            // звери дальних земель (п. 4.102)
            "entity.honey_bruin.ambient",
            "entity.honey_bruin.hurt",
            "entity.honey_bruin.death",
            "entity.honey_bruin.step",
            "entity.honey_bruin.roar",
            "entity.honey_bruin.growl",
            "entity.honey_bruin.swipe",
            "entity.honey_bruin.throw",
            "entity.honey_bruin.splat",
            "entity.honey_bruin.sniff",
            "entity.honey_bruin.lick",
            "entity.honey_bruin.content",
            "entity.sun_scarab.ambient",
            "entity.sun_scarab.hurt",
            "entity.sun_scarab.death",
            "entity.sun_scarab.step",
            "entity.sun_scarab.sleep",
            "entity.sun_scarab.buzz",
            "entity.sun_scarab.flare",
            "entity.sun_scarab.ram",
            "entity.sun_scarab.ram_hit",
            "entity.frost_stag.ambient",
            "entity.frost_stag.hurt",
            "entity.frost_stag.death",
            "entity.frost_stag.step",
            "entity.frost_stag.snort",
            "entity.frost_stag.breath",
            "entity.frost_stag.ram",
            "entity.frost_stag.ram_hit",
            "entity.mist_heron.ambient",
            "entity.mist_heron.hurt",
            "entity.mist_heron.death",
            "entity.mist_heron.step",
            "entity.mist_heron.wade",
            "entity.mist_heron.takeoff",
            "entity.mist_heron.fish",
            "entity.mist_heron.content",
            "entity.mist_heron.bless",
            "entity.moon_lynx.ambient",
            "entity.moon_lynx.hurt",
            "entity.moon_lynx.death",
            "entity.moon_lynx.step",
            "entity.moon_lynx.veil",
            "entity.moon_lynx.hiss",
            "entity.moon_lynx.pounce",
            "entity.moon_lynx.swipe",
            // приёмы мобов (п. 4.101)
            "entity.corrupted_beast.pounce",
            "entity.corrupted_beast.howl",
            "entity.whisperer.blink",
            "entity.whisperer.curse",
            "entity.tumor.lash",
            "entity.tumor.spores",
            "entity.shardback.burst",
            "entity.storm_wisp.nova",
            "entity.grove_keeper.root",
            "entity.void_ray.pulse",
            // появление боссов (п. 4.118)
            "entity.threshold_guardian.arise",
            "entity.mother_of_slime.arise",
            "entity.slime_daughter.arise",
            "entity.choir_singer.arise",
            "entity.world_weaver.arise",
            // голоса боссов (п. 4.101)
            "entity.threshold_guardian.ambient",
            "entity.threshold_guardian.hurt",
            "entity.threshold_guardian.death",
            "entity.threshold_guardian.roar",
            "entity.threshold_guardian.step",
            "entity.threshold_sentinel.hurt",
            "entity.threshold_sentinel.death",
            "entity.mother_of_slime.ambient",
            "entity.mother_of_slime.hurt",
            "entity.mother_of_slime.death",
            "entity.mother_of_slime.call",
            "entity.mother_of_slime.wail",
            "entity.slime_daughter.ambient",
            "entity.slime_daughter.hurt",
            "entity.slime_daughter.death",
            "entity.choir_singer.ambient",
            "entity.choir_singer.hurt",
            "entity.choir_singer.death",
            "entity.world_weaver.ambient",
            "entity.world_weaver.hurt",
            "entity.world_weaver.death",
            "entity.world_weaver.roar",
            "block.underside_portal.open",
            "block.trap_rune.trigger",
            "block.lock_pedestal.solve",
            "block.mirror.turn",
            "warp.whisper",
            "block.focus_forge.imbue",
            "block.distiller.drip",
            // отклик мира и интерфейс (п. 4.55)
            "fx.slam",
            "fx.impact", "fx.impact_heavy", "fx.impact_pierce",
            // п. 4.129: мягкие замены резким ванильным звукам и взмахи оружия
            "fx.blast", "fx.shatter", "fx.clang", "fx.chain", "fx.wail", "fx.rush", "fx.goo", "fx.goo_small", "fx.chime", "fx.toll",
            // п. 4.164: свои вместо маяков, порталов, трезубцев и вихревиков самой игры
            "fx.surge", "fx.fade", "fx.hum", "fx.rift", "fx.blink", "fx.socket", "fx.gust", "fx.flame", "fx.hurl",
            "fx.stick", "fx.ratchet", "fx.heart", "fx.drone", "fx.horn", "fx.spell", "fx.splash", "fx.bubbles", "fx.rubble",
            "weapon.swing", "weapon.swing_heavy", "weapon.swing_pierce", "weapon.whip", "weapon.chain",
            "fx.boss_death",
            "ui.click",
            "ui.page",
            "ui.open",
            // фамильяры (п. 4.121)
            "familiar.bond", "familiar.level", "familiar.order", "familiar.store", "familiar.release",
            "entity.moon_lynx.purr",
            // башня мага и арканист (п. 4.123)
            "block.tower_heart.wake", "block.tower_heart.hum",
            "entity.wandering_arcanist.ambient", "entity.wandering_arcanist.yes", "entity.wandering_arcanist.no", "entity.wandering_arcanist.hurt",
            "entity.wandering_arcanist.blink",
            "entity.living_tome.ambient", "entity.living_tome.hurt", "entity.living_tome.death", "entity.living_tome.bite", "entity.living_tome.page",
            // врата (п. 4.124)
            "block.gate.raise", "block.gate.stone", "block.gate.rune", "block.gate.open", "block.gate.close", "block.gate.link", "block.gate.travel", "block.gate.hum",
            // большие машины (п. 4.132)
            "block.machine.raise", "block.mill.roll", "block.mill.done", "block.furnace.roar", "block.furnace.done", "block.furnace.bellows",
            "item.mallet.strike", "item.mallet.dull", "item.mallet.ghost", "item.mallet.ready",
            "block.stand.work", "block.stand.done", "block.reel.pull", "block.reel.link", "block.caller.hum", "block.caller.done",
            // Безумный маг (п. 4.140)
            "entity.mad_mage.ambient", "entity.mad_mage.hurt", "entity.mad_mage.death", "entity.mad_mage.arise", "entity.mad_mage.laugh", "entity.mad_mage.pages", "entity.mad_mage.page_hit", "entity.mad_mage.thread", "entity.mad_mage.stolen", "entity.mad_mage.returned", "entity.mad_mage.cast", "entity.mad_mage.blink", "entity.mad_mage.rune", "entity.mad_mage.rune_burst", "entity.mad_mage.doubles", "entity.mad_mage.shatter", "entity.mad_mage.round", "entity.mad_mage.note", "entity.mad_mage.round_burst", "entity.mad_mage.stagger",
            "block.mad_lectern.whisper", "block.mad_lectern.bind", "item.madman_grimoire.read",
            // Королева Улья (п. 4.125)
            "entity.hive_queen.ambient", "entity.hive_queen.hurt", "entity.hive_queen.death", "entity.hive_queen.arise", "entity.hive_queen.roar", "entity.hive_queen.wings", "entity.hive_queen.sting", "entity.hive_queen.sting_hit", "entity.hive_queen.shoot", "entity.hive_queen.spit",
            "entity.hive_queen.dive", "entity.hive_queen.mark", "entity.hive_queen.call", "entity.hive_queen.gale", "entity.hive_queen.comb", "entity.hive_queen.burst", "entity.hive_queen.storm", "entity.hive_queen.wax", "entity.hive_queen.melt", "entity.hive_queen.crack",
            "entity.hive_guard.ambient", "entity.hive_guard.hurt", "entity.hive_guard.death", "entity.hive_guard.sting", "entity.hive_guard.doze",
            "block.royal_cell.hum", "block.royal_cell.seal", "block.hive_censer.light", "block.hive_censer.smoke", "item.swarm_scepter.call",
            "item.flask.throw", "item.flask.shatter", "item.flask.stoneskin", "item.flask.phoenix", "item.flask.stormblood", "item.flask.ether_tide", "item.flask.truesight", "item.flask.honeyward", "item.flask.bounce", "item.flask.umbral", "item.elixir.drink", "item.elixir.phoenix", "item.elixir.bounce", "block.crucible.brew",
            // Узлы судьбы (п. 4.144)
            "fate.weave", "fate.needle", "fate.tether", "fate.pull", "fate.snap", "fate.glance", "fate.cocoon", "fate.break", "fate.echo", "fate.win", "fate.sew",
            "relic.band", "relic.tear", "relic.spindle", "relic.fork", "relic.twist",
            // Бездонный лабиринт (п. 4.145)
            "abyss.pull", "abyss.fall", "abyss.turn", "abyss.home", "abyss.thread", "abyss.rise", "abyss.seal_wake", "abyss.seal_break", "abyss.gate_shut", "abyss.gate_open", "abyss.hatch", "abyss.boon", "abyss.bolt", "abyss.loop",
            // Ковёр-самолёт и рыбалка (п. 4.146)
            "carpet.unroll", "carpet.roll", "carpet.wind", "rod.cast", "rod.bite", "rod.hook", "rod.burst", "rod.reel", "rod.snap", "rod.land"))
            SFX.put(name, SOUNDS.register(name, () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ArcanumMod.rl(name))));
    }

    /** Звук мода по имени события из sounds.json. */
    public static net.minecraft.sounds.SoundEvent sfx(String name) {
        var holder = SFX.get(name);
        if (holder == null) throw new IllegalArgumentException("нет звука " + name);
        return holder.get();
    }

    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ArcanumMod.ID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ArcanumMod.ID);
    public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, ArcanumMod.ID);

    // Сущности: узел силы (раздел 7.3) — без хитбокса столкновений, только для взгляда через Монокль.
    public static final Supplier<EntityType<AuraNode>> AURA_NODE = ENTITIES.register("aura_node",
            () -> EntityType.Builder.<AuraNode>of(AuraNode::new, MobCategory.MISC)
                    .sized(0.75f, 0.75f).clientTrackingRange(8).updateInterval(20).fireImmune()
                    .build(ArcanumMod.ID + ":aura_node"));

    // Порченые мобы (13.4)
    public static final Supplier<EntityType<arcanum.mob.CorruptedBeast>> CORRUPTED_BEAST = ENTITIES.register("corrupted_beast",
            () -> EntityType.Builder.<arcanum.mob.CorruptedBeast>of(arcanum.mob.CorruptedBeast::new, MobCategory.MONSTER)
                    .sized(0.9f, 1.4f).eyeHeight(1.3f).clientTrackingRange(10).build(ArcanumMod.ID + ":corrupted_beast"));
    public static final Supplier<EntityType<arcanum.mob.Whisperer>> WHISPERER = ENTITIES.register("whisperer",
            () -> EntityType.Builder.<arcanum.mob.Whisperer>of(arcanum.mob.Whisperer::new, MobCategory.MONSTER)
                    .sized(0.6f, 1.95f).eyeHeight(1.74f).clientTrackingRange(8).build(ArcanumMod.ID + ":whisperer"));
    public static final Supplier<EntityType<arcanum.mob.Tumor>> TUMOR = ENTITIES.register("tumor",
            () -> EntityType.Builder.<arcanum.mob.Tumor>of(arcanum.mob.Tumor::new, MobCategory.MONSTER)
                    .sized(1.25f, 1.25f).eyeHeight(1f).clientTrackingRange(10).build(ArcanumMod.ID + ":tumor"));
    public static final Supplier<EntityType<arcanum.mob.CreepingSlime>> CREEPING_SLIME = ENTITIES.register("creeping_slime",
            () -> EntityType.Builder.<arcanum.mob.CreepingSlime>of(arcanum.mob.CreepingSlime::new, MobCategory.MONSTER)
                    .sized(0.52f, 0.52f).eyeHeight(0.325f).clientTrackingRange(10).build(ArcanumMod.ID + ":creeping_slime"));

    // Существа мира (п. 4.75)
    public static final Supplier<EntityType<arcanum.mob.EtherMoth>> ETHER_MOTH = ENTITIES.register("ether_moth",
            () -> EntityType.Builder.<arcanum.mob.EtherMoth>of(arcanum.mob.EtherMoth::new, MobCategory.AMBIENT)
                    .sized(0.7f, 0.55f).eyeHeight(0.4f).clientTrackingRange(8).build(ArcanumMod.ID + ":ether_moth"));
    public static final Supplier<EntityType<arcanum.mob.Shardback>> SHARDBACK = ENTITIES.register("shardback",
            () -> EntityType.Builder.<arcanum.mob.Shardback>of(arcanum.mob.Shardback::new, MobCategory.MONSTER)
                    .sized(1.0f, 1.0f).eyeHeight(0.55f).clientTrackingRange(10).build(ArcanumMod.ID + ":shardback"));
    public static final Supplier<EntityType<arcanum.mob.StormWisp>> STORM_WISP = ENTITIES.register("storm_wisp",
            () -> EntityType.Builder.<arcanum.mob.StormWisp>of(arcanum.mob.StormWisp::new, MobCategory.MONSTER)
                    .sized(0.8f, 1.15f).eyeHeight(0.8f).fireImmune().clientTrackingRange(10).build(ArcanumMod.ID + ":storm_wisp"));
    public static final Supplier<EntityType<arcanum.mob.GroveKeeper>> GROVE_KEEPER = ENTITIES.register("grove_keeper",
            () -> EntityType.Builder.<arcanum.mob.GroveKeeper>of(arcanum.mob.GroveKeeper::new, MobCategory.CREATURE)
                    .sized(1.4f, 2.9f).eyeHeight(2.3f).clientTrackingRange(10).build(ArcanumMod.ID + ":grove_keeper"));
    public static final Supplier<EntityType<arcanum.mob.VoidRay>> VOID_RAY = ENTITIES.register("void_ray",
            () -> EntityType.Builder.<arcanum.mob.VoidRay>of(arcanum.mob.VoidRay::new, MobCategory.CREATURE)
                    .sized(2.2f, 0.6f).eyeHeight(0.35f).clientTrackingRange(12).build(ArcanumMod.ID + ":void_ray"));

    // Обитатели Изнанки (п. 4.101): по одному на край
    public static final Supplier<EntityType<arcanum.mob.Mossback>> MOSSBACK = ENTITIES.register("mossback",
            () -> EntityType.Builder.<arcanum.mob.Mossback>of(arcanum.mob.Mossback::new, MobCategory.CREATURE)
                    .sized(1.5f, 1.45f).eyeHeight(1.2f).clientTrackingRange(10).build(ArcanumMod.ID + ":mossback"));
    public static final Supplier<EntityType<arcanum.mob.VeilStalker>> VEIL_STALKER = ENTITIES.register("veil_stalker",
            () -> EntityType.Builder.<arcanum.mob.VeilStalker>of(arcanum.mob.VeilStalker::new, MobCategory.MONSTER)
                    .sized(0.8f, 2.1f).eyeHeight(1.85f).clientTrackingRange(10).build(ArcanumMod.ID + ":veil_stalker"));
    public static final Supplier<EntityType<arcanum.mob.PrismJelly>> PRISM_JELLY = ENTITIES.register("prism_jelly",
            () -> EntityType.Builder.<arcanum.mob.PrismJelly>of(arcanum.mob.PrismJelly::new, MobCategory.MONSTER)
                    .sized(1.1f, 1.4f).eyeHeight(0.8f).clientTrackingRange(10).build(ArcanumMod.ID + ":prism_jelly"));
    public static final Supplier<EntityType<arcanum.mob.AshRevenant>> ASH_REVENANT = ENTITIES.register("ash_revenant",
            () -> EntityType.Builder.<arcanum.mob.AshRevenant>of(arcanum.mob.AshRevenant::new, MobCategory.MONSTER)
                    .sized(0.9f, 2.5f).eyeHeight(2.2f).fireImmune().clientTrackingRange(10).build(ArcanumMod.ID + ":ash_revenant"));
    public static final Supplier<EntityType<arcanum.mob.MireLurker>> MIRE_LURKER = ENTITIES.register("mire_lurker",
            () -> EntityType.Builder.<arcanum.mob.MireLurker>of(arcanum.mob.MireLurker::new, MobCategory.MONSTER)
                    .sized(1.3f, 1.0f).eyeHeight(0.8f).clientTrackingRange(10).build(ArcanumMod.ID + ":mire_lurker"));
    public static final Supplier<EntityType<arcanum.mob.PrismShard>> PRISM_SHARD = ENTITIES.register("prism_shard",
            () -> EntityType.Builder.<arcanum.mob.PrismShard>of(arcanum.mob.PrismShard::new, MobCategory.MISC)
                    .sized(0.3f, 0.3f).clientTrackingRange(8).updateInterval(5).build(ArcanumMod.ID + ":prism_shard"));
    public static final Supplier<EntityType<arcanum.mob.MireSpit>> MIRE_SPIT = ENTITIES.register("mire_spit",
            () -> EntityType.Builder.<arcanum.mob.MireSpit>of(arcanum.mob.MireSpit::new, MobCategory.MISC)
                    .sized(0.35f, 0.35f).clientTrackingRange(8).updateInterval(5).build(ArcanumMod.ID + ":mire_spit"));

    // Звери дальних земель (п. 4.102): медовый лес, пустыни, снега, болота и реки, ночные леса
    // Башня мага (п. 4.123)
    public static final Supplier<EntityType<arcanum.mob.WanderingArcanist>> WANDERING_ARCANIST = ENTITIES.register("wandering_arcanist",
            () -> EntityType.Builder.<arcanum.mob.WanderingArcanist>of(arcanum.mob.WanderingArcanist::new, MobCategory.MISC)
                    .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10).build(ArcanumMod.ID + ":wandering_arcanist"));
    public static final Supplier<EntityType<arcanum.mob.LivingTome>> LIVING_TOME = ENTITIES.register("living_tome",
            () -> EntityType.Builder.<arcanum.mob.LivingTome>of(arcanum.mob.LivingTome::new, MobCategory.MONSTER)
                    .sized(0.75f, 0.7f).eyeHeight(0.4f).clientTrackingRange(8).build(ArcanumMod.ID + ":living_tome"));
    public static final Supplier<EntityType<arcanum.mob.HoneyBruin>> HONEY_BRUIN = ENTITIES.register("honey_bruin",
            () -> EntityType.Builder.<arcanum.mob.HoneyBruin>of(arcanum.mob.HoneyBruin::new, MobCategory.CREATURE)
                    .sized(1.4f, 1.5f).eyeHeight(1.25f).clientTrackingRange(10).build(ArcanumMod.ID + ":honey_bruin"));
    public static final Supplier<EntityType<arcanum.mob.SunScarab>> SUN_SCARAB = ENTITIES.register("sun_scarab",
            () -> EntityType.Builder.<arcanum.mob.SunScarab>of(arcanum.mob.SunScarab::new, MobCategory.CREATURE)
                    .sized(1.0f, 0.8f).eyeHeight(0.55f).clientTrackingRange(10).build(ArcanumMod.ID + ":sun_scarab"));
    public static final Supplier<EntityType<arcanum.mob.FrostStag>> FROST_STAG = ENTITIES.register("frost_stag",
            () -> EntityType.Builder.<arcanum.mob.FrostStag>of(arcanum.mob.FrostStag::new, MobCategory.CREATURE)
                    .sized(1.0f, 1.6f).eyeHeight(1.45f).clientTrackingRange(10).build(ArcanumMod.ID + ":frost_stag"));
    public static final Supplier<EntityType<arcanum.mob.MistHeron>> MIST_HERON = ENTITIES.register("mist_heron",
            () -> EntityType.Builder.<arcanum.mob.MistHeron>of(arcanum.mob.MistHeron::new, MobCategory.CREATURE)
                    .sized(0.6f, 1.6f).eyeHeight(1.45f).clientTrackingRange(10).build(ArcanumMod.ID + ":mist_heron"));
    public static final Supplier<EntityType<arcanum.mob.MoonLynx>> MOON_LYNX = ENTITIES.register("moon_lynx",
            () -> EntityType.Builder.<arcanum.mob.MoonLynx>of(arcanum.mob.MoonLynx::new, MobCategory.MONSTER)
                    .sized(0.8f, 0.85f).eyeHeight(0.7f).clientTrackingRange(10).build(ArcanumMod.ID + ":moon_lynx"));
    public static final Supplier<EntityType<arcanum.mob.HoneyGlob>> HONEY_GLOB = ENTITIES.register("honey_glob",
            () -> EntityType.Builder.<arcanum.mob.HoneyGlob>of(arcanum.mob.HoneyGlob::new, MobCategory.MISC)
                    .sized(0.35f, 0.35f).clientTrackingRange(8).updateInterval(5).build(ArcanumMod.ID + ":honey_glob"));

    // Генерация мира
    public static final Supplier<NodeFeature> NODE_FEATURE = FEATURES.register("aura_node",
            () -> new NodeFeature(NoneFeatureConfiguration.CODEC));

    // ---------- Тир 1: посохи, стойка, рунический верстак, печати (веха 0.4) ----------
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ArcanumMod.ID);

    /** Свои частицы (веха «Арт», п. 4.38): искра эссенции, спора Скверны, руна. Клиентская часть — client.ArcanumParticles. */
    public static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, ArcanumMod.ID);
    public static final Supplier<net.minecraft.core.particles.SimpleParticleType> ESSENCE_PARTICLE =
            PARTICLES.register("essence", () -> new net.minecraft.core.particles.SimpleParticleType(false));
    public static final Supplier<net.minecraft.core.particles.SimpleParticleType> CORRUPTION_PARTICLE =
            PARTICLES.register("corruption", () -> new net.minecraft.core.particles.SimpleParticleType(false));
    public static final Supplier<net.minecraft.core.particles.SimpleParticleType> RUNE_PARTICLE =
            PARTICLES.register("rune", () -> new net.minecraft.core.particles.SimpleParticleType(false));
    /** Частицы отклика мира (п. 4.55): цветные, цвет — в ColorParticleOption. */
    public static final Supplier<net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption>> SPARK_FX = colorParticle("spark"),
            GLYPH_FX = colorParticle("glyph"), RING_FX = colorParticle("ring"), PUFF_FX = colorParticle("puff"),
            CIRCLE_FX = colorParticle("circle"),
            // п. 4.74: разряд молнии (ломаная с ответвлениями) и прямой луч — от точки на (dx, dy, dz)
            BOLT_FX = colorParticle("bolt"), BEAM_FX = colorParticle("beam"),
            // п. 4.76: мягкий огонёк, рисуется аддитивно — светится в темноте (устройства, блоки, отклик создания)
            GLOW_FX = colorParticle("glow"),
            // п. 4.80: серп Клинков ветра и камень Звездопада — летят сами от точки на (dx, dy, dz)
            CRESCENT_FX = colorParticle("crescent"), METEOR_FX = colorParticle("meteor"),
            // п. 4.155: вещество вместо ванильного — капли, пузыри, лепестки, сердца, льдинки, осколки
            DROP_FX = colorParticle("drop"), BUBBLE_FX = colorParticle("bubble"), PETAL_FX = colorParticle("petal"), HEART_FX = colorParticle("heart"), FLAKE_FX = colorParticle("flake"), SHARD_FX = colorParticle("shard");

    private static Supplier<net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption>> colorParticle(String name) {
        return PARTICLES.register(name, () -> new net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption>(false) {
            @Override
            public com.mojang.serialization.MapCodec<net.minecraft.core.particles.ColorParticleOption> codec() {
                return net.minecraft.core.particles.ColorParticleOption.codec(this);
            }

            @Override
            public net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, net.minecraft.core.particles.ColorParticleOption> streamCodec() {
                return net.minecraft.core.particles.ColorParticleOption.streamCodec(this);
            }
        });
    }

    public static final DeferredBlock<RunicWorkbenchBlock> RUNIC_WORKBENCH = BLOCKS.register("runic_workbench",
            () -> new RunicWorkbenchBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CRAFTING_TABLE)));
    public static final DeferredBlock<AuralStandBlock> AURAL_STAND = BLOCKS.register("aural_stand",
            () -> new AuralStandBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.STONE_BRICKS).noOcclusion()));
    public static final DeferredItem<BlockItem> RUNIC_WORKBENCH_ITEM = ITEMS.registerSimpleBlockItem(RUNIC_WORKBENCH);
    public static final DeferredItem<BlockItem> AURAL_STAND_ITEM = ITEMS.registerSimpleBlockItem(AURAL_STAND);

    public static final DeferredItem<StaffItem> STAFF = ITEMS.register("staff",
            () -> new StaffItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<StaffPartItem> OAK_SHAFT = ITEMS.register("oak_shaft",
            () -> new StaffPartItem("tooltip.arcanum.oak_shaft", new Item.Properties()));
    public static final DeferredItem<StaffPartItem> BONE_SHAFT = ITEMS.register("bone_shaft",
            () -> new StaffPartItem("tooltip.arcanum.bone_shaft", new Item.Properties()));
    public static final DeferredItem<StaffPartItem> COPPER_CAP = ITEMS.register("copper_cap",
            () -> new StaffPartItem("tooltip.arcanum.copper_cap", new Item.Properties()));
    public static final DeferredItem<StaffPartItem> GOLD_CAP = ITEMS.register("gold_cap",
            () -> new StaffPartItem("tooltip.arcanum.gold_cap", new Item.Properties()));
    public static final DeferredItem<StaffPartItem> BALANCED_CORE = ITEMS.register("balanced_core",
            () -> new StaffPartItem("tooltip.arcanum.balanced_core", new Item.Properties()));
    public static final DeferredItem<SigilItem> SIGIL_SPARK = ITEMS.register("sigil_spark",
            () -> new SigilItem(StaffParts.Sigil.SPARK, new Item.Properties().stacksTo(16)));
    public static final DeferredItem<SigilItem> SIGIL_RIFT = ITEMS.register("sigil_rift",
            () -> new SigilItem(StaffParts.Sigil.RIFT, new Item.Properties().stacksTo(16)));
    public static final DeferredItem<SigilItem> SIGIL_GUST = ITEMS.register("sigil_gust",
            () -> new SigilItem(StaffParts.Sigil.GUST, new Item.Properties().stacksTo(16)));
    public static final DeferredItem<SigilItem> SIGIL_LANTERN = ITEMS.register("sigil_lantern",
            () -> new SigilItem(StaffParts.Sigil.LANTERN, new Item.Properties().stacksTo(16)));
    /** Печати тиров 2–3 (8.3): Замена, Стазис, Шаг ветра, Оберег, Цепь молний, Возведение, Перенос; стихийные (п. 4.68). */
    public static final Map<StaffParts.Sigil, DeferredItem<SigilItem>> ADV_SIGILS = new java.util.EnumMap<>(StaffParts.Sigil.class);

    static {
        for (StaffParts.Sigil s : StaffParts.Sigil.values()) {
            if (s.ordinal() <= StaffParts.Sigil.LANTERN.ordinal()) continue;
            ADV_SIGILS.put(s, ITEMS.register("sigil_" + s.id, () -> new SigilItem(s, new Item.Properties().stacksTo(16))));
        }
    }

    public static final DeferredRegister<net.minecraft.world.effect.MobEffect> MOB_EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, ArcanumMod.ID);
    public static final DeferredHolder<net.minecraft.world.effect.MobEffect, arcanum.staff.StasisEffect> STASIS =
            MOB_EFFECTS.register("stasis", arcanum.staff.StasisEffect::new);
    // ---------- Страж Порога и Ключ Изнанки (гейт тира 3, разделы 19.1 и 11.5) ----------
    public static final Supplier<EntityType<arcanum.boss.ThresholdGuardian>> THRESHOLD_GUARDIAN = ENTITIES.register("threshold_guardian",
            () -> EntityType.Builder.<arcanum.boss.ThresholdGuardian>of(arcanum.boss.ThresholdGuardian::new, MobCategory.MONSTER)
                    .sized(1.6f, 3.6f).eyeHeight(3.2f).clientTrackingRange(12).fireImmune().build(ArcanumMod.ID + ":threshold_guardian"));
    public static final Supplier<EntityType<arcanum.boss.ThresholdSentinel>> THRESHOLD_SENTINEL = ENTITIES.register("threshold_sentinel",
            () -> EntityType.Builder.<arcanum.boss.ThresholdSentinel>of(arcanum.boss.ThresholdSentinel::new, MobCategory.MONSTER)
                    .sized(0.9f, 1.9f).eyeHeight(1.6f).clientTrackingRange(10).build(ArcanumMod.ID + ":threshold_sentinel"));
    public static final Supplier<EntityType<arcanum.boss.RuneAnchor>> RUNE_ANCHOR = ENTITIES.register("rune_anchor",
            () -> EntityType.Builder.<arcanum.boss.RuneAnchor>of(arcanum.boss.RuneAnchor::new, MobCategory.MISC)
                    .sized(1.0f, 1.6f).clientTrackingRange(12).fireImmune().build(ArcanumMod.ID + ":rune_anchor"));
    /** п. 4.94: валун и плиты доспеха Стража в полёте. */
    public static final Supplier<EntityType<arcanum.boss.GuardianBoulder>> GUARDIAN_BOULDER = ENTITIES.register("guardian_boulder",
            () -> EntityType.Builder.<arcanum.boss.GuardianBoulder>of(arcanum.boss.GuardianBoulder::new, MobCategory.MISC)
                    .sized(1.2f, 1.2f).clientTrackingRange(10).updateInterval(1).fireImmune().build(ArcanumMod.ID + ":guardian_boulder"));
    public static final DeferredBlock<arcanum.boss.ThresholdCoreBlock> THRESHOLD_CORE = BLOCKS.register("threshold_core",
            () -> new arcanum.boss.ThresholdCoreBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.REINFORCED_DEEPSLATE)
                    .strength(-1f, 3600000f).noLootTable().lightLevel(s -> s.getValue(arcanum.boss.ThresholdCoreBlock.DORMANT) ? 3 : 12)));
    public static final DeferredItem<BlockItem> THRESHOLD_CORE_ITEM = ITEMS.registerSimpleBlockItem(THRESHOLD_CORE);
    public static final Supplier<BlockEntityType<arcanum.boss.ThresholdCoreBlockEntity>> THRESHOLD_CORE_BE = BLOCK_ENTITIES.register("threshold_core",
            () -> BlockEntityType.Builder.of(arcanum.boss.ThresholdCoreBlockEntity::new, THRESHOLD_CORE.get()).build(null));
    /** Сердце Порога — дроп Стража, часть Ключа Изнанки. */
    public static final DeferredItem<Item> THRESHOLD_HEART = ITEMS.register("threshold_heart",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE).fireResistant()));
    /** Пустотная пыль (11.5) — тигель из Безмолвной пыли. */
    public static final DeferredItem<Item> VOID_DUST = ITEMS.registerSimpleItem("void_dust");
    /** Ключ Изнанки (18.1, 11.5): открывает портал в Изнанку из рамки Эфирного камня. */
    public static final DeferredItem<arcanum.underside.UndersideKeyItem> UNDERSIDE_KEY = ITEMS.register("underside_key",
            () -> new arcanum.underside.UndersideKeyItem(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));
    /** Эфирный камень (18.1) — рамка портала Изнанки. */
    public static final DeferredBlock<Block> ETHER_STONE = BLOCKS.register("ether_stone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.POLISHED_BLACKSTONE).lightLevel(s -> 4)));
    public static final DeferredItem<BlockItem> ETHER_STONE_ITEM = ITEMS.registerSimpleBlockItem(ETHER_STONE);
    /** п. 4.80: плита Эфирного моста — без предмета и добычи, тает сама. */
    public static final DeferredBlock<arcanum.staff.EtherBridgeBlock> ETHER_BRIDGE = BLOCKS.register("ether_bridge",
            () -> new arcanum.staff.EtherBridgeBlock(BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.COLOR_LIGHT_BLUE)
                    .strength(0.3f).sound(net.minecraft.world.level.block.SoundType.AMETHYST).lightLevel(s -> 7).noOcclusion().noLootTable()
                    .isValidSpawn((s, l, p, t) -> false).isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false)
                    .isViewBlocking((s, l, p) -> false).emissiveRendering((s, l, p) -> true)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredBlock<arcanum.underside.UndersidePortalBlock> UNDERSIDE_PORTAL = BLOCKS.register("underside_portal",
            () -> new arcanum.underside.UndersidePortalBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NETHER_PORTAL)
                    .noCollission().strength(-1f).lightLevel(s -> 11).noLootTable()));
    public static final Supplier<BlockEntityType<arcanum.underside.UndersidePortalBlockEntity>> UNDERSIDE_PORTAL_BE = BLOCK_ENTITIES.register("underside_portal",
            () -> BlockEntityType.Builder.of(arcanum.underside.UndersidePortalBlockEntity::new, UNDERSIDE_PORTAL.get()).build(null));
    /** Лабиринты Изнанки (18.2): Незыблемая кладка, руны, ловушки, Сердце лабиринта и Сундук потерь (18.3). */
    public static final DeferredBlock<Block> STEADFAST_MASONRY = BLOCKS.register("steadfast_masonry",
            () -> new Block(steadfast(0)));
    public static final DeferredBlock<Block> STEADFAST_RUNE = BLOCKS.register("steadfast_masonry_rune",
            () -> new Block(steadfast(7)));
    public static final DeferredBlock<arcanum.underside.TrapRuneBlock> TRAP_RUNE = BLOCKS.register("trap_rune",
            () -> new arcanum.underside.TrapRuneBlock(steadfast(0).lightLevel(s -> s.getValue(arcanum.underside.TrapRuneBlock.LIT) ? 9 : 0)));
    public static final DeferredBlock<arcanum.underside.LabyrinthHeartBlock> LABYRINTH_HEART = BLOCKS.register("labyrinth_heart",
            () -> new arcanum.underside.LabyrinthHeartBlock(steadfast(0).noOcclusion()
                    .lightLevel(s -> s.getValue(arcanum.underside.LabyrinthHeartBlock.PHASE) == arcanum.underside.LabyrinthHeartBlock.Phase.DORMANT ? 5 : 13)));
    public static final DeferredBlock<arcanum.underside.LossChestBlock> LOSS_CHEST = BLOCKS.register("loss_chest",
            () -> new arcanum.underside.LossChestBlock(steadfast(3).noOcclusion().sound(net.minecraft.world.level.block.SoundType.WOOD)));
    public static final DeferredItem<BlockItem> STEADFAST_MASONRY_ITEM = ITEMS.registerSimpleBlockItem(STEADFAST_MASONRY);
    public static final DeferredItem<BlockItem> STEADFAST_RUNE_ITEM = ITEMS.registerSimpleBlockItem(STEADFAST_RUNE);
    public static final DeferredItem<BlockItem> TRAP_RUNE_ITEM = ITEMS.registerSimpleBlockItem(TRAP_RUNE);
    public static final DeferredItem<BlockItem> LABYRINTH_HEART_ITEM = ITEMS.registerSimpleBlockItem(LABYRINTH_HEART);
    public static final Supplier<BlockEntityType<arcanum.underside.LabyrinthHeartBlockEntity>> LABYRINTH_HEART_BE = BLOCK_ENTITIES.register("labyrinth_heart",
            () -> BlockEntityType.Builder.of(arcanum.underside.LabyrinthHeartBlockEntity::new, LABYRINTH_HEART.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.underside.LossChestBlockEntity>> LOSS_CHEST_BE = BLOCK_ENTITIES.register("loss_chest",
            () -> BlockEntityType.Builder.of(arcanum.underside.LossChestBlockEntity::new, LOSS_CHEST.get()).build(null));
    public static final DeferredRegister<net.minecraft.world.level.levelgen.structure.StructureType<?>> STRUCTURE_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_TYPE, ArcanumMod.ID);
    public static final DeferredRegister<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> STRUCTURE_PIECES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, ArcanumMod.ID);
    public static final Supplier<net.minecraft.world.level.levelgen.structure.StructureType<arcanum.underside.LabyrinthStructure>> LABYRINTH_STRUCTURE =
            STRUCTURE_TYPES.register("labyrinth", () -> () -> arcanum.underside.LabyrinthStructure.CODEC);
    public static final Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> LABYRINTH_ROOM_PIECE =
            STRUCTURE_PIECES.register("labyrinth_room",
                    () -> (net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType.ContextlessType) arcanum.underside.LabyrinthRoomPiece::new);
    /** Постройки Изнанки: хутора, башни, замки, руины (п. 4.100). */
    public static final Supplier<net.minecraft.world.level.levelgen.structure.StructureType<arcanum.underside.build.UndersideBuildStructure>> UNDERSIDE_BUILD_STRUCTURE =
            STRUCTURE_TYPES.register("underside_build", () -> () -> arcanum.underside.build.UndersideBuildStructure.CODEC);
    public static final Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> UNDERSIDE_BUILD_PIECE =
            STRUCTURE_PIECES.register("underside_build",
                    () -> (net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType.ContextlessType) arcanum.underside.build.UndersideBuildPiece::new);

    // ---------- Боссы тира 4 и головоломки лабиринтов (19.2–19.3, 18.4) ----------
    /** п. 4.82: Матерь Слизи — дева из студня ростом 3.4 блока; её дочери — мини-боссы лабиринтов; сгусток слизи. */
    public static final Supplier<EntityType<arcanum.boss.MotherOfSlime>> MOTHER_OF_SLIME = ENTITIES.register("mother_of_slime",
            () -> EntityType.Builder.<arcanum.boss.MotherOfSlime>of(arcanum.boss.MotherOfSlime::new, MobCategory.MONSTER)
                    .sized(1.4f, 3.4f).eyeHeight(2.9f).passengerAttachments(1.05f).clientTrackingRange(12).build(ArcanumMod.ID + ":mother_of_slime"));
    public static final Supplier<EntityType<arcanum.boss.SlimeDaughter>> SLIME_DAUGHTER = ENTITIES.register("slime_daughter",
            () -> EntityType.Builder.<arcanum.boss.SlimeDaughter>of(arcanum.boss.SlimeDaughter::new, MobCategory.MONSTER)
                    .sized(0.95f, 2.3f).eyeHeight(1.95f).clientTrackingRange(12).build(ArcanumMod.ID + ":slime_daughter"));
    public static final Supplier<EntityType<arcanum.boss.SlimeGlob>> SLIME_GLOB = ENTITIES.register("slime_glob",
            () -> EntityType.Builder.<arcanum.boss.SlimeGlob>of(arcanum.boss.SlimeGlob::new, MobCategory.MISC)
                    .sized(0.4f, 0.4f).clientTrackingRange(8).updateInterval(5).build(ArcanumMod.ID + ":slime_glob"));
    /** п. 4.88: пузырь Матери — плывёт к игроку и заключает его в себя; щупальце из пола. */
    public static final Supplier<EntityType<arcanum.boss.SlimeBubble>> SLIME_BUBBLE = ENTITIES.register("slime_bubble",
            () -> EntityType.Builder.<arcanum.boss.SlimeBubble>of(arcanum.boss.SlimeBubble::new, MobCategory.MISC)
                    .sized(1.0f, 1.0f).eyeHeight(0.5f).clientTrackingRange(10).updateInterval(2).build(ArcanumMod.ID + ":slime_bubble"));
    public static final Supplier<EntityType<arcanum.boss.SlimeTendril>> SLIME_TENDRIL = ENTITIES.register("slime_tendril",
            () -> EntityType.Builder.<arcanum.boss.SlimeTendril>of(arcanum.boss.SlimeTendril::new, MobCategory.MISC)
                    .sized(0.9f, 3.0f).eyeHeight(2.6f).clientTrackingRange(10).build(ArcanumMod.ID + ":slime_tendril"));
    /** Колыбель Матери на троне чертога: неразрушима, без предмета. */
    public static final DeferredBlock<arcanum.underside.MotherCradleBlock> MOTHER_CRADLE = BLOCKS.register("mother_cradle",
            () -> new arcanum.underside.MotherCradleBlock(BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.COLOR_LIGHT_GREEN)
                    .strength(-1f, 3600000f).noLootTable().noOcclusion().lightLevel(s -> 9)
                    .sound(net.minecraft.world.level.block.SoundType.SLIME_BLOCK).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final Supplier<EntityType<arcanum.boss.ChoirSinger>> CHOIR_SINGER = ENTITIES.register("choir_singer",
            () -> EntityType.Builder.<arcanum.boss.ChoirSinger>of(arcanum.boss.ChoirSinger::new, MobCategory.MONSTER)
                    .sized(0.9f, 2.6f).eyeHeight(2.25f).clientTrackingRange(12).fireImmune().build(ArcanumMod.ID + ":choir_singer"));
    /** п. 4.85: нота Хора — светящийся сгусток звука; Аналой Хора в Соборе. */
    public static final Supplier<EntityType<arcanum.boss.ChoirNote>> CHOIR_NOTE = ENTITIES.register("choir_note",
            () -> EntityType.Builder.<arcanum.boss.ChoirNote>of(arcanum.boss.ChoirNote::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f).clientTrackingRange(8).updateInterval(2).build(ArcanumMod.ID + ":choir_note"));
    public static final DeferredBlock<arcanum.underside.ChoirLecternBlock> CHOIR_LECTERN = BLOCKS.register("choir_lectern",
            () -> new arcanum.underside.ChoirLecternBlock(BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.TERRACOTTA_WHITE)
                    .strength(-1f, 3600000f).noLootTable().noOcclusion().lightLevel(s -> 7)
                    .sound(net.minecraft.world.level.block.SoundType.AMETHYST).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    /** п. 4.97: витражи Собора — мозаика без рамки на блоке, светится сама (стекло тишины, шёпота, гимна и светлое). */
    public static final DeferredBlock<Block> CHOIR_GLASS_SILENCE = BLOCKS.register("choir_glass_silence", () -> new Block(choirGlass()));
    public static final DeferredBlock<Block> CHOIR_GLASS_WHISPER = BLOCKS.register("choir_glass_whisper", () -> new Block(choirGlass()));
    public static final DeferredBlock<Block> CHOIR_GLASS_HYMN = BLOCKS.register("choir_glass_hymn", () -> new Block(choirGlass()));
    public static final DeferredBlock<Block> CHOIR_GLASS_PALE = BLOCKS.register("choir_glass_pale", () -> new Block(choirGlass()));
    public static final DeferredItem<BlockItem> CHOIR_GLASS_SILENCE_ITEM = ITEMS.registerSimpleBlockItem(CHOIR_GLASS_SILENCE);
    public static final DeferredItem<BlockItem> CHOIR_GLASS_WHISPER_ITEM = ITEMS.registerSimpleBlockItem(CHOIR_GLASS_WHISPER);
    public static final DeferredItem<BlockItem> CHOIR_GLASS_HYMN_ITEM = ITEMS.registerSimpleBlockItem(CHOIR_GLASS_HYMN);
    public static final DeferredItem<BlockItem> CHOIR_GLASS_PALE_ITEM = ITEMS.registerSimpleBlockItem(CHOIR_GLASS_PALE);
    public static final DeferredBlock<arcanum.underside.CorruptedOozeBlock> CORRUPTED_OOZE = BLOCKS.register("corrupted_ooze",
            () -> new arcanum.underside.CorruptedOozeBlock(BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.COLOR_PURPLE)
                    .instabreak().noLootTable().noOcclusion().speedFactor(0.4f).jumpFactor(0.5f).replaceable()
                    .sound(net.minecraft.world.level.block.SoundType.SLIME_BLOCK).pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredBlock<arcanum.underside.MirrorBlock> MIRROR = BLOCKS.register("labyrinth_mirror",
            () -> new arcanum.underside.MirrorBlock(steadfast(0).noOcclusion().sound(net.minecraft.world.level.block.SoundType.AMETHYST)));
    public static final DeferredBlock<arcanum.underside.BeamEmitterBlock> BEAM_EMITTER = BLOCKS.register("beam_emitter",
            () -> new arcanum.underside.BeamEmitterBlock(steadfast(10)));
    public static final DeferredBlock<arcanum.underside.BeamReceiverBlock> BEAM_RECEIVER = BLOCKS.register("beam_receiver",
            () -> new arcanum.underside.BeamReceiverBlock(steadfast(0).lightLevel(s -> s.getValue(arcanum.underside.BeamReceiverBlock.LIT) ? 13 : 2)));
    public static final DeferredBlock<arcanum.underside.LockPedestalBlock> LOCK_PEDESTAL = BLOCKS.register("lock_pedestal",
            () -> new arcanum.underside.LockPedestalBlock(steadfast(4).noOcclusion()));
    public static final DeferredBlock<Block> VAULT_SEAL = BLOCKS.register("vault_seal", () -> new Block(steadfast(5)));
    public static final DeferredItem<BlockItem> MIRROR_ITEM = ITEMS.registerSimpleBlockItem(MIRROR);
    public static final DeferredItem<BlockItem> BEAM_EMITTER_ITEM = ITEMS.registerSimpleBlockItem(BEAM_EMITTER);
    public static final DeferredItem<BlockItem> BEAM_RECEIVER_ITEM = ITEMS.registerSimpleBlockItem(BEAM_RECEIVER);
    public static final DeferredItem<BlockItem> LOCK_PEDESTAL_ITEM = ITEMS.registerSimpleBlockItem(LOCK_PEDESTAL);
    public static final DeferredItem<BlockItem> VAULT_SEAL_ITEM = ITEMS.registerSimpleBlockItem(VAULT_SEAL);
    public static final Supplier<BlockEntityType<arcanum.underside.BeamEmitterBlockEntity>> BEAM_EMITTER_BE = BLOCK_ENTITIES.register("beam_emitter",
            () -> BlockEntityType.Builder.of(arcanum.underside.BeamEmitterBlockEntity::new, BEAM_EMITTER.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.underside.LockPedestalBlockEntity>> LOCK_PEDESTAL_BE = BLOCK_ENTITIES.register("lock_pedestal",
            () -> BlockEntityType.Builder.of(arcanum.underside.LockPedestalBlockEntity::new, LOCK_PEDESTAL.get()).build(null));
    // ---------- Узлы судьбы (п. 4.144) ----------
    public static final DeferredItem<arcanum.fate.FateItems.Knot> FATE_KNOT = ITEMS.register("fate_knot",
            () -> new arcanum.fate.FateItems.Knot(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));
    public static final DeferredItem<arcanum.fate.FateItems.Thread> FATE_THREAD = ITEMS.register("fate_thread",
            () -> new arcanum.fate.FateItems.Thread(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE).fireResistant()));
    /** Реликвия каждого перевязанного босса: четыре кольца и два амулета. */
    public static final java.util.Map<arcanum.fate.logic.FateMath.Boss, DeferredItem<arcanum.fate.Relics.Relic>> RELICS = new java.util.EnumMap<>(arcanum.fate.logic.FateMath.Boss.class);

    static {
        for (arcanum.fate.logic.FateMath.Boss b : arcanum.fate.logic.FateMath.Boss.values()) {
            RELICS.put(b, ITEMS.register(b.relic, () -> new arcanum.fate.Relics.Relic(b.relic, new Item.Properties())));
        }
    }

    // ---------- Бездонный лабиринт (п. 4.145) ----------
    private static BlockBehaviour.Properties abyssMark(int light) {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(-1f, 3600000f).noLootTable().noOcclusion().lightLevel(s -> light)
                .sound(net.minecraft.world.level.block.SoundType.AMETHYST).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK);
    }

    public static final DeferredBlock<arcanum.abyss.AbyssWellBlock> ABYSS_WELL = BLOCKS.register("abyss_well",
            () -> new arcanum.abyss.AbyssWellBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(4f, 1200f).requiresCorrectToolForDrops().noOcclusion()
                    .lightLevel(s -> 6).sound(net.minecraft.world.level.block.SoundType.DEEPSLATE_BRICKS).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> ABYSS_WELL_ITEM = ITEMS.registerSimpleBlockItem(ABYSS_WELL, new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC));
    /** Воронка на дне люка: одна на весь колодец 4×4. */
    public static final DeferredBlock<arcanum.abyss.AbyssMarkBlock> ABYSS_RIFT = BLOCKS.register("abyss_rift", () -> new arcanum.abyss.AbyssMarkBlock(abyssMark(9).noCollission()));
    public static final DeferredBlock<arcanum.abyss.AbyssThreadBlock> ABYSS_THREAD = BLOCKS.register("abyss_thread", () -> new arcanum.abyss.AbyssThreadBlock(abyssMark(11)));
    public static final DeferredBlock<arcanum.abyss.AbyssSealBlock> ABYSS_SEAL = BLOCKS.register("abyss_seal", () -> new arcanum.abyss.AbyssSealBlock(abyssMark(8)
            .lightLevel(s -> s.getValue(arcanum.abyss.AbyssSealBlock.MOOD) == arcanum.abyss.AbyssSealBlock.Mood.BROKEN ? 3 : 10)));
    public static final DeferredBlock<arcanum.abyss.AbyssVeilBlock> ABYSS_VEIL = BLOCKS.register("abyss_veil", () -> new arcanum.abyss.AbyssVeilBlock(abyssMark(6)));
    public static final DeferredBlock<arcanum.abyss.AbyssAltarBlock> ABYSS_ALTAR = BLOCKS.register("abyss_altar", () -> new arcanum.abyss.AbyssAltarBlock(abyssMark(9)));
    public static final Supplier<BlockEntityType<arcanum.abyss.AbyssWellBlockEntity>> ABYSS_WELL_BE = BLOCK_ENTITIES.register("abyss_well",
            () -> BlockEntityType.Builder.of(arcanum.abyss.AbyssWellBlockEntity::new, ABYSS_WELL.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.abyss.AbyssMarkBlockEntity>> ABYSS_MARK_BE = BLOCK_ENTITIES.register("abyss_mark",
            () -> BlockEntityType.Builder.of(arcanum.abyss.AbyssMarkBlockEntity::new, ABYSS_RIFT.get(), ABYSS_THREAD.get(), ABYSS_SEAL.get(), ABYSS_ALTAR.get()).build(null));
    /** Осколок Бездны: плата за сломанные печати и побеждённых хозяев. */
    public static final DeferredItem<Item> ABYSS_SHARD = ITEMS.register("abyss_shard", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON).fireResistant()));
    public static final DeferredItem<arcanum.abyss.AbyssEye> ABYSS_EYE = ITEMS.register("abyss_eye", () -> new arcanum.abyss.AbyssEye(new Item.Properties()));

    /** Дроп боссов (19.2–19.3) и Безмолвный амулет (15, 20.3). */
    public static final DeferredItem<Item> CORRUPTION_CORE = ITEMS.register("corruption_core",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));
    public static final DeferredItem<Item> SILENT_SHARD = ITEMS.register("silent_shard",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<Item> SILENT_AMULET = ITEMS.register("silent_amulet",
            () -> new arcanum.warp.SilentAmuletItem(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MOTHER_OF_SLIME_EGG = ITEMS.register("mother_of_slime_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(MOTHER_OF_SLIME, 0x3A2A48, 0x8E5AC8, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> SLIME_DAUGHTER_EGG = ITEMS.register("slime_daughter_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(SLIME_DAUGHTER, 0x6A9A3A, 0xE070B0, new Item.Properties()));
    /** п. 4.82: части Сердца Выводка — по одной с каждой дочери — и само Сердце, ключ к Чертогу Матери. */
    public static final DeferredItem<Item> CAUSTIC_DROP = ITEMS.register("caustic_drop",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<Item> MIRE_KNOT = ITEMS.register("mire_knot",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<Item> BROOD_SEED = ITEMS.register("brood_seed",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<arcanum.underside.BroodHeartItem> BROOD_HEART = ITEMS.register("brood_heart",
            () -> new arcanum.underside.BroodHeartItem(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));
    /** п. 4.85: Отзвуки — по одному с каждого голоса-солиста — и Колокольчик Хора, ключ к Собору. */
    public static final DeferredItem<Item> HUSH_ECHO = ITEMS.register("hush_echo",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<Item> WHISPER_ECHO = ITEMS.register("whisper_echo",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<Item> HYMN_ECHO = ITEMS.register("hymn_echo",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<arcanum.underside.ChoirBellItem> CHOIR_BELL = ITEMS.register("choir_bell",
            () -> new arcanum.underside.ChoirBellItem(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.EPIC)));

    // ---------- Финал: Сердце Изнанки и Ткач Миров (19.4), Корона Безмолвия (20.3) ----------
    public static final Supplier<EntityType<arcanum.boss.WorldWeaver>> WORLD_WEAVER = ENTITIES.register("world_weaver",
            () -> EntityType.Builder.<arcanum.boss.WorldWeaver>of(arcanum.boss.WorldWeaver::new, MobCategory.MONSTER)
                    .sized(1.2f, 3.8f).eyeHeight(3.35f).clientTrackingRange(16).fireImmune().build(ArcanumMod.ID + ":world_weaver"));
    /** п. 4.87: челнок Ткача — летит в дальнего и возвращается; отбитый ударом бьёт Ткача. */
    public static final Supplier<EntityType<arcanum.boss.WeaverShuttle>> WEAVER_SHUTTLE = ENTITIES.register("weaver_shuttle",
            () -> EntityType.Builder.<arcanum.boss.WeaverShuttle>of(arcanum.boss.WeaverShuttle::new, MobCategory.MISC)
                    .sized(0.6f, 0.6f).clientTrackingRange(10).updateInterval(1).fireImmune().build(ArcanumMod.ID + ":weaver_shuttle"));
    public static final DeferredBlock<arcanum.underside.WeaveCellBlock> WEAVE_ANCHOR = BLOCKS.register("weave_anchor",
            () -> new arcanum.underside.WeaveCellBlock(steadfast(0).lightLevel(s -> s.getValue(arcanum.underside.WeaveCellBlock.LIT) ? 14 : 8)));
    public static final DeferredBlock<arcanum.underside.WeaveCellBlock> WEAVE_NODE = BLOCKS.register("weave_node",
            () -> new arcanum.underside.WeaveCellBlock(steadfast(0).lightLevel(s -> s.getValue(arcanum.underside.WeaveCellBlock.LIT) ? 14 : 4)));
    public static final DeferredItem<BlockItem> WEAVE_ANCHOR_ITEM = ITEMS.registerSimpleBlockItem(WEAVE_ANCHOR);
    public static final DeferredItem<BlockItem> WEAVE_NODE_ITEM = ITEMS.registerSimpleBlockItem(WEAVE_NODE);
    public static final DeferredItem<Item> WORLD_THREAD = ITEMS.register("world_thread",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));
    public static final DeferredItem<arcanum.warp.CrownOfSilenceItem> CROWN_OF_SILENCE = ITEMS.register("crown_of_silence",
            () -> new arcanum.warp.CrownOfSilenceItem(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));

    // ---------- Мир, раздел 17: руды, растения, места силы ----------
    /** Звёздная руда (17.1): Y −64…−20, только в чанках с базой ауры от 200. */
    public static final DeferredBlock<Block> STAR_ORE = BLOCKS.register("star_ore",
            () -> new net.minecraft.world.level.block.DropExperienceBlock(net.minecraft.util.valueproviders.UniformInt.of(3, 7),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_DIAMOND_ORE).lightLevel(s -> 3)));
    /** Ртутный камень (17.1): Y −30…30, даёт Ртуть для трансмутации. */
    public static final DeferredBlock<Block> MERCURY_STONE = BLOCKS.register("mercury_stone",
            () -> new net.minecraft.world.level.block.DropExperienceBlock(net.minecraft.util.valueproviders.UniformInt.of(1, 3),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.REDSTONE_ORE).lightLevel(s -> 0)));
    public static final DeferredBlock<arcanum.world.WorldFinds.NightBloom> NIGHT_BLOOM = BLOCKS.register("night_bloom",
            () -> new arcanum.world.WorldFinds.NightBloom(BlockBehaviour.Properties.ofFullCopy(Blocks.DANDELION).randomTicks()
                    .lightLevel(s -> s.getValue(arcanum.world.WorldFinds.NightBloom.LIT) ? 9 : 0)));
    public static final DeferredBlock<arcanum.world.WorldFinds.CorpseFlower> CORPSE_FLOWER = BLOCKS.register("corpse_flower",
            () -> new arcanum.world.WorldFinds.CorpseFlower(BlockBehaviour.Properties.ofFullCopy(Blocks.WITHER_ROSE)));
    public static final DeferredBlock<arcanum.world.PlacesOfPower.NodeStoneBlock> NODE_STONE = BLOCKS.register("node_stone",
            () -> new arcanum.world.PlacesOfPower.NodeStoneBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CHISELED_STONE_BRICKS).lightLevel(s -> 6)));
    public static final DeferredItem<BlockItem> STAR_ORE_ITEM = ITEMS.registerSimpleBlockItem(STAR_ORE);
    public static final DeferredItem<BlockItem> MERCURY_STONE_ITEM = ITEMS.registerSimpleBlockItem(MERCURY_STONE);
    public static final DeferredItem<BlockItem> NIGHT_BLOOM_ITEM = ITEMS.registerSimpleBlockItem(NIGHT_BLOOM);
    public static final DeferredItem<BlockItem> CORPSE_FLOWER_ITEM = ITEMS.registerSimpleBlockItem(CORPSE_FLOWER);
    public static final DeferredItem<BlockItem> NODE_STONE_ITEM = ITEMS.registerSimpleBlockItem(NODE_STONE);
    public static final Supplier<BlockEntityType<arcanum.world.PlacesOfPower.NodeStoneBlockEntity>> NODE_STONE_BE = BLOCK_ENTITIES.register("node_stone",
            () -> BlockEntityType.Builder.of(arcanum.world.PlacesOfPower.NodeStoneBlockEntity::new, NODE_STONE.get()).build(null));
    public static final DeferredItem<Item> STAR_FRAGMENT = ITEMS.register("star_fragment",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<Item> QUICKSILVER = ITEMS.registerSimpleItem("quicksilver");
    public static final DeferredItem<arcanum.world.WorldFinds.LoreItem> JOURNAL_SCRAPS = ITEMS.register("journal_scraps",
            () -> new arcanum.world.WorldFinds.LoreItem(arcanum.world.WorldFinds.Lore.SCRAPS, new Item.Properties()));
    public static final DeferredItem<arcanum.world.WorldFinds.LoreItem> STAR_CHART = ITEMS.register("star_chart",
            () -> new arcanum.world.WorldFinds.LoreItem(arcanum.world.WorldFinds.Lore.STAR_CHART, new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<arcanum.world.WorldFinds.LoreItem> FORBIDDEN_SCROLL = ITEMS.register("forbidden_scroll",
            () -> new arcanum.world.WorldFinds.LoreItem(arcanum.world.WorldFinds.Lore.FORBIDDEN_SCROLL, new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final Supplier<net.minecraft.world.level.levelgen.structure.StructureType<arcanum.world.PlacesOfPower.MagicStructure>> MAGIC_STRUCTURE =
            STRUCTURE_TYPES.register("place_of_power", () -> () -> arcanum.world.PlacesOfPower.MagicStructure.CODEC);
    public static final Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> MAGIC_PIECE =
            STRUCTURE_PIECES.register("place_of_power",
                    () -> (net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType.ContextlessType) arcanum.world.PlacesOfPower.MagicPiece::new);

    /** Незыблемая кладка (18.3): не ломается, не взрывается, не двигается поршнями. */
    /** Витраж: бьётся как стекло (без добычи), светит и рисуется в полную яркость — будто за ним день. */
    private static BlockBehaviour.Properties choirGlass() {
        return BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.COLOR_PURPLE).strength(0.3f)
                .sound(net.minecraft.world.level.block.SoundType.GLASS).instrument(net.minecraft.world.level.block.state.properties.NoteBlockInstrument.HAT)
                .noLootTable().lightLevel(s -> 10).emissiveRendering((s, l, p) -> true);
    }

    private static BlockBehaviour.Properties steadfast(int light) {
        return BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_BRICKS).strength(-1f, 3600000f).noLootTable()
                .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK).lightLevel(s -> light);
    }

    /** Камень и мох Изнанки — земля её островов. */
    public static final DeferredBlock<Block> UNDERSIDE_STONE = BLOCKS.register("underside_stone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE)));
    public static final DeferredBlock<Block> UNDERSIDE_MOSS = BLOCKS.register("underside_moss",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.MOSS_BLOCK).lightLevel(s -> 2)));
    public static final DeferredItem<BlockItem> UNDERSIDE_STONE_ITEM = ITEMS.registerSimpleBlockItem(UNDERSIDE_STONE);
    public static final DeferredItem<BlockItem> UNDERSIDE_MOSS_ITEM = ITEMS.registerSimpleBlockItem(UNDERSIDE_MOSS);
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> THRESHOLD_GUARDIAN_EGG = ITEMS.register("threshold_guardian_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(THRESHOLD_GUARDIAN, 0x2A2A34, 0xB060E8, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> THRESHOLD_SENTINEL_EGG = ITEMS.register("threshold_sentinel_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(THRESHOLD_SENTINEL, 0x3A3A44, 0x7FE0FF, new Item.Properties()));

    /** Якорь перемещения — цель печати «Перенос». */
    public static final DeferredBlock<arcanum.staff.TravelAnchorBlock> TRAVEL_ANCHOR = BLOCKS.register("travel_anchor",
            () -> new arcanum.staff.TravelAnchorBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CRYING_OBSIDIAN).lightLevel(s -> 10)));
    public static final DeferredItem<BlockItem> TRAVEL_ANCHOR_ITEM = ITEMS.registerSimpleBlockItem(TRAVEL_ANCHOR);

    public static final Supplier<BlockEntityType<RunicWorkbenchBlockEntity>> RUNIC_WORKBENCH_BE = BLOCK_ENTITIES.register("runic_workbench",
            () -> BlockEntityType.Builder.of(RunicWorkbenchBlockEntity::new, RUNIC_WORKBENCH.get()).build(null));
    public static final Supplier<BlockEntityType<AuralStandBlockEntity>> AURAL_STAND_BE = BLOCK_ENTITIES.register("aural_stand",
            () -> BlockEntityType.Builder.of(AuralStandBlockEntity::new, AURAL_STAND.get()).build(null));

    public static final Supplier<EntityType<SparkProjectile>> SPARK = ENTITIES.register("spark",
            () -> EntityType.Builder.<SparkProjectile>of(SparkProjectile::new, MobCategory.MISC)
                    .sized(0.3f, 0.3f).clientTrackingRange(4).updateInterval(10).build(ArcanumMod.ID + ":spark"));
    public static final Supplier<EntityType<WispLight>> WISP = ENTITIES.register("wisp",
            () -> EntityType.Builder.<WispLight>of(WispLight::new, MobCategory.MISC)
                    .sized(0.4f, 0.4f).clientTrackingRange(8).updateInterval(100).fireImmune().build(ArcanumMod.ID + ":wisp"));

    public static final Supplier<MenuType<RunicWorkbenchMenu>> RUNIC_MENU = MENUS.register("runic_workbench",
            () -> IMenuTypeExtension.create(RunicWorkbenchMenu::new));

    // ---------- Скверна и очищение (веха 0.6) ----------
    public static final DeferredBlock<CorruptedBlocks.Grass> CORRUPTED_GRASS = BLOCKS.register("corrupted_grass_block",
            () -> new CorruptedBlocks.Grass(BlockBehaviour.Properties.ofFullCopy(Blocks.GRASS_BLOCK).randomTicks()));
    public static final DeferredBlock<CorruptedBlocks.Leaves> CORRUPTED_LEAVES = BLOCKS.register("corrupted_leaves",
            () -> new CorruptedBlocks.Leaves(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_LEAVES).randomTicks()));
    public static final DeferredBlock<CorruptedBlocks.Log> CORRUPTED_LOG = BLOCKS.register("corrupted_log",
            () -> new CorruptedBlocks.Log(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_LOG).randomTicks()));
    public static final DeferredBlock<CorruptedBlocks.PurityFlower> PURITY_FLOWER = BLOCKS.register("purity_flower",
            () -> new CorruptedBlocks.PurityFlower(BlockBehaviour.Properties.ofFullCopy(Blocks.DANDELION).randomTicks()));
    public static final DeferredItem<BlockItem> CORRUPTED_GRASS_ITEM = ITEMS.registerSimpleBlockItem(CORRUPTED_GRASS);
    public static final DeferredItem<BlockItem> CORRUPTED_LEAVES_ITEM = ITEMS.registerSimpleBlockItem(CORRUPTED_LEAVES);
    public static final DeferredItem<BlockItem> CORRUPTED_LOG_ITEM = ITEMS.registerSimpleBlockItem(CORRUPTED_LOG);
    public static final DeferredItem<BlockItem> PURITY_FLOWER_ITEM = ITEMS.registerSimpleBlockItem(PURITY_FLOWER);
    public static final DeferredItem<PurifyingSaltItem> PURIFYING_SALT = ITEMS.register("purifying_salt",
            () -> new PurifyingSaltItem(new Item.Properties()));

    // ---------- Мир: руды (веха 1.0, раздел 17.1) ----------
    /** Кластеры Шардита по первичным эссенциям: ключ — короткое имя эссенции ({@code ignis}). */
    public static final Map<String, DeferredBlock<SharditeBlock>> SHARDITE = new LinkedHashMap<>();
    public static final Map<String, DeferredItem<BlockItem>> SHARDITE_ITEMS = new LinkedHashMap<>();
    /** Осколки Шардита — основной ресурс тира 0–1 и катализатор кристаллов эссенций. */
    public static final Map<String, DeferredItem<Item>> SHARDS = new LinkedHashMap<>();

    static {
        for (String essence : SharditeMath.PRIMARY) {
            DeferredBlock<SharditeBlock> block = BLOCKS.register(essence + "_shardite",
                    () -> new SharditeBlock(essence, BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_CLUSTER)
                            .lightLevel(s -> 4)));
            SHARDITE.put(essence, block);
            SHARDITE_ITEMS.put(essence, ITEMS.registerSimpleBlockItem(block));
            SHARDS.put(essence, ITEMS.registerSimpleItem(essence + "_shard"));
        }
    }

    public static final Supplier<SharditeFeature> SHARDITE_FEATURE = FEATURES.register("shardite",
            () -> new SharditeFeature(NoneFeatureConfiguration.CODEC));

    public static final DeferredBlock<DropExperienceBlock> SALT_ORE = BLOCKS.register("salt_ore",
            () -> new DropExperienceBlock(UniformInt.of(0, 2), BlockBehaviour.Properties.ofFullCopy(Blocks.COAL_ORE)));
    public static final DeferredBlock<DropExperienceBlock> DEEPSLATE_SALT_ORE = BLOCKS.register("deepslate_salt_ore",
            () -> new DropExperienceBlock(UniformInt.of(0, 2), BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_COAL_ORE)));
    public static final DeferredItem<BlockItem> SALT_ORE_ITEM = ITEMS.registerSimpleBlockItem(SALT_ORE);
    public static final DeferredItem<BlockItem> DEEPSLATE_SALT_ORE_ITEM = ITEMS.registerSimpleBlockItem(DEEPSLATE_SALT_ORE);
    /** Соль из соляной руды — катализатор Очищающей соли (9.6). */
    public static final DeferredItem<Item> SALT = ITEMS.registerSimpleItem("salt");

    // ---------- Мир: Серебрянник (веха 1.0, раздел 17.2) ----------
    public static final DeferredRegister<PlacementModifierType<?>> PLACEMENT_MODIFIERS =
            DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, ArcanumMod.ID);
    public static final Supplier<PlacementModifierType<AuraBaseFilter>> AURA_BASE_FILTER =
            PLACEMENT_MODIFIERS.register("aura_base", () -> () -> AuraBaseFilter.CODEC);

    public static final DeferredBlock<SilverwoodLog> SILVERWOOD_LOG = BLOCKS.register("silverwood_log",
            () -> new SilverwoodLog(BlockBehaviour.Properties.ofFullCopy(Blocks.BIRCH_LOG).mapColor(MapColor.METAL)));
    public static final DeferredBlock<SilverwoodLog> SILVERWOOD_WOOD = BLOCKS.register("silverwood_wood",
            () -> new SilverwoodLog(BlockBehaviour.Properties.ofFullCopy(Blocks.BIRCH_WOOD).mapColor(MapColor.METAL)));
    public static final DeferredBlock<RotatedPillarBlock> STRIPPED_SILVERWOOD_LOG = BLOCKS.register("stripped_silverwood_log",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.STRIPPED_BIRCH_LOG)));
    public static final DeferredBlock<RotatedPillarBlock> STRIPPED_SILVERWOOD_WOOD = BLOCKS.register("stripped_silverwood_wood",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.STRIPPED_BIRCH_WOOD)));
    public static final DeferredBlock<Block> SILVERWOOD_PLANKS = BLOCKS.register("silverwood_planks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.BIRCH_PLANKS)));
    public static final DeferredBlock<LeavesBlock> SILVERWOOD_LEAVES = BLOCKS.register("silverwood_leaves",
            () -> new LeavesBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BIRCH_LEAVES)));
    public static final DeferredBlock<SaplingBlock> SILVERWOOD_SAPLING = BLOCKS.register("silverwood_sapling",
            () -> new SaplingBlock(Silverwood.GROWER, BlockBehaviour.Properties.ofFullCopy(Blocks.BIRCH_SAPLING)));
    public static final DeferredBlock<FlowerPotBlock> POTTED_SILVERWOOD_SAPLING = BLOCKS.register("potted_silverwood_sapling",
            () -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, SILVERWOOD_SAPLING,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.POTTED_BIRCH_SAPLING)));
    public static final DeferredItem<BlockItem> SILVERWOOD_LOG_ITEM = ITEMS.registerSimpleBlockItem(SILVERWOOD_LOG);
    public static final DeferredItem<BlockItem> SILVERWOOD_WOOD_ITEM = ITEMS.registerSimpleBlockItem(SILVERWOOD_WOOD);
    public static final DeferredItem<BlockItem> STRIPPED_SILVERWOOD_LOG_ITEM = ITEMS.registerSimpleBlockItem(STRIPPED_SILVERWOOD_LOG);
    public static final DeferredItem<BlockItem> STRIPPED_SILVERWOOD_WOOD_ITEM = ITEMS.registerSimpleBlockItem(STRIPPED_SILVERWOOD_WOOD);
    public static final DeferredItem<BlockItem> SILVERWOOD_PLANKS_ITEM = ITEMS.registerSimpleBlockItem(SILVERWOOD_PLANKS);
    public static final DeferredItem<BlockItem> SILVERWOOD_LEAVES_ITEM = ITEMS.registerSimpleBlockItem(SILVERWOOD_LEAVES);
    public static final DeferredItem<BlockItem> SILVERWOOD_SAPLING_ITEM = ITEMS.registerSimpleBlockItem(SILVERWOOD_SAPLING);

    // ---------- Изнанка: флора, камень, генерация (п. 4.99) ----------
    public static final DeferredBlock<RotatedPillarBlock> VEILWOOD_LOG = BLOCKS.register("veilwood_log",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CHERRY_LOG).mapColor(MapColor.COLOR_PURPLE)));
    public static final DeferredBlock<Block> VEILWOOD_PLANKS = BLOCKS.register("veilwood_planks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.CHERRY_PLANKS).mapColor(MapColor.COLOR_PURPLE)));
    public static final DeferredBlock<net.minecraft.world.level.block.StairBlock> VEILWOOD_STAIRS = BLOCKS.register("veilwood_stairs",
            () -> new net.minecraft.world.level.block.StairBlock(VEILWOOD_PLANKS.get().defaultBlockState(),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.CHERRY_STAIRS).mapColor(MapColor.COLOR_PURPLE)));
    public static final DeferredBlock<net.minecraft.world.level.block.SlabBlock> VEILWOOD_SLAB = BLOCKS.register("veilwood_slab",
            () -> new net.minecraft.world.level.block.SlabBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CHERRY_SLAB).mapColor(MapColor.COLOR_PURPLE)));
    public static final DeferredBlock<LeavesBlock> VEIL_LEAVES = BLOCKS.register("veil_leaves",
            () -> new LeavesBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CHERRY_LEAVES).mapColor(MapColor.COLOR_LIGHT_BLUE).lightLevel(s -> 6)));
    public static final DeferredBlock<arcanum.underside.flora.VeilwoodSaplingBlock> VEILWOOD_SAPLING = BLOCKS.register("veilwood_sapling",
            () -> new arcanum.underside.flora.VeilwoodSaplingBlock(arcanum.underside.flora.Veilwood.GROWER,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.CHERRY_SAPLING).lightLevel(s -> 4)));
    public static final DeferredBlock<FlowerPotBlock> POTTED_VEILWOOD_SAPLING = BLOCKS.register("potted_veilwood_sapling",
            () -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, VEILWOOD_SAPLING,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.POTTED_CHERRY_SAPLING).lightLevel(s -> 4)));
    public static final DeferredBlock<arcanum.underside.flora.VeilRootsBlock> VEIL_ROOTS = BLOCKS.register("veil_roots",
            () -> new arcanum.underside.flora.VeilRootsBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .noCollission().instabreak().sound(net.minecraft.world.level.block.SoundType.HANGING_ROOTS)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)
                    .lightLevel(s -> s.getValue(arcanum.underside.flora.VeilRootsBlock.TIP) ? 7 : 2)));
    public static final DeferredBlock<arcanum.underside.flora.UndersidePlantBlock> GLIMMER_GRASS = BLOCKS.register("glimmer_grass",
            () -> new arcanum.underside.flora.UndersidePlantBlock(arcanum.underside.flora.UndersideTags.SOIL, 14, "none",
                    BlockBehaviour.Properties.ofFullCopy(Blocks.SHORT_GRASS).mapColor(MapColor.COLOR_CYAN).lightLevel(s -> 3)));
    public static final DeferredBlock<arcanum.underside.flora.UndersidePlantBlock> GLOWCAP = BLOCKS.register("glowcap",
            () -> new arcanum.underside.flora.UndersidePlantBlock(arcanum.underside.flora.UndersideTags.SOIL, 12, "spores",
                    plant(MapColor.COLOR_CYAN, net.minecraft.world.level.block.SoundType.FUNGUS, 9)));
    public static final DeferredBlock<FlowerPotBlock> POTTED_GLOWCAP = BLOCKS.register("potted_glowcap",
            () -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, GLOWCAP,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.POTTED_RED_MUSHROOM).lightLevel(s -> 9)));
    public static final DeferredBlock<arcanum.underside.flora.UndersidePlantBlock> ASH_THISTLE = BLOCKS.register("ash_thistle",
            () -> new arcanum.underside.flora.UndersidePlantBlock(arcanum.underside.flora.UndersideTags.ASH_SOIL, 14, "ash",
                    plant(MapColor.COLOR_GRAY, net.minecraft.world.level.block.SoundType.ROOTS, 4)));
    public static final DeferredBlock<arcanum.underside.flora.UndersidePlantBlock> JELLY_BULB = BLOCKS.register("jelly_bulb",
            () -> new arcanum.underside.flora.UndersidePlantBlock(arcanum.underside.flora.UndersideTags.MIRE_SOIL, 9, "bubbles",
                    plant(MapColor.COLOR_LIGHT_GREEN, net.minecraft.world.level.block.SoundType.SLIME_BLOCK, 10)));
    public static final DeferredBlock<Block> POLISHED_UNDERSIDE_STONE = BLOCKS.register("polished_underside_stone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE_BRICKS)));
    public static final DeferredBlock<Block> UNDERSIDE_STONE_BRICKS = BLOCKS.register("underside_stone_bricks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE_BRICKS)));
    public static final DeferredBlock<net.minecraft.world.level.block.StairBlock> UNDERSIDE_STONE_BRICK_STAIRS = BLOCKS.register("underside_stone_brick_stairs",
            () -> new net.minecraft.world.level.block.StairBlock(UNDERSIDE_STONE_BRICKS.get().defaultBlockState(),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE_BRICK_STAIRS)));
    public static final DeferredBlock<net.minecraft.world.level.block.SlabBlock> UNDERSIDE_STONE_BRICK_SLAB = BLOCKS.register("underside_stone_brick_slab",
            () -> new net.minecraft.world.level.block.SlabBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE_BRICK_SLAB)));
    public static final DeferredBlock<net.minecraft.world.level.block.WallBlock> UNDERSIDE_STONE_BRICK_WALL = BLOCKS.register("underside_stone_brick_wall",
            () -> new net.minecraft.world.level.block.WallBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE_BRICK_WALL)));
    public static final DeferredBlock<Block> CHISELED_UNDERSIDE_STONE = BLOCKS.register("chiseled_underside_stone",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE_BRICKS).lightLevel(s -> 5)));
    public static final DeferredItem<BlockItem> VEILWOOD_LOG_ITEM = ITEMS.registerSimpleBlockItem(VEILWOOD_LOG);
    public static final DeferredItem<BlockItem> VEILWOOD_PLANKS_ITEM = ITEMS.registerSimpleBlockItem(VEILWOOD_PLANKS);
    public static final DeferredItem<BlockItem> VEILWOOD_STAIRS_ITEM = ITEMS.registerSimpleBlockItem(VEILWOOD_STAIRS);
    public static final DeferredItem<BlockItem> VEILWOOD_SLAB_ITEM = ITEMS.registerSimpleBlockItem(VEILWOOD_SLAB);
    public static final DeferredItem<BlockItem> VEIL_LEAVES_ITEM = ITEMS.registerSimpleBlockItem(VEIL_LEAVES);
    public static final DeferredItem<BlockItem> VEILWOOD_SAPLING_ITEM = ITEMS.registerSimpleBlockItem(VEILWOOD_SAPLING);
    public static final DeferredItem<BlockItem> VEIL_ROOTS_ITEM = ITEMS.registerSimpleBlockItem(VEIL_ROOTS);
    public static final DeferredItem<BlockItem> GLIMMER_GRASS_ITEM = ITEMS.registerSimpleBlockItem(GLIMMER_GRASS);
    public static final DeferredItem<BlockItem> GLOWCAP_ITEM = ITEMS.registerSimpleBlockItem(GLOWCAP);
    public static final DeferredItem<BlockItem> ASH_THISTLE_ITEM = ITEMS.registerSimpleBlockItem(ASH_THISTLE);
    public static final DeferredItem<BlockItem> JELLY_BULB_ITEM = ITEMS.registerSimpleBlockItem(JELLY_BULB);
    public static final DeferredItem<BlockItem> POLISHED_UNDERSIDE_STONE_ITEM = ITEMS.registerSimpleBlockItem(POLISHED_UNDERSIDE_STONE);
    public static final DeferredItem<BlockItem> UNDERSIDE_STONE_BRICKS_ITEM = ITEMS.registerSimpleBlockItem(UNDERSIDE_STONE_BRICKS);
    public static final DeferredItem<BlockItem> UNDERSIDE_STONE_BRICK_STAIRS_ITEM = ITEMS.registerSimpleBlockItem(UNDERSIDE_STONE_BRICK_STAIRS);
    public static final DeferredItem<BlockItem> UNDERSIDE_STONE_BRICK_SLAB_ITEM = ITEMS.registerSimpleBlockItem(UNDERSIDE_STONE_BRICK_SLAB);
    public static final DeferredItem<BlockItem> UNDERSIDE_STONE_BRICK_WALL_ITEM = ITEMS.registerSimpleBlockItem(UNDERSIDE_STONE_BRICK_WALL);
    public static final DeferredItem<BlockItem> CHISELED_UNDERSIDE_STONE_ITEM = ITEMS.registerSimpleBlockItem(CHISELED_UNDERSIDE_STONE);
    public static final Supplier<arcanum.underside.gen.FloatingIsletFeature> FLOATING_ISLET = FEATURES.register("floating_islet",
            () -> new arcanum.underside.gen.FloatingIsletFeature(arcanum.underside.gen.FloatingIsletFeature.Config.CODEC));
    public static final Supplier<arcanum.underside.gen.CrystalSpireFeature> UNDERSIDE_SPIRE = FEATURES.register("underside_spire",
            () -> new arcanum.underside.gen.CrystalSpireFeature(arcanum.underside.gen.CrystalSpireFeature.Config.CODEC));
    public static final Supplier<PlacementModifierType<arcanum.underside.gen.UndersideClearFilter>> UNDERSIDE_CLEAR =
            PLACEMENT_MODIFIERS.register("underside_clear", () -> () -> arcanum.underside.gen.UndersideClearFilter.CODEC);
    /** Декор Изнанки — не в постройках (п. 4.100). */
    public static final Supplier<PlacementModifierType<arcanum.underside.gen.OutsideBuildsFilter>> OUTSIDE_BUILDS =
            PLACEMENT_MODIFIERS.register("outside_builds", () -> () -> arcanum.underside.gen.OutsideBuildsFilter.CODEC);

    // ---------- Медовый лес обычного мира (п. 4.102) ----------
    public static final DeferredRegister<net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType<?>> TREE_DECORATORS =
            DeferredRegister.create(Registries.TREE_DECORATOR_TYPE, ArcanumMod.ID);
    public static final Supplier<net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType<arcanum.world.honey.AmberDecorator>> AMBER_DECORATOR =
            TREE_DECORATORS.register("amber", () -> new net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType<>(arcanum.world.honey.AmberDecorator.CODEC));
    public static final Supplier<arcanum.world.honey.HoneyPuddleFeature> HONEY_PUDDLE = FEATURES.register("honey_puddle",
            () -> new arcanum.world.honey.HoneyPuddleFeature(net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration.CODEC));
    public static final DeferredBlock<RotatedPillarBlock> HONEYWOOD_LOG = BLOCKS.register("honeywood_log",
            () -> new RotatedPillarBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_LOG).mapColor(MapColor.COLOR_ORANGE)));
    public static final DeferredBlock<Block> HONEYWOOD_PLANKS = BLOCKS.register("honeywood_planks",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_PLANKS).mapColor(MapColor.COLOR_YELLOW)));
    public static final DeferredBlock<net.minecraft.world.level.block.StairBlock> HONEYWOOD_STAIRS = BLOCKS.register("honeywood_stairs",
            () -> new net.minecraft.world.level.block.StairBlock(HONEYWOOD_PLANKS.get().defaultBlockState(),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_STAIRS).mapColor(MapColor.COLOR_YELLOW)));
    public static final DeferredBlock<net.minecraft.world.level.block.SlabBlock> HONEYWOOD_SLAB = BLOCKS.register("honeywood_slab",
            () -> new net.minecraft.world.level.block.SlabBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_SLAB).mapColor(MapColor.COLOR_YELLOW)));
    public static final DeferredBlock<arcanum.world.honey.HoneyLeavesBlock> HONEY_LEAVES = BLOCKS.register("honey_leaves",
            () -> new arcanum.world.honey.HoneyLeavesBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_LEAVES).mapColor(MapColor.GOLD)));
    public static final DeferredBlock<net.minecraft.world.level.block.SaplingBlock> HONEYWOOD_SAPLING = BLOCKS.register("honeywood_sapling",
            () -> new net.minecraft.world.level.block.SaplingBlock(arcanum.world.honey.HoneyForest.GROWER, BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_SAPLING)));
    public static final DeferredBlock<FlowerPotBlock> POTTED_HONEYWOOD_SAPLING = BLOCKS.register("potted_honeywood_sapling",
            () -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, HONEYWOOD_SAPLING, BlockBehaviour.Properties.ofFullCopy(Blocks.POTTED_OAK_SAPLING)));
    public static final DeferredBlock<net.minecraft.world.level.block.AmethystClusterBlock> AMBER_CLUSTER = BLOCKS.register("amber_cluster",
            () -> new net.minecraft.world.level.block.AmethystClusterBlock(6, 4, BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE)
                    .noOcclusion().strength(0.8f).sound(net.minecraft.world.level.block.SoundType.HONEY_BLOCK).lightLevel(s -> 6)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredBlock<Block> AMBER_BLOCK = BLOCKS.register("amber_block",
            () -> new net.minecraft.world.level.block.HalfTransparentBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE)
                    .strength(1.2f).sound(net.minecraft.world.level.block.SoundType.GLASS).lightLevel(s -> 9).noOcclusion()
                    .isViewBlocking((s, l, p) -> false)));
    public static final DeferredBlock<arcanum.world.honey.HoneyBellBlock> HONEY_BELL = BLOCKS.register("honey_bell",
            () -> new arcanum.world.honey.HoneyBellBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.DANDELION).mapColor(MapColor.GOLD).lightLevel(s -> 6)));
    public static final DeferredBlock<FlowerPotBlock> POTTED_HONEY_BELL = BLOCKS.register("potted_honey_bell",
            () -> new FlowerPotBlock(() -> (FlowerPotBlock) Blocks.FLOWER_POT, HONEY_BELL, BlockBehaviour.Properties.ofFullCopy(Blocks.POTTED_DANDELION).lightLevel(s -> 6)));
    public static final DeferredItem<BlockItem> HONEYWOOD_LOG_ITEM = ITEMS.registerSimpleBlockItem(HONEYWOOD_LOG);
    public static final DeferredItem<BlockItem> HONEYWOOD_PLANKS_ITEM = ITEMS.registerSimpleBlockItem(HONEYWOOD_PLANKS);
    public static final DeferredItem<BlockItem> HONEYWOOD_STAIRS_ITEM = ITEMS.registerSimpleBlockItem(HONEYWOOD_STAIRS);
    public static final DeferredItem<BlockItem> HONEYWOOD_SLAB_ITEM = ITEMS.registerSimpleBlockItem(HONEYWOOD_SLAB);
    public static final DeferredItem<BlockItem> HONEY_LEAVES_ITEM = ITEMS.registerSimpleBlockItem(HONEY_LEAVES);
    public static final DeferredItem<BlockItem> HONEYWOOD_SAPLING_ITEM = ITEMS.registerSimpleBlockItem(HONEYWOOD_SAPLING);
    public static final DeferredItem<BlockItem> AMBER_CLUSTER_ITEM = ITEMS.registerSimpleBlockItem(AMBER_CLUSTER);
    public static final DeferredItem<BlockItem> AMBER_BLOCK_ITEM = ITEMS.registerSimpleBlockItem(AMBER_BLOCK);

    // ---------- Руды и материалы (п. 4.108) ----------
    public static final DeferredBlock<arcanum.world.ores.GlowingOreBlock> LUMINITE_ORE = BLOCKS.register("luminite_ore",
            () -> new arcanum.world.ores.GlowingOreBlock(net.minecraft.util.valueproviders.UniformInt.of(2, 5),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE).strength(3.2f, 9f).lightLevel(s -> 7).mapColor(MapColor.COLOR_CYAN),
                    () -> Fx.mote(0x7FFFD8, 0.8f), arcanum.world.ores.GlowingOreBlock.Mode.ALWAYS, 5));
    public static final DeferredBlock<Block> PRISMATITE_ORE = BLOCKS.register("prismatite_ore",
            () -> new net.minecraft.world.level.block.DropExperienceBlock(net.minecraft.util.valueproviders.UniformInt.of(3, 6),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE).strength(3.4f, 9f).lightLevel(s -> 3)));
    public static final DeferredBlock<Block> ASH_IRON_ORE = BLOCKS.register("ash_iron_ore",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE).strength(3.6f, 9f).mapColor(MapColor.COLOR_GRAY)));
    public static final DeferredBlock<arcanum.world.ores.GlowingOreBlock> STORM_QUARTZ_ORE = BLOCKS.register("storm_quartz_ore",
            () -> new arcanum.world.ores.GlowingOreBlock(net.minecraft.util.valueproviders.UniformInt.of(2, 5),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_ORE).strength(3.2f, 3f),
                    () -> Fx.spark(0xBFE4FF, 1f), arcanum.world.ores.GlowingOreBlock.Mode.STORM, 2));
    public static final DeferredBlock<arcanum.world.ores.BlightglassClusterBlock> BLIGHTGLASS_CLUSTER = BLOCKS.register("blightglass_cluster",
            () -> new arcanum.world.ores.BlightglassClusterBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_CLUSTER)
                    .mapColor(MapColor.COLOR_PURPLE).lightLevel(s -> 4)));
    public static final DeferredBlock<arcanum.world.ores.GlowingOreBlock> LUMINITE_BLOCK = BLOCKS.register("luminite_block",
            () -> new arcanum.world.ores.GlowingOreBlock(net.minecraft.util.valueproviders.ConstantInt.ZERO,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_BLOCK).mapColor(MapColor.COLOR_CYAN).lightLevel(s -> 15),
                    () -> Fx.mote(0x7FFFD8, 0.8f), arcanum.world.ores.GlowingOreBlock.Mode.ALWAYS, 4));
    public static final DeferredBlock<Block> PRISMATITE_BLOCK = BLOCKS.register("prismatite_block",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_BLOCK).mapColor(MapColor.COLOR_PINK).lightLevel(s -> 6)));
    public static final DeferredBlock<Block> ASH_IRON_BLOCK = BLOCKS.register("ash_iron_block",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).mapColor(MapColor.COLOR_GRAY)));
    public static final DeferredBlock<arcanum.world.ores.GlowingOreBlock> STORM_QUARTZ_BLOCK = BLOCKS.register("storm_quartz_block",
            () -> new arcanum.world.ores.GlowingOreBlock(net.minecraft.util.valueproviders.ConstantInt.ZERO,
                    BlockBehaviour.Properties.ofFullCopy(Blocks.QUARTZ_BLOCK).mapColor(MapColor.COLOR_LIGHT_BLUE),
                    () -> Fx.spark(0xBFE4FF, 1f), arcanum.world.ores.GlowingOreBlock.Mode.STORM, 2));
    public static final DeferredBlock<Block> BLIGHTGLASS_BLOCK = BLOCKS.register("blightglass_block",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_BLOCK).mapColor(MapColor.COLOR_PURPLE).lightLevel(s -> 4)));
    public static final DeferredItem<BlockItem> LUMINITE_ORE_ITEM = ITEMS.registerSimpleBlockItem(LUMINITE_ORE);
    public static final DeferredItem<BlockItem> PRISMATITE_ORE_ITEM = ITEMS.registerSimpleBlockItem(PRISMATITE_ORE);
    public static final DeferredItem<BlockItem> ASH_IRON_ORE_ITEM = ITEMS.registerSimpleBlockItem(ASH_IRON_ORE);
    public static final DeferredItem<BlockItem> STORM_QUARTZ_ORE_ITEM = ITEMS.registerSimpleBlockItem(STORM_QUARTZ_ORE);
    public static final DeferredItem<BlockItem> BLIGHTGLASS_CLUSTER_ITEM = ITEMS.registerSimpleBlockItem(BLIGHTGLASS_CLUSTER);
    public static final DeferredItem<BlockItem> LUMINITE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem(LUMINITE_BLOCK);
    public static final DeferredItem<BlockItem> PRISMATITE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem(PRISMATITE_BLOCK);
    public static final DeferredItem<BlockItem> ASH_IRON_BLOCK_ITEM = ITEMS.registerSimpleBlockItem(ASH_IRON_BLOCK);
    public static final DeferredItem<BlockItem> STORM_QUARTZ_BLOCK_ITEM = ITEMS.registerSimpleBlockItem(STORM_QUARTZ_BLOCK);
    public static final DeferredItem<BlockItem> BLIGHTGLASS_BLOCK_ITEM = ITEMS.registerSimpleBlockItem(BLIGHTGLASS_BLOCK);
    public static final DeferredItem<Item> LUMINITE = ITEMS.registerSimpleItem("luminite");
    public static final DeferredItem<Item> PRISMATITE = ITEMS.register("prismatite",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<Item> RAW_ASH_IRON = ITEMS.registerSimpleItem("raw_ash_iron");
    public static final DeferredItem<Item> ASH_IRON_INGOT = ITEMS.registerSimpleItem("ash_iron_ingot");
    public static final DeferredItem<Item> STORM_QUARTZ = ITEMS.registerSimpleItem("storm_quartz");
    public static final DeferredItem<Item> BLIGHTGLASS_SHARD = ITEMS.registerSimpleItem("blightglass_shard");
    public static final DeferredItem<Item> AMBER = ITEMS.registerSimpleItem("amber");
    public static final DeferredItem<BlockItem> HONEY_BELL_ITEM = ITEMS.registerSimpleBlockItem(HONEY_BELL);

    /** Свойства мелкого растения Изнанки: без столкновений, ломается рукой, смещено по клетке, светится. */
    private static BlockBehaviour.Properties plant(MapColor color, net.minecraft.world.level.block.SoundType sound, int light) {
        return BlockBehaviour.Properties.of().mapColor(color).noCollission().instabreak().sound(sound)
                .offsetType(BlockBehaviour.OffsetType.XZ).pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)
                .lightLevel(s -> light);
    }
    // ---------- Дистилляция и банки (веха 1.0, раздел 12) ----------
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<JarData>> JAR_DATA =
            COMPONENTS.register("jar", () -> DataComponentType.<JarData>builder()
                    .persistent(JarData.CODEC).networkSynchronized(JarData.STREAM_CODEC).build());
    public static final DeferredBlock<EssenceJarBlock> ESSENCE_JAR = BLOCKS.register("essence_jar",
            () -> new EssenceJarBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.GLASS).strength(0.5f)));
    public static final DeferredBlock<DistillerBlock> DISTILLER = BLOCKS.register("distiller",
            () -> new DistillerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion()));
    public static final DeferredBlock<FilterColumnBlock> FILTER_COLUMN = BLOCKS.register("filter_column",
            () -> new FilterColumnBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion()));
    public static final DeferredItem<EssenceJarItem> ESSENCE_JAR_ITEM = ITEMS.register("essence_jar",
            () -> new EssenceJarItem(ESSENCE_JAR.get(), new Item.Properties().stacksTo(16)));
    public static final DeferredItem<BlockItem> DISTILLER_ITEM = ITEMS.registerSimpleBlockItem(DISTILLER);
    public static final DeferredItem<BlockItem> FILTER_COLUMN_ITEM = ITEMS.registerSimpleBlockItem(FILTER_COLUMN);
    /** Шлак Скверны — вычищается из фильтр-колонны; в тигле даёт эссенцию Скверны. */
    public static final DeferredItem<Item> CORRUPTION_SLAG = ITEMS.registerSimpleItem("corruption_slag");
    public static final Supplier<BlockEntityType<EssenceJarBlockEntity>> ESSENCE_JAR_BE = BLOCK_ENTITIES.register("essence_jar",
            () -> BlockEntityType.Builder.of(EssenceJarBlockEntity::new, ESSENCE_JAR.get()).build(null));
    public static final Supplier<BlockEntityType<DistillerBlockEntity>> DISTILLER_BE = BLOCK_ENTITIES.register("distiller",
            () -> BlockEntityType.Builder.of(DistillerBlockEntity::new, DISTILLER.get()).build(null));
    public static final Supplier<BlockEntityType<FilterColumnBlockEntity>> FILTER_COLUMN_BE = BLOCK_ENTITIES.register("filter_column",
            () -> BlockEntityType.Builder.of(FilterColumnBlockEntity::new, FILTER_COLUMN.get()).build(null));

    // Яйца призыва порченых мобов (для творческого режима и проверки)
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> CORRUPTED_BEAST_EGG = ITEMS.register("corrupted_beast_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(CORRUPTED_BEAST, 0x4A2A5A, 0x9A3BC0, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> WHISPERER_EGG = ITEMS.register("whisperer_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(WHISPERER, 0x1A1A24, 0xE8E8FF, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> CREEPING_SLIME_EGG = ITEMS.register("creeping_slime_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(CREEPING_SLIME, 0x6A2A8A, 0xC060F0, new Item.Properties()));

    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> TUMOR_EGG = ITEMS.register("tumor_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(TUMOR, 0x5A1A4A, 0xD04080, new Item.Properties()));
    // существа мира (п. 4.75)
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> ETHER_MOTH_EGG = ITEMS.register("ether_moth_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(ETHER_MOTH, 0x8C7658, 0xFFE290, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> SHARDBACK_EGG = ITEMS.register("shardback_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(SHARDBACK, 0x443E38, 0x8ABA4A, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> STORM_WISP_EGG = ITEMS.register("storm_wisp_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(STORM_WISP, 0x2A3042, 0x9AD8FF, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> GROVE_KEEPER_EGG = ITEMS.register("grove_keeper_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(GROVE_KEEPER, 0x7E8490, 0x6E9C94, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> VOID_RAY_EGG = ITEMS.register("void_ray_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(VOID_RAY, 0x24183A, 0xC8A8FF, new Item.Properties()));
    // обитатели Изнанки (п. 4.101)
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MOSSBACK_EGG = ITEMS.register("mossback_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(MOSSBACK, 0x5A4A36, 0x7ACB5A, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> VEIL_STALKER_EGG = ITEMS.register("veil_stalker_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(VEIL_STALKER, 0x1A2438, 0x9AD8FF, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> PRISM_JELLY_EGG = ITEMS.register("prism_jelly_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(PRISM_JELLY, 0x6A3AA8, 0xF0D8FF, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> ASH_REVENANT_EGG = ITEMS.register("ash_revenant_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(ASH_REVENANT, 0x2A2628, 0x5AE0FF, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MIRE_LURKER_EGG = ITEMS.register("mire_lurker_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(MIRE_LURKER, 0x2E5A3A, 0xB8F070, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> WANDERING_ARCANIST_EGG = ITEMS.register("wandering_arcanist_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(WANDERING_ARCANIST, 0x2B3A78, 0xD9B45A, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> LIVING_TOME_EGG = ITEMS.register("living_tome_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(LIVING_TOME, 0x7A3B2E, 0xF0E2B8, new Item.Properties()));
    /** Живая страница (п. 4.123): всё, что остаётся от ожившей книги, — ещё шевелится. */
    public static final DeferredItem<Item> LIVING_PAGE = ITEMS.registerSimpleItem("living_page");
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> HONEY_BRUIN_EGG = ITEMS.register("honey_bruin_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(HONEY_BRUIN, 0xC88A2E, 0xF2C14E, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> SUN_SCARAB_EGG = ITEMS.register("sun_scarab_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(SUN_SCARAB, 0x2E6A3A, 0xFFD050, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> FROST_STAG_EGG = ITEMS.register("frost_stag_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(FROST_STAG, 0xA8C4D8, 0xE8F8FF, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MIST_HERON_EGG = ITEMS.register("mist_heron_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(MIST_HERON, 0x8A9AA8, 0xE0E8F0, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MOON_LYNX_EGG = ITEMS.register("moon_lynx_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(MOON_LYNX, 0x5A6478, 0xCFE0FF, new Item.Properties()));
    /** Вуалевый шёлк (п. 4.101): нить Вуалевого ловчего — годится как нитка (тег c:strings). */
    public static final DeferredItem<Item> VEIL_SILK = ITEMS.registerSimpleItem("veil_silk");

    /** Безмолвная пыль (7.3): откалывается от Безмолвного узла; ресурс анти-магических вещей. */
    public static final DeferredItem<Item> SILENT_DUST = ITEMS.registerSimpleItem("silent_dust");
    /** Ядро узла (7.3, тир 3): из обычного или яркого узла, разрушенного Безмолвным оружием. */
    public static final DeferredItem<Item> NODE_CORE = ITEMS.register("node_core",
            () -> new Item(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));

    /** Наложенные алтарём свойства (11.5): «Эфирная заточка» и др. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<arcanum.infusion.InfusionData>> INFUSIONS =
            COMPONENTS.register("infusions", () -> DataComponentType.<arcanum.infusion.InfusionData>builder()
                    .persistent(arcanum.infusion.InfusionData.CODEC).networkSynchronized(arcanum.infusion.InfusionData.STREAM_CODEC).build());

    // ---------- Плетение (веха 0.5, раздел 6) ----------
    public static final DeferredBlock<arcanum.weave.ResearchTableBlock> RESEARCH_TABLE = BLOCKS.register("research_table",
            () -> new arcanum.weave.ResearchTableBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_PLANKS).noOcclusion()));
    public static final DeferredItem<BlockItem> RESEARCH_TABLE_ITEM = ITEMS.registerSimpleBlockItem(RESEARCH_TABLE);
    public static final Supplier<BlockEntityType<arcanum.weave.ResearchTableBlockEntity>> RESEARCH_TABLE_BE = BLOCK_ENTITIES.register("research_table",
            () -> BlockEntityType.Builder.of(arcanum.weave.ResearchTableBlockEntity::new, RESEARCH_TABLE.get()).build(null));
    /** Пергамент — 1 на попытку Плетения (6.3). */
    public static final DeferredItem<Item> PARCHMENT = ITEMS.registerSimpleItem("parchment");
    /** Перо с чернилами — прочность 100, 1 за каждую выложенную клетку (6.3). */
    public static final DeferredItem<Item> QUILL = ITEMS.register("quill", () -> new Item(new Item.Properties().durability(100)));

    // ---------- Трубки, насос и сифон (веха 1.0, раздел 12.2–12.3) ----------
    public static final DeferredBlock<TubeBlock> TUBE = BLOCKS.register("essence_tube",
            () -> new TubeBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).strength(1f).noOcclusion()));
    public static final DeferredBlock<ValveBlock> VALVE = BLOCKS.register("essence_valve",
            () -> new ValveBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).strength(1f).noOcclusion()));
    public static final DeferredBlock<FilterTubeBlock> FILTER_TUBE = BLOCKS.register("filter_tube",
            () -> new FilterTubeBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).strength(1f).noOcclusion()));
    public static final DeferredBlock<PumpBlock> PUMP = BLOCKS.register("suction_pump",
            () -> new PumpBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK)));
    public static final DeferredBlock<SiphonBlock> SIPHON = BLOCKS.register("siphon",
            () -> new SiphonBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion()));
    public static final DeferredItem<BlockItem> TUBE_ITEM = ITEMS.registerSimpleBlockItem(TUBE);
    public static final DeferredItem<BlockItem> VALVE_ITEM = ITEMS.registerSimpleBlockItem(VALVE);
    public static final DeferredItem<BlockItem> FILTER_TUBE_ITEM = ITEMS.registerSimpleBlockItem(FILTER_TUBE);
    public static final DeferredItem<BlockItem> PUMP_ITEM = ITEMS.registerSimpleBlockItem(PUMP);
    public static final DeferredItem<BlockItem> SIPHON_ITEM = ITEMS.registerSimpleBlockItem(SIPHON);
    public static final Supplier<BlockEntityType<TubeBlockEntity>> TUBE_BE = BLOCK_ENTITIES.register("essence_tube",
            () -> BlockEntityType.Builder.of(TubeBlockEntity::new, TUBE.get(), VALVE.get(), FILTER_TUBE.get()).build(null));
    public static final Supplier<BlockEntityType<PumpBlockEntity>> PUMP_BE = BLOCK_ENTITIES.register("suction_pump",
            () -> BlockEntityType.Builder.of(PumpBlockEntity::new, PUMP.get()).build(null));
    public static final Supplier<BlockEntityType<SiphonBlockEntity>> SIPHON_BE = BLOCK_ENTITIES.register("siphon",
            () -> BlockEntityType.Builder.of(SiphonBlockEntity::new, SIPHON.get()).build(null));

    // ---------- Ритуальный алтарь и Звёздное серебро (веха 1.0, разделы 11 и 8.1) ----------
    public static final DeferredBlock<RitualMatrixBlock> RITUAL_MATRIX = BLOCKS.register("ritual_matrix",
            () -> new RitualMatrixBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.AMETHYST_BLOCK).noOcclusion().lightLevel(s -> 9)));
    public static final DeferredBlock<PedestalBlock> PEDESTAL = BLOCKS.register("altar_pedestal",
            () -> new PedestalBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.STONE_BRICKS).noOcclusion()));
    public static final DeferredItem<BlockItem> RITUAL_MATRIX_ITEM = ITEMS.registerSimpleBlockItem(RITUAL_MATRIX);
    public static final DeferredItem<BlockItem> PEDESTAL_ITEM = ITEMS.registerSimpleBlockItem(PEDESTAL);
    public static final Supplier<BlockEntityType<RitualMatrixBlockEntity>> RITUAL_MATRIX_BE = BLOCK_ENTITIES.register("ritual_matrix",
            () -> BlockEntityType.Builder.of(RitualMatrixBlockEntity::new, RITUAL_MATRIX.get()).build(null));
    public static final Supplier<BlockEntityType<PedestalBlockEntity>> PEDESTAL_BE = BLOCK_ENTITIES.register("altar_pedestal",
            () -> BlockEntityType.Builder.of(PedestalBlockEntity::new, PEDESTAL.get()).build(null));
    public static final Supplier<RecipeType<AltarRecipe>> ALTAR_TYPE = RECIPE_TYPES.register("altar",
            () -> RecipeType.simple(ArcanumMod.rl("altar")));
    public static final Supplier<RecipeSerializer<AltarRecipe>> ALTAR_SERIALIZER = RECIPE_SERIALIZERS.register("altar",
            AltarRecipe.Serializer::new);
    /** Звёздное серебро (9.6, 17.1): материал тира 2 — варится в тигле из железа с Магией, Металлом и Светом. */
    public static final DeferredItem<Item> STARSILVER_INGOT = ITEMS.registerSimpleItem("starsilver_ingot");
    public static final DeferredItem<StaffPartItem> STARSILVER_SHAFT = ITEMS.register("starsilver_shaft",
            () -> new StaffPartItem("tooltip.arcanum.starsilver_shaft", new Item.Properties()));
    public static final DeferredItem<StaffPartItem> STARSILVER_CAP = ITEMS.register("starsilver_cap",
            () -> new StaffPartItem("tooltip.arcanum.starsilver_cap", new Item.Properties()));

    // ---------- Эфирная сталь (веха 2.0, тир 3: разделы 8.1, 16.2, 20.1–20.2) ----------
    public static final DeferredRegister<net.minecraft.world.item.ArmorMaterial> ARMOR_MATERIALS =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, ArcanumMod.ID);
    /** Слиток варится в тигле из Звёздного серебра (8.1–20.1 не говорят как — п. 4.22 плана). */
    public static final DeferredItem<Item> ETHER_STEEL_INGOT = ITEMS.register("ether_steel_ingot",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<StaffPartItem> ETHER_STEEL_SHAFT = ITEMS.register("ether_steel_shaft",
            () -> new StaffPartItem("tooltip.arcanum.ether_steel_shaft", new Item.Properties()));
    public static final DeferredItem<StaffPartItem> ETHER_STEEL_CAP = ITEMS.register("ether_steel_cap",
            () -> new StaffPartItem("tooltip.arcanum.ether_steel_cap", new Item.Properties()));
    // ---------- Фокус-кузня и Эфирная батарея (тир 3, разделы 8.2–8.3) ----------
    /** Модификаторы печати (id SigilMod). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<java.util.List<String>>> SIGIL_MODS =
            COMPONENTS.register("sigil_mods", () -> DataComponentType.<java.util.List<String>>builder()
                    .persistent(com.mojang.serialization.Codec.STRING.listOf())
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8.apply(net.minecraft.network.codec.ByteBufCodecs.list())).build());
    // ---------- фамильяры (п. 4.121) ----------
    /** Свет, который несёт приручённый мотылёк: невидимый, заменяемый, гаснет сам. */
    public static final DeferredBlock<arcanum.familiar.MothLightBlock> MOTH_LIGHT = BLOCKS.register("moth_light",
            () -> new arcanum.familiar.MothLightBlock(BlockBehaviour.Properties.of().replaceable().noCollission().noOcclusion().noLootTable()
                    .instabreak().sound(net.minecraft.world.level.block.SoundType.EMPTY).pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY).lightLevel(s -> 13)));
    /** Кто внутри кулона: род, уровень, потускнел ли, само существо. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<net.minecraft.nbt.CompoundTag>> BOND_CHARM_DATA =
            COMPONENTS.register("bond_charm", () -> DataComponentType.<net.minecraft.nbt.CompoundTag>builder()
                    .persistent(net.minecraft.nbt.CompoundTag.CODEC).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.COMPOUND_TAG).build());
    public static final DeferredItem<arcanum.familiar.BondCharmItem> BOND_CHARM = ITEMS.register("bond_charm",
            () -> new arcanum.familiar.BondCharmItem(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<Item> RAY_HARNESS = ITEMS.register("ray_harness",
            () -> new StaffPartItem("tooltip.arcanum.ray_harness", new Item.Properties().stacksTo(1)));

    /** Запас Эфирной батареи. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Float>> STORED_ETHER =
            COMPONENTS.register("stored_ether", () -> DataComponentType.<Float>builder()
                    .persistent(com.mojang.serialization.Codec.FLOAT).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.FLOAT).build());
    public static final DeferredBlock<arcanum.staff.FocusForgeBlock> FOCUS_FORGE = BLOCKS.register("focus_forge",
            () -> new arcanum.staff.FocusForgeBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.SMITHING_TABLE).strength(3f).lightLevel(s -> 5)));
    public static final DeferredItem<BlockItem> FOCUS_FORGE_ITEM = ITEMS.registerSimpleBlockItem(FOCUS_FORGE);
    public static final Supplier<BlockEntityType<arcanum.staff.FocusForgeBlockEntity>> FOCUS_FORGE_BE = BLOCK_ENTITIES.register("focus_forge",
            () -> BlockEntityType.Builder.of(arcanum.staff.FocusForgeBlockEntity::new, FOCUS_FORGE.get()).build(null));
    public static final Supplier<MenuType<arcanum.staff.FocusForgeMenu>> FOCUS_FORGE_MENU = MENUS.register("focus_forge",
            () -> IMenuTypeExtension.create(arcanum.staff.FocusForgeMenu::new));
    /** Стол печатей (п. 4.68): вставлять, вынимать и выбирать печати посоха в окне. */
    public static final DeferredBlock<arcanum.staff.SigilTableBlock> SIGIL_TABLE = BLOCKS.register("sigil_table",
            () -> new arcanum.staff.SigilTableBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.LECTERN).strength(2.5f).noOcclusion().lightLevel(s -> 4)));
    public static final DeferredItem<BlockItem> SIGIL_TABLE_ITEM = ITEMS.registerSimpleBlockItem(SIGIL_TABLE);
    public static final Supplier<MenuType<arcanum.staff.SigilTableMenu>> SIGIL_TABLE_MENU = MENUS.register("sigil_table",
            () -> IMenuTypeExtension.create(arcanum.staff.SigilTableMenu::new));
    public static final DeferredItem<arcanum.staff.EtherBatteryItem> ETHER_BATTERY = ITEMS.register("ether_battery",
            () -> new arcanum.staff.EtherBatteryItem(new Item.Properties().stacksTo(1)));
    // Гнёзда печатей (п. 4.61): +1 гнездо посоху — латунное до 5, звёздное до 7, эфирное до 10.
    public static final DeferredItem<arcanum.staff.SigilSocketItem> BRASS_SOCKET = ITEMS.register("brass_sigil_socket",
            () -> new arcanum.staff.SigilSocketItem(5, new Item.Properties()));
    public static final DeferredItem<arcanum.staff.SigilSocketItem> STAR_SOCKET = ITEMS.register("star_sigil_socket",
            () -> new arcanum.staff.SigilSocketItem(7, new Item.Properties()));
    public static final DeferredItem<arcanum.staff.SigilSocketItem> ETHER_SOCKET = ITEMS.register("ether_sigil_socket",
            () -> new arcanum.staff.SigilSocketItem(10, new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));

    /** Счётчик ударов меча Эфирной стали до волны. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> STRIKES =
            COMPONENTS.register("strikes", () -> DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.INT).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final DeferredItem<arcanum.gear.EtherTools.Pickaxe> ETHER_STEEL_PICKAXE = ITEMS.register("ether_steel_pickaxe",
            () -> new arcanum.gear.EtherTools.Pickaxe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.EtherTools.Axe> ETHER_STEEL_AXE = ITEMS.register("ether_steel_axe",
            () -> new arcanum.gear.EtherTools.Axe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.EtherTools.Shovel> ETHER_STEEL_SHOVEL = ITEMS.register("ether_steel_shovel",
            () -> new arcanum.gear.EtherTools.Shovel(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.EtherTools.Sword> ETHER_STEEL_SWORD = ITEMS.register("ether_steel_sword",
            () -> new arcanum.gear.EtherTools.Sword(new Item.Properties()));
    /** Латы: защита как у алмаза (3/6/8/3, прочность 2), чары 18. */
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> ETHER_STEEL_ARMOR =
            ARMOR_MATERIALS.register("ether_steel", () -> new net.minecraft.world.item.ArmorMaterial(
                    net.minecraft.Util.make(new java.util.EnumMap<>(net.minecraft.world.item.ArmorItem.Type.class), m -> {
                        m.put(net.minecraft.world.item.ArmorItem.Type.BOOTS, 3);
                        m.put(net.minecraft.world.item.ArmorItem.Type.LEGGINGS, 6);
                        m.put(net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, 8);
                        m.put(net.minecraft.world.item.ArmorItem.Type.HELMET, 3);
                        m.put(net.minecraft.world.item.ArmorItem.Type.BODY, 11);
                    }), 18, net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_NETHERITE,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(ETHER_STEEL_INGOT.get()),
                    java.util.List.of(new net.minecraft.world.item.ArmorMaterial.Layer(ArcanumMod.rl("ether_steel"))), 2.0f, 0.0f));
    public static final Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.EtherArmorItem>> ETHER_STEEL_ARMOR_ITEMS =
            new java.util.EnumMap<>(net.minecraft.world.item.ArmorItem.Type.class);

    static {
        for (var type : new net.minecraft.world.item.ArmorItem.Type[]{net.minecraft.world.item.ArmorItem.Type.HELMET,
                net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, net.minecraft.world.item.ArmorItem.Type.LEGGINGS,
                net.minecraft.world.item.ArmorItem.Type.BOOTS}) {
            ETHER_STEEL_ARMOR_ITEMS.put(type, ITEMS.register("ether_steel_" + type.getName(),
                    () -> new arcanum.gear.EtherArmorItem(ETHER_STEEL_ARMOR, type,
                            new Item.Properties().durability(type.getDurability(35)))));
        }
    }

    // ---------- Звёздное серебро: инструменты и латы тира 2 (п. 4.109) ----------
    public static final DeferredItem<arcanum.gear.StarsilverGear.Sword> STARSILVER_SWORD = ITEMS.register("starsilver_sword",
            () -> new arcanum.gear.StarsilverGear.Sword(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.StarsilverGear.Pickaxe> STARSILVER_PICKAXE = ITEMS.register("starsilver_pickaxe",
            () -> new arcanum.gear.StarsilverGear.Pickaxe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.StarsilverGear.Axe> STARSILVER_AXE = ITEMS.register("starsilver_axe",
            () -> new arcanum.gear.StarsilverGear.Axe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.StarsilverGear.Shovel> STARSILVER_SHOVEL = ITEMS.register("starsilver_shovel",
            () -> new arcanum.gear.StarsilverGear.Shovel(new Item.Properties()));
    /** Латы: 2/7/5/2 (железо 2/6/5/2, алмаз 3/8/6/3), прочность 1, чары 20. */
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> STARSILVER_ARMOR =
            ARMOR_MATERIALS.register("starsilver", () -> new net.minecraft.world.item.ArmorMaterial(
                    net.minecraft.Util.make(new java.util.EnumMap<>(net.minecraft.world.item.ArmorItem.Type.class), m -> {
                        m.put(net.minecraft.world.item.ArmorItem.Type.BOOTS, 2);
                        m.put(net.minecraft.world.item.ArmorItem.Type.LEGGINGS, 5);
                        m.put(net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, 7);
                        m.put(net.minecraft.world.item.ArmorItem.Type.HELMET, 2);
                        m.put(net.minecraft.world.item.ArmorItem.Type.BODY, 7);
                    }), 20, net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_IRON,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(STARSILVER_INGOT.get()),
                    java.util.List.of(new net.minecraft.world.item.ArmorMaterial.Layer(ArcanumMod.rl("starsilver"))), 1.0f, 0.0f));
    public static final Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.StarsilverGear.Armor>> STARSILVER_ARMOR_ITEMS =
            new java.util.EnumMap<>(net.minecraft.world.item.ArmorItem.Type.class);

    static {
        for (var type : new net.minecraft.world.item.ArmorItem.Type[]{net.minecraft.world.item.ArmorItem.Type.HELMET,
                net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, net.minecraft.world.item.ArmorItem.Type.LEGGINGS,
                net.minecraft.world.item.ArmorItem.Type.BOOTS}) {
            STARSILVER_ARMOR_ITEMS.put(type, ITEMS.register("starsilver_" + type.getName(),
                    () -> new arcanum.gear.StarsilverGear.Armor(STARSILVER_ARMOR, type, new Item.Properties().durability(type.getDurability(22)))));
        }
    }

    // ---------- Броня п. 4.110: Мантия арканиста, Пепельные латы, трофеи зверей ----------
    private static net.minecraft.world.item.ArmorMaterial armorMaterial(String layer, int boots, int legs, int chest, int helmet,
                                                                        int enchant, net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> sound,
                                                                        java.util.function.Supplier<net.minecraft.world.item.crafting.Ingredient> repair,
                                                                        float toughness, float knockback) {
        var defense = new java.util.EnumMap<net.minecraft.world.item.ArmorItem.Type, Integer>(net.minecraft.world.item.ArmorItem.Type.class);
        defense.put(net.minecraft.world.item.ArmorItem.Type.BOOTS, boots);
        defense.put(net.minecraft.world.item.ArmorItem.Type.LEGGINGS, legs);
        defense.put(net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, chest);
        defense.put(net.minecraft.world.item.ArmorItem.Type.HELMET, helmet);
        defense.put(net.minecraft.world.item.ArmorItem.Type.BODY, chest);
        return new net.minecraft.world.item.ArmorMaterial(defense, enchant, sound, repair,
                java.util.List.of(new net.minecraft.world.item.ArmorMaterial.Layer(ArcanumMod.rl(layer))), toughness, knockback);
    }

    private static Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.GeoArmorItem>> armorSet(
            DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> material, String model,
            int durability, boolean openFace, String tip, String helmet, String chest, String legs, String boots) {
        return armorSet(material, model, durability, openFace, false, tip, helmet, chest, legs, boots);
    }

    /** hood — шлем закрывает голову с боков и сзади: второй слой скина под ним прятать (п. 4.110, Пепельные латы). */
    private static Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.GeoArmorItem>> armorSet(
            DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> material, String model,
            int durability, boolean openFace, boolean hood, String tip, String helmet, String chest, String legs, String boots) {
        var map = new java.util.EnumMap<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.GeoArmorItem>>(
                net.minecraft.world.item.ArmorItem.Type.class);
        String[] ids = {helmet, chest, legs, boots};
        var types = new net.minecraft.world.item.ArmorItem.Type[]{net.minecraft.world.item.ArmorItem.Type.HELMET,
                net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, net.minecraft.world.item.ArmorItem.Type.LEGGINGS,
                net.minecraft.world.item.ArmorItem.Type.BOOTS};
        for (int i = 0; i < 4; i++) {
            var type = types[i];
            map.put(type, ITEMS.register(ids[i], () -> {
                var item = new arcanum.gear.GeoArmorItem(material, type,
                        new Item.Properties().durability(type.getDurability(durability)), model, openFace, true, tip);
                return hood && type == net.minecraft.world.item.ArmorItem.Type.HELMET ? item.hood() : item;
            }));
        }
        return map;
    }

    /** Мантия арканиста: ткань тира 2 — 2/4/3/1, чары 25; каждая часть −5 % эфира и −8 % отката печатей. */
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> ARCANIST_ARMOR =
            ARMOR_MATERIALS.register("arcanist", () -> armorMaterial("arcanist", 1, 3, 4, 2, 25,
                    net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.tags.ItemTags.WOOL), 0f, 0f));
    public static final Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.GeoArmorItem>> ARCANIST_ARMOR_ITEMS =
            armorSet(ARCANIST_ARMOR, arcanum.gear.ArcanistGear.MODEL, 15, true, "arcanist_armor",
                    "arcanist_cap", "arcanist_mantle", "arcanist_trousers", "arcanist_boots");
    /** Пепельные латы: защита алмаза 3/8/6/3, прочность 2,5, отбрасывание 0,1 за часть; огонь и угли-шипы (AshGear). */
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> ASH_ARMOR =
            ARMOR_MATERIALS.register("ash_iron", () -> armorMaterial("ash_iron", 3, 6, 8, 3, 12,
                    net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_NETHERITE,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(ASH_IRON_INGOT.get()), 2.5f, 0.1f));
    public static final Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.GeoArmorItem>> ASH_ARMOR_ITEMS =
            armorSet(ASH_ARMOR, arcanum.gear.AshGear.MODEL, 30, true, true, "ash_armor",
                    "ash_iron_helmet", "ash_iron_chestplate", "ash_iron_leggings", "ash_iron_boots");
    /** Трофеи зверей: рог Инеевого оленя, шкура Лунной рыси, мех Медовика (добыча) и вещи из них (BeastTrophies). */
    public static final DeferredItem<Item> FROST_ANTLER = ITEMS.registerSimpleItem("frost_antler");
    public static final DeferredItem<Item> LYNX_PELT = ITEMS.registerSimpleItem("lynx_pelt");
    public static final DeferredItem<Item> BRUIN_FUR = ITEMS.registerSimpleItem("bruin_fur");
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> FROST_ANTLER_ARMOR =
            ARMOR_MATERIALS.register("frost_antler", () -> armorMaterial("frost_antler", 0, 0, 0, 3, 15,
                    net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(FROST_ANTLER.get()), 1f, 0f));
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> LYNX_ARMOR =
            ARMOR_MATERIALS.register("lynx_pelt", () -> armorMaterial("lynx_pelt", 0, 0, 0, 2, 18,
                    net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(LYNX_PELT.get()), 0f, 0f));
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> BRUIN_ARMOR =
            ARMOR_MATERIALS.register("bruin_fur", () -> armorMaterial("bruin_fur", 0, 0, 5, 0, 15,
                    net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(BRUIN_FUR.get()), 1f, 0.05f));
    public static final DeferredItem<arcanum.gear.GeoArmorItem> FROST_ANTLER_HELM = ITEMS.register("frost_antler_helm",
            () -> new arcanum.gear.GeoArmorItem(FROST_ANTLER_ARMOR, net.minecraft.world.item.ArmorItem.Type.HELMET,
                    new Item.Properties().durability(net.minecraft.world.item.ArmorItem.Type.HELMET.getDurability(20)),
                    arcanum.gear.BeastTrophies.FROST, true, true, "frost_antler_helm").hood());
    public static final DeferredItem<arcanum.gear.GeoArmorItem> LYNX_HOOD = ITEMS.register("lynx_hood",
            () -> new arcanum.gear.GeoArmorItem(LYNX_ARMOR, net.minecraft.world.item.ArmorItem.Type.HELMET,
                    new Item.Properties().durability(net.minecraft.world.item.ArmorItem.Type.HELMET.getDurability(15)),
                    arcanum.gear.BeastTrophies.LYNX, true, true, "lynx_hood").hood());
    public static final DeferredItem<arcanum.gear.GeoArmorItem> BRUIN_MANTLE = ITEMS.register("bruin_mantle",
            () -> new arcanum.gear.GeoArmorItem(BRUIN_ARMOR, net.minecraft.world.item.ArmorItem.Type.CHESTPLATE,
                    new Item.Properties().durability(net.minecraft.world.item.ArmorItem.Type.CHESTPLATE.getDurability(18)),
                    arcanum.gear.BeastTrophies.BRUIN, true, false, "bruin_mantle"));

    // ---------- Новое оружие из руд п. 4.108 (п. 4.111) ----------
    public static final DeferredItem<arcanum.gear.Weapons.Dagger> LUMINITE_DAGGER = ITEMS.register("luminite_dagger",
            () -> new arcanum.gear.Weapons.Dagger(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.Weapons.Spear> STORM_QUARTZ_SPEAR = ITEMS.register("storm_quartz_spear",
            () -> new arcanum.gear.Weapons.Spear(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.Weapons.Scythe> BLIGHTGLASS_SCYTHE = ITEMS.register("blightglass_scythe",
            () -> new arcanum.gear.Weapons.Scythe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.Weapons.Hammer> ASH_IRON_HAMMER = ITEMS.register("ash_iron_hammer",
            () -> new arcanum.gear.Weapons.Hammer(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.PrismBow> PRISMATITE_BOW = ITEMS.register("prismatite_bow",
            () -> new arcanum.gear.PrismBow(new Item.Properties().durability(640)));
    public static final DeferredItem<arcanum.gear.Weapons.AmberPickaxe> AMBER_PICKAXE = ITEMS.register("amber_pickaxe",
            () -> new arcanum.gear.Weapons.AmberPickaxe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.Weapons.AmberAxe> AMBER_AXE = ITEMS.register("amber_axe",
            () -> new arcanum.gear.Weapons.AmberAxe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.Weapons.AmberShovel> AMBER_SHOVEL = ITEMS.register("amber_shovel",
            () -> new arcanum.gear.Weapons.AmberShovel(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.Weapons.AmberCharm> AMBER_CHARM = ITEMS.register("amber_charm",
            () -> new arcanum.gear.Weapons.AmberCharm(new Item.Properties()));
    // ---------- Трофеи боссов тира 4 (п. 4.112) ----------
    public static final DeferredItem<arcanum.gear.BossTrophies.ThresholdSpear> THRESHOLD_SPEAR = ITEMS.register("threshold_spear",
            () -> new arcanum.gear.BossTrophies.ThresholdSpear(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredItem<arcanum.gear.BossTrophies.JellyWhip> JELLY_WHIP = ITEMS.register("jelly_whip",
            () -> new arcanum.gear.BossTrophies.JellyWhip(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredItem<arcanum.gear.BossTrophies.TollFlail> TOLL_FLAIL = ITEMS.register("toll_flail",
            () -> new arcanum.gear.BossTrophies.TollFlail(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredItem<arcanum.gear.BossTrophies.NeedleRapier> NEEDLE_RAPIER = ITEMS.register("needle_rapier",
            () -> new arcanum.gear.BossTrophies.NeedleRapier(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final Supplier<EntityType<arcanum.gear.ThrownSpear>> THROWN_SPEAR = ENTITIES.register("thrown_spear",
            () -> EntityType.Builder.<arcanum.gear.ThrownSpear>of(arcanum.gear.ThrownSpear::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f).eyeHeight(0.13f).clientTrackingRange(4).updateInterval(20).build(ArcanumMod.ID + ":thrown_spear"));

    // ---------- Пустотная материя и детали посоха тира 4 (8.1, 20.1–20.2) ----------
    public static final DeferredItem<Item> VOID_MATTER_INGOT = ITEMS.register("void_matter_ingot",
            () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE).fireResistant()));
    public static final DeferredItem<StaffPartItem> VOID_SHAFT = ITEMS.register("void_shaft",
            () -> new StaffPartItem("tooltip.arcanum.void_shaft", new Item.Properties().fireResistant()));
    public static final DeferredItem<StaffPartItem> WEAVER_SHAFT = ITEMS.register("weaver_shaft",
            () -> new StaffPartItem("tooltip.arcanum.weaver_shaft", new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()));
    public static final DeferredItem<StaffPartItem> SILENT_CAP = ITEMS.register("silent_cap",
            () -> new StaffPartItem("tooltip.arcanum.silent_cap", new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<arcanum.gear.VoidGear.Pickaxe> VOID_PICKAXE = ITEMS.register("void_matter_pickaxe",
            () -> new arcanum.gear.VoidGear.Pickaxe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.VoidGear.Axe> VOID_AXE = ITEMS.register("void_matter_axe",
            () -> new arcanum.gear.VoidGear.Axe(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.VoidGear.Shovel> VOID_SHOVEL = ITEMS.register("void_matter_shovel",
            () -> new arcanum.gear.VoidGear.Shovel(new Item.Properties()));
    public static final DeferredItem<arcanum.gear.VoidGear.Sword> VOID_SWORD = ITEMS.register("void_matter_sword",
            () -> new arcanum.gear.VoidGear.Sword(new Item.Properties()));
    /** Облачение Пустоты: как незерит (3/6/8/3, прочность 3, отбрасывание 0.1), чары 15. */
    public static final DeferredHolder<net.minecraft.world.item.ArmorMaterial, net.minecraft.world.item.ArmorMaterial> VOID_ARMOR =
            ARMOR_MATERIALS.register("void", () -> new net.minecraft.world.item.ArmorMaterial(
                    net.minecraft.Util.make(new java.util.EnumMap<>(net.minecraft.world.item.ArmorItem.Type.class), m -> {
                        m.put(net.minecraft.world.item.ArmorItem.Type.BOOTS, 3);
                        m.put(net.minecraft.world.item.ArmorItem.Type.LEGGINGS, 6);
                        m.put(net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, 8);
                        m.put(net.minecraft.world.item.ArmorItem.Type.HELMET, 3);
                        m.put(net.minecraft.world.item.ArmorItem.Type.BODY, 11);
                    }), 15, net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_NETHERITE,
                    () -> net.minecraft.world.item.crafting.Ingredient.of(VOID_MATTER_INGOT.get()),
                    java.util.List.of(new net.minecraft.world.item.ArmorMaterial.Layer(ArcanumMod.rl("void"))), 3.0f, 0.1f));
    public static final Map<net.minecraft.world.item.ArmorItem.Type, DeferredItem<arcanum.gear.VoidGear.Armor>> VOID_ARMOR_ITEMS =
            new java.util.EnumMap<>(net.minecraft.world.item.ArmorItem.Type.class);

    static {
        for (var type : new net.minecraft.world.item.ArmorItem.Type[]{net.minecraft.world.item.ArmorItem.Type.HELMET,
                net.minecraft.world.item.ArmorItem.Type.CHESTPLATE, net.minecraft.world.item.ArmorItem.Type.LEGGINGS,
                net.minecraft.world.item.ArmorItem.Type.BOOTS}) {
            VOID_ARMOR_ITEMS.put(type, ITEMS.register("void_" + type.getName(),
                    () -> new arcanum.gear.VoidGear.Armor(VOID_ARMOR, type, new Item.Properties().durability(type.getDurability(37)))));
        }
    }

    // ---------- Безделушки и утилиты (20.3–20.4) ----------
    public static final DeferredItem<arcanum.gear.Utilities.ReserveAmulet> RESERVE_AMULET = ITEMS.register("reserve_amulet",
            () -> new arcanum.gear.Utilities.ReserveAmulet(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<arcanum.gear.Utilities.StepRing> STEP_RING = ITEMS.register("step_ring",
            () -> new arcanum.gear.Utilities.StepRing(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<arcanum.gear.Utilities.VisionMap> VISION_MAP = ITEMS.register("vision_map",
            () -> new arcanum.gear.Utilities.VisionMap(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<arcanum.gear.Utilities.BottomlessBag> BOTTOMLESS_BAG = ITEMS.register("bottomless_bag",
            () -> new arcanum.gear.Utilities.BottomlessBag(new Item.Properties().stacksTo(1)));
    public static final DeferredBlock<arcanum.gear.Utilities.EtherLampBlock> ETHER_LAMP = BLOCKS.register("ether_lamp",
            () -> new arcanum.gear.Utilities.EtherLampBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.SEA_LANTERN).lightLevel(s -> 15)));
    public static final DeferredItem<BlockItem> ETHER_LAMP_ITEM = ITEMS.registerSimpleBlockItem(ETHER_LAMP);
    public static final Supplier<BlockEntityType<arcanum.gear.Utilities.EtherLampBlockEntity>> ETHER_LAMP_BE = BLOCK_ENTITIES.register("ether_lamp",
            () -> BlockEntityType.Builder.of(arcanum.gear.Utilities.EtherLampBlockEntity::new, ETHER_LAMP.get()).build(null));

    // ---------- Башня мага (п. 4.123) ----------
    public static final DeferredBlock<Block> ARCANE_SHINGLES = BLOCKS.register("arcane_shingles",
            () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_TILES).mapColor(MapColor.COLOR_BLUE).strength(2f, 6f)));
    public static final DeferredBlock<net.minecraft.world.level.block.StairBlock> ARCANE_SHINGLE_STAIRS = BLOCKS.register("arcane_shingle_stairs",
            () -> new net.minecraft.world.level.block.StairBlock(ARCANE_SHINGLES.get().defaultBlockState(), BlockBehaviour.Properties.ofFullCopy(ARCANE_SHINGLES.get())));
    public static final DeferredBlock<net.minecraft.world.level.block.SlabBlock> ARCANE_SHINGLE_SLAB = BLOCKS.register("arcane_shingle_slab",
            () -> new net.minecraft.world.level.block.SlabBlock(BlockBehaviour.Properties.ofFullCopy(ARCANE_SHINGLES.get())));
    public static final DeferredBlock<arcanum.tower.MageLampBlock> MAGE_LAMP = BLOCKS.register("mage_lamp",
            () -> new arcanum.tower.MageLampBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.LANTERN).noOcclusion()
                    .lightLevel(s -> s.getValue(arcanum.tower.MageLampBlock.LIT) ? 15 : 0)));
    public static final DeferredBlock<arcanum.tower.TowerHeartBlock> TOWER_HEART = BLOCKS.register("tower_heart",
            () -> new arcanum.tower.TowerHeartBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.LODESTONE).noOcclusion()
                    .lightLevel(s -> s.getValue(arcanum.tower.TowerHeartBlock.LIT) ? 13 : 4)));
    public static final DeferredItem<BlockItem> ARCANE_SHINGLES_ITEM = ITEMS.registerSimpleBlockItem(ARCANE_SHINGLES);
    public static final DeferredItem<BlockItem> ARCANE_SHINGLE_STAIRS_ITEM = ITEMS.registerSimpleBlockItem(ARCANE_SHINGLE_STAIRS);
    public static final DeferredItem<BlockItem> ARCANE_SHINGLE_SLAB_ITEM = ITEMS.registerSimpleBlockItem(ARCANE_SHINGLE_SLAB);
    public static final DeferredItem<BlockItem> MAGE_LAMP_ITEM = ITEMS.registerSimpleBlockItem(MAGE_LAMP);
    public static final DeferredItem<BlockItem> TOWER_HEART_ITEM = ITEMS.registerSimpleBlockItem(TOWER_HEART,
            new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE));
    public static final Supplier<BlockEntityType<arcanum.tower.TowerHeartBlockEntity>> TOWER_HEART_BE = BLOCK_ENTITIES.register("tower_heart",
            () -> BlockEntityType.Builder.of(arcanum.tower.TowerHeartBlockEntity::new, TOWER_HEART.get()).build(null));
    public static final Supplier<net.minecraft.world.level.levelgen.structure.StructureType<arcanum.tower.MageTower.TowerStructure>> MAGE_TOWER_STRUCTURE =
            STRUCTURE_TYPES.register("mage_tower", () -> () -> arcanum.tower.MageTower.TowerStructure.CODEC);
    public static final Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> MAGE_TOWER_PIECE =
            STRUCTURE_PIECES.register("mage_tower",
                    () -> (net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType.ContextlessType) arcanum.tower.MageTower.TowerPiece::new);

    // ---------- Мебель мага (п. 4.128) ----------
    private static BlockBehaviour.Properties furniture(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(1.5f, 3f).sound(net.minecraft.world.level.block.SoundType.WOOD).noOcclusion();
    }

    private static BlockBehaviour.Properties moonMarble() {
        return BlockBehaviour.Properties.ofFullCopy(Blocks.CALCITE).mapColor(MapColor.QUARTZ).strength(1.5f, 6f);
    }

    public static final DeferredBlock<arcanum.decor.SeatBlock.Armchair> MAGE_ARMCHAIR = BLOCKS.register("mage_armchair",
            () -> new arcanum.decor.SeatBlock.Armchair(furniture(MapColor.COLOR_PURPLE).ignitedByLava()));
    public static final DeferredBlock<arcanum.decor.SeatBlock.Bench> MAGE_BENCH = BLOCKS.register("mage_bench",
            () -> new arcanum.decor.SeatBlock.Bench(furniture(MapColor.COLOR_PURPLE).ignitedByLava()));
    public static final DeferredBlock<arcanum.decor.RugBlock> STARRY_RUG = BLOCKS.register("starry_rug",
            () -> new arcanum.decor.RugBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BLUE_CARPET).noOcclusion())); // углы срезаны: пол под ними виден
    public static final DeferredBlock<arcanum.decor.MovingBlock.FloatingCandles> FLOATING_CANDLES = BLOCKS.register("floating_candles",
            () -> new arcanum.decor.MovingBlock.FloatingCandles(BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(0.1f).noOcclusion()
                    .sound(net.minecraft.world.level.block.SoundType.CANDLE).pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)
                    .lightLevel(arcanum.decor.MovingBlock.FloatingCandles::light)));
    public static final DeferredBlock<arcanum.decor.MovingBlock.Chandelier> ETHER_CHANDELIER = BLOCKS.register("ether_chandelier",
            () -> new arcanum.decor.MovingBlock.Chandelier(BlockBehaviour.Properties.ofFullCopy(Blocks.LANTERN).noOcclusion()
                    .lightLevel(s -> s.getValue(arcanum.decor.MovingBlock.LIT) ? 15 : 0)));
    public static final DeferredBlock<arcanum.decor.MovingBlock.ArmillarySphere> ARMILLARY_SPHERE = BLOCKS.register("armillary_sphere",
            () -> new arcanum.decor.MovingBlock.ArmillarySphere(furniture(MapColor.GOLD).lightLevel(s -> 5)));
    public static final DeferredBlock<arcanum.decor.TelescopeBlock> TELESCOPE = BLOCKS.register("telescope",
            () -> new arcanum.decor.TelescopeBlock(furniture(MapColor.COLOR_BLUE)));
    public static final DeferredBlock<arcanum.decor.ShowBlock.DisplayCase> DISPLAY_CASE = BLOCKS.register("display_case",
            () -> new arcanum.decor.ShowBlock.DisplayCase(furniture(MapColor.WOOD).sound(net.minecraft.world.level.block.SoundType.GLASS)));
    public static final DeferredBlock<arcanum.decor.ShowBlock.WallShelf> WALL_SHELF = BLOCKS.register("wall_shelf",
            () -> new arcanum.decor.ShowBlock.WallShelf(furniture(MapColor.WOOD).ignitedByLava()));
    /** Шкафы из дерева мода; силу стола зачарований дают тегом. */
    public static final DeferredBlock<Block> SILVERWOOD_BOOKSHELF = bookshelf("silverwood", MapColor.TERRACOTTA_WHITE), HONEYWOOD_BOOKSHELF = bookshelf("honeywood", MapColor.COLOR_ORANGE),
            VEILWOOD_BOOKSHELF = bookshelf("veilwood", MapColor.COLOR_PURPLE);
    public static final DeferredBlock<Block> MOON_MARBLE = BLOCKS.register("moon_marble", () -> new Block(moonMarble())),
            MOON_MARBLE_BRICKS = BLOCKS.register("moon_marble_bricks", () -> new Block(moonMarble())),
            CHISELED_MOON_MARBLE = BLOCKS.register("chiseled_moon_marble", () -> new Block(moonMarble()));
    public static final DeferredBlock<RotatedPillarBlock> MOON_MARBLE_PILLAR = BLOCKS.register("moon_marble_pillar", () -> new RotatedPillarBlock(moonMarble()));
    public static final DeferredBlock<net.minecraft.world.level.block.StairBlock> MOON_MARBLE_STAIRS = BLOCKS.register("moon_marble_stairs",
            () -> new net.minecraft.world.level.block.StairBlock(MOON_MARBLE.get().defaultBlockState(), moonMarble())),
            MOON_MARBLE_BRICK_STAIRS = BLOCKS.register("moon_marble_brick_stairs",
                    () -> new net.minecraft.world.level.block.StairBlock(MOON_MARBLE_BRICKS.get().defaultBlockState(), moonMarble()));
    public static final DeferredBlock<net.minecraft.world.level.block.SlabBlock> MOON_MARBLE_SLAB = BLOCKS.register("moon_marble_slab",
            () -> new net.minecraft.world.level.block.SlabBlock(moonMarble())),
            MOON_MARBLE_BRICK_SLAB = BLOCKS.register("moon_marble_brick_slab", () -> new net.minecraft.world.level.block.SlabBlock(moonMarble()));
    public static final DeferredBlock<net.minecraft.world.level.block.WallBlock> MOON_MARBLE_BRICK_WALL = BLOCKS.register("moon_marble_brick_wall",
            () -> new net.minecraft.world.level.block.WallBlock(moonMarble().forceSolidOn()));
    /** Предметы мебели и мрамора в порядке творческой вкладки. */
    public static final Map<String, DeferredItem<? extends Item>> DECOR_ITEMS = new java.util.LinkedHashMap<>();

    static {
        for (DeferredBlock<? extends Block> b : java.util.List.of(MAGE_ARMCHAIR, MAGE_BENCH, STARRY_RUG, FLOATING_CANDLES, ETHER_CHANDELIER, ARMILLARY_SPHERE, TELESCOPE,
                DISPLAY_CASE, WALL_SHELF, SILVERWOOD_BOOKSHELF, HONEYWOOD_BOOKSHELF, VEILWOOD_BOOKSHELF, MOON_MARBLE, MOON_MARBLE_STAIRS, MOON_MARBLE_SLAB,
                MOON_MARBLE_BRICKS, MOON_MARBLE_BRICK_STAIRS, MOON_MARBLE_BRICK_SLAB, MOON_MARBLE_BRICK_WALL, MOON_MARBLE_PILLAR, CHISELED_MOON_MARBLE)) {
            String id = b.getId().getPath();
            DECOR_ITEMS.put(id, ITEMS.register(id, () -> b == FLOATING_CANDLES ? new arcanum.decor.MovingBlock.FloatingItem(b.get(), new Item.Properties())
                    : new arcanum.decor.DecorItem(b.get(), new Item.Properties())));
        }
    }

    private static DeferredBlock<Block> bookshelf(String wood, MapColor color) {
        return BLOCKS.register(wood + "_bookshelf", () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.BOOKSHELF).mapColor(color)));
    }

    public static final Supplier<EntityType<arcanum.decor.Seat>> SEAT = ENTITIES.register("seat",
            () -> EntityType.Builder.<arcanum.decor.Seat>of(arcanum.decor.Seat::new, MobCategory.MISC)
                    .sized(0.01f, 0.01f).clientTrackingRange(8).noSummon().fireImmune().passengerAttachments(0f).build(ArcanumMod.ID + ":seat"));
    public static final Supplier<BlockEntityType<arcanum.decor.DecorBlockEntity>> DECOR_BE = BLOCK_ENTITIES.register("decor",
            () -> BlockEntityType.Builder.of(arcanum.decor.DecorBlockEntity::new, FLOATING_CANDLES.get(), ETHER_CHANDELIER.get(), ARMILLARY_SPHERE.get(), TELESCOPE.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.decor.ShowBlockEntity>> SHOW_BE = BLOCK_ENTITIES.register("show",
            () -> BlockEntityType.Builder.of(arcanum.decor.ShowBlockEntity::new, DISPLAY_CASE.get(), WALL_SHELF.get(), Reg.AQUARIUM.get()).build(null));

    // ---------- Врата (п. 4.124) ----------
    public static final DeferredBlock<arcanum.gate.GateBlock> GATE = BLOCKS.register("path_gate",
            () -> new arcanum.gate.GateBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.STONE_BRICKS).mapColor(MapColor.TERRACOTTA_LIGHT_BLUE).strength(6f, 1200f)
                    .noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)
                    .lightLevel(s -> s.getValue(arcanum.gate.GateBlock.LIT) ? 13 : 0)));
    /** Невидимые клетки арки: добыча и касания — у порога. */
    public static final DeferredBlock<arcanum.gate.GatePartBlock> GATE_PART = BLOCKS.register("path_gate_part",
            () -> new arcanum.gate.GatePartBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.STONE_BRICKS).mapColor(MapColor.TERRACOTTA_LIGHT_BLUE).strength(6f, 1200f)
                    .noOcclusion().dynamicShape().noLootTable().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> GATE_ITEM = ITEMS.registerSimpleBlockItem(GATE, new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.RARE));
    public static final Supplier<BlockEntityType<arcanum.gate.GateBlockEntity>> GATE_BE = BLOCK_ENTITIES.register("path_gate",
            () -> BlockEntityType.Builder.of(arcanum.gate.GateBlockEntity::new, GATE.get()).build(null));

    // ---------- Большие машины (п. 4.132) ----------
    private static BlockBehaviour.Properties machine(MapColor color) {
        return BlockBehaviour.Properties.ofFullCopy(Blocks.STONE_BRICKS).mapColor(color).strength(3.5f, 9f).noOcclusion()
                .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK);
    }

    public static final DeferredBlock<arcanum.machine.MachineBlock> MILLSTONES = BLOCKS.register("rune_millstones",
            () -> new arcanum.machine.MachineBlock(arcanum.machine.MachineKind.MILLSTONES, machine(MapColor.COLOR_LIGHT_GRAY).lightLevel(s -> s.getValue(arcanum.machine.MachineBlock.LIT) ? 6 : 0)));
    public static final DeferredBlock<arcanum.machine.MachineBlock> ETHER_FURNACE = BLOCKS.register("ether_furnace",
            () -> new arcanum.machine.MachineBlock(arcanum.machine.MachineKind.FURNACE, machine(MapColor.TERRACOTTA_ORANGE).lightLevel(s -> s.getValue(arcanum.machine.MachineBlock.LIT) ? 12 : 0)));
    /** Невидимые клетки машины: добыча, касания и входы — у хозяина. */
    public static final DeferredBlock<arcanum.machine.MachinePartBlock> MACHINE_PART = BLOCKS.register("machine_part",
            () -> new arcanum.machine.MachinePartBlock(machine(MapColor.NONE).dynamicShape().noLootTable()));
    public static final DeferredItem<BlockItem> MILLSTONES_ITEM = ITEMS.registerSimpleBlockItem(MILLSTONES, new Item.Properties().stacksTo(16));
    public static final DeferredItem<BlockItem> ETHER_FURNACE_ITEM = ITEMS.registerSimpleBlockItem(ETHER_FURNACE, new Item.Properties().stacksTo(16));
    public static final Supplier<BlockEntityType<arcanum.machine.MillstonesBlockEntity>> MILLSTONES_BE = BLOCK_ENTITIES.register("rune_millstones",
            () -> BlockEntityType.Builder.of(arcanum.machine.MillstonesBlockEntity::new, MILLSTONES.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.machine.EtherFurnaceBlockEntity>> ETHER_FURNACE_BE = BLOCK_ENTITIES.register("ether_furnace",
            () -> BlockEntityType.Builder.of(arcanum.machine.EtherFurnaceBlockEntity::new, ETHER_FURNACE.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.machine.MachinePartBlockEntity>> MACHINE_PART_BE = BLOCK_ENTITIES.register("machine_part",
            () -> BlockEntityType.Builder.of(arcanum.machine.MachinePartBlockEntity::new, MACHINE_PART.get()).build(null));
    public static final Supplier<MenuType<arcanum.machine.MachineMenu>> MACHINE_MENU = MENUS.register("machine",
            () -> IMenuTypeExtension.create(arcanum.machine.MachineMenu::new));
    // Сборочный стан, чертёж и нитевод (п. 4.133)
    public static final DeferredBlock<arcanum.machine.MachineBlock> ASSEMBLY_STAND = BLOCKS.register("assembly_stand",
            () -> new arcanum.machine.MachineBlock(arcanum.machine.MachineKind.ASSEMBLY, machine(MapColor.COLOR_BROWN).lightLevel(s -> s.getValue(arcanum.machine.MachineBlock.LIT) ? 9 : 0)));
    public static final DeferredItem<BlockItem> ASSEMBLY_STAND_ITEM = ITEMS.registerSimpleBlockItem(ASSEMBLY_STAND, new Item.Properties().stacksTo(16));
    public static final Supplier<BlockEntityType<arcanum.machine.AssemblyStandBlockEntity>> ASSEMBLY_STAND_BE = BLOCK_ENTITIES.register("assembly_stand",
            () -> BlockEntityType.Builder.of(arcanum.machine.AssemblyStandBlockEntity::new, ASSEMBLY_STAND.get()).build(null));
    // Рудный зов (п. 4.134)
    public static final DeferredBlock<arcanum.machine.MachineBlock> ORE_CALLER = BLOCKS.register("ore_caller",
            () -> new arcanum.machine.MachineBlock(arcanum.machine.MachineKind.CALLER, machine(MapColor.STONE).lightLevel(s -> s.getValue(arcanum.machine.MachineBlock.LIT) ? 9 : 0)));
    public static final DeferredItem<BlockItem> ORE_CALLER_ITEM = ITEMS.registerSimpleBlockItem(ORE_CALLER, new Item.Properties().stacksTo(16));
    public static final Supplier<BlockEntityType<arcanum.machine.OreCallerBlockEntity>> ORE_CALLER_BE = BLOCK_ENTITIES.register("ore_caller",
            () -> BlockEntityType.Builder.of(arcanum.machine.OreCallerBlockEntity::new, ORE_CALLER.get()).build(null));
    // Рунный жнец (п. 4.143)
    public static final DeferredBlock<arcanum.machine.MachineBlock> RUNE_REAPER = BLOCKS.register("rune_reaper",
            () -> new arcanum.machine.MachineBlock(arcanum.machine.MachineKind.REAPER, machine(MapColor.PLANT).lightLevel(s -> s.getValue(arcanum.machine.MachineBlock.LIT) ? 9 : 0)));
    public static final DeferredItem<BlockItem> RUNE_REAPER_ITEM = ITEMS.registerSimpleBlockItem(RUNE_REAPER, new Item.Properties().stacksTo(16));
    public static final Supplier<BlockEntityType<arcanum.machine.ReaperBlockEntity>> RUNE_REAPER_BE = BLOCK_ENTITIES.register("rune_reaper",
            () -> BlockEntityType.Builder.of(arcanum.machine.ReaperBlockEntity::new, RUNE_REAPER.get()).build(null));
    public static final DeferredBlock<arcanum.machine.ThreadReelBlock> THREAD_REEL = BLOCKS.register("thread_reel",
            () -> new arcanum.machine.ThreadReelBlock(BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(1.2f, 4f).noOcclusion().noCollission().lightLevel(s -> 4)
                    .sound(net.minecraft.world.level.block.SoundType.COPPER).pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    /** Собирает большую машину из блоков одним ударом (п. 4.136). */
    public static final DeferredItem<arcanum.machine.MalletItem> ARCHITECT_MALLET = ITEMS.register("architect_mallet",
            () -> new arcanum.machine.MalletItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<BlockItem> THREAD_REEL_ITEM = ITEMS.registerSimpleBlockItem(THREAD_REEL);
    public static final Supplier<BlockEntityType<arcanum.machine.ThreadReelBlockEntity>> THREAD_REEL_BE = BLOCK_ENTITIES.register("thread_reel",
            () -> BlockEntityType.Builder.of(arcanum.machine.ThreadReelBlockEntity::new, THREAD_REEL.get()).build(null));
    /** Рецепт, записанный на чертеже. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<arcanum.machine.Blueprint>> BLUEPRINT_DATA =
            COMPONENTS.register("blueprint", () -> DataComponentType.<arcanum.machine.Blueprint>builder()
                    .persistent(arcanum.machine.Blueprint.CODEC).networkSynchronized(arcanum.machine.Blueprint.STREAM).build());
    public static final DeferredItem<arcanum.machine.BlueprintItem> BLUEPRINT = ITEMS.register("blueprint",
            () -> new arcanum.machine.BlueprintItem(new Item.Properties().stacksTo(16)));
    public static final Supplier<MenuType<arcanum.machine.BlueprintMenu>> BLUEPRINT_MENU = MENUS.register("blueprint",
            () -> IMenuTypeExtension.create(arcanum.machine.BlueprintMenu::new));
    /** Молотый металл: из руды и сырого металла его выходит больше, чем слитков из печи. */
    public static final DeferredItem<Item> CRUSHED_IRON = ITEMS.registerSimpleItem("crushed_iron"), CRUSHED_GOLD = ITEMS.registerSimpleItem("crushed_gold"),
            CRUSHED_COPPER = ITEMS.registerSimpleItem("crushed_copper"), CRUSHED_ASH_IRON = ITEMS.registerSimpleItem("crushed_ash_iron");
    // ---------- Склеп и Безумный маг (п. 4.140) ----------
    public static final Supplier<EntityType<arcanum.boss.MadMage>> MAD_MAGE = ENTITIES.register("mad_mage",
            () -> EntityType.Builder.<arcanum.boss.MadMage>of(arcanum.boss.MadMage::new, MobCategory.MONSTER)
                    .sized(0.9f, 2.3f).eyeHeight(1.95f).clientTrackingRange(12).fireImmune().build(ArcanumMod.ID + ":mad_mage"));
    public static final Supplier<EntityType<arcanum.boss.MageDouble>> MAGE_DOUBLE = ENTITIES.register("mage_double",
            () -> EntityType.Builder.<arcanum.boss.MageDouble>of(arcanum.boss.MageDouble::new, MobCategory.MONSTER)
                    .sized(0.9f, 2.3f).eyeHeight(1.95f).clientTrackingRange(12).fireImmune().noSummon().build(ArcanumMod.ID + ":mage_double"));
    public static final Supplier<EntityType<arcanum.boss.PageBlade>> PAGE_BLADE = ENTITIES.register("page_blade",
            () -> EntityType.Builder.<arcanum.boss.PageBlade>of(arcanum.boss.PageBlade::new, MobCategory.MISC)
                    .sized(0.45f, 0.45f).clientTrackingRange(6).updateInterval(2).build(ArcanumMod.ID + ":page_blade"));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> MAD_MAGE_EGG = ITEMS.register("mad_mage_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(MAD_MAGE, 0x2A1E3C, 0xB07CFF, new Item.Properties()));
    public static final DeferredBlock<arcanum.world.places.MadLecternBlock> MAD_LECTERN = BLOCKS.register("mad_lectern",
            () -> new arcanum.world.places.MadLecternBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).strength(-1f, 3600000f).noLootTable().noOcclusion()
                    .sound(net.minecraft.world.level.block.SoundType.WOOD).lightLevel(s -> s.getValue(arcanum.world.places.MadLecternBlock.BOOK) ? 9 : 3)));
    public static final Supplier<BlockEntityType<arcanum.world.places.MadLecternBlockEntity>> MAD_LECTERN_BE = BLOCK_ENTITIES.register("mad_lectern",
            () -> BlockEntityType.Builder.of(arcanum.world.places.MadLecternBlockEntity::new, MAD_LECTERN.get()).build(null));
    public static final DeferredItem<BlockItem> MAD_LECTERN_ITEM = ITEMS.registerSimpleBlockItem(MAD_LECTERN);
    public static final DeferredItem<arcanum.gear.MadGrimoireItem> MADMAN_GRIMOIRE = ITEMS.register("madman_grimoire",
            () -> new arcanum.gear.MadGrimoireItem(new Item.Properties().stacksTo(1).fireResistant().rarity(net.minecraft.world.item.Rarity.EPIC)));

    // ---------- События мира (п. 4.142) ----------
    public static final Supplier<EntityType<arcanum.event.FallingStar>> FALLING_STAR = ENTITIES.register("falling_star",
            () -> EntityType.Builder.<arcanum.event.FallingStar>of(arcanum.event.FallingStar::new, MobCategory.MISC)
                    .sized(0.6f, 0.6f).clientTrackingRange(12).updateInterval(200).fireImmune().noSave().build(ArcanumMod.ID + ":falling_star"));
    public static final DeferredBlock<arcanum.event.FallenStarBlock> FALLEN_STAR = BLOCKS.register("fallen_star",
            () -> new arcanum.event.FallenStarBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(3f, 1200f).requiresCorrectToolForDrops().noOcclusion()
                    .sound(net.minecraft.world.level.block.SoundType.AMETHYST_CLUSTER).lightLevel(s -> s.getValue(arcanum.event.FallenStarBlock.HOT) ? 14 : 5)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredItem<BlockItem> FALLEN_STAR_ITEM = ITEMS.registerSimpleBlockItem(FALLEN_STAR);
    public static final DeferredItem<arcanum.event.StormBottleItem> STORM_BOTTLE = ITEMS.register("storm_bottle",
            () -> new arcanum.event.StormBottleItem(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<arcanum.event.CrimsonHornItem> CRIMSON_HORN = ITEMS.register("crimson_horn",
            () -> new arcanum.event.CrimsonHornItem(new Item.Properties().durability(4).rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<Item> CRIMSON_TEAR = ITEMS.register("crimson_tear", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)) {
        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
            tooltip.add(net.minecraft.network.chat.Component.translatable("tooltip.arcanum.crimson_tear").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    });

    // ---------- Магический сад (п. 4.143) ----------
    public static final DeferredBlock<arcanum.garden.LivingSoilBlock> LIVING_SOIL = BLOCKS.register("living_soil",
            () -> new arcanum.garden.LivingSoilBlock(BlockBehaviour.Properties.of().mapColor(MapColor.DIRT).strength(0.6f).randomTicks().sound(net.minecraft.world.level.block.SoundType.ROOTED_DIRT)));
    public static final DeferredItem<BlockItem> LIVING_SOIL_ITEM = ITEMS.registerSimpleBlockItem(LIVING_SOIL);
    public static final DeferredBlock<arcanum.garden.EssenceFlowerBlock> ESSENCE_FLOWER = BLOCKS.register("essence_flower",
            () -> new arcanum.garden.EssenceFlowerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.PLANT).noCollission().noOcclusion().instabreak().randomTicks()
                    .sound(net.minecraft.world.level.block.SoundType.CAVE_VINES).lightLevel(s -> s.getValue(arcanum.garden.EssenceFlowerBlock.AGE) == 3 ? 7 : 2)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final Supplier<BlockEntityType<arcanum.garden.EssenceFlowerBlockEntity>> ESSENCE_FLOWER_BE = BLOCK_ENTITIES.register("essence_flower",
            () -> BlockEntityType.Builder.of(arcanum.garden.EssenceFlowerBlockEntity::new, ESSENCE_FLOWER.get()).build(null));
    public static final DeferredItem<arcanum.garden.EssenceSeedItem> ESSENCE_SEED = ITEMS.register("essence_seed",
            () -> new arcanum.garden.EssenceSeedItem(ESSENCE_FLOWER.get(), new Item.Properties()));
    public static final DeferredBlock<arcanum.garden.GreenhouseSunBlock> GREENHOUSE_SUN = BLOCKS.register("greenhouse_sun",
            () -> new arcanum.garden.GreenhouseSunBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(1.5f, 4f).noOcclusion()
                    .sound(net.minecraft.world.level.block.SoundType.COPPER).lightLevel(s -> s.getValue(arcanum.garden.GreenhouseSunBlock.LIT) ? 15 : 4)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredItem<BlockItem> GREENHOUSE_SUN_ITEM = ITEMS.registerSimpleBlockItem(GREENHOUSE_SUN);
    public static final Supplier<BlockEntityType<arcanum.garden.GreenhouseSunBlockEntity>> GREENHOUSE_SUN_BE = BLOCK_ENTITIES.register("greenhouse_sun",
            () -> BlockEntityType.Builder.of(arcanum.garden.GreenhouseSunBlockEntity::new, GREENHOUSE_SUN.get()).build(null));

    // ---------- Великий улей (п. 4.125) ----------
    public static final Supplier<EntityType<arcanum.boss.HiveQueen>> HIVE_QUEEN = ENTITIES.register("hive_queen",
            () -> EntityType.Builder.<arcanum.boss.HiveQueen>of(arcanum.boss.HiveQueen::new, MobCategory.MONSTER)
                    .sized(1.9f, 4.2f).eyeHeight(3.6f).clientTrackingRange(12).fireImmune().build(ArcanumMod.ID + ":hive_queen"));
    public static final Supplier<EntityType<arcanum.boss.HiveGuard>> HIVE_GUARD = ENTITIES.register("hive_guard",
            () -> EntityType.Builder.<arcanum.boss.HiveGuard>of(arcanum.boss.HiveGuard::new, MobCategory.MONSTER)
                    .sized(0.8f, 0.8f).eyeHeight(0.5f).clientTrackingRange(10).build(ArcanumMod.ID + ":hive_guard"));
    public static final Supplier<EntityType<arcanum.boss.HiveSting>> HIVE_STING = ENTITIES.register("hive_sting",
            () -> EntityType.Builder.<arcanum.boss.HiveSting>of(arcanum.boss.HiveSting::new, MobCategory.MISC)
                    .sized(0.4f, 0.4f).eyeHeight(0.13f).clientTrackingRange(6).updateInterval(20).build(ArcanumMod.ID + ":hive_sting"));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> HIVE_QUEEN_EGG = ITEMS.register("hive_queen_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(HIVE_QUEEN, 0x4A2A0C, 0xFFB62E, new Item.Properties()));
    public static final DeferredItem<net.neoforged.neoforge.common.DeferredSpawnEggItem> HIVE_GUARD_EGG = ITEMS.register("hive_guard_spawn_egg",
            () -> new net.neoforged.neoforge.common.DeferredSpawnEggItem(HIVE_GUARD, 0xE0A842, 0x341C14, new Item.Properties()));

    private static BlockBehaviour.Properties wax(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(1.0f, 4f).sound(net.minecraft.world.level.block.SoundType.CORAL_BLOCK);
    }

    public static final DeferredBlock<Block> HIVE_WAX = BLOCKS.register("hive_wax", () -> new Block(wax(MapColor.SAND)));
    public static final DeferredBlock<net.minecraft.world.level.block.StairBlock> HIVE_WAX_STAIRS = BLOCKS.register("hive_wax_stairs",
            () -> new net.minecraft.world.level.block.StairBlock(HIVE_WAX.get().defaultBlockState(), wax(MapColor.SAND)));
    public static final DeferredBlock<net.minecraft.world.level.block.SlabBlock> HIVE_WAX_SLAB = BLOCKS.register("hive_wax_slab",
            () -> new net.minecraft.world.level.block.SlabBlock(wax(MapColor.SAND)));
    public static final DeferredBlock<Block> HONEYCOMB_TILES = BLOCKS.register("honeycomb_tiles", () -> new Block(wax(MapColor.COLOR_ORANGE)));
    public static final DeferredBlock<Block> HONEYCOMB_LAMP = BLOCKS.register("honeycomb_lamp", () -> new Block(wax(MapColor.GOLD).lightLevel(s -> 15)));
    public static final DeferredBlock<arcanum.hive.HoneyFilmBlock> HONEY_FILM = BLOCKS.register("honey_film",
            () -> new arcanum.hive.HoneyFilmBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).instabreak().noLootTable().noOcclusion()
                    .speedFactor(0.45f).jumpFactor(0.6f).replaceable().sound(net.minecraft.world.level.block.SoundType.HONEY_BLOCK)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredBlock<arcanum.hive.HiveCenserBlock> HIVE_CENSER = BLOCKS.register("hive_censer",
            () -> new arcanum.hive.HiveCenserBlock(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_ORANGE).strength(2.5f, 1200f).noOcclusion()
                    .sound(net.minecraft.world.level.block.SoundType.DECORATED_POT)
                    .lightLevel(s -> s.getValue(arcanum.hive.HiveCenserBlock.PHASE) == arcanum.hive.HiveCenserBlock.Phase.ASH ? 2 : 9)));
    public static final DeferredBlock<arcanum.hive.RoyalCellBlock> ROYAL_CELL = BLOCKS.register("royal_cell",
            () -> new arcanum.hive.RoyalCellBlock(BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(-1f, 3600000f).noLootTable()
                    .sound(net.minecraft.world.level.block.SoundType.CORAL_BLOCK).lightLevel(s -> s.getValue(arcanum.hive.RoyalCellBlock.SEALED) ? 12 : 5)));
    public static final Supplier<BlockEntityType<arcanum.hive.HiveCenserBlockEntity>> HIVE_CENSER_BE = BLOCK_ENTITIES.register("hive_censer",
            () -> BlockEntityType.Builder.of(arcanum.hive.HiveCenserBlockEntity::new, HIVE_CENSER.get()).build(null));
    public static final Supplier<BlockEntityType<arcanum.hive.RoyalCellBlockEntity>> ROYAL_CELL_BE = BLOCK_ENTITIES.register("royal_cell",
            () -> BlockEntityType.Builder.of(arcanum.hive.RoyalCellBlockEntity::new, ROYAL_CELL.get()).build(null));
    public static final DeferredItem<BlockItem> HIVE_WAX_ITEM = ITEMS.registerSimpleBlockItem(HIVE_WAX);
    public static final DeferredItem<BlockItem> HIVE_WAX_STAIRS_ITEM = ITEMS.registerSimpleBlockItem(HIVE_WAX_STAIRS);
    public static final DeferredItem<BlockItem> HIVE_WAX_SLAB_ITEM = ITEMS.registerSimpleBlockItem(HIVE_WAX_SLAB);
    public static final DeferredItem<BlockItem> HONEYCOMB_TILES_ITEM = ITEMS.registerSimpleBlockItem(HONEYCOMB_TILES);
    public static final DeferredItem<BlockItem> HONEYCOMB_LAMP_ITEM = ITEMS.registerSimpleBlockItem(HONEYCOMB_LAMP);
    public static final DeferredItem<BlockItem> HIVE_CENSER_ITEM = ITEMS.registerSimpleBlockItem(HIVE_CENSER);
    public static final DeferredItem<BlockItem> ROYAL_CELL_ITEM = ITEMS.registerSimpleBlockItem(ROYAL_CELL);
    /** Царское молочко: сытное лакомство с долгим Поглощением; запечатывает опустевшую соту. */
    public static final DeferredItem<Item> ROYAL_JELLY = ITEMS.register("royal_jelly", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)
            .food(new net.minecraft.world.food.FoodProperties.Builder().nutrition(6).saturationModifier(1.2f).alwaysEdible()
                    .effect(() -> Fx.hex(net.minecraft.world.effect.MobEffects.REGENERATION, 200, 1), 1f)
                    .effect(() -> Fx.hex(net.minecraft.world.effect.MobEffects.ABSORPTION, 2400, 1), 1f).build())));
    public static final DeferredItem<arcanum.gear.BossTrophies.SwarmScepter> SWARM_SCEPTER = ITEMS.register("swarm_scepter",
            () -> new arcanum.gear.BossTrophies.SwarmScepter(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final Supplier<net.minecraft.world.level.levelgen.structure.StructureType<arcanum.hive.GreatHive.HiveStructure>> GREAT_HIVE_STRUCTURE =
            STRUCTURE_TYPES.register("great_hive", () -> () -> arcanum.hive.GreatHive.HiveStructure.CODEC);
    public static final Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> GREAT_HIVE_PIECE =
            STRUCTURE_PIECES.register("great_hive",
                    () -> (net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType.ContextlessType) arcanum.hive.GreatHive.HivePiece::new);

    // ---------- зелья и кухня (п. 4.126) ----------
    public static final java.util.Map<arcanum.brew.Brew, DeferredHolder<net.minecraft.world.effect.MobEffect, net.minecraft.world.effect.MobEffect>> BREW_EFFECTS =
            new java.util.EnumMap<>(arcanum.brew.Brew.class);
    public static final java.util.Map<arcanum.brew.Brew, DeferredItem<arcanum.brew.ElixirItem>> ELIXIRS = new java.util.EnumMap<>(arcanum.brew.Brew.class);
    public static final java.util.Map<arcanum.brew.Brew, DeferredItem<arcanum.brew.FlaskItem>> FLASKS = new java.util.EnumMap<>(arcanum.brew.Brew.class);

    static {
        for (arcanum.brew.Brew b : arcanum.brew.Brew.ALL) {
            BREW_EFFECTS.put(b, MOB_EFFECTS.register(b.id, () -> arcanum.brew.BrewEffects.create(b)));
            ELIXIRS.put(b, ITEMS.register("elixir_" + b.id, () -> new arcanum.brew.ElixirItem(b, new Item.Properties().stacksTo(16))));
            FLASKS.put(b, ITEMS.register("flask_" + b.id, () -> new arcanum.brew.FlaskItem(b, new Item.Properties().stacksTo(16))));
        }
    }

    public static final DeferredHolder<net.minecraft.world.effect.MobEffect, net.minecraft.world.effect.MobEffect> COZY =
            MOB_EFFECTS.register("cozy", arcanum.brew.BrewEffects.Cozy::new);
    public static final DeferredItem<Item> THROWING_FLASK = ITEMS.register("throwing_flask", () -> new Item(new Item.Properties().stacksTo(16)) {
        @Override
        public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext context, java.util.List<net.minecraft.network.chat.Component> tooltip,
                                    net.minecraft.world.item.TooltipFlag flag) {
            tooltip.add(net.minecraft.network.chat.Component.translatable("tooltip.arcanum.throwing_flask").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    });
    public static final Supplier<EntityType<arcanum.brew.ThrownFlask>> THROWN_FLASK = ENTITIES.register("thrown_flask",
            () -> EntityType.Builder.<arcanum.brew.ThrownFlask>of(arcanum.brew.ThrownFlask::new, net.minecraft.world.entity.MobCategory.MISC)
                    .sized(0.3f, 0.3f).clientTrackingRange(6).updateInterval(5).build(ArcanumMod.ID + ":thrown_flask"));
    public static final java.util.Map<arcanum.brew.Kitchen.Dish, DeferredItem<arcanum.brew.Kitchen.DishItem>> DISHES = new java.util.EnumMap<>(arcanum.brew.Kitchen.Dish.class);

    static {
        for (arcanum.brew.Kitchen.Dish d : arcanum.brew.Kitchen.Dish.values()) {
            boolean bowl = d == arcanum.brew.Kitchen.Dish.STEW || d == arcanum.brew.Kitchen.Dish.SOUP || d == arcanum.brew.Kitchen.Dish.CHOWDER;
            DISHES.put(d, ITEMS.register(d.id, () -> new arcanum.brew.Kitchen.DishItem(d, new Item.Properties().stacksTo(bowl ? 16 : 64),
                    bowl ? net.minecraft.world.item.Items.BOWL : null)));
        }
    }

    public static final DeferredBlock<arcanum.brew.Kitchen.HoneyCake> HONEY_CAKE = BLOCKS.register("honey_cake",
            () -> new arcanum.brew.Kitchen.HoneyCake(BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(0.5f).noOcclusion().forceSolidOn()
                    .sound(net.minecraft.world.level.block.SoundType.WOOL).pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY)));
    public static final DeferredItem<BlockItem> HONEY_CAKE_ITEM = ITEMS.registerSimpleBlockItem(HONEY_CAKE, new Item.Properties().stacksTo(16));

    // ---------- Полёт и рыбалка (п. 4.146) ----------
    public static final Supplier<EntityType<arcanum.angling.FlyingCarpet>> FLYING_CARPET = ENTITIES.register("flying_carpet",
            () -> EntityType.Builder.<arcanum.angling.FlyingCarpet>of(arcanum.angling.FlyingCarpet::new, net.minecraft.world.entity.MobCategory.MISC)
                    .sized(1.6f, 0.25f).clientTrackingRange(10).build(ArcanumMod.ID + ":flying_carpet"));
    public static final DeferredItem<arcanum.angling.CarpetItem> FLYING_CARPET_ITEM = ITEMS.register("flying_carpet",
            () -> new arcanum.angling.CarpetItem(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final Supplier<EntityType<arcanum.angling.StarHook>> STAR_HOOK = ENTITIES.register("star_hook",
            () -> EntityType.Builder.<arcanum.angling.StarHook>of(arcanum.angling.StarHook::new, net.minecraft.world.entity.MobCategory.MISC)
                    .sized(0.25f, 0.25f).noSave().noSummon().clientTrackingRange(5).updateInterval(1).setShouldReceiveVelocityUpdates(false).build(ArcanumMod.ID + ":star_hook"));
    public static final DeferredItem<arcanum.angling.SilverRod> SILVER_ROD = ITEMS.register("silver_rod",
            () -> new arcanum.angling.SilverRod(new Item.Properties().durability(320)));
    /** Размер трофейной рыбы, сантиметры. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> FISH_SIZE =
            COMPONENTS.register("fish_size", () -> DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.INT).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final Map<arcanum.angling.logic.FishMath.Fish, DeferredItem<arcanum.angling.FishItem>> FISH = new java.util.EnumMap<>(arcanum.angling.logic.FishMath.Fish.class);

    static {
        for (arcanum.angling.logic.FishMath.Fish f : arcanum.angling.logic.FishMath.Fish.values())
            FISH.put(f, ITEMS.register(f.id, () -> new arcanum.angling.FishItem(f, new Item.Properties()
                    .rarity(f == arcanum.angling.logic.FishMath.Fish.VOID_STURGEON ? net.minecraft.world.item.Rarity.RARE : net.minecraft.world.item.Rarity.COMMON))));
    }

    public static final DeferredBlock<arcanum.angling.AquariumBlock> AQUARIUM = BLOCKS.register("aquarium",
            () -> new arcanum.angling.AquariumBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WATER).strength(0.6f).noOcclusion().lightLevel(s -> 7)
                    .sound(net.minecraft.world.level.block.SoundType.GLASS).isViewBlocking((s, l, p) -> false).isSuffocating((s, l, p) -> false)));
    public static final DeferredItem<BlockItem> AQUARIUM_ITEM = ITEMS.registerSimpleBlockItem(AQUARIUM);

    /** Врата, которые запомнила путевая руна. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<arcanum.gate.GateMark>> GATE_MARK =
            COMPONENTS.register("gate_mark", () -> DataComponentType.<arcanum.gate.GateMark>builder()
                    .persistent(arcanum.gate.GateMark.CODEC).networkSynchronized(arcanum.gate.GateMark.STREAM).build());
    public static final DeferredItem<arcanum.gate.PathRuneItem> PATH_RUNE = ITEMS.register("path_rune",
            () -> new arcanum.gate.PathRuneItem(new Item.Properties().stacksTo(16)));

    // ---------- Защита от Скверны и «Связывание» (веха 1.0, разделы 15 и 2.3) ----------
    /** Сколько Скверны держит Тотем-поглотитель; переносится вместе с предметом. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Float>> ABSORBED =
            COMPONENTS.register("absorbed", () -> DataComponentType.<Float>builder()
                    .persistent(com.mojang.serialization.Codec.FLOAT)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.FLOAT).build());
    public static final DeferredBlock<AbsorberTotemBlock> ABSORBER_TOTEM = BLOCKS.register("absorber_totem",
            () -> new AbsorberTotemBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.POLISHED_DEEPSLATE).noOcclusion()));
    public static final DeferredBlock<PurityWardBlock> PURITY_WARD = BLOCKS.register("purity_ward",
            () -> new PurityWardBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CALCITE).noOcclusion().lightLevel(s -> 7)));
    public static final DeferredItem<AbsorberTotemItem> ABSORBER_TOTEM_ITEM = ITEMS.register("absorber_totem",
            () -> new AbsorberTotemItem(ABSORBER_TOTEM.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredItem<BlockItem> PURITY_WARD_ITEM = ITEMS.registerSimpleBlockItem(PURITY_WARD);
    public static final Supplier<BlockEntityType<AbsorberTotemBlockEntity>> ABSORBER_TOTEM_BE = BLOCK_ENTITIES.register("absorber_totem",
            () -> BlockEntityType.Builder.of(AbsorberTotemBlockEntity::new, ABSORBER_TOTEM.get()).build(null));
    public static final Supplier<BlockEntityType<PurityWardBlockEntity>> PURITY_WARD_BE = BLOCK_ENTITIES.register("purity_ward",
            () -> BlockEntityType.Builder.of(PurityWardBlockEntity::new, PURITY_WARD.get()).build(null));
    /** Зелье «Ясный разум» (15): −5 липкого Помутнения. */
    public static final DeferredItem<arcanum.warp.ClearMindItem> CLEAR_MIND = ITEMS.register("clear_mind_draught",
            () -> new arcanum.warp.ClearMindItem(new Item.Properties().stacksTo(16)));
    /** Пустое ядро — итог ритуала «Связывание» (гейт тира 2), заготовка ядер големов тира 3 (11.5, 16.1). */
    public static final DeferredItem<Item> EMPTY_CORE = ITEMS.registerSimpleItem("empty_core");

    /** Древко тира 2 (8.1): ёмкость 75, в руке медленно заряжается от ауры. */
    public static final DeferredItem<StaffPartItem> SILVERWOOD_SHAFT = ITEMS.register("silverwood_shaft",
            () -> new StaffPartItem("tooltip.arcanum.silverwood_shaft", new Item.Properties()));

    // ---------- Големы (веха 2.0, раздел 16) ----------
    public static final Supplier<EntityType<arcanum.golem.GolemEntity>> GOLEM = ENTITIES.register("golem",
            () -> EntityType.Builder.<arcanum.golem.GolemEntity>of(arcanum.golem.GolemEntity::new, MobCategory.MISC)
                    .sized(0.8f, 1.5f).eyeHeight(1.25f).clientTrackingRange(10).build(ArcanumMod.ID + ":golem"));
    /** Пустые оболочки — по одной на материал тела (16.2). */
    public static final Map<arcanum.golem.GolemMaterial, DeferredBlock<arcanum.golem.GolemShellBlock>> GOLEM_SHELLS =
            new java.util.EnumMap<>(arcanum.golem.GolemMaterial.class);
    public static final Map<arcanum.golem.GolemMaterial, DeferredItem<BlockItem>> GOLEM_SHELL_ITEMS =
            new java.util.EnumMap<>(arcanum.golem.GolemMaterial.class);
    /** Ядра поведения (16.3) — делаются на алтаре из Пустого ядра. */
    public static final Map<arcanum.golem.GolemCore, DeferredItem<arcanum.golem.GolemCoreItem>> GOLEM_CORES =
            new java.util.EnumMap<>(arcanum.golem.GolemCore.class);

    static {
        for (arcanum.golem.GolemMaterial m : arcanum.golem.GolemMaterial.values()) {
            Block like = switch (m) {
                case STRAW -> Blocks.HAY_BLOCK;
                case CLAY -> Blocks.CLAY;
                case WOOD -> Blocks.OAK_PLANKS;
                case STONE -> Blocks.STONE;
                case IRON, STARSILVER, ETHER_STEEL -> Blocks.IRON_BLOCK;
            };
            DeferredBlock<arcanum.golem.GolemShellBlock> block = BLOCKS.register("golem_shell_" + m.id,
                    () -> new arcanum.golem.GolemShellBlock(m, BlockBehaviour.Properties.ofFullCopy(like).noOcclusion()));
            GOLEM_SHELLS.put(m, block);
            GOLEM_SHELL_ITEMS.put(m, ITEMS.registerSimpleBlockItem(block));
        }
        for (arcanum.golem.GolemCore c : arcanum.golem.GolemCore.values()) {
            GOLEM_CORES.put(c, ITEMS.register(c.id + "_core",
                    () -> new arcanum.golem.GolemCoreItem(c, new Item.Properties().stacksTo(16))));
        }
    }

    /** Печати-метки (16.4): отправка, приём, запрос, зона. */
    public static final Map<arcanum.golem.SealKind, DeferredBlock<arcanum.golem.GolemSealBlock>> GOLEM_SEALS =
            new java.util.EnumMap<>(arcanum.golem.SealKind.class);
    public static final Map<arcanum.golem.SealKind, DeferredItem<BlockItem>> GOLEM_SEAL_ITEMS =
            new java.util.EnumMap<>(arcanum.golem.SealKind.class);

    static {
        for (arcanum.golem.SealKind k : arcanum.golem.SealKind.values()) {
            DeferredBlock<arcanum.golem.GolemSealBlock> block = BLOCKS.register("golem_seal_" + k.id,
                    () -> new arcanum.golem.GolemSealBlock(k, BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_PRESSURE_PLATE)
                            .noOcclusion().strength(0.3f)));
            GOLEM_SEALS.put(k, block);
            GOLEM_SEAL_ITEMS.put(k, ITEMS.registerSimpleBlockItem(block));
        }
    }

    public static final Supplier<BlockEntityType<arcanum.golem.GolemSealBlockEntity>> GOLEM_SEAL_BE = BLOCK_ENTITIES.register("golem_seal",
            () -> BlockEntityType.Builder.of(arcanum.golem.GolemSealBlockEntity::new,
                    GOLEM_SEALS.values().stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));
    public static final Supplier<MenuType<arcanum.golem.SealMenu>> SEAL_MENU = MENUS.register("golem_seal",
            () -> IMenuTypeExtension.create(arcanum.golem.SealMenu::new));
    /** Канал «Посоха голема» (0–15, цвет красителя). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> GOLEM_CHANNEL =
            COMPONENTS.register("golem_channel", () -> DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.intRange(0, 15))
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    public static final DeferredItem<arcanum.golem.GolemStaffItem> GOLEM_STAFF = ITEMS.register("golem_staff",
            () -> new arcanum.golem.GolemStaffItem(new Item.Properties().stacksTo(1)));
    /** Улучшения големов (16.5). */
    public static final Map<arcanum.golem.GolemUpgrade, DeferredItem<arcanum.golem.GolemUpgradeItem>> GOLEM_UPGRADES =
            new java.util.EnumMap<>(arcanum.golem.GolemUpgrade.class);

    static {
        for (arcanum.golem.GolemUpgrade u : arcanum.golem.GolemUpgrade.values()) {
            GOLEM_UPGRADES.put(u, ITEMS.register("golem_upgrade_" + u.id,
                    () -> new arcanum.golem.GolemUpgradeItem(u, new Item.Properties().stacksTo(16))));
        }
    }

    // Блоки
    public static final DeferredBlock<CrucibleBlock> CRUCIBLE = BLOCKS.register("crucible",
            () -> new CrucibleBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CAULDRON)));

    // Предметы
    public static final DeferredItem<MonocleItem> MONOCLE = ITEMS.register("monocle",
            () -> new MonocleItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<JournalItem> JOURNAL = ITEMS.register("journal",
            () -> new JournalItem(new Item.Properties().stacksTo(1)));
    /** Путеводитель арканиста (п. 4.69): справочник обо всём моде. */
    public static final DeferredItem<arcanum.content.GuideBookItem> GUIDE_BOOK = ITEMS.register("guide_book",
            () -> new arcanum.content.GuideBookItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<InsightDustItem> INSIGHT_DUST = ITEMS.register("insight_dust",
            () -> new InsightDustItem(new Item.Properties()));
    public static final DeferredItem<EssenceCrystalItem> ESSENCE_CRYSTAL = ITEMS.register("essence_crystal",
            () -> new EssenceCrystalItem(new Item.Properties()));
    public static final DeferredItem<FertilizerItem> FERTILIZER = ITEMS.register("alchemical_fertilizer",
            () -> new FertilizerItem(new Item.Properties()));

    // Блок-сущности
    public static final Supplier<BlockEntityType<CrucibleBlockEntity>> CRUCIBLE_BE = BLOCK_ENTITIES.register("crucible",
            () -> BlockEntityType.Builder.of(CrucibleBlockEntity::new, CRUCIBLE.get()).build(null));

    // Attachments
    /** Свой Якорь перемещения игрока (переживает смерть). */
    public static final Supplier<AttachmentType<net.minecraft.core.GlobalPos>> ANCHOR = ATTACHMENTS.register("anchor",
            () -> AttachmentType.builder(() -> net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.core.BlockPos.ZERO))
                    .serialize(net.minecraft.core.GlobalPos.CODEC).copyOnDeath().build());
    /** Откуда вошли в Изнанку — туда и вернёт портал (переживает смерть). */
    public static final Supplier<AttachmentType<net.minecraft.core.GlobalPos>> UNDERSIDE_RETURN = ATTACHMENTS.register("underside_return",
            () -> AttachmentType.builder(() -> net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.core.BlockPos.ZERO))
                    .serialize(net.minecraft.core.GlobalPos.CODEC).copyOnDeath().build());
    /** Где игрок вошёл в Изнанку (вход лабиринта или площадка) — там встаёт Сундук потерь. */
    public static final Supplier<AttachmentType<net.minecraft.core.GlobalPos>> UNDERSIDE_ANCHOR = ATTACHMENTS.register("underside_anchor",
            () -> AttachmentType.builder(() -> net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.core.BlockPos.ZERO))
                    .serialize(net.minecraft.core.GlobalPos.CODEC).copyOnDeath().build());
    /** Ключи Изнанки, сохранённые при смерти в Изнанке, — вернутся при возрождении. */
    /** Сон Провала (14.2): откуда исчез игрок и когда проснётся. */
    public static final Supplier<AttachmentType<arcanum.warp.Lapse.Dream>> WARP_DREAM = ATTACHMENTS.register("warp_dream",
            () -> AttachmentType.builder(() -> new arcanum.warp.Lapse.Dream(net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD,
                    net.minecraft.core.BlockPos.ZERO), 0f, 0f, 0L)).serialize(arcanum.warp.Lapse.Dream.CODEC).build());
    /** Бездонный мешок (20.4): 54 слота, привязан к игроку — переживает смерть, как Сундук Края. */
    public static final Supplier<AttachmentType<java.util.List<ItemStack>>> BAG_CONTENTS = ATTACHMENTS.register("bag_contents",
            () -> AttachmentType.<java.util.List<ItemStack>>builder(() -> java.util.List.of())
                    .serialize(ItemStack.OPTIONAL_CODEC.listOf()).copyOnDeath().build());
    /** Аксессуары игрока (п. 4.63): голова, шея, два кольца — вкладка рядом с бронёй. */
    public static final Supplier<AttachmentType<arcanum.accessory.Accessories.Handler>> ACCESSORIES = ATTACHMENTS.register("accessories",
            () -> AttachmentType.serializable(arcanum.accessory.Accessories.Handler::new).build());
    public static final Supplier<MenuType<arcanum.accessory.AccessoryMenu>> ACCESSORY_MENU = MENUS.register("accessories",
            () -> IMenuTypeExtension.create(arcanum.accessory.AccessoryMenu::new));
    /** Надевал ли игрок Облачение Пустоты (+3 постоянного Помутнения — один раз, 20.2). */
    public static final Supplier<AttachmentType<Boolean>> VOID_WORN = ATTACHMENTS.register("void_worn",
            () -> AttachmentType.builder(() -> false).serialize(com.mojang.serialization.Codec.BOOL).copyOnDeath().build());
    public static final Supplier<AttachmentType<java.util.List<ItemStack>>> UNDERSIDE_KEPT = ATTACHMENTS.register("underside_kept",
            () -> AttachmentType.<java.util.List<ItemStack>>builder(() -> java.util.List.of())
                    .serialize(ItemStack.OPTIONAL_CODEC.listOf()).copyOnDeath().build());
    public static final Supplier<AttachmentType<PlayerKnowledge>> KNOWLEDGE = ATTACHMENTS.register("knowledge",
            () -> AttachmentType.builder(PlayerKnowledge::new).serialize(PlayerKnowledge.CODEC).copyOnDeath().build());
    /** Поручения странствующего арканиста и известность у них (п. 4.123) — переживают смерть. */
    public static final Supplier<AttachmentType<arcanum.tower.errand.ErrandLog>> ERRAND_LOG = ATTACHMENTS.register("errand_log",
            () -> AttachmentType.builder(() -> arcanum.tower.errand.ErrandLog.EMPTY).serialize(arcanum.tower.errand.ErrandLog.CODEC).copyOnDeath().build());
    /** Перевязанная судьба босса (п. 4.144). */
    public static final Supplier<AttachmentType<arcanum.fate.Weave>> WEAVE = ATTACHMENTS.register("weave",
            () -> AttachmentType.<arcanum.fate.Weave>builder(() -> { throw new IllegalStateException("судьба босса не перевязана"); }).serialize(arcanum.fate.Weave.CODEC).build());
    /** Лучшие витки игрока по боссам. */
    public static final Supplier<AttachmentType<arcanum.fate.FateRecord>> FATE_RECORD = ATTACHMENTS.register("fate_record",
            () -> AttachmentType.builder(() -> arcanum.fate.FateRecord.EMPTY).serialize(arcanum.fate.FateRecord.CODEC).copyOnDeath().build());
    /** Бездонный лабиринт (п. 4.145): самый глубокий этаж и последний побеждённый хозяин; колодец, в который игрок упал. */
    public static final Supplier<AttachmentType<arcanum.abyss.AbyssRecord>> ABYSS_RECORD = ATTACHMENTS.register("abyss_record",
            () -> AttachmentType.builder(() -> arcanum.abyss.AbyssRecord.EMPTY).serialize(arcanum.abyss.AbyssRecord.CODEC).copyOnDeath().build());
    public static final Supplier<AttachmentType<net.minecraft.core.GlobalPos>> ABYSS_RETURN = ATTACHMENTS.register("abyss_return",
            () -> AttachmentType.builder(() -> net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.core.BlockPos.ZERO))
                    .serialize(net.minecraft.core.GlobalPos.CODEC).build());
    /** Книга улова (п. 4.146). */
    public static final Supplier<AttachmentType<arcanum.angling.CatchLog>> CATCH_LOG = ATTACHMENTS.register("catch_log",
            () -> AttachmentType.builder(() -> arcanum.angling.CatchLog.EMPTY).serialize(arcanum.angling.CatchLog.CODEC).copyOnDeath().build());
    public static final Supplier<AttachmentType<ChunkAura>> CHUNK_AURA = ATTACHMENTS.register("chunk_aura",
            () -> AttachmentType.builder(() -> ChunkAura.DEFAULT).serialize(ChunkAura.CODEC).build());

    // Data Components
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ResourceLocation>> ESSENCE_COMPONENT =
            COMPONENTS.register("essence", () -> DataComponentType.<ResourceLocation>builder()
                    .persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC).build());
    /** Сорт эссенцвета в семени, 1…3 (п. 4.143). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> QUALITY =
            COMPONENTS.register("quality", () -> DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.intRange(1, 3)).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** Ступень судьбы, вшитой в вещь, 1…5 (п. 4.144). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> FATED =
            COMPONENTS.register("fated", () -> DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.intRange(0, 5)).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** Пыльца на кисти. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<arcanum.garden.Garden.Pollen>> POLLEN =
            COMPONENTS.register("pollen", () -> DataComponentType.<arcanum.garden.Garden.Pollen>builder()
                    .persistent(arcanum.garden.Garden.Pollen.CODEC).networkSynchronized(arcanum.garden.Garden.Pollen.STREAM_CODEC).build());
    /** Лабиринт, который помнит Ключ Изнанки: чанк начала структуры. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> KEY_LABYRINTH =
            COMPONENTS.register("labyrinth", () -> DataComponentType.<Long>builder()
                    .persistent(com.mojang.serialization.Codec.LONG).networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_LONG).build());
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<StaffData>> STAFF_DATA =
            COMPONENTS.register("staff", () -> DataComponentType.<StaffData>builder()
                    .persistent(StaffData.CODEC).networkSynchronized(StaffData.STREAM_CODEC).build());

    // Рецепты
    public static final Supplier<RecipeType<CrucibleRecipe>> CRUCIBLE_TYPE = RECIPE_TYPES.register("crucible",
            () -> RecipeType.simple(ArcanumMod.rl("crucible")));
    public static final Supplier<RecipeSerializer<CrucibleRecipe>> CRUCIBLE_SERIALIZER = RECIPE_SERIALIZERS.register("crucible",
            CrucibleRecipe.Serializer::new);
    public static final Supplier<RecipeType<RunicRecipe>> RUNIC_TYPE = RECIPE_TYPES.register("runic",
            () -> RecipeType.simple(ArcanumMod.rl("runic")));
    public static final Supplier<RecipeSerializer<RunicRecipe>> RUNIC_SERIALIZER = RECIPE_SERIALIZERS.register("runic",
            RunicRecipe.Serializer::new);
    public static final Supplier<RecipeType<arcanum.machine.MillingRecipe>> MILLING_TYPE = RECIPE_TYPES.register("milling",
            () -> RecipeType.simple(ArcanumMod.rl("milling")));
    public static final Supplier<RecipeSerializer<arcanum.machine.MillingRecipe>> MILLING_SERIALIZER = RECIPE_SERIALIZERS.register("milling",
            arcanum.machine.MillingRecipe.Serializer::new);
    public static final Supplier<RecipeType<arcanum.machine.AlloyRecipe>> ALLOY_TYPE = RECIPE_TYPES.register("alloying",
            () -> RecipeType.simple(ArcanumMod.rl("alloying")));
    public static final Supplier<RecipeSerializer<arcanum.machine.AlloyRecipe>> ALLOY_SERIALIZER = RECIPE_SERIALIZERS.register("alloying",
            arcanum.machine.AlloyRecipe.Serializer::new);

    // Вкладка творческого режима
    public static final Supplier<CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.arcanum"))
            .icon(() -> new ItemStack(MONOCLE.get()))
            .displayItems((params, out) -> {
                out.accept(MONOCLE.get());
                out.accept(GUIDE_BOOK.get());
                out.accept(JOURNAL.get());
                out.accept(INSIGHT_DUST.get());
                out.accept(LIVING_PAGE.get());
                out.accept(FERTILIZER.get());
                out.accept(RUNIC_WORKBENCH_ITEM.get());
                out.accept(RESEARCH_TABLE_ITEM.get());
                out.accept(PARCHMENT.get());
                out.accept(QUILL.get());
                out.accept(AURAL_STAND_ITEM.get());
                out.accept(OAK_SHAFT.get());
                out.accept(BONE_SHAFT.get());
                out.accept(COPPER_CAP.get());
                out.accept(GOLD_CAP.get());
                out.accept(BALANCED_CORE.get());
                out.accept(StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 25f));
                out.accept(StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.GOLD, StaffParts.BALANCED, 50f));
                out.accept(SIGIL_TABLE_ITEM.get());
                out.accept(SIGIL_SPARK.get());
                out.accept(SIGIL_RIFT.get());
                out.accept(SIGIL_GUST.get());
                out.accept(SIGIL_LANTERN.get());
                ADV_SIGILS.values().forEach(i -> out.accept(i.get()));
                out.accept(BRASS_SOCKET.get());
                out.accept(STAR_SOCKET.get());
                out.accept(ETHER_SOCKET.get());
                out.accept(TRAVEL_ANCHOR_ITEM.get());
                out.accept(THRESHOLD_CORE_ITEM.get());
                out.accept(THRESHOLD_HEART.get());
                out.accept(VOID_DUST.get());
                out.accept(UNDERSIDE_KEY.get());
                out.accept(ETHER_STONE_ITEM.get());
                out.accept(UNDERSIDE_STONE_ITEM.get());
                out.accept(UNDERSIDE_MOSS_ITEM.get());
                out.accept(POLISHED_UNDERSIDE_STONE_ITEM.get());
                out.accept(UNDERSIDE_STONE_BRICKS_ITEM.get());
                out.accept(UNDERSIDE_STONE_BRICK_STAIRS_ITEM.get());
                out.accept(UNDERSIDE_STONE_BRICK_SLAB_ITEM.get());
                out.accept(UNDERSIDE_STONE_BRICK_WALL_ITEM.get());
                out.accept(CHISELED_UNDERSIDE_STONE_ITEM.get());
                out.accept(HONEYWOOD_SAPLING_ITEM.get());
                out.accept(HONEYWOOD_LOG_ITEM.get());
                out.accept(HONEYWOOD_PLANKS_ITEM.get());
                out.accept(HONEYWOOD_STAIRS_ITEM.get());
                out.accept(HONEYWOOD_SLAB_ITEM.get());
                out.accept(HONEY_LEAVES_ITEM.get());
                out.accept(AMBER_CLUSTER_ITEM.get());
                out.accept(AMBER_BLOCK_ITEM.get());
                out.accept(HONEY_BELL_ITEM.get());
                out.accept(VEILWOOD_SAPLING_ITEM.get());
                out.accept(VEILWOOD_LOG_ITEM.get());
                out.accept(VEILWOOD_PLANKS_ITEM.get());
                out.accept(VEILWOOD_STAIRS_ITEM.get());
                out.accept(VEILWOOD_SLAB_ITEM.get());
                out.accept(VEIL_LEAVES_ITEM.get());
                out.accept(VEIL_ROOTS_ITEM.get());
                out.accept(GLIMMER_GRASS_ITEM.get());
                out.accept(GLOWCAP_ITEM.get());
                out.accept(ASH_THISTLE_ITEM.get());
                out.accept(JELLY_BULB_ITEM.get());
                out.accept(STEADFAST_MASONRY_ITEM.get());
                out.accept(STEADFAST_RUNE_ITEM.get());
                out.accept(CHOIR_GLASS_SILENCE_ITEM.get());
                out.accept(CHOIR_GLASS_WHISPER_ITEM.get());
                out.accept(CHOIR_GLASS_HYMN_ITEM.get());
                out.accept(CHOIR_GLASS_PALE_ITEM.get());
                out.accept(TRAP_RUNE_ITEM.get());
                out.accept(LABYRINTH_HEART_ITEM.get());
                out.accept(LOCK_PEDESTAL_ITEM.get());
                out.accept(MIRROR_ITEM.get());
                out.accept(BEAM_EMITTER_ITEM.get());
                out.accept(BEAM_RECEIVER_ITEM.get());
                out.accept(VAULT_SEAL_ITEM.get());
                out.accept(MOTHER_OF_SLIME_EGG.get());
                out.accept(SLIME_DAUGHTER_EGG.get());
                out.accept(CAUSTIC_DROP.get());
                out.accept(MIRE_KNOT.get());
                out.accept(BROOD_SEED.get());
                out.accept(BROOD_HEART.get());
                out.accept(HUSH_ECHO.get());
                out.accept(WHISPER_ECHO.get());
                out.accept(HYMN_ECHO.get());
                out.accept(CHOIR_BELL.get());
                out.accept(CORRUPTION_CORE.get());
                out.accept(SILENT_SHARD.get());
                out.accept(SILENT_AMULET.get());
                out.accept(WEAVE_ANCHOR_ITEM.get());
                out.accept(WEAVE_NODE_ITEM.get());
                out.accept(WORLD_THREAD.get());
                out.accept(FATE_KNOT.get());
                out.accept(FATE_THREAD.get());
                RELICS.values().forEach(r -> out.accept(r.get()));
                out.accept(ABYSS_WELL_ITEM.get());
                out.accept(ABYSS_SHARD.get());
                out.accept(ABYSS_EYE.get());
                out.accept(CROWN_OF_SILENCE.get());
                out.accept(VOID_MATTER_INGOT.get());
                out.accept(VOID_SHAFT.get());
                out.accept(WEAVER_SHAFT.get());
                out.accept(SILENT_CAP.get());
                out.accept(RESERVE_AMULET.get());
                out.accept(STEP_RING.get());
                out.accept(VISION_MAP.get());
                out.accept(BOTTOMLESS_BAG.get());
                out.accept(ETHER_LAMP_ITEM.get());
                out.accept(TOWER_HEART_ITEM.get());
                out.accept(GATE_ITEM.get());
                for (var it : java.util.List.of(ARCHITECT_MALLET, MILLSTONES_ITEM, ETHER_FURNACE_ITEM, ASSEMBLY_STAND_ITEM, ORE_CALLER_ITEM, RUNE_REAPER_ITEM, BLUEPRINT, THREAD_REEL_ITEM)) out.accept(it.get());
                out.accept(LIVING_SOIL_ITEM.get());
                out.accept(GREENHOUSE_SUN_ITEM.get());
                for (String first : arcanum.garden.logic.GardenMath.FORMS) out.accept(arcanum.garden.Garden.seed(ResourceLocation.parse(first), 1));
                for (var it : java.util.List.of(CRUSHED_IRON, CRUSHED_GOLD, CRUSHED_COPPER, CRUSHED_ASH_IRON)) out.accept(it.get());
                out.accept(PATH_RUNE.get());
                for (var i : java.util.List.of(HIVE_WAX_ITEM, HIVE_WAX_STAIRS_ITEM, HIVE_WAX_SLAB_ITEM, HONEYCOMB_TILES_ITEM, HONEYCOMB_LAMP_ITEM, HIVE_CENSER_ITEM, ROYAL_CELL_ITEM,
                        ROYAL_JELLY)) out.accept(i.get());
                ELIXIRS.values().forEach(i -> out.accept(i.get()));
                out.accept(THROWING_FLASK.get());
                FLASKS.values().forEach(i -> out.accept(i.get()));
                DISHES.values().forEach(i -> out.accept(i.get()));
                DISCS.values().forEach(i -> out.accept(i.get()));
                out.accept(HONEY_CAKE_ITEM.get());
                out.accept(FLYING_CARPET_ITEM.get());
                out.accept(SILVER_ROD.get());
                FISH.values().forEach(i -> out.accept(i.get()));
                out.accept(AQUARIUM_ITEM.get());
                out.accept(MAGE_LAMP_ITEM.get());
                out.accept(ARCANE_SHINGLES_ITEM.get());
                out.accept(ARCANE_SHINGLE_STAIRS_ITEM.get());
                out.accept(ARCANE_SHINGLE_SLAB_ITEM.get());
                DECOR_ITEMS.values().forEach(i -> out.accept(i.get()));
                out.accept(STAR_ORE_ITEM.get());
                out.accept(MERCURY_STONE_ITEM.get());
                out.accept(STAR_FRAGMENT.get());
                out.accept(QUICKSILVER.get());
                for (var i : java.util.List.of(LUMINITE_ORE_ITEM, LUMINITE, LUMINITE_BLOCK_ITEM, PRISMATITE_ORE_ITEM, PRISMATITE,
                        PRISMATITE_BLOCK_ITEM, ASH_IRON_ORE_ITEM, RAW_ASH_IRON, ASH_IRON_INGOT, ASH_IRON_BLOCK_ITEM, STORM_QUARTZ_ORE_ITEM,
                        STORM_QUARTZ, STORM_QUARTZ_BLOCK_ITEM, BLIGHTGLASS_CLUSTER_ITEM, BLIGHTGLASS_SHARD, BLIGHTGLASS_BLOCK_ITEM, AMBER))
                    out.accept(i.get());
                out.accept(NIGHT_BLOOM_ITEM.get());
                out.accept(CORPSE_FLOWER_ITEM.get());
                out.accept(NODE_STONE_ITEM.get());
                out.accept(JOURNAL_SCRAPS.get());
                out.accept(STAR_CHART.get());
                out.accept(FORBIDDEN_SCROLL.get());
                out.accept(VOID_PICKAXE.get());
                out.accept(VOID_AXE.get());
                out.accept(VOID_SHOVEL.get());
                out.accept(VOID_SWORD.get());
                for (var t : VOID_ARMOR_ITEMS.values()) out.accept(t.get());
                out.accept(StaffItem.assemble(StaffParts.Shaft.WEAVER, StaffParts.Cap.SILENT, StaffParts.BALANCED, 1000f));
                out.accept(THRESHOLD_GUARDIAN_EGG.get());
                out.accept(THRESHOLD_SENTINEL_EGG.get());
                out.accept(MAD_LECTERN_ITEM.get());
                out.accept(MADMAN_GRIMOIRE.get());
                out.accept(FALLEN_STAR_ITEM.get());
                out.accept(STORM_BOTTLE.get());
                out.accept(CRIMSON_TEAR.get());
                out.accept(CRIMSON_HORN.get());
                out.accept(MAD_MAGE_EGG.get());
                out.accept(HIVE_QUEEN_EGG.get());
                out.accept(HIVE_GUARD_EGG.get());
                out.accept(PURITY_FLOWER_ITEM.get());
                out.accept(PURIFYING_SALT.get());
                out.accept(CORRUPTED_GRASS_ITEM.get());
                out.accept(CORRUPTED_LEAVES_ITEM.get());
                out.accept(CORRUPTED_LOG_ITEM.get());
                SHARDITE_ITEMS.values().forEach(i -> out.accept(i.get()));
                SHARDS.values().forEach(i -> out.accept(i.get()));
                out.accept(SALT_ORE_ITEM.get());
                out.accept(DEEPSLATE_SALT_ORE_ITEM.get());
                out.accept(SALT.get());
                out.accept(SILVERWOOD_SAPLING_ITEM.get());
                out.accept(SILVERWOOD_LOG_ITEM.get());
                out.accept(SILVERWOOD_WOOD_ITEM.get());
                out.accept(STRIPPED_SILVERWOOD_LOG_ITEM.get());
                out.accept(STRIPPED_SILVERWOOD_WOOD_ITEM.get());
                out.accept(SILVERWOOD_PLANKS_ITEM.get());
                out.accept(SILVERWOOD_LEAVES_ITEM.get());
                out.accept(SILVERWOOD_SHAFT.get());
                out.accept(DISTILLER_ITEM.get());
                out.accept(FILTER_COLUMN_ITEM.get());
                out.accept(ESSENCE_JAR_ITEM.get());
                out.accept(CORRUPTION_SLAG.get());
                out.accept(TUBE_ITEM.get());
                out.accept(VALVE_ITEM.get());
                out.accept(FILTER_TUBE_ITEM.get());
                out.accept(PUMP_ITEM.get());
                out.accept(SIPHON_ITEM.get());
                out.accept(STARSILVER_INGOT.get());
                out.accept(RITUAL_MATRIX_ITEM.get());
                out.accept(PEDESTAL_ITEM.get());
                out.accept(STARSILVER_SHAFT.get());
                out.accept(STARSILVER_CAP.get());
                out.accept(STARSILVER_SWORD.get());
                out.accept(STARSILVER_PICKAXE.get());
                out.accept(STARSILVER_AXE.get());
                out.accept(STARSILVER_SHOVEL.get());
                STARSILVER_ARMOR_ITEMS.values().forEach(i -> out.accept(i.get()));
                ARCANIST_ARMOR_ITEMS.values().forEach(i -> out.accept(i.get()));
                ASH_ARMOR_ITEMS.values().forEach(i -> out.accept(i.get()));
                out.accept(FROST_ANTLER.get());
                out.accept(FROST_ANTLER_HELM.get());
                out.accept(LYNX_PELT.get());
                out.accept(LYNX_HOOD.get());
                out.accept(BRUIN_FUR.get());
                out.accept(BRUIN_MANTLE.get());
                for (var i : java.util.List.of(LUMINITE_DAGGER, STORM_QUARTZ_SPEAR, BLIGHTGLASS_SCYTHE, ASH_IRON_HAMMER, PRISMATITE_BOW,
                        AMBER_PICKAXE, AMBER_AXE, AMBER_SHOVEL, AMBER_CHARM, THRESHOLD_SPEAR, JELLY_WHIP, TOLL_FLAIL, NEEDLE_RAPIER, SWARM_SCEPTER))
                    out.accept(i.get());
                out.accept(ETHER_STEEL_INGOT.get());
                out.accept(FOCUS_FORGE_ITEM.get());
                out.accept(ETHER_BATTERY.get());
                out.accept(ETHER_STEEL_SHAFT.get());
                out.accept(ETHER_STEEL_CAP.get());
                out.accept(StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.ETHER_STEEL, StaffParts.BALANCED, 250f));
                out.accept(ETHER_STEEL_PICKAXE.get());
                out.accept(ETHER_STEEL_AXE.get());
                out.accept(ETHER_STEEL_SHOVEL.get());
                out.accept(ETHER_STEEL_SWORD.get());
                ETHER_STEEL_ARMOR_ITEMS.values().forEach(i -> out.accept(i.get()));
                out.accept(StaffItem.assemble(StaffParts.Shaft.STARSILVER, StaffParts.Cap.STARSILVER, StaffParts.BALANCED, 120f));
                out.accept(StaffItem.assemble(StaffParts.Shaft.SILVERWOOD, StaffParts.Cap.GOLD, StaffParts.BALANCED, 75f));
                out.accept(ABSORBER_TOTEM_ITEM.get());
                out.accept(PURITY_WARD_ITEM.get());
                out.accept(EMPTY_CORE.get());
                out.accept(CLEAR_MIND.get());
                out.accept(CORRUPTED_BEAST_EGG.get());
                out.accept(WHISPERER_EGG.get());
                out.accept(CREEPING_SLIME_EGG.get());
                out.accept(TUMOR_EGG.get());
                out.accept(ETHER_MOTH_EGG.get());
                out.accept(SHARDBACK_EGG.get());
                out.accept(STORM_WISP_EGG.get());
                out.accept(GROVE_KEEPER_EGG.get());
                out.accept(VOID_RAY_EGG.get());
                out.accept(MOSSBACK_EGG.get());
                out.accept(VEIL_STALKER_EGG.get());
                out.accept(PRISM_JELLY_EGG.get());
                out.accept(ASH_REVENANT_EGG.get());
                out.accept(MIRE_LURKER_EGG.get());
                out.accept(WANDERING_ARCANIST_EGG.get());
                out.accept(LIVING_TOME_EGG.get());
                out.accept(HONEY_BRUIN_EGG.get());
                out.accept(SUN_SCARAB_EGG.get());
                out.accept(FROST_STAG_EGG.get());
                out.accept(MIST_HERON_EGG.get());
                out.accept(MOON_LYNX_EGG.get());
                out.accept(BOND_CHARM.get());
                out.accept(RAY_HARNESS.get());
                out.accept(VEIL_SILK.get());
                out.accept(SILENT_DUST.get());
                out.accept(NODE_CORE.get());
                GOLEM_SHELL_ITEMS.values().forEach(i -> out.accept(i.get()));
                GOLEM_CORES.values().forEach(i -> out.accept(i.get()));
                out.accept(GOLEM_STAFF.get());
                GOLEM_SEAL_ITEMS.values().forEach(i -> out.accept(i.get()));
                GOLEM_UPGRADES.values().forEach(i -> out.accept(i.get()));
                params.holders().lookup(ESSENCE_KEY).ifPresent(lookup -> lookup.listElementIds()
                        .map(ResourceKey::location).sorted()
                        .forEach(id -> out.accept(EssenceCrystalItem.of(id))));
            })
            .build());

    public static void register(IEventBus bus) {
        PARTICLES.register(bus);
        ARMOR_MATERIALS.register(bus);
        MOB_EFFECTS.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        ATTACHMENTS.register(bus);
        COMPONENTS.register(bus);
        RECIPE_TYPES.register(bus);
        RECIPE_SERIALIZERS.register(bus);
        SOUNDS.register(bus);
        TABS.register(bus);
        ENTITIES.register(bus);
        FEATURES.register(bus);
        STRUCTURE_TYPES.register(bus);
        STRUCTURE_PIECES.register(bus);
        MENUS.register(bus);
        PLACEMENT_MODIFIERS.register(bus);
        TREE_DECORATORS.register(bus);
    }
}
