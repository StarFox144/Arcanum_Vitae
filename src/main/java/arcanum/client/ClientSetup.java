package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.content.CrucibleBlockEntity;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.research.Scanning;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** Клиентские регистрации на шине мода: цвета, рендеры, экраны, клавиши и слои HUD. */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientSetup {
    private ClientSetup() {}

    /** Изнанка: id совпадает с полем effects в dimension_type/underside.json. */
    @SubscribeEvent
    static void onDimensionEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(ArcanumMod.rl("underside"), new UndersideEffects());
    }

    @SubscribeEvent
    static void onBlockColors(RegisterColorHandlersEvent.Block event) {
        // Обивка и ковёр (п. 4.128) — цветом красителя.
        event.register((state, getter, pos, tintIndex) -> tintIndex == 0 ? state.getValue(arcanum.decor.SeatBlock.COLOR).getTextureDiffuseColor() & 0xFFFFFF : 0xFFFFFF,
                Reg.MAGE_ARMCHAIR.get(), Reg.MAGE_BENCH.get(), Reg.STARRY_RUG.get());
        // Эссенцвет (п. 4.143): лепестки в цвет эссенции (0), их светлые кончики (1).
        event.register((state, getter, pos, tintIndex) -> GardenFx.tint(getter, pos, tintIndex), Reg.ESSENCE_FLOWER.get());
        // Цвет воды в тигле = смесь цветов эссенций, взвешенная по количеству (раздел 9.3 плана).
        event.register((state, getter, pos, tintIndex) -> {
            if (getter == null || pos == null || Minecraft.getInstance().level == null) return Essences.WATER_COLOR;
            if (getter.getBlockEntity(pos) instanceof CrucibleBlockEntity be) {
                if (be.brew() != null) return be.brew().color;
                return Essences.mixColor(Minecraft.getInstance().level.registryAccess(), be.solution(), 40);
            }
            return Essences.WATER_COLOR;
        }, Reg.CRUCIBLE.get());
        // Оболочка голема (п. 4.113): камень ядра — цветом вставленного ядра, как потом у самого голема.
        event.register((state, getter, pos, tintIndex) -> {
            var core = arcanum.golem.GolemShellBlock.core(state);
            return core == null ? 0xFFFFFF : GolemRenderer.glow(core, false) & 0xFFFFFF;
        }, Reg.GOLEM_SHELLS.values().stream().map(java.util.function.Supplier::get).toArray(net.minecraft.world.level.block.Block[]::new));
        // Банка эссенции: жидкость (tintindex 0) — цвет её эссенции (12.2).
        event.register((state, getter, pos, tintIndex) -> {
            Minecraft mc = Minecraft.getInstance();
            if (getter == null || pos == null || mc.level == null) return 0xFFFFFF;
            if (getter.getBlockEntity(pos) instanceof arcanum.logistics.EssenceJarBlockEntity jar && jar.essence() != null) {
                return Essences.color(mc.level.registryAccess(), jar.essence());
            }
            return 0xFFFFFF;
        }, Reg.ESSENCE_JAR.get());
        // Фильтрующая трубка: поясок (tintindex 0) — цвет эссенции фильтра, без фильтра — белый.
        event.register((state, getter, pos, tintIndex) -> {
            Minecraft mc = Minecraft.getInstance();
            if (getter == null || pos == null || mc.level == null) return 0xFFFFFF;
            if (getter.getBlockEntity(pos) instanceof arcanum.logistics.TubeBlockEntity tube && tube.filter() != null) {
                return Essences.color(mc.level.registryAccess(), tube.filter());
            }
            return 0xFFFFFF;
        }, Reg.FILTER_TUBE.get());
        // Печать-метка: знак (tintindex 0) — цвет её канала.
        event.register((state, getter, pos, tintIndex) -> tintIndex == 0
                        ? net.minecraft.world.item.DyeColor.byId(state.getValue(arcanum.golem.GolemSealBlock.COLOR)).getTextureDiffuseColor() & 0xFFFFFF
                        : 0xFFFFFF,
                Reg.GOLEM_SEALS.values().stream().map(net.neoforged.neoforge.registries.DeferredBlock::get)
                        .toArray(net.minecraft.world.level.block.Block[]::new));
    }

    /** На записанном чертеже — маленький образ того, что по нему выйдет (п. 4.133). */
    @SubscribeEvent
    static void onItemDecorations(net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent event) {
        event.register(Reg.BLUEPRINT.get(), (g, font, stack, x, y) -> {
            var print = arcanum.machine.BlueprintItem.of(stack);
            if (print == null) return false;
            g.pose().pushPose();
            g.pose().translate(x + 6.5f, y + 6f, 60);
            g.pose().scale(0.6f, 0.6f, 0.6f);
            g.renderFakeItem(print.result(), 0, 0);
            g.pose().popPose();
            return false;
        });
    }

    @SubscribeEvent
    static void onItemColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, tintIndex) -> {
            if (tintIndex != 0 || !(stack.getItem() instanceof net.minecraft.world.item.BlockItem item)) return 0xFFFFFFFF;
            var own = stack.getOrDefault(net.minecraft.core.component.DataComponents.BLOCK_STATE, net.minecraft.world.item.component.BlockItemStateProperties.EMPTY)
                    .get(arcanum.decor.SeatBlock.COLOR);
            return 0xFF000000 | (own != null ? own : item.getBlock().defaultBlockState().getValue(arcanum.decor.SeatBlock.COLOR)).getTextureDiffuseColor();
        }, Reg.MAGE_ARMCHAIR.get(), Reg.MAGE_BENCH.get(), Reg.STARRY_RUG.get());
        // Ковёр-самолёт (п. 4.146): ткань — в цвет краски, золотая вышивка — своя.
        event.register((stack, tintIndex) -> tintIndex == 0 ? 0xFF000000 | arcanum.angling.CarpetItem.color(stack).getTextureDiffuseColor() : 0xFFFFFFFF, Reg.FLYING_CARPET_ITEM.get());
        // Кристалл эссенции: камень (слой 0) — в цвет эссенции, метка-знак (слой 1, п. 4.62) — своими цветами.
        event.register((stack, tintIndex) -> {
            ResourceLocation essence = EssenceCrystalItem.essenceOf(stack);
            Minecraft mc = Minecraft.getInstance();
            if (tintIndex != 0 || essence == null || mc.level == null) return 0xFFFFFFFF;
            return 0xFF000000 | Essences.color(mc.level.registryAccess(), essence);
        }, Reg.ESSENCE_CRYSTAL.get());
        // Семя эссенцвета (п. 4.143): скорлупа в цвет эссенции, искра внутри светлее.
        event.register((stack, tintIndex) -> {
            ResourceLocation essence = stack.get(Reg.ESSENCE_COMPONENT.get());
            Minecraft mc = Minecraft.getInstance();
            if (tintIndex > 1 || essence == null || mc.level == null) return 0xFFFFFFFF;
            return 0xFF000000 | GardenFx.shade(Essences.color(mc.level.registryAccess(), essence), tintIndex);
        }, Reg.ESSENCE_SEED.get());
        // Путевая руна (п. 4.124): знак — в цвет запомненных врат, у пустой — бледный.
        event.register((stack, tintIndex) -> {
            var mark = stack.get(Reg.GATE_MARK.get());
            return tintIndex != 1 ? 0xFFFFFFFF : mark == null ? 0xFF8E88A8 : 0xFF000000 | mark.color();
        }, Reg.PATH_RUNE.get());
        // Посох: сердечник в цвет его эссенции — слой 1 значка (п. 4.56) и материал t0 3D-модели (tintindex 2).
        event.register((stack, tintIndex) -> {
            Minecraft mc = Minecraft.getInstance();
            if ((tintIndex != 1 && tintIndex != 2) || mc.level == null) return 0xFFFFFFFF;
            return 0xFF000000 | StaffItem.coreColor(stack, mc.level.registryAccess());
        }, Reg.STAFF.get());
        event.register((stack, tintIndex) -> {
            Minecraft mc = Minecraft.getInstance();
            var d = arcanum.logistics.EssenceJarItem.data(stack);
            if (tintIndex != 0 || mc.level == null || d.isEmpty()) return 0xFFFFFFFF;
            return 0xFF000000 | Essences.color(mc.level.registryAccess(), d.essence().get());
        }, Reg.ESSENCE_JAR_ITEM.get());
        // Кулон уз с фамильяром (п. 4.121): камень — в цвет зверя.
        event.register((stack, tintIndex) -> {
            var kind = arcanum.familiar.BondCharmItem.kind(stack);
            return tintIndex != 1 || kind == null ? 0xFFFFFFFF : 0xFF000000 | kind.color;
        }, Reg.BOND_CHARM.get());
    }

    @SubscribeEvent
    static void onParticles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(Reg.ESSENCE_PARTICLE.get(), s -> new ArcanumParticles.Provider(s, ArcanumParticles.Essence::new));
        event.registerSpriteSet(Reg.CORRUPTION_PARTICLE.get(), s -> new ArcanumParticles.Provider(s, ArcanumParticles.Corruption::new));
        event.registerSpriteSet(Reg.RUNE_PARTICLE.get(), s -> new ArcanumParticles.Provider(s, ArcanumParticles.Rune::new));
        event.registerSpriteSet(Reg.SPARK_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Spark::new));
        event.registerSpriteSet(Reg.GLYPH_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Glyph::new));
        event.registerSpriteSet(Reg.RING_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Ring::new));
        event.registerSpriteSet(Reg.PUFF_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Puff::new));
        event.registerSpriteSet(Reg.CIRCLE_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Circle::new));
        event.registerSpriteSet(Reg.GLOW_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Glow::new));
        event.registerSpriteSet(Reg.BOLT_FX.get(), s -> new FxParticles.Provider(s, (l, x, y, z, dx, dy, dz, sp, c) ->
                new FxParticles.Bolt(l, x, y, z, dx, dy, dz, sp, c, true)));
        event.registerSpriteSet(Reg.BEAM_FX.get(), s -> new FxParticles.Provider(s, (l, x, y, z, dx, dy, dz, sp, c) ->
                new FxParticles.Bolt(l, x, y, z, dx, dy, dz, sp, c, false)));
        event.registerSpriteSet(Reg.CRESCENT_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Crescent::new));
        event.registerSpriteSet(Reg.METEOR_FX.get(), s -> new FxParticles.Provider(s, FxParticles.Meteor::new));
        event.registerSpriteSet(Reg.DROP_FX.get(), s -> new FxParticles.Provider(s, MatterParticles.Drop::new));
        event.registerSpriteSet(Reg.BUBBLE_FX.get(), s -> new FxParticles.Provider(s, MatterParticles.Bubble::new));
        event.registerSpriteSet(Reg.PETAL_FX.get(), s -> new FxParticles.Provider(s, MatterParticles.Petal::new));
        event.registerSpriteSet(Reg.HEART_FX.get(), s -> new FxParticles.Provider(s, MatterParticles.Heart::new));
        event.registerSpriteSet(Reg.FLAKE_FX.get(), s -> new FxParticles.Provider(s, MatterParticles.Flake::new));
        event.registerSpriteSet(Reg.SHARD_FX.get(), s -> new FxParticles.Provider(s, MatterParticles.Shard::new));
    }

    /** Аксессуары на персонаже (п. 4.63) — у обеих моделей игрока, широкой и тонкой. */
    @SubscribeEvent
    @SuppressWarnings("unchecked")
    static void onLayers(EntityRenderersEvent.AddLayers event) {
        for (var model : event.getSkins()) {
            if (event.getSkin(model) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer r) {
                r.addLayer(new AccessoryLayer(r, event.getContext().getItemInHandRenderer()));
                r.layers.add(0, new SkinDetails(r)); // раньше брони: тень капюшона ложится поверх глаз (п. 4.122)
            }
        }
    }

    @SubscribeEvent
    static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
        DecorRenderer.register(event);
        event.registerEntityRenderer(Reg.AURA_NODE.get(), AuraNodeRenderer::new);
        event.registerEntityRenderer(Reg.SPARK.get(), SparkRenderer::new);
        arcanum.staff.SparkProjectile.trail = SigilFx::sparkTrail;
        event.registerEntityRenderer(Reg.WISP.get(), ctx -> new GlowRenderer<>(ctx, 0xFFF0B0, 0.8f));
        // Порченые мобы — на GeckoLib (п. 4.54): окрасы, рога и размер по UUID, причуды, вздрагивание.
        event.registerEntityRenderer(Reg.CORRUPTED_BEAST.get(), ctx -> new BossGeoRenderer<arcanum.mob.CorruptedBeast>(ctx, "corrupted_beast",
                "corrupted_beast", 1f, 0.7f).textures("corrupted_beast", "corrupted_beast_ash", "corrupted_beast_blight")
                .oneOf("horns_a", "horns_b").jitter(0.12f));
        // Шепчущий виден только в Монокле (13.3).
        event.registerEntityRenderer(Reg.WHISPERER.get(), ctx -> new BossGeoRenderer<arcanum.mob.Whisperer>(ctx, "whisperer", "whisperer", 1f, 0f)
                .textures("whisperer", "whisperer_violet").jitter(0.06f)
                .visibleWhen(e -> Minecraft.getInstance().player != null && arcanum.research.Scanning.hasMonocle(Minecraft.getInstance().player)));
        event.registerEntityRenderer(Reg.CREEPING_SLIME.get(), ctx -> new BossGeoRenderer.Slimy<>(ctx, "creeping_slime", 0.25f));
        event.registerEntityRenderer(Reg.TUMOR.get(), ctx -> new BossGeoRenderer<arcanum.mob.Tumor>(ctx, "tumor", "tumor", 1f, 0.8f).jitter(0.1f).custom(BossGeoRenderer.watchfulStalks(3, 14)));
        // Существа мира (п. 4.75): окрасы по UUID, у Друзника — по стихии, скат клонится носом по движению.
        event.registerEntityRenderer(Reg.ETHER_MOTH.get(), ctx -> new BossGeoRenderer<arcanum.mob.EtherMoth>(ctx, "ether_moth", "ether_moth", 1.35f, 0.25f)
                .textures("ether_moth", "ether_moth_azure", "ether_moth_violet").bank(28f).jitter(0.12f)
                .hideWhen(e -> !e.isBonded(), "kit_charm"));
        event.registerEntityRenderer(Reg.SHARDBACK.get(), ctx -> new BossGeoRenderer<arcanum.mob.Shardback>(ctx, "shardback", "shardback_terra", 1f, 0.7f)
                .textures("shardback_ignis", "shardback_aqua", "shardback_terra", "shardback_ventus", "shardback_ordo", "shardback_chaos")
                .skinBy(arcanum.mob.Shardback::elementIndex).jitter(0.1f));
        event.registerEntityRenderer(Reg.STORM_WISP.get(), ctx -> new BossGeoRenderer<arcanum.mob.StormWisp>(ctx, "storm_wisp", "storm_wisp", 1f, 0f)
                .textures("storm_wisp", "storm_wisp_violet").bank(18f).jitter(0.08f));
        event.registerEntityRenderer(Reg.GROVE_KEEPER.get(), ctx -> new BossGeoRenderer<arcanum.mob.GroveKeeper>(ctx, "grove_keeper", "grove_keeper", 0.85f, 1.1f)
                .textures("grove_keeper", "grove_keeper_oak", "grove_keeper_autumn").jitter(0.08f));
        event.registerEntityRenderer(Reg.VOID_RAY.get(), ctx -> new BossGeoRenderer<arcanum.mob.VoidRay>(ctx, "void_ray", "void_ray", 1f, 0f)
                .textures("void_ray", "void_ray_abyss").pitchWithMotion().bank(32f).jitter(0.12f)
                .hideWhen(e -> !e.isBonded(), "kit_collar").hideWhen(e -> !e.bond().saddled(), "kit_harness"));
        // Обитатели Изнанки (п. 4.101): у мохоспина состриженный мох прячется (вместо сада — щетинка), детёныши мельче;
        // ловчий, медуза и тинник — с полупрозрачными вуалями и студнем
        event.registerEntityRenderer(Reg.MOSSBACK.get(), ctx -> new BossGeoRenderer<arcanum.mob.Mossback>(ctx, "mossback", "mossback", 1f, 0.9f)
                .textures("mossback", "mossback_lichen", "mossback_rust").jitter(0.08f)
                .hideWhen(arcanum.mob.Mossback::isSheared, "garden").hideWhen(e -> !e.isSheared(), "stubble"));
        event.registerEntityRenderer(Reg.VEIL_STALKER.get(), ctx -> new BossGeoRenderer<arcanum.mob.VeilStalker>(ctx, "veil_stalker", "veil_stalker", 1f, 0.5f)
                .textures("veil_stalker", "veil_stalker_pale").translucent(e -> -1).jitter(0.08f));
        event.registerEntityRenderer(Reg.PRISM_JELLY.get(), ctx -> new BossGeoRenderer<arcanum.mob.PrismJelly>(ctx, "prism_jelly", "prism_jelly", 1f, 0f)
                .textures("prism_jelly", "prism_jelly_rose").translucent(e -> -1).minLight(10).jitter(0.12f));
        event.registerEntityRenderer(Reg.ASH_REVENANT.get(), ctx -> new BossGeoRenderer<arcanum.mob.AshRevenant>(ctx, "ash_revenant", "ash_revenant", 1f, 0.7f)
                .textures("ash_revenant", "ash_revenant_bronze").jitter(0.05f));
        event.registerEntityRenderer(Reg.MIRE_LURKER.get(), ctx -> new BossGeoRenderer<arcanum.mob.MireLurker>(ctx, "mire_lurker", "mire_lurker", 1f, 0.8f)
                .textures("mire_lurker", "mire_lurker_bog").translucent(e -> -1).minLight(6).jitter(0.1f));
        // Звери дальних земель (п. 4.102): шар скарабея виден всегда (ночью он под ним тлеет); рысь под пеленой почти прозрачна
        event.registerEntityRenderer(Reg.WANDERING_ARCANIST.get(), ctx -> new BossGeoRenderer<arcanum.mob.WanderingArcanist>(ctx, "wandering_arcanist", "wandering_arcanist", 1f, 0.45f)
                .textures("wandering_arcanist", "wandering_arcanist_ochre"));
        event.registerEntityRenderer(Reg.LIVING_TOME.get(), ctx -> new BossGeoRenderer<arcanum.mob.LivingTome>(ctx, "living_tome", "living_tome", 1f, 0.3f)
                .textures("living_tome", "living_tome_teal").bank(14f).jitter(0.06f));
        event.registerEntityRenderer(Reg.HONEY_BRUIN.get(), ctx -> new BossGeoRenderer<arcanum.mob.HoneyBruin>(ctx, "honey_bruin", "honey_bruin", 1f, 0.9f)
                .textures("honey_bruin", "honey_bruin_dark", "honey_bruin_pale").jitter(0.08f));
        event.registerEntityRenderer(Reg.SUN_SCARAB.get(), ctx -> new BossGeoRenderer<arcanum.mob.SunScarab>(ctx, "sun_scarab", "sun_scarab", 1f, 0.6f)
                .textures("sun_scarab", "sun_scarab_ruby", "sun_scarab_azure").jitter(0.08f));
        event.registerEntityRenderer(Reg.FROST_STAG.get(), ctx -> new BossGeoRenderer<arcanum.mob.FrostStag>(ctx, "frost_stag", "frost_stag", 1f, 0.7f)
                .textures("frost_stag", "frost_stag_dusk").jitter(0.08f)
                .hideWhen(e -> !e.isBonded(), "kit_collar").hideWhen(e -> !e.bond().saddled(), "kit_saddle", "kit_bridle"));
        event.registerEntityRenderer(Reg.MIST_HERON.get(), ctx -> new BossGeoRenderer<arcanum.mob.MistHeron>(ctx, "mist_heron", "mist_heron", 1f, 0.4f)
                .textures("mist_heron", "mist_heron_slate").bank(30f).jitter(0.06f)
                .hideWhen(e -> !e.isFlying(), "wing_r", "wing_l").hideWhen(arcanum.mob.MistHeron::isFlying, "folded_r", "folded_l")
                .hideWhen(e -> !e.isBonded(), "kit_collar"));
        event.registerEntityRenderer(Reg.MOON_LYNX.get(), ctx -> new BossGeoRenderer<arcanum.mob.MoonLynx>(ctx, "moon_lynx", "moon_lynx", 1f, 0.5f)
                .textures("moon_lynx", "moon_lynx_shadow").translucent(e -> e.isVeiled() ? 0x30FFFFFF : -1).jitter(0.08f)
                .hideWhen(e -> !e.isBonded(), "kit_collar"));
        event.registerEntityRenderer(Reg.HONEY_GLOB.get(), ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx, 1.3f, false));
        event.registerEntityRenderer(Reg.PRISM_SHARD.get(), ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx, 1.3f, true));
        event.registerEntityRenderer(Reg.MIRE_SPIT.get(), ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx, 1.5f, false));
        event.registerEntityRenderer(Reg.GOLEM.get(), GolemRenderer::new);
        // Боссы — на GeckoLib (п. 4.50): кости, ключевые кадры с плавными переходами, удары и заклинания по сигналу сервера.
        // Страж и часовые — одна модель (п. 4.54); у часовых нет короны, обелисков и камней на орбите.
        // п. 4.86: в фазе 3 Страж сбрасывает доспех — плиты (armor) пропадают, их обломки (shards) кружат вокруг;
        // у привратников — своя модель
        event.registerEntityRenderer(Reg.THRESHOLD_GUARDIAN.get(), ctx -> new BossGeoRenderer<arcanum.boss.ThresholdGuardian>(ctx,
                "threshold_guardian", "construct_guardian", 1.6f, 1.4f).hideWhen(arcanum.boss.ThresholdGuardian::shed, "armor", "pauldron_r", "pauldron_l", "kneeplate_r", "kneeplate_l")
                .hideWhen(e -> !e.shed(), "shards").hideWhen(e -> !e.holding(), "boulder"));
        event.registerEntityRenderer(Reg.THRESHOLD_SENTINEL.get(), ctx -> new BossGeoRenderer<arcanum.boss.ThresholdSentinel>(ctx,
                "threshold_sentinel", "construct_sentinel", 1.1f, 0.6f));
        event.registerEntityRenderer(Reg.RUNE_ANCHOR.get(), BossRenderers.AnchorRenderer::new);
        event.registerEntityRenderer(Reg.GUARDIAN_BOULDER.get(), BossRenderers.BoulderRenderer::new);
        // п. 4.82: Матерь и дочери — девы из студня (полупрозрачные); растворённая в полу Матерь не видна
        event.registerEntityRenderer(Reg.MOTHER_OF_SLIME.get(), ctx -> new BossGeoRenderer<arcanum.boss.MotherOfSlime>(ctx, "mother_of_slime",
                "mother_of_slime", 1.4f, 1.2f).translucent(e -> -1).visibleWhen(e -> !e.melted()).minLight(10));
        // п. 4.83: у каждой дочери своя модель и свой окрас
        event.registerEntityRenderer(Reg.SLIME_DAUGHTER.get(), ctx -> new BossGeoRenderer<arcanum.boss.SlimeDaughter>(ctx, "slime_daughter_caustic",
                "slime_daughter_caustic", 1.05f, 0.75f).textures("slime_daughter_caustic", "slime_daughter_mire", "slime_daughter_brood")
                .skinBy(e -> e.kind().ordinal()).modelBy(e -> "slime_daughter_" + e.kind().name().toLowerCase()).translucent(e -> -1).minLight(7));
        event.registerEntityRenderer(Reg.SLIME_GLOB.get(), ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx, 1.6f, false));
        // п. 4.88: пузырь (поймав, раздувается вокруг пойманного) и щупальце (пока пол пузырится — не видно)
        event.registerEntityRenderer(Reg.SLIME_BUBBLE.get(), BossRenderers.BubbleRenderer::new);
        event.registerEntityRenderer(Reg.SLIME_TENDRIL.get(), ctx -> new BossGeoRenderer<arcanum.boss.SlimeTendril>(ctx, "slime_tendril",
                "slime_tendril", 1.0f, 0.5f).translucent(e -> -1).visibleWhen(arcanum.boss.SlimeTendril::risen).minLight(9));
        // п. 4.85: у каждого голоса Хора своя модель и свой окрас; нота — только частицы
        event.registerEntityRenderer(Reg.CHOIR_SINGER.get(), ctx -> new BossGeoRenderer<arcanum.boss.ChoirSinger>(ctx, "choir_silencer",
                "choir_silencer", 1.35f, 0.5f).textures("choir_silencer", "choir_herald", "choir_healer").skinBy(e -> e.voice().ordinal())
                .modelBy(e -> e.voice().model()).translucent(e -> 0xF0FFFFFF).lean(16));
        event.registerEntityRenderer(Reg.CHOIR_NOTE.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(Reg.THROWN_SPEAR.get(), ThrownSpearRenderer::new); // п. 4.111
        event.registerEntityRenderer(Reg.WEAVER_SHUTTLE.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(Reg.WORLD_WEAVER.get(), ctx -> new BossGeoRenderer<arcanum.boss.WorldWeaver>(ctx, "world_weaver",
                "world_weaver", 1.65f, 1.0f).translucent(e -> 0xE8FFFFFF).hideWhen(arcanum.boss.WorldWeaver::shuttleOut, "shuttle").lean(13));
        // п. 4.125: Королева Улья (восковые щиты видны, только пока цел покров) и её стражи
        event.registerEntityRenderer(Reg.HIVE_QUEEN.get(), ctx -> new BossGeoRenderer<arcanum.boss.HiveQueen>(ctx, "hive_queen", "hive_queen", 1.8f, 1.15f)
                .hideWhen(e -> !e.shell(), "mantle").translucent(e -> -1).lean(10));
        event.registerEntityRenderer(Reg.HIVE_GUARD.get(), ctx -> new BossGeoRenderer<arcanum.boss.HiveGuard>(ctx, "hive_guard", "hive_guard", 1.05f, 0.35f)
                .translucent(e -> -1).bank(18f).jitter(0.1f));
        event.registerEntityRenderer(Reg.HIVE_STING.get(), HiveStingRenderer::new);
        // п. 4.140: Безумный маг — посох в правой руке, украденные печати картами вокруг; у зеркального двойника посох в левой
        event.registerEntityRenderer(Reg.MAD_MAGE.get(), ctx -> new BossGeoRenderer<arcanum.boss.MadMage>(ctx, "mad_mage", "mad_mage", 1.12f, 0.5f)
                .hideWhen(e -> e.card(0) == null, "card_0").hideWhen(e -> e.card(1) == null, "card_1")
                .hideWhen(e -> e.card(2) == null, "card_2").minLight(9).lean(9));
        event.registerEntityRenderer(Reg.MAGE_DOUBLE.get(), ctx -> new BossGeoRenderer<arcanum.boss.MageDouble>(ctx, "mage_double", "mage_double", 1.12f, 0.5f)
                .hideWhen(e -> true, "cards").minLight(9).lean(9));
        event.registerEntityRenderer(Reg.PAGE_BLADE.get(), PageBladeRenderer::new);
        event.registerEntityRenderer(Reg.FALLING_STAR.get(), net.minecraft.client.renderer.entity.NoopRenderer::new); // п. 4.142: след рисует EventSky
        arcanum.event.FallingStar.trail = EventSky::trail;
        // п. 4.146: ковёр-самолёт и звёздный поплавок
        event.registerEntityRenderer(Reg.FLYING_CARPET.get(), CarpetRenderer::new);
        event.registerEntityRenderer(Reg.STAR_HOOK.get(), HookRenderer::new);
        AnglingFx.init();
        event.registerEntityRenderer(Reg.THROWN_FLASK.get(), ctx -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(ctx, 1.1f, false));
        event.registerBlockEntityRenderer(Reg.AURAL_STAND_BE.get(), AuralStandRenderer::new);
        event.registerBlockEntityRenderer(Reg.GATE_BE.get(), ctx -> new GateRenderer());
        event.registerBlockEntityRenderer(Reg.MILLSTONES_BE.get(), ctx -> new MachineRenderer().as());
        event.registerBlockEntityRenderer(Reg.ETHER_FURNACE_BE.get(), ctx -> new MachineRenderer().as());
        event.registerBlockEntityRenderer(Reg.ASSEMBLY_STAND_BE.get(), ctx -> new MachineRenderer().as());
        event.registerBlockEntityRenderer(Reg.ORE_CALLER_BE.get(), ctx -> new MachineRenderer().as());
        event.registerBlockEntityRenderer(Reg.RUNE_REAPER_BE.get(), ctx -> new MachineRenderer().as());
        event.registerBlockEntityRenderer(Reg.THREAD_REEL_BE.get(), ctx -> new ThreadReelRenderer());
        event.registerBlockEntityRenderer(Reg.PEDESTAL_BE.get(), PedestalRenderer::new);
        event.registerBlockEntityRenderer(Reg.LOCK_PEDESTAL_BE.get(), LockPedestalRenderer::new);
        event.registerBlockEntityRenderer(Reg.ABYSS_WELL_BE.get(), ctx -> new AbyssMarks.Renderer<>(AbyssMarks::well, AbyssMarks::wellTick));
        event.registerBlockEntityRenderer(Reg.ABYSS_MARK_BE.get(), ctx -> new AbyssMarks.Renderer<>(AbyssMarks::mark, AbyssMarks::markTick));
    }

    @SubscribeEvent
    static void onLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
    }

    @SubscribeEvent
    static void onMenuScreens(RegisterMenuScreensEvent event) {
        event.register(Reg.ACCESSORY_MENU.get(), AccessoryScreen::new);
        event.register(Reg.RUNIC_MENU.get(), RunicWorkbenchScreen::new);
        event.register(Reg.MACHINE_MENU.get(), MachineScreen::new);
        event.register(Reg.BLUEPRINT_MENU.get(), BlueprintScreen::new);
        event.register(Reg.SEAL_MENU.get(), SealScreen::new);
        event.register(Reg.FOCUS_FORGE_MENU.get(), FocusForgeScreen::new);
        event.register(Reg.SIGIL_TABLE_MENU.get(), SigilTableScreen::new);
    }

    @SubscribeEvent
    static void onKeys(RegisterKeyMappingsEvent event) {
        event.register(StaffHud.NEXT_SIGIL);
        event.register(FamiliarHud.ABILITY);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        // Узлы видны и «щёлкаются» только через Монокль (раздел 7.3).
        AuraNode.clientCanSee = () -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.player != null && Scanning.hasMonocle(mc.player);
        };
        arcanum.familiar.Familiars.openCard = f -> Minecraft.getInstance().setScreen(new FamiliarScreen(f));
        // Модель посоха собирается из слоёв (раздел 27.1): древко и навершие выбираются переопределениями модели.
        event.enqueueWork(() -> {
            ItemProperties.register(Reg.STAFF.get(), ArcanumMod.rl("shaft"),
                    (stack, level, entity, seed) -> StaffItem.data(stack).shaftType().ordinal());
            ItemProperties.register(Reg.STAFF.get(), ArcanumMod.rl("cap"),
                    (stack, level, entity, seed) -> StaffItem.data(stack).capType().ordinal());
            // Кулон уз (п. 4.121): 0 — пуст, 0.5 — потускнел, 1 — полон; цвет камня — по зверю
            ItemProperties.register(Reg.BOND_CHARM.get(), ArcanumMod.rl("charm"), (stack, level, entity, seed) ->
                    arcanum.familiar.BondCharmItem.kind(stack) == null ? 0f : arcanum.familiar.BondCharmItem.faded(stack) ? 0.5f : 1f);
            // Чертёж (п. 4.133): записанный лист не похож на чистый
            ItemProperties.register(Reg.BLUEPRINT.get(), ArcanumMod.rl("written"), (stack, level, entity, seed) -> arcanum.machine.BlueprintItem.of(stack) == null ? 0f : 1f);
            // Серебряная удочка (п. 4.146): 0 — поплавок на вершинке, 0.5 — заброшена, 1 — гнётся под рыбой
            ItemProperties.register(Reg.SILVER_ROD.get(), ArcanumMod.rl("cast"), (stack, level, entity, seed) -> {
                if (!(entity instanceof net.minecraft.world.entity.player.Player p) || p.getMainHandItem() != stack && p.getOffhandItem() != stack) return 0f;
                var hook = arcanum.angling.StarHook.of(p);
                return hook == null ? 0f : hook.state() == arcanum.angling.StarHook.BITE || hook.state() == arcanum.angling.StarHook.FIGHT ? 1f : 0.5f;
            });
            // Банка в инвентаре показывает уровень содержимого: ступень 0–8, как у блока.
            ItemProperties.register(Reg.ESSENCE_JAR_ITEM.get(), ArcanumMod.rl("fill"),
                    (stack, level, entity, seed) -> arcanum.logistics.EssenceJarItem.fillStep(stack));
            // Кристалл эссенции (п. 4.62): метка со знаком своей эссенции — переопределение модели по (номер + 1) / 64.
            ItemProperties.register(Reg.ESSENCE_CRYSTAL.get(), ArcanumMod.rl("essence"),
                    (stack, level, entity, seed) -> EssenceCrystalItem.badgeIndex(stack) / 64f);
        });
    }

    @SubscribeEvent
    static void onGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ArcanumMod.rl("monocle_hud"), MonocleHud::render);
        event.registerAboveAll(ArcanumMod.rl("staff_hud"), StaffHud::render);
        event.registerAboveAll(ArcanumMod.rl("familiar_hud"), FamiliarHud::render);
        event.registerAboveAll(ArcanumMod.rl("build_hud"), BuildHud::render);
        event.registerAboveAll(ArcanumMod.rl("angling_hud"), AnglingHud::render);
    }
}
