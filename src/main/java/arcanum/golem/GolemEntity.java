package arcanum.golem;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.golem.logic.GolemMath;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import arcanum.golem.logic.SealMath;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Голем (раздел 16): тело из материала (16.2) + ядро поведения (16.3). Работает в зоне вокруг «дома» — места, где его
 * оживили, — и складывает добычу в контейнер рядом с домом. Раз в минуту берёт 1 эфир из ауры чанка; если эфира нет,
 * ходит и работает вдвое медленнее (16.6).
 */
public class GolemEntity extends PathfinderMob implements InventoryCarrier, GeoEntity, BossAnims.Posed {
    private static final EntityDataAccessor<Byte> DATA_MATERIAL = SynchedEntityData.defineId(GolemEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_CORE = SynchedEntityData.defineId(GolemEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> DATA_DRAINED = SynchedEntityData.defineId(GolemEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<UUID>> DATA_OWNER = SynchedEntityData.defineId(GolemEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    /** Что видно в левой руке (п. 4.113): первый предмет груза, без груза — расходник ядра. */
    private static final EntityDataAccessor<ItemStack> DATA_CARRIED = SynchedEntityData.defineId(GolemEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final ResourceLocation DRAINED_ID = ArcanumMod.rl("golem_drained");

    private SimpleContainer inventory = new SimpleContainer(GolemMaterial.CLAY.slots);
    private static final ResourceLocation SPEED_ID = ArcanumMod.rl("golem_speed_upgrade");
    /** Улучшения (16.5). */
    private final java.util.EnumSet<GolemUpgrade> upgrades = java.util.EnumSet.noneOf(GolemUpgrade.class);
    /** Невидимый «инструмент» для расчёта добычи: Удача III и Шёлковое касание от улучшений. */
    @Nullable
    private ItemStack tool;
    @Nullable
    private BlockPos home;
    private int zoneRadius = GolemMath.ZONE;
    private int channel = -1;
    @Nullable
    private BoundingBox zoneCache;
    private int zoneCheckAt;
    /** Печать запроса, для которой Носильщик несёт груз. */
    @Nullable
    BlockPos deliverTo;
    /** Фильтр печатей зоны канала (с чем работать) и размер стада — пересчитываются вместе с зоной. */
    private List<ItemStack> zoneFilter = List.of();
    private int herdSize = SealKind.ZONE.defaultValue;
    /** Пастух забивает лишних (Shift+ПКМ Посохом голема). */
    boolean cull;
    /** Места срубленных деревьев, где ещё нет саженца. */
    final List<BlockPos> plantSpots = new ArrayList<>();
    /** Что нужно взять со склада для найденной работы (соль, корм, вода, сырьё) и сколько; null — ничего. */
    @Nullable
    java.util.function.Predicate<ItemStack> supplyWanted;
    int supplyAmount;
    private int feedIn = 1;
    /** Проснулся из оболочки — до этого тика стоит и осматривается. */
    private int awakeAt;
    private final AnimatableInstanceCache geo = GeckoLibUtil.createInstanceCache(this);
    /** Последний поиск работы ничего не нашёл — пора отнести груз. */
    boolean idle;
    /** Добыча не поместилась в инвентарь — пора отнести груз. */
    boolean overflow;
    /** До этого тика не искать склад (склада нет или он полон). */
    int storeCooldownUntil;

    public GolemEntity(EntityType<? extends GolemEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, GolemMaterial.CLAY.health)
                .add(Attributes.MOVEMENT_SPEED, GolemMath.BASE_SPEED)
                .add(Attributes.ARMOR, GolemMaterial.CLAY.armor)
                .add(Attributes.ATTACK_DAMAGE, GolemMaterial.CLAY.damage)
                .add(Attributes.FOLLOW_RANGE, 40)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.3);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_MATERIAL, (byte) GolemMaterial.CLAY.ordinal());
        builder.define(DATA_CORE, (byte) GolemCore.COLLECTOR.ordinal());
        builder.define(DATA_DRAINED, false);
        builder.define(DATA_OWNER, Optional.empty());
        builder.define(DATA_CARRIED, ItemStack.EMPTY);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this) {
            @Override
            public boolean canUse() {
                return (!material().sinks() || has(GolemUpgrade.SWIMMING)) && super.canUse();
            }
        });
        goalSelector.addGoal(1, new GolemWork.Repair(this));
        goalSelector.addGoal(2, new Strike(this));
        goalSelector.addGoal(2, new GolemGoals.Deliver(this));
        goalSelector.addGoal(2, new GolemWork.Restock(this));
        goalSelector.addGoal(3, new GolemGoals.Fetch(this));
        goalSelector.addGoal(3, new GolemGoals.Harvest(this));
        goalSelector.addGoal(3, new GolemWork.Plant(this));
        goalSelector.addGoal(3, new GolemWork.Chop(this));
        goalSelector.addGoal(3, new GolemWork.Herd(this));
        goalSelector.addGoal(3, new GolemWork.Cleanse(this));
        goalSelector.addGoal(3, new GolemWork.Brew(this));
        goalSelector.addGoal(4, new GolemGoals.Collect(this));
        goalSelector.addGoal(4, new MoveTowardsRestrictionGoal(this, 1.0));
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.6));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this, Player.class, GolemEntity.class) {
            @Override
            public boolean canUse() {
                return core() == GolemCore.GUARD && super.canUse();
            }
        });
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Mob.class, 5, true, false,
                e -> core() == GolemCore.GUARD && e instanceof Enemy && !(e instanceof Creeper) && inZone(e.blockPosition())));
    }

    /** Оживление из оболочки: материал, ядро, хозяин и дом. Здоровье — полное. */
    public void setup(GolemMaterial material, GolemCore core, @Nullable UUID owner, BlockPos home) {
        entityData.set(DATA_MATERIAL, (byte) material.ordinal());
        entityData.set(DATA_CORE, (byte) core.ordinal());
        entityData.set(DATA_OWNER, Optional.ofNullable(owner));
        inventory = new SimpleContainer(slots());
        setHome(home);
        applyMaterial();
        setHealth(getMaxHealth());
        feedIn = 1;
    }

    private void applyMaterial() {
        GolemMaterial m = material();
        base(Attributes.MAX_HEALTH, m.health);
        base(Attributes.MOVEMENT_SPEED, GolemMath.moveSpeed(m.speed));
        base(Attributes.ARMOR, m.armor);
        base(Attributes.ATTACK_DAMAGE, m.damage);
        setCanPickUpLoot(core() == GolemCore.COLLECTOR || core() == GolemCore.LUMBERJACK);
        applyUpgrades();
    }

    // ---------- Улучшения (16.5) ----------

    public boolean has(GolemUpgrade upgrade) {
        return upgrades.contains(upgrade);
    }

    public java.util.Set<GolemUpgrade> upgrades() {
        return java.util.Collections.unmodifiableSet(upgrades);
    }

    public int upgradeSlots() {
        return material().upgradeSlots();
    }

    /** Поставить улучшение: не повторяется, не больше {@link #upgradeSlots()}. «Сила» сразу удваивает инвентарь. */
    public boolean addUpgrade(GolemUpgrade upgrade) {
        if (has(upgrade) || !GolemMath.canUpgrade(upgrades.size(), upgradeSlots())) return false;
        upgrades.add(upgrade);
        resizeInventory();
        applyUpgrades();
        zoneCache = null;
        return true;
    }

    /** Слотов инвентаря: по телу, с «Силой» — вдвое. */
    public int slots() {
        return GolemMath.slots(material().slots, has(GolemUpgrade.STRENGTH));
    }

    private void resizeInventory() {
        if (inventory.getContainerSize() == slots()) return;
        SimpleContainer next = new SimpleContainer(slots());
        for (ItemStack s : inventory.removeAllItems()) {
            ItemStack rest = next.addItem(s);
            if (!rest.isEmpty()) spawnAtLocation(rest);
        }
        inventory = next;
    }

    private void applyUpgrades() {
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SPEED_ID);
            if (has(GolemUpgrade.SPEED)) speed.addTransientModifier(new AttributeModifier(SPEED_ID, GolemMath.SPEED_BONUS,
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
        setSilent(has(GolemUpgrade.SILENCE));
        setPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.WATER, has(GolemUpgrade.SWIMMING) ? 0f : 8f);
        tool = null;
        // Добыча с забоя и боя: Добыча III — через оружие в руке (его не видно и оно не выпадает).
        if (has(GolemUpgrade.LUCK) && level() != null) {
            ItemStack hand = new ItemStack(net.minecraft.world.item.Items.STICK);
            enchant(hand, net.minecraft.world.item.enchantment.Enchantments.LOOTING, 3);
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, hand);
            setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0f);
        } else {
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
    }

    private void enchant(ItemStack stack, net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key, int level) {
        registryAccess().lookup(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .flatMap(l -> l.get(key)).ifPresent(h -> stack.enchant(h, level));
    }

    /** Инструмент для расчёта добычи урожая и брёвен: Удача III и/или Шёлковое касание. */
    public ItemStack tool() {
        if (tool == null) {
            tool = new ItemStack(net.minecraft.world.item.Items.STICK);
            if (has(GolemUpgrade.LUCK)) enchant(tool, net.minecraft.world.item.enchantment.Enchantments.FORTUNE, 3);
            if (has(GolemUpgrade.SILK_TOUCH)) enchant(tool, net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH, 1);
        }
        return tool;
    }

    /** «Огнеупорность»: огонь и лава не вредят (ванильная проверка fireImmune). */
    @Override
    public boolean fireImmune() {
        return has(GolemUpgrade.FIRE_RESISTANCE) || super.fireImmune();
    }

    private void base(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, double value) {
        AttributeInstance inst = getAttribute(attr);
        if (inst != null) inst.setBaseValue(value);
    }

    // ---------- Доступ ----------

    public GolemMaterial material() {
        byte b = entityData.get(DATA_MATERIAL);
        GolemMaterial[] all = GolemMaterial.values();
        return b >= 0 && b < all.length ? all[b] : GolemMaterial.CLAY;
    }

    public GolemCore core() {
        byte b = entityData.get(DATA_CORE);
        GolemCore[] all = GolemCore.values();
        return b >= 0 && b < all.length ? all[b] : GolemCore.COLLECTOR;
    }

    @Nullable
    public UUID owner() {
        return entityData.get(DATA_OWNER).orElse(null);
    }

    public boolean isDrained() {
        return entityData.get(DATA_DRAINED);
    }

    public BlockPos home() {
        if (home == null) setHome(blockPosition());
        return home;
    }

    public void setHome(BlockPos pos) {
        home = pos.immutable();
        zoneCache = null;
    }

    /** Радиус зоны вокруг дома — когда у канала нет печатей зоны. */
    public int zoneRadius() {
        return zoneRadius;
    }

    public void setZone(int radius) {
        zoneRadius = Math.max(1, radius);
        zoneCache = null;
    }

    /** Канал (цвет печатей) или −1. */
    public int channel() {
        return channel;
    }

    public void setChannel(int channel) {
        this.channel = channel < 0 ? -1 : Math.floorMod(channel, SealMath.CHANNELS);
        zoneCache = null;
        deliverTo = null;
    }

    /** Печати канала принадлежат хозяину голема; у ничьего голема — ничьи. */
    public UUID channelOwner() {
        UUID o = owner();
        return o == null ? SealIndex.NOBODY : o;
    }

    /** Печати своего канала одного вида — не дальше {@link SealMath#RANGE} от дома и только в тикающих чанках. */
    public List<BlockPos> seals(SealKind kind) {
        if (channel < 0 || !(level() instanceof ServerLevel server)) return List.of();
        BlockPos h = home();
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : SealIndex.get(server).get(channelOwner(), channel, kind)) {
            int range = SealMath.RANGE * GolemMath.searchScale(has(GolemUpgrade.VISION));
            if (Math.abs(p.getX() - h.getX()) <= range && Math.abs(p.getZ() - h.getZ()) <= range
                    && server.isPositionEntityTicking(p)) out.add(p);
        }
        return out;
    }

    /** Зона работы: рамка печатей зоны своего канала, без них — квадрат вокруг дома. Пересчёт — раз в 5 секунд. */
    public BoundingBox zone() {
        if (zoneCache == null || tickCount >= zoneCheckAt) {
            zoneCache = computeZone();
            zoneCheckAt = tickCount + 100;
            if (core() == GolemCore.PORTER) {
                restrictTo(home(), SealMath.RANGE);
            } else {
                double half = Math.sqrt((double) zoneCache.getXSpan() * zoneCache.getXSpan() + (double) zoneCache.getZSpan() * zoneCache.getZSpan()) / 2;
                restrictTo(zoneCache.getCenter(), (int) Math.ceil(half) + 1);
            }
        }
        return zoneCache;
    }

    private BoundingBox computeZone() {
        List<BlockPos> marks = seals(SealKind.ZONE);
        List<ItemStack> filter = new ArrayList<>();
        int herd = SealKind.ZONE.defaultValue;
        boolean first = true;
        for (BlockPos p : marks) {
            if (!(level().getBlockEntity(p) instanceof GolemSealBlockEntity be)) continue;
            filter.addAll(be.filterItems());
            herd = first ? be.value() : Math.max(herd, be.value());
            first = false;
        }
        zoneFilter = List.copyOf(filter);
        herdSize = herd;
        if (!marks.isEmpty()) {
            int[][] pts = new int[marks.size()][];
            for (int i = 0; i < pts.length; i++) pts[i] = new int[]{marks.get(i).getX(), marks.get(i).getY(), marks.get(i).getZ()};
            int[] b = SealMath.zone(pts, zoneRadius, GolemMath.ZONE_DOWN, GolemMath.ZONE_UP);
            return new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]);
        }
        BlockPos h = home();
        int r = zoneRadius * GolemMath.searchScale(has(GolemUpgrade.VISION));
        return new BoundingBox(h.getX() - r, h.getY() - GolemMath.ZONE_DOWN, h.getZ() - r,
                h.getX() + r, h.getY() + GolemMath.ZONE_UP, h.getZ() + r);
    }

    public boolean inZone(BlockPos pos) {
        return zone().isInside(pos);
    }

    /** Фильтр печатей зоны: пустой — работать со всем. */
    public boolean zoneAccepts(ItemStack stack) {
        zone();
        if (zoneFilter.isEmpty()) return true;
        for (ItemStack f : zoneFilter) if (ItemStack.isSameItem(f, stack)) return true;
        return false;
    }

    /** Размер стада Пастуха — число печатей зоны канала (наибольшее), без них — 8. */
    public int herdSize() {
        zone();
        return herdSize;
    }

    public boolean cull() {
        return cull;
    }

    public void setCull(boolean cull) {
        this.cull = cull;
    }

    /** Расходник ядра: его голем держит у себя, а не относит на склад. */
    public boolean isSupply(ItemStack stack) {
        return switch (core()) {
            case CLEANER -> stack.is(Reg.PURIFYING_SALT.get());
            case SHEPHERD -> GolemWork.isFeed(stack);
            case ALCHEMIST -> stack.is(net.minecraft.world.item.Items.WATER_BUCKET);
            case LUMBERJACK -> stack.is(net.minecraft.tags.ItemTags.SAPLINGS);
            default -> false;
        };
    }

    /** Есть ли что отнести на склад (всё, кроме расходников). */
    public boolean hasCargo() {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (!s.isEmpty() && !isSupply(s)) return true;
        }
        return false;
    }

    /** Что голем подбирает с земли: Подборщик — всё по фильтру зоны, Дровосек — саженцы, яблоки и палки. */
    public boolean wantsKind(ItemStack stack) {
        return switch (core()) {
            case COLLECTOR -> zoneAccepts(stack);
            case LUMBERJACK -> stack.is(net.minecraft.tags.ItemTags.SAPLINGS) || stack.is(net.minecraft.world.item.Items.APPLE)
                    || stack.is(net.minecraft.world.item.Items.STICK);
            default -> false;
        };
    }

    public AABB zoneBox() {
        return AABB.of(zone());
    }

    @Override
    public SimpleContainer getInventory() {
        return inventory;
    }

    // ---------- Эфир (16.6) ----------

    private void setDrained(boolean drained) {
        entityData.set(DATA_DRAINED, drained);
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        speed.removeModifier(DRAINED_ID);
        if (drained) speed.addTransientModifier(new AttributeModifier(DRAINED_ID, GolemMath.DRAINED_FACTOR - 1,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    /** Берёт 1 эфир из ауры своего чанка. Не хватило — голем «истощён» до следующей минуты. */
    public boolean feed() {
        float got = ChunkAura.drain(level(), blockPosition(), GolemMath.FEED_COST);
        setDrained(got < GolemMath.FEED_COST);
        return !isDrained();
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        home(); // призванный командой голем без дома считает домом место появления
        if (--feedIn <= 0) {
            feedIn = GolemMath.FEED_INTERVAL;
            feed();
        }
        if (material().auraRegen() && tickCount % GolemMath.REGEN_INTERVAL == 0 && getHealth() < getMaxHealth()
                && ChunkAura.drain(level(), blockPosition(), 1f) >= 1f) {
            heal(GolemMath.REGEN_HEAL);
        }
        LivingEntity target = getTarget();
        if (target != null && !inZone(target.blockPosition()) && distanceToSqr(target) > 16) setTarget(null);
        if (tickCount < awakeAt) getNavigation().stop();
        if (tickCount % 10 == 0) showCargo();
    }

    /** Показать груз в руке: клиенту нужен только вид предмета, не число. */
    public void showCargo() {
        ItemStack show = ItemStack.EMPTY;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (s.isEmpty()) continue;
            if (show.isEmpty() || !isSupply(s)) show = s;
            if (!isSupply(s)) break;
        }
        if (!ItemStack.isSameItemSameComponents(show, carried())) entityData.set(DATA_CARRIED, show.isEmpty() ? ItemStack.EMPTY : show.copyWithCount(1));
    }

    /** Предмет в левой руке; пусто — руки свободны. */
    public ItemStack carried() {
        return entityData.get(DATA_CARRIED);
    }

    // ---------- Бой и анимация ----------

    /** Ключевой кадр дела и удара (с от начала анимации, GenGeo golem_anims) — на него приходится само событие. */
    static final double WORK_KEY = 0.35, STRIKE_KEY = 0.2;

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation carry = RawAnimation.begin().thenLoop("animation.golem.carry");
        BossAnims.register(this, controllers, "golem_clay", new AnimationController<>(this, "carry", 5,
                state -> carried().isEmpty() || isDeadOrDying() || pose() != null ? PlayState.STOP : state.setAndContinue(carry)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geo;
    }

    /** Без эфира стоит обмякшим; идёт и работает — вдвое медленнее, но выпрямившись. */
    @Nullable
    @Override
    public String pose() {
        return isDrained() && walkAnimation.speed() < 0.1f ? "drained" : null;
    }

    @Override
    public double pace() {
        return isDrained() ? 0.6 : 1.0;
    }

    /** Шаг — своего тела (п. 4.114): у соломенного и каменного ноги и размах разные. */
    @Override
    public String gait(String name) {
        return "golem_" + material().name().toLowerCase(java.util.Locale.ROOT);
    }

    /** С грузом левая рука занята — остаётся только повертеть вещь в правой. */
    @Override
    public List<String> fidgets(List<String> all) {
        return carried().isEmpty() ? all : List.of("tinker");
    }

    /** Сыграть дело: анимация из BossAnims.SPECS у всех, кто видит голема. */
    public void motion(String action) {
        if (!level().isClientSide) BossAnims.play(this, action);
    }

    /** Ожил из оболочки: выпрямляется, оглядывает руки; пока не проснулся — не уходит. */
    void wake() {
        awakeAt = tickCount + 34;
        motion("wake");
    }

    /**
     * Удар стража (п. 4.113): урон приходится на сам удар, а не на начало замаха. Замах идёт внутри прежней перезарядки
     * (20 тиков), поэтому бьёт он так же часто.
     */
    private static final class Strike extends MeleeAttackGoal {
        private int windup = -1;

        Strike(GolemEntity golem) {
            super(golem, 1.1, true);
        }

        @Override
        public void start() {
            super.start();
            windup = -1;
        }

        @Override
        protected void checkAndPerformAttack(LivingEntity target) {
            GolemEntity golem = (GolemEntity) mob;
            if (windup < 0) {
                if (!canPerformAttack(target)) return;
                resetAttackCooldown();
                windup = BossAnims.lead(golem, STRIKE_KEY);
                golem.motion("strike");
            } else if (windup-- == 0 && target.isAlive() && (mob.isWithinMeleeAttackRange(target) || mob.distanceToSqr(target) < 6.25)) {
                mob.doHurtTarget(target);
            }
        }
    }

    @Override
    public boolean killedEntity(ServerLevel level, LivingEntity entity) {
        if (core() == GolemCore.GUARD && random.nextInt(3) == 0) motion("cheer");
        return super.killedEntity(level, entity);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide && !isDrained() && !isInvisible()) breathe();
    }

    /** Дыхание тела: котёл железного дымит, серебро и Эфирная сталь роняют искры, из соломы летят соломинки. */
    private void breathe() {
        switch (material()) {
            case IRON -> {
                if (core() != GolemCore.COLLECTOR && core() != GolemCore.PORTER && random.nextInt(12) == 0) {
                    float a = yBodyRot * net.minecraft.util.Mth.DEG_TO_RAD;
                    double x = 0.125, z = -0.31; // труба котла: справа за спиной
                    level().addParticle(net.minecraft.core.particles.ParticleTypes.WHITE_SMOKE,
                            getX() - x * Math.cos(a) - z * Math.sin(a), getY() + 1.42, getZ() - x * Math.sin(a) + z * Math.cos(a), 0, 0.025, 0);
                }
            }
            case STARSILVER, ETHER_STEEL -> {
                if (random.nextInt(18) == 0) level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(),
                        material() == GolemMaterial.STARSILVER ? 0xB4D8E4FF : 0xB470E8FF), getRandomX(0.7), getRandomY(), getRandomZ(0.7), 0, 0.012, 0);
            }
            case STRAW -> {
                if (walkAnimation.speed() > 0.2f && random.nextInt(16) == 0) level().addParticle(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.HAY_BLOCK.defaultBlockState()),
                        getRandomX(0.5), getY() + 0.5, getRandomZ(0.5), 0, 0, 0);
            }
            default -> {}
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // Солома горит (16.2): огонь бьёт вдвое сильнее.
        if (material().flammable() && source.is(DamageTypeTags.IS_FIRE)) amount *= 2f;
        return super.hurt(source, amount);
    }

    /** По лестницам забирается только деревянный (16.2). */
    @Override
    public boolean onClimbable() {
        return material() == GolemMaterial.WOOD && super.onClimbable();
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    // ---------- Подбор предметов (Подборщик) ----------

    @Override
    public boolean wantsToPickUp(ItemStack stack) {
        return wantsKind(stack) && inventory.canAddItem(stack);
    }

    @Override
    protected void pickUpItem(ItemEntity item) {
        InventoryCarrier.pickUpItem(this, this, item);
    }

    // ---------- Хозяин: ПКМ — состояние, Shift+ПКМ — разобрать ----------

    public boolean isOwner(Player player) {
        UUID owner = owner();
        return owner == null || owner.equals(player.getUUID());
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
        if (!isOwner(player) && !player.isCreative()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player.isShiftKeyDown()) {
            dismantle();
        } else {
            player.displayClientMessage(status(), true);
        }
        return InteractionResult.CONSUME;
    }

    public Component status() {
        int used = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) if (!inventory.getItem(i).isEmpty()) used++;
        BlockPos h = home();
        Component line = Component.translatable("message.arcanum.golem_status", getName(),
                Component.translatable("golem.arcanum.core." + core().id), h.getX(), h.getY(), h.getZ(),
                Component.translatable(isDrained() ? "message.arcanum.golem_drained" : "message.arcanum.golem_fed"),
                used, inventory.getContainerSize(), channel < 0
                        ? Component.translatable("message.arcanum.golem_no_channel") : GolemStaffItem.channelName(channel));
        if (upgrades.isEmpty()) return line;
        net.minecraft.network.chat.MutableComponent list = Component.empty();
        for (GolemUpgrade u : upgrades) {
            if (!list.getSiblings().isEmpty()) list.append(", ");
            list.append(Component.translatable("golem.arcanum.upgrade." + u.id));
        }
        return Component.empty().append(line).append(" · ").append(list);
    }

    /** Разбор хозяином: груз, оболочка, ядро и улучшения выпадают, голем исчезает. */
    public void dismantle() {
        dropInventory();
        spawnAtLocation(new ItemStack(Reg.GOLEM_SHELL_ITEMS.get(material()).get()));
        spawnAtLocation(new ItemStack(Reg.GOLEM_CORES.get(core()).get()));
        dropUpgrades();
        playSound(SoundEvents.ITEM_FRAME_REMOVE_ITEM, 1f, 0.8f);
        discard();
    }

    private void dropInventory() {
        for (ItemStack stack : inventory.removeAllItems()) spawnAtLocation(stack);
    }

    /** При гибели теряется оболочка; груз, ядро и улучшения остаются. */
    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        dropInventory();
        spawnAtLocation(new ItemStack(Reg.GOLEM_CORES.get(core()).get()));
        dropUpgrades();
    }

    private void dropUpgrades() {
        for (GolemUpgrade u : upgrades) spawnAtLocation(new ItemStack(Reg.GOLEM_UPGRADES.get(u).get()));
        upgrades.clear();
    }

    @Override
    public void remove(RemovalReason reason) {
        UUID owner = owner();
        if (!level().isClientSide && reason.shouldDestroy() && owner != null && level().getServer() != null) {
            GolemIndex.get(level().getServer()).remove(owner, getUUID());
        }
        super.remove(reason);
    }

    // ---------- Имя и звуки по материалу ----------

    @Override
    protected Component getTypeName() {
        return Component.translatable("entity.arcanum.golem." + material().id);
    }

    private SoundType soundType() {
        return switch (material()) {
            case STRAW -> SoundType.GRASS;
            case CLAY -> SoundType.GRAVEL;
            case WOOD -> SoundType.WOOD;
            case STONE -> SoundType.STONE;
            case IRON, STARSILVER, ETHER_STEEL -> SoundType.METAL;
        };
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return metallic() ? arcanum.core.Reg.sfx("entity.golem.hurt") : soundType().getHitSound();
    }

    /** Железо, Звёздное серебро и Эфирная сталь звенят своими звуками (веха «Арт», п. 4.39); солома, глина, дерево, камень — звуком материала. */
    private boolean metallic() {
        var m = material();
        return m == GolemMaterial.IRON || m == GolemMaterial.STARSILVER || m == GolemMaterial.ETHER_STEEL;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return metallic() ? arcanum.core.Reg.sfx("entity.golem.death") : soundType().getBreakSound();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        SoundType t = soundType();
        if (metallic()) playSound(arcanum.core.Reg.sfx("entity.golem.step"), 0.35f, 0.9f + random.nextFloat() * 0.2f);
        else playSound(t.getStepSound(), t.getVolume() * 0.3f, t.getPitch());
    }

    // ---------- Сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Material", material().id);
        tag.putString("Core", core().id);
        UUID owner = owner();
        if (owner != null) tag.putUUID("Owner", owner);
        tag.put("Home", NbtUtils.writeBlockPos(home()));
        tag.putInt("Zone", zoneRadius);
        tag.putInt("Channel", channel);
        tag.putBoolean("Cull", cull);
        tag.putLongArray("PlantSpots", plantSpots.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putInt("FeedIn", feedIn);
        tag.putBoolean("Drained", isDrained());
        net.minecraft.nbt.ListTag ups = new net.minecraft.nbt.ListTag();
        for (GolemUpgrade u : upgrades) ups.add(net.minecraft.nbt.StringTag.valueOf(u.id));
        tag.put("Upgrades", ups);
        writeInventoryToTag(tag, registryAccess());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        GolemMaterial material = GolemMaterial.byId(tag.getString("Material"));
        entityData.set(DATA_MATERIAL, (byte) material.ordinal());
        entityData.set(DATA_CORE, (byte) GolemCore.byId(tag.getString("Core")).ordinal());
        entityData.set(DATA_OWNER, tag.hasUUID("Owner") ? Optional.of(tag.getUUID("Owner")) : Optional.empty());
        if (tag.contains("Zone")) zoneRadius = Math.max(1, tag.getInt("Zone"));
        channel = tag.contains("Channel") ? tag.getInt("Channel") : -1;
        cull = tag.getBoolean("Cull");
        plantSpots.clear();
        for (long l : tag.getLongArray("PlantSpots")) plantSpots.add(BlockPos.of(l));
        NbtUtils.readBlockPos(tag, "Home").ifPresent(this::setHome);
        feedIn = tag.contains("FeedIn") ? tag.getInt("FeedIn") : 1;
        upgrades.clear();
        for (net.minecraft.nbt.Tag t : tag.getList("Upgrades", net.minecraft.nbt.Tag.TAG_STRING)) {
            GolemUpgrade u = GolemUpgrade.byId(t.getAsString());
            if (u != null) upgrades.add(u);
        }
        applyMaterial();
        setDrained(tag.getBoolean("Drained"));
        inventory = new SimpleContainer(slots());
        readInventoryFromTag(tag, registryAccess());
    }
}
