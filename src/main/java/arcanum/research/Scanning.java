package arcanum.research;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.core.Config;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.essence.Compositions;
import arcanum.essence.Essence;
import arcanum.essence.EssenceList;
import arcanum.essence.Essences;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Изучение мира Моноклем Прозрения (раздел 4 плана). Вся логика — на сервере. */
public final class Scanning {
    private Scanning() {}

    public static final ResourceLocation BASICS = ArcanumMod.rl("basics");
    public static final ResourceLocation ALCHEMY = ArcanumMod.rl("alchemy");
    public static final ResourceLocation ARTIFACTS = ArcanumMod.rl("artifacts");
    public static final ResourceLocation UNDERSIDE = ArcanumMod.rl("underside");

    private static final Set<String> ALCHEMY_ESSENCES = Set.of("aqua", "vita", "venenum", "vapor", "herba", "bestia",
            "mors", "fames", "esca", "gelum", "cinis", "anima", "larva", "corruptio");
    private static final Set<String> ARTIFACT_ESSENCES = Set.of("ordo", "metallum", "vitrum", "machina", "tutela",
            "telum", "faber", "potentia", "magia", "avaritia", "pannus", "mens");

    public static final double MAX_DISTANCE = 8.0;
    /** Теория за первый узел каждого типа (раздел 4.2). */
    public static final int NODE_THEORY = 5;

    public static boolean hasMonocle(Player player) {
        // Шлем Эфирной стали — встроенный Монокль (20.2); Монокль можно надеть и в гнездо головы (п. 4.63).
        var head = player.getItemBySlot(EquipmentSlot.HEAD);
        return head.is(Reg.MONOCLE.get()) || head.is(Reg.ETHER_STEEL_ARMOR_ITEMS.get(net.minecraft.world.item.ArmorItem.Type.HELMET).get())
                || arcanum.accessory.Accessories.wears(player, Reg.MONOCLE.get());
    }

    /** Первичные эссенции игрок знает с самого начала (раздел 3.4 плана). */
    public static boolean grantPrimals(ServerPlayer player) {
        PlayerKnowledge k = PlayerKnowledge.of(player);
        boolean changed = false;
        Registry<Essence> reg = Essences.registry(player.server.registryAccess()).orElse(null);
        if (reg == null) return false;
        for (var e : reg.entrySet()) {
            if (e.getValue().parents().isEmpty()) changed |= k.knownEssences.add(e.getKey().location());
        }
        return changed;
    }

    public static void scanItem(ServerPlayer player, Item item) {
        if (!hasMonocle(player) || !playerHasAccess(player, item)) return;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (!k.scannedItems.add(id)) return;
        // Блок и его предмет — одно знание: повторно очки не начисляются.
        boolean fresh = !k.scannedBlocks.contains(id);
        finish(player, k, Compositions.get(player.level(), item), new ItemStack(item).getHoverName(), fresh, 1, 3);
    }

    public static void scanBlock(ServerPlayer player, BlockPos pos) {
        if (!hasMonocle(player) || !player.level().isLoaded(pos)) return;
        if (player.getEyePosition().distanceToSqr(pos.getCenter()) > MAX_DISTANCE * MAX_DISTANCE) return;
        BlockState state = player.level().getBlockState(pos);
        if (state.isAir()) return;
        if (state.is(Reg.GATE_PART.get())) state = Reg.GATE.get().defaultBlockState(); // столб и свод — те же врата
        state = arcanum.machine.Machines.whole(player.level(), pos, state);
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (!k.scannedBlocks.add(id)) return;
        boolean fresh = !k.scannedItems.contains(id);
        finish(player, k, Compositions.get(player.level(), state.getBlock().asItem()), state.getBlock().getName(), fresh, 1, 3);
    }

    public static void scanEntity(ServerPlayer player, int entityId) {
        if (!hasMonocle(player)) return;
        Entity entity = player.level().getEntity(entityId);
        if (entity == null || entity == player || entity.distanceToSqr(player) > MAX_DISTANCE * MAX_DISTANCE) return;
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (entity instanceof AuraNode node) {
            scanNode(player, k, node);
            return;
        }
        ResourceLocation id = entityKey(entity);
        if (!k.scannedEntities.add(id)) return;
        finish(player, k, Compositions.get(player.level(), entity.getType()), entity.getType().getDescription(), true, 2, 5);
    }

    /** Ключ изучения сущности. У узлов — свой на каждый тип: arcanum:aura_node/&lt;тип&gt;. */
    public static ResourceLocation entityKey(Entity entity) {
        return entity instanceof AuraNode node ? node.scanId() : BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
    }

