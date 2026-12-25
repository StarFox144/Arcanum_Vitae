package arcanum;

import arcanum.core.Config;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.essence.Essence;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;
import org.slf4j.Logger;

/** Точка входа Arcanum Vitae. Этап MVP: тир 0 «Пробуждение». */
@Mod(ArcanumMod.ID)
public final class ArcanumMod {
    public static final String ID = "arcanum";
    public static final Logger LOG = LogUtils.getLogger();

    public ArcanumMod(IEventBus modBus, ModContainer container) {
        Reg.register(modBus);
        arcanum.tower.Alchemist.register(modBus);
        modBus.addListener(Net::register);
        modBus.addListener(arcanum.world.Silverwood::setup);
        modBus.addListener(arcanum.underside.flora.Veilwood::setup);
        modBus.addListener(arcanum.world.honey.HoneyForest::setup);
        modBus.addListener(arcanum.logistics.EssenceHandler::register);
        modBus.addListener(arcanum.machine.Machines::register);
        modBus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent e) -> {
            e.put(arcanum.core.Reg.CORRUPTED_BEAST.get(), arcanum.mob.CorruptedBeast.attributes().build());
            e.put(arcanum.core.Reg.WHISPERER.get(), arcanum.mob.Whisperer.attributes().build());
            e.put(arcanum.core.Reg.CREEPING_SLIME.get(), net.minecraft.world.entity.monster.Monster.createMonsterAttributes().build());
            e.put(arcanum.core.Reg.TUMOR.get(), arcanum.mob.Tumor.attributes().build());
            e.put(arcanum.core.Reg.ETHER_MOTH.get(), arcanum.mob.EtherMoth.attributes().build());
            e.put(arcanum.core.Reg.SHARDBACK.get(), arcanum.mob.Shardback.attributes().build());
            e.put(arcanum.core.Reg.STORM_WISP.get(), arcanum.mob.StormWisp.attributes().build());
            e.put(arcanum.core.Reg.GROVE_KEEPER.get(), arcanum.mob.GroveKeeper.attributes().build());
            e.put(arcanum.core.Reg.VOID_RAY.get(), arcanum.mob.VoidRay.attributes().build());
            e.put(arcanum.core.Reg.MOSSBACK.get(), arcanum.mob.Mossback.attributes().build());
            e.put(arcanum.core.Reg.VEIL_STALKER.get(), arcanum.mob.VeilStalker.attributes().build());
            e.put(arcanum.core.Reg.PRISM_JELLY.get(), arcanum.mob.PrismJelly.attributes().build());
            e.put(arcanum.core.Reg.ASH_REVENANT.get(), arcanum.mob.AshRevenant.attributes().build());
            e.put(arcanum.core.Reg.MIRE_LURKER.get(), arcanum.mob.MireLurker.attributes().build());
            e.put(arcanum.core.Reg.WANDERING_ARCANIST.get(), arcanum.mob.WanderingArcanist.attributes().build());
            e.put(arcanum.core.Reg.LIVING_TOME.get(), arcanum.mob.LivingTome.attributes().build());
            e.put(arcanum.core.Reg.HONEY_BRUIN.get(), arcanum.mob.HoneyBruin.attributes().build());
            e.put(arcanum.core.Reg.SUN_SCARAB.get(), arcanum.mob.SunScarab.attributes().build());
            e.put(arcanum.core.Reg.FROST_STAG.get(), arcanum.mob.FrostStag.attributes().build());
            e.put(arcanum.core.Reg.MIST_HERON.get(), arcanum.mob.MistHeron.attributes().build());
            e.put(arcanum.core.Reg.MOON_LYNX.get(), arcanum.mob.MoonLynx.attributes().build());
            e.put(arcanum.core.Reg.GOLEM.get(), arcanum.golem.GolemEntity.attributes().build());
            e.put(arcanum.core.Reg.THRESHOLD_GUARDIAN.get(), arcanum.boss.ThresholdGuardian.attributes().build());
            e.put(arcanum.core.Reg.THRESHOLD_SENTINEL.get(), arcanum.boss.ThresholdSentinel.attributes().build());
            e.put(arcanum.core.Reg.MOTHER_OF_SLIME.get(), arcanum.boss.MotherOfSlime.attributes().build());
            e.put(arcanum.core.Reg.SLIME_DAUGHTER.get(), arcanum.boss.SlimeDaughter.attributes().build());
            e.put(arcanum.core.Reg.SLIME_BUBBLE.get(), arcanum.boss.SlimeBubble.attributes().build());
            e.put(arcanum.core.Reg.SLIME_TENDRIL.get(), arcanum.boss.SlimeTendril.attributes().build());
            e.put(arcanum.core.Reg.CHOIR_SINGER.get(), arcanum.boss.ChoirSinger.attributes().build());
            e.put(arcanum.core.Reg.WORLD_WEAVER.get(), arcanum.boss.WorldWeaver.attributes().build());
            e.put(arcanum.core.Reg.HIVE_QUEEN.get(), arcanum.boss.HiveQueen.attributes().build());
            e.put(arcanum.core.Reg.HIVE_GUARD.get(), arcanum.boss.HiveGuard.attributes().build());
            e.put(arcanum.core.Reg.MAD_MAGE.get(), arcanum.boss.MadMage.attributes().build());
            e.put(arcanum.core.Reg.MAGE_DOUBLE.get(), arcanum.boss.MageDouble.attributes().build());
        });
        // Естественный спавн в «Пустоши Скверны» (13.2): правила места и конфиг corruption.mobs.
        modBus.addListener((net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent e) -> {
            var op = net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent.Operation.REPLACE;
            var ground = net.minecraft.world.entity.SpawnPlacementTypes.ON_GROUND;
            var height = net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
            e.register(arcanum.core.Reg.CREEPING_SLIME.get(), ground, height, (type, level, reason, pos, rnd) -> arcanum.core.Config.CORRUPTION_MOBS.get()
                    && level.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL
                    && net.minecraft.world.entity.Mob.checkMobSpawnRules(type, level, reason, pos, rnd), op);
            e.register(arcanum.core.Reg.WHISPERER.get(), ground, height, (type, level, reason, pos, rnd) -> arcanum.core.Config.CORRUPTION_MOBS.get()
                    && net.minecraft.world.entity.monster.Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd), op);
            e.register(arcanum.core.Reg.CORRUPTED_BEAST.get(), ground, height, (type, level, reason, pos, rnd) -> arcanum.core.Config.CORRUPTION_MOBS.get()
                    && net.minecraft.world.entity.monster.Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd), op);
            // существа мира (п. 4.75): где и когда — в checkSpawn каждого; в какие биомы — biome_modifier/fauna_*.json
            e.register(arcanum.core.Reg.ETHER_MOTH.get(), ground, height, arcanum.mob.EtherMoth::checkSpawn, op);
            e.register(arcanum.core.Reg.SHARDBACK.get(), ground, height, arcanum.mob.Shardback::checkSpawn, op);
            e.register(arcanum.core.Reg.STORM_WISP.get(), ground, height, arcanum.mob.StormWisp::checkSpawn, op);
            e.register(arcanum.core.Reg.GROVE_KEEPER.get(), ground, height, arcanum.mob.GroveKeeper::checkSpawn, op);
            // обитатели Изнанки (п. 4.101): какие в каком краю — spawners биомов из GenUnderside
            e.register(arcanum.core.Reg.MOSSBACK.get(), ground, height, arcanum.mob.Mossback::checkSpawn, op);
            e.register(arcanum.core.Reg.VEIL_STALKER.get(), ground, height, arcanum.mob.VeilStalker::checkSpawn, op);
            e.register(arcanum.core.Reg.PRISM_JELLY.get(), net.minecraft.world.entity.SpawnPlacementTypes.NO_RESTRICTIONS, height, arcanum.mob.PrismJelly::checkSpawn, op);
            e.register(arcanum.core.Reg.ASH_REVENANT.get(), ground, height, arcanum.mob.AshRevenant::checkSpawn, op);
            e.register(arcanum.core.Reg.MIRE_LURKER.get(), ground, height, arcanum.mob.MireLurker::checkSpawn, op);
            // звери дальних земель (п. 4.102): в какие биомы — biome_modifier/fauna_*.json и спаунеры медового леса
            e.register(arcanum.core.Reg.HONEY_BRUIN.get(), ground, height, arcanum.mob.HoneyBruin::checkSpawn, op);
            e.register(arcanum.core.Reg.SUN_SCARAB.get(), ground, height, arcanum.mob.SunScarab::checkSpawn, op);
            e.register(arcanum.core.Reg.FROST_STAG.get(), ground, height, arcanum.mob.FrostStag::checkSpawn, op);
            e.register(arcanum.core.Reg.MIST_HERON.get(), ground, height, arcanum.mob.MistHeron::checkSpawn, op);
            e.register(arcanum.core.Reg.MOON_LYNX.get(), ground, height, arcanum.mob.MoonLynx::checkSpawn, op);
        });
        // Эссенции — динамический реестр: data/<ns>/arcanum/essence/*.json, синхронизируется с клиентом.
        modBus.addListener((DataPackRegistryEvent.NewRegistry e) ->
                e.dataPackRegistry(Reg.ESSENCE_KEY, Essence.CODEC, Essence.CODEC));
        container.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    public static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
