package arcanum.aura;

import arcanum.ArcanumMod;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.essence.Essences;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Узел силы (раздел 7.3 плана). Сущность без физики, хитбокса столкновений и ИИ; видна и «щёлкается»
 * только через Монокль. Хранит запас эссенций и поднимает базу ауры своего чанка.
 * <ul>
 *   <li>Обычный: +50 % к базе, восстанавливает 1 эссенцию в минуту.</li>
 *   <li>Яркий: +100 %, восстановление ×2.</li>
 *   <li>Тусклый: +20 %, сам не восстанавливается, пока его не «подкормят» кристаллом эссенции (ПКМ).</li>
 * </ul>
 * Вытягивать эссенции из узла будут посохи (веха 0.4).
 */
public class AuraNode extends Entity {
    private static final EntityDataAccessor<Integer> TYPE = SynchedEntityData.defineId(AuraNode.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BRIGHTNESS = SynchedEntityData.defineId(AuraNode.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<CompoundTag> ESSENCES = SynchedEntityData.defineId(AuraNode.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Boolean> FED = SynchedEntityData.defineId(AuraNode.class, EntityDataSerializers.BOOLEAN);
    /** В узел ударила молния эфирной бури (п. 4.142): он искрит, виден без Монокля, и бурю можно набрать в бутылку. */
    private static final EntityDataAccessor<Boolean> CHARGED = SynchedEntityData.defineId(AuraNode.class, EntityDataSerializers.BOOLEAN);
    public static final int CHARGE_TICKS = 2400;

    /** Подкормка одним кристаллом: +20 эссенции и 5 минут восстановления у Тусклого. */
    public static final int FEED_AMOUNT = 20;
    public static final int FEED_TICKS = 6000;
    private static final int MAX_FED_TICKS = 72000;
    private static final int BOOST_CHECK_TICKS = 100;

    /** Клиент выставляет: надет ли Монокль у локального игрока. На сервере узел никогда не «щёлкается». */
    public static BooleanSupplier clientCanSee = () -> false;

    private final Map<ResourceLocation, Integer> max = new LinkedHashMap<>();
    private int fedTicks, chargedTicks;
    private int regenTimer;

    public AuraNode(EntityType<? extends AuraNode> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        setNoGravity(true);
    }

    /** Новый узел с запасом эссенций по типу и яркости. */
    public static AuraNode create(ServerLevel level, NodeType type, NodeType.Brightness brightness, RandomSource rnd) {
        AuraNode node = new AuraNode(Reg.AURA_NODE.get(), level);
        node.entityData.set(TYPE, type.ordinal());
        node.entityData.set(BRIGHTNESS, brightness.ordinal());
        // У Безмолвного узла эссенций нет (7.3): он — ресурс для анти-магических вещей.
        Map<ResourceLocation, Integer> stock = type == NodeType.SILENT ? Map.of() : rollEssences(level.registryAccess(), brightness, rnd);
        node.max.putAll(stock);
        node.setStock(stock);
        return node;
    }

    /**
     * 3–5 эссенций по 20–80 (× яркость). Чем проще эссенция, тем чаще она встречается: веса 4 / 2 / 1
     * для уровней 1–3; эссенции уровня 4 — удел будущих Порченых узлов.
     */
    static Map<ResourceLocation, Integer> rollEssences(RegistryAccess access, NodeType.Brightness brightness, RandomSource rnd) {
        List<ResourceLocation> pool = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        var tree = Essences.tree(access);
        Essences.registry(access).ifPresent(reg -> {
            for (var e : reg.entrySet()) {
                int tier = tree.tier(e.getKey().location().toString());
                if (tier < 1 || tier > 3) continue;
                pool.add(e.getKey().location());
                weights.add(tier == 1 ? 4 : tier == 2 ? 2 : 1);
            }
        });
        Map<ResourceLocation, Integer> out = new LinkedHashMap<>();
        int kinds = 3 + rnd.nextInt(3);
        while (out.size() < kinds && out.size() < pool.size()) {
            int total = 0;
            for (int i = 0; i < pool.size(); i++) if (!out.containsKey(pool.get(i))) total += weights.get(i);
            int roll = rnd.nextInt(total);
            for (int i = 0; i < pool.size(); i++) {
                if (out.containsKey(pool.get(i))) continue;
                roll -= weights.get(i);
                if (roll < 0) {
                    out.put(pool.get(i), Math.max(1, Math.round((20 + rnd.nextInt(61)) * brightness.multiplier)));
                    break;
                }
            }
        }
        return out;
    }

    // ---------- Данные ----------

    public NodeType nodeType() {
        int i = entityData.get(TYPE);
        return NodeType.values()[Math.floorMod(i, NodeType.values().length)];
    }

    public NodeType.Brightness brightness() {
        int i = entityData.get(BRIGHTNESS);
        return NodeType.Brightness.values()[Math.floorMod(i, NodeType.Brightness.values().length)];
    }

    /** Текущий запас эссенций (на клиенте — синхронизированный). */
    public EssenceList stock() {
        CompoundTag tag = entityData.get(ESSENCES);
        Map<ResourceLocation, Integer> m = new HashMap<>();
        for (String key : tag.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null && tag.getInt(key) > 0) m.put(id, tag.getInt(key));
        }
        return new EssenceList(m);
    }

    private void setStock(Map<ResourceLocation, Integer> stock) {
        CompoundTag tag = new CompoundTag();
        stock.forEach((k, v) -> tag.putInt(k.toString(), v));
        entityData.set(ESSENCES, tag);
    }

    /** Забирает до amount единиц эссенции из запаса (вытягивание посохом). Возвращает, сколько взято. */
    public int take(ResourceLocation id, int amount) {
        Map<ResourceLocation, Integer> stock = new LinkedHashMap<>(stock().map());
        int have = stock.getOrDefault(id, 0);
        int got = Math.min(have, Math.max(0, amount));
        if (got == 0) return 0;
        if (have - got <= 0) stock.remove(id);
        else stock.put(id, have - got);
        setStock(stock);
        return got;
    }

    /** Тусклый узел подкормлен и сейчас восстанавливается (синхронизируется на клиент для HUD). */
    public boolean isFed() {
        return entityData.get(FED);
    }

    private void setFedTicks(int ticks) {
        fedTicks = Math.max(0, ticks);
        if (isFed() != fedTicks > 0) entityData.set(FED, fedTicks > 0);
    }

    /** Узел искрит после молнии. */
    public boolean charged() {
        return entityData.get(CHARGED);
    }

    private void setCharged(int ticks) {
        chargedTicks = Math.max(0, ticks);
        if (charged() != chargedTicks > 0) entityData.set(CHARGED, chargedTicks > 0);
    }

    /** Молния попала в узел: запас полон, 2–3 кристалла его эссенций выпадают, и две минуты он искрит. */
    public void charge() {
        if (!(level() instanceof ServerLevel) || nodeType() == NodeType.SILENT) return;
        setStock(max);
        List<ResourceLocation> kinds = new ArrayList<>(max.keySet());
        for (int i = 0, n = 2 + random.nextInt(2); i < n && !kinds.isEmpty(); i++) spawnAtLocation(EssenceCrystalItem.of(kinds.get(random.nextInt(kinds.size()))), 0.4f);
        setCharged(CHARGE_TICKS);
    }

    /** Ключ для изучения Моноклем: у каждого типа узла своё «первое знакомство» (раздел 4.2). */
    public ResourceLocation scanId() {
        return ArcanumMod.rl("aura_node/" + nodeType().id);
    }

    public Component describe() {
        return Component.translatable("entity.arcanum.aura_node.typed",
                Component.translatable("node.arcanum.type." + nodeType().id),
                Component.translatable("node.arcanum.brightness." + brightness().id));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TYPE, NodeType.ORDINARY.ordinal());
        builder.define(BRIGHTNESS, NodeType.Brightness.NORMAL.ordinal());
        builder.define(ESSENCES, new CompoundTag());
        builder.define(FED, false);
        builder.define(CHARGED, false);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(TYPE, NodeType.byId(tag.getString("type")).ordinal());
        entityData.set(BRIGHTNESS, NodeType.Brightness.byId(tag.getString("brightness")).ordinal());
        entityData.set(ESSENCES, tag.getCompound("essences"));
        max.clear();
        CompoundTag maxTag = tag.getCompound("max");
        for (String key : maxTag.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null) max.put(id, maxTag.getInt(key));
        }
        setFedTicks(tag.getInt("fed"));
        setCharged(tag.getInt("charged"));
        regenTimer = tag.getInt("regen_timer");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("type", nodeType().id);
        tag.putString("brightness", brightness().id);
        tag.put("essences", entityData.get(ESSENCES).copy());
        CompoundTag maxTag = new CompoundTag();
        max.forEach((k, v) -> maxTag.putInt(k.toString(), v));
        tag.put("max", maxTag);
        tag.putInt("fed", fedTicks);
        tag.putInt("charged", chargedTicks);
        tag.putInt("regen_timer", regenTimer);
    }