    /**
     * Узел силы (раздел 4.2): первый узел каждого типа даёт Теорию +5. Любой изученный узел также отмечает
     * общий ключ arcanum:aura_node — на него ссылаются требования «изучить любой узел».
     */
    private static void scanNode(ServerPlayer player, PlayerKnowledge k, AuraNode node) {
        if (!k.scannedEntities.add(node.scanId())) return;
        k.scannedEntities.add(BuiltInRegistries.ENTITY_TYPE.getKey(node.getType()));
        int points = Math.max(1, (int) Math.round(NODE_THEORY * Config.SPEED_MULTIPLIER.get()));
        k.addPoints(BASICS, PlayerKnowledge.THEORY, points);
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("message.arcanum.scan_node", node.describe(), points,
                Component.translatable("research.tab." + BASICS.getNamespace() + "." + BASICS.getPath())).withStyle(ChatFormatting.AQUA));
        lines.addAll(discover(player, k, node.stock()));
        for (int i = 0; i < lines.size(); i++) player.displayClientMessage(lines.get(i), i == 0);
        player.level().playSound(null, node.blockPosition(), arcanum.core.Reg.sfx("item.monocle.scan"), SoundSource.PLAYERS, 1f, 0.8f);
        Net.syncKnowledge(player);
    }

    /** Предмет должен реально быть у игрока: в инвентаре, на курсоре или в открытом контейнере. */
    private static boolean playerHasAccess(ServerPlayer player, Item item) {
        if (player.getInventory().countItem(item) > 0) return true;
        if (player.containerMenu.getCarried().is(item)) return true;
        for (Slot slot : player.containerMenu.slots) {
            if (slot.getItem().is(item)) return true;
        }
        return false;
    }

    private static void finish(ServerPlayer player, PlayerKnowledge k, EssenceList comp, Component what,
                               boolean awardPoints, int minPoints, int maxPoints) {
        List<Component> lines = new ArrayList<>();
        if (comp.isEmpty()) {
            lines.add(Component.translatable("message.arcanum.scan_empty", what).withStyle(ChatFormatting.GRAY));
        } else {
            if (awardPoints) {
                ResourceLocation category = categoryOf(player.level(), comp);
                int kinds = comp.map().size();
                int base = Math.min(maxPoints, minPoints + (kinds - 1) / 2);
                int points = Math.max(1, (int) Math.round(base * Config.SPEED_MULTIPLIER.get()));
                k.addPoints(category, PlayerKnowledge.OBSERVATION, points);
                lines.add(Component.translatable("message.arcanum.scan_points", what, points,
                        Component.translatable("research.tab." + category.getNamespace() + "." + category.getPath()))
                        .withStyle(ChatFormatting.AQUA));
            }
            lines.addAll(discover(player, k, comp));
        }
        // Строка об очках — над хотбаром (чтобы не засорять чат), открытия эссенций — в чат.
        boolean statusFirst = comp.isEmpty() || awardPoints;
        for (int i = 0; i < lines.size(); i++) player.displayClientMessage(lines.get(i), statusFirst && i == 0);
        player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("item.monocle.scan"), SoundSource.PLAYERS, 0.8f, 1.2f);
        Net.syncKnowledge(player);
    }

    /** Постичь эссенцию без Монокля: сорван её цветок (п. 4.143). */
    public static void learn(ServerPlayer player, ResourceLocation essence) {
        PlayerKnowledge k = PlayerKnowledge.of(player);
        for (Component line : discover(player, k, new EssenceList(java.util.Map.of(essence, 1)))) player.displayClientMessage(line, false);
        Net.syncKnowledge(player);
    }

    /**
     * Открытие эссенций (раздел 3.4): эссенция постигается, если известны оба родителя;
     * иначе она «замечена» и будет постигнута позже с бонусом Теории.
     */
    private static List<Component> discover(ServerPlayer player, PlayerKnowledge k, EssenceList comp) {
        List<Component> lines = new ArrayList<>();
        Registry<Essence> reg = Essences.registry(player.server.registryAccess()).orElse(null);
        if (reg == null) return lines;
        List<ResourceLocation> newlyNoticed = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Integer> e : comp.sorted()) {
            ResourceLocation id = e.getKey();
            if (k.knownEssences.contains(id)) {
                k.essencePool.merge(id, 1, Integer::sum);
            } else if (k.noticedEssences.add(id)) {
                newlyNoticed.add(id);
            }
        }
        // Замеченные эссенции постигаются, как только становятся известны оба родителя —
        // в том числе по цепочке (постиг Жизнь → сразу понял давно замеченное Растение).
        boolean progress = true;
        while (progress) {
            progress = false;
            for (ResourceLocation id : List.copyOf(k.noticedEssences)) {
                Essence essence = reg.get(id);
                if (essence == null || !k.knownEssences.containsAll(essence.parents())) continue;
                k.noticedEssences.remove(id);
                k.knownEssences.add(id);
                k.essencePool.merge(id, 1, Integer::sum);
                k.addPoints(BASICS, PlayerKnowledge.THEORY, 1);
                MutableComponent formula = Component.empty();
                for (int i = 0; i < essence.parents().size(); i++) {
                    if (i > 0) formula.append(" + ");
                    formula.append(Essences.name(essence.parents().get(i)));
                }
                lines.add(Component.translatable("message.arcanum.essence_learned",
                        Essences.name(id).withStyle(s -> s.withColor(essence.color())), formula)
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
                progress = true;
            }
        }
        newlyNoticed.removeIf(id -> !k.noticedEssences.contains(id));
        if (!newlyNoticed.isEmpty()) {
            lines.add(Component.translatable("message.arcanum.essence_noticed", newlyNoticed.size()).withStyle(ChatFormatting.DARK_PURPLE));
        }
        return lines;
    }

    /** Категория очков — по самой крупной эссенции состава (раздел 4.3). */
    /** Раздел, которому достаётся Наблюдение: в Изнанке и Бездне — всегда Изнанка (п. 4.147), иначе по главной эссенции. */
    private static ResourceLocation categoryOf(net.minecraft.world.level.Level level, EssenceList comp) {
        if (level.dimension() == arcanum.underside.Underside.LEVEL || level.dimension() == arcanum.abyss.Abyss.LEVEL) return UNDERSIDE;
        String top = comp.sorted().get(0).getKey().getPath();
        if (ALCHEMY_ESSENCES.contains(top)) return ALCHEMY;
        if (ARTIFACT_ESSENCES.contains(top)) return ARTIFACTS;
        return BASICS;
    }
}