    // ---------- Поведение ----------

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel server)) {
            if (charged() && random.nextInt(3) == 0) {
                double a = random.nextDouble() * Math.PI * 2, up = random.nextDouble() - 0.3;
                level().addParticle(arcanum.core.Fx.spark(random.nextBoolean() ? 0xFFFFFF : arcanum.event.EtherStorm.COLOR, 1.1f), getX() + Math.cos(a) * 0.35, getY() + 0.5 + up * 0.5,
                        getZ() + Math.sin(a) * 0.35, Math.cos(a) * 0.09, up * 0.07, Math.sin(a) * 0.09);
            }
            return;
        }
        if (tickCount % BOOST_CHECK_TICKS == 1) applyBoost(server);
        if (fedTicks > 0) setFedTicks(fedTicks - 1);
        if (chargedTicks > 0) setCharged(chargedTicks - 1);
        int interval = nodeType().regenInterval > 0 ? nodeType().regenInterval
                : fedTicks > 0 ? NodeType.ORDINARY.regenInterval : 0;
        if (interval > 0 && ++regenTimer >= interval) {
            regenTimer = 0;
            regenerateOne();
        }
    }

    /** Поднимает базу ауры чанка. Если в чанке несколько узлов, действует сильнейший. */
    private void applyBoost(ServerLevel server) {
        ChunkAura aura = ChunkAura.get(server, blockPosition());
        float boost = nodeType().boost;
        if (aura.boost() < boost - 1e-4f) ChunkAura.set(server, blockPosition(), aura.withBoost(boost));
    }

    /** +1 к эссенции, сильнее всего недобравшей до своего максимума. */
    private void regenerateOne() {
        Map<ResourceLocation, Integer> stock = new LinkedHashMap<>(stock().map());
        ResourceLocation pick = null;
        double lowest = 1.0;
        for (var e : max.entrySet()) {
            double fill = stock.getOrDefault(e.getKey(), 0) / (double) e.getValue();
            if (fill < lowest) {
                lowest = fill;
                pick = e.getKey();
            }
        }
        if (pick == null) return;
        stock.merge(pick, 1, Integer::sum);
        setStock(stock);
    }

    /** ПКМ кристаллом эссенции: подкормка узла (раздел 7.3). Кристалл расходуется. */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (charged() && held.is(net.minecraft.world.item.Items.GLASS_BOTTLE)) { // п. 4.142: буря в бутылке
            if (level().isClientSide) return InteractionResult.SUCCESS;
            setCharged(0);
            player.setItemInHand(hand, net.minecraft.world.item.ItemUtils.createFilledResult(held, player, new ItemStack(Reg.STORM_BOTTLE.get())));
            level().playSound(null, blockPosition(), Reg.sfx("item.storm_bottle.fill"), SoundSource.PLAYERS, 1f, 1f);
            return InteractionResult.CONSUME;
        }
        ResourceLocation essence = held.is(Reg.ESSENCE_CRYSTAL.get()) ? EssenceCrystalItem.essenceOf(held) : null;
        if (essence == null) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!max.containsKey(essence)) {
            player.displayClientMessage(Component.translatable("message.arcanum.node_rejects"), true);
            return InteractionResult.CONSUME;
        }
        Map<ResourceLocation, Integer> stock = new LinkedHashMap<>(stock().map());
        stock.put(essence, Math.min(max.get(essence), stock.getOrDefault(essence, 0) + FEED_AMOUNT));
        setStock(stock);
        if (nodeType() == NodeType.DIM) setFedTicks(Math.min(MAX_FED_TICKS, fedTicks + FEED_TICKS));
        if (!player.getAbilities().instabuild) held.shrink(1);
        level().playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.aura_node.hum"), SoundSource.BLOCKS, 0.8f, 1.4f);
        player.displayClientMessage(Component.translatable("message.arcanum.node_fed"), true);
        return InteractionResult.CONSUME;
    }

    /** Узел исчез из мира (не выгрузился, а именно уничтожен) — его бонус к базе пропадает. */
    @Override
    public void remove(RemovalReason reason) {
        if (reason.shouldDestroy() && level() instanceof ServerLevel server && server.isLoaded(blockPosition())) {
            ChunkAura aura = ChunkAura.get(server, blockPosition());
            if (aura.boost() > 0) ChunkAura.set(server, blockPosition(), aura.withBoost(0f));
        }
        super.remove(reason);
    }

    // ---------- Удар по узлу (7.3, тир 3) ----------

    /** Безмолвный узел гасит посохи в этом радиусе. */
    public static final double SILENCE_RADIUS = 8;
    /** Шанс, что Безмолвный узел рассыплется от удара. */
    public static final float SILENT_FADE_CHANCE = 0.04f;
    private long lastHarvest = -1000;

    // Урон узлу не наносится: удар обрабатывает skipAttackInteraction.
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    /** Ударить узел можно (через Монокль он выделяется); что будет — решает {@link #struck}. */
    @Override
    public boolean isAttackable() {
        return true;
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof ServerPlayer player) struck(player);
        return true;
    }

    /**
     * Удар игрока: Безмолвный узел — откалывается Безмолвная пыль (раз в секунду, 4 % — узел рассыпается);
     * Безмолвное оружие разрушает обычный или яркий узел и даёт Ядро узла, тусклый рассыпается без ядра;
     * обычное оружие проходит насквозь. Публичный — для игровых тестов.
     */
    public void struck(ServerPlayer player) {
        ServerLevel server = (ServerLevel) level();
        if (nodeType() == NodeType.SILENT) {
            if (server.getGameTime() - lastHarvest < 20) return;
            lastHarvest = server.getGameTime();
            spawnAtLocation(new ItemStack(Reg.SILENT_DUST.get()), 0.5f);
            server.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.aura_node.drain"), SoundSource.BLOCKS, 0.8f, 0.4f);
            if (random.nextFloat() < SILENT_FADE_CHANCE) {
                server.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.4, getZ(), 20, 0.3, 0.3, 0.3, 0.02);
                player.displayClientMessage(Component.translatable("message.arcanum.node_silent_faded"), true);
                discard();
            }
            return;
        }
        if (!arcanum.infusion.InfusionData.has(player.getMainHandItem(), arcanum.infusion.Infusion.SILENCE)) {
            player.displayClientMessage(Component.translatable("message.arcanum.node_untouchable"), true);
            return;
        }
        server.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), getX(), getY() + 0.4, getZ(), 30, 0.3, 0.3, 0.3, 0.1);
        server.playSound(null, blockPosition(), Reg.sfx("fx.shatter"), SoundSource.BLOCKS, 1f, 0.75f);
        if (nodeType() == NodeType.DIM) {
            player.displayClientMessage(Component.translatable("message.arcanum.node_core_crumbled"), true);
        } else {
            spawnAtLocation(new ItemStack(Reg.NODE_CORE.get()), 0.5f);
            player.displayClientMessage(Component.translatable("message.arcanum.node_core_taken"), true);
        }
        discard();
    }

    /** Есть ли рядом Безмолвный узел (посохи не работают). */
    public static boolean silenced(Level level, net.minecraft.world.phys.Vec3 at) {
        double r = SILENCE_RADIUS;
        for (AuraNode n : level.getEntitiesOfClass(AuraNode.class, new net.minecraft.world.phys.AABB(at, at).inflate(r))) {
            if (n.nodeType() == NodeType.SILENT && n.position().distanceToSqr(at) <= r * r) return true;
        }
        return false;
    }

    @Override
    public boolean isPickable() {
        return level().isClientSide && (clientCanSee.getAsBoolean() || charged());
    }

    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 64 * 64;
    }

    /** Цвет для рендера: смесь эссенций запаса. */
    public int color() {
        if (nodeType() == NodeType.SILENT) return 0x8890A8;
        return Essences.mixColor(level().registryAccess(), stock().map(), 0);
    }
}
