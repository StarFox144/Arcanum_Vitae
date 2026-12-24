package arcanum.gear;

import arcanum.ArcanumMod;
import arcanum.accessory.Accessories;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.warp.Warp;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.SimpleTier;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Новое оружие из руд п. 4.108 (п. 4.111). У каждого — свой удар в руке (HandAnimations) и своё свойство:
 * <ul>
 *   <li>Люминитовый кинжал — быстрый; удар в спину вдвое сильнее, цель подсвечена (Свечение 4 с);</li>
 *   <li>Копьё грозового кварца — длинный выпад (+1,5 блока досягаемости); зажать ПКМ и отпустить — бросок
 *       ({@link ThrownSpear}), с цели молния перескакивает на 3 ближних (в грозу — на 6);</li>
 *   <li>Коса из скверностекла — широкий взмах: полный удар задевает всех в дуге 110° перед собой (60 % урона),
 *       косарь пьёт 20 % нанесённого урона, цель слабеет; цена — Помутнение (за убийство косой и игроку-цели);</li>
 *   <li>Молот пепельного железа — тяжёлый, поджигает; зажать ПКМ и отпустить — удар о землю: волна вокруг,
 *       подбрасывает и опаляет (перезарядка 6 с);</li>
 *   <li>янтарные кирка, топор и лопата — смола бережёт: каждая трата прочности с шансом 30 % не тратится;</li>
 *   <li>Янтарный амулет (гнездо шеи) — враги рядом вязнут (Замедление I), ударивший носителя — Замедление II.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Weapons {
    private Weapons() {}

    /** Люминит: прочность 520, урон +2, чары 18 (лёгкий, светлый металл). */
    public static final Tier LUMINITE = new SimpleTier(BlockTags.INCORRECT_FOR_IRON_TOOL, 520, 6.5f, 2.0f, 18,
            () -> Ingredient.of(Reg.LUMINITE.get()));
    public static final Tier STORM = new SimpleTier(BlockTags.INCORRECT_FOR_IRON_TOOL, 640, 6.0f, 3.0f, 14,
            () -> Ingredient.of(Reg.STORM_QUARTZ.get()));
    public static final Tier BLIGHT = new SimpleTier(BlockTags.INCORRECT_FOR_DIAMOND_TOOL, 900, 7.0f, 3.5f, 12,
            () -> Ingredient.of(Reg.BLIGHTGLASS_SHARD.get()));
    public static final Tier ASH = new SimpleTier(BlockTags.INCORRECT_FOR_DIAMOND_TOOL, 1100, 5.0f, 4.0f, 10,
            () -> Ingredient.of(Reg.ASH_IRON_INGOT.get()));
    /** Янтарь: мягче железа (380), но быстрый (7,5) и податливый чарам (22). */
    public static final Tier AMBER = new SimpleTier(BlockTags.INCORRECT_FOR_IRON_TOOL, 380, 7.5f, 2.0f, 22,
            () -> Ingredient.of(Reg.AMBER.get()));

    public static final int LUMINITE_COLOR = 0x8CFFD0, STORM_COLOR = 0xB8DCFF, BLIGHT_COLOR = 0xD87AE0, EMBER = 0xFF8A3C,
            AMBER_COLOR = 0xFFB43C;

    // --- кинжал
    /** Удар в спину: атакующий позади цели — за пределами 105° от её взгляда. */
    public static final double BACK_DOT = -0.26;
    public static final int GLOW_TICKS = 80;
    // --- коса
    public static final float REAP_SHARE = 0.6f, REAP_RANGE = 3.5f, REAP_ARC = 110f, LIFESTEAL = 0.2f;
    public static final int WEAKNESS_TICKS = 80;
    // --- молот
    public static final float SLAM_RADIUS = 4.5f, SLAM_DAMAGE = 7f;
    public static final int SLAM_CHARGE = 8, SLAM_COOLDOWN = 120, SLAM_WEAR = 3;
    /** радиус кольца огня вокруг удара о землю (Fx.EMBERS) */
    public static final double SLAM_FIRE_R = 2.6;
    // --- янтарь
    public static final float AMBER_SAVE = 0.3f, CHARM_RANGE = 5f;
    public static final int CHARM_SLOW = 30, CHARM_RETALIATE = 60;

    private static void tooltip(List<Component> tooltip, String key) {
        tooltip.add(Component.translatable("tooltip.arcanum." + key).withStyle(ChatFormatting.GRAY));
    }

    /** Атакующий позади цели: вектор к нему расходится с её взглядом (по горизонтали) больше чем на 105°. */
    public static boolean behind(Entity attacker, Entity target) {
        float yaw = target instanceof LivingEntity l ? l.getYHeadRot() : target.getYRot();
        Vec3 look = Vec3.directionFromRotation(0f, yaw);
        Vec3 to = attacker.position().subtract(target.position()).multiply(1, 0, 1);
        if (to.lengthSqr() < 1e-6) return false;
        return look.dot(to.normalize()) < BACK_DOT;
    }

    /** Кого задевает волна, дуга косы или молния: живые, не сам, не союзники, не стойки; игроков — только если можно. */
    public static boolean fair(Entity self, LivingEntity e) {
        if (e == self || !e.isAlive() || e instanceof ArmorStand) return false;
        if (self != null && (self.isAlliedTo(e) || e.isAlliedTo(self))) return false;
        if (e instanceof net.minecraft.world.entity.OwnableEntity o && self != null && self.equals(o.getOwner())) return false;
        if (e instanceof Player other && self instanceof Player p) return p.canHarmPlayer(other);
        return true;
    }

    static ItemAttributeModifiers attributes(double damage, double speed, double reach) {
        var b = ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, damage - 1.0,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED, new AttributeModifier(Item.BASE_ATTACK_SPEED_ID, speed - 4.0,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        if (reach != 0) {
            b.add(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(ArcanumMod.rl("weapon_reach"), reach,
                    AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        }
        return b.build();
    }

    /** Общая часть предметов на GeckoLib: кэш и контроллеры по имени (GearAnims). */
    interface Geo extends GeoItem {
        @Override
        default void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name((Item) this));
        }
    }

    // ---------------------------------------------------------------- кинжал

    public static class Dagger extends SwordItem implements Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 4 (1 + 2 + 1), скорость 2,4 — как у ванильного меча 1,6 в полтора раза чаще. */
        public Dagger(Properties properties) {
            super(LUMINITE, properties.attributes(SwordItem.createAttributes(LUMINITE, 1, -1.6f)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public float getAttackDamageBonus(Entity target, float damage, DamageSource source) {
            return source.getEntity() != null && behind(source.getEntity(), target) ? damage : 0f;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            super.postHurtEnemy(stack, target, attacker);
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, GLOW_TICKS, 0), attacker);
            if (target.level() instanceof ServerLevel level && behind(attacker, target)) {
                Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
                Fx.send(level, Fx.Kind.HIT, at, at.subtract(attacker.getEyePosition()).normalize(), LUMINITE_COLOR, 1.5f);
                level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.9f, 1.13f);
            }
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "luminite_dagger");
        }
    }

    // ---------------------------------------------------------------- копьё

    public static class Spear extends TieredItem implements Geo {
        public static final int THROW_TICKS = 10;
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 8, скорость 1,1, досягаемость +1,5; ломать блоки не умеет (как трезубец). */
        public Spear(Properties properties) {
            super(STORM, properties.attributes(attributes(8.0, 1.1, 1.5)).component(DataComponents.TOOL, TridentItem.createToolProperties()));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
            return !player.isCreative();
        }

        @Override
        public UseAnim getUseAnimation(ItemStack stack) {
            return UseAnim.SPEAR;
        }

        @Override
        public int getUseDuration(ItemStack stack, LivingEntity entity) {
            return 72000;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getDamageValue() >= stack.getMaxDamage() - 1) return InteractionResultHolder.fail(stack);
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }

        @Override
        public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
            if (!(entity instanceof Player player) || getUseDuration(stack, entity) - timeLeft < THROW_TICKS) return;
            if (!level.isClientSide) {
                stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(player.getUsedItemHand()));
                ThrownSpear spear = new ThrownSpear(level, player, stack);
                spear.shootFromRotation(player, player.getXRot(), player.getYRot(), 0f, 2.6f, 1f);
                if (player.hasInfiniteMaterials()) spear.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
                level.addFreshEntity(spear);
                level.playSound(null, spear, SoundEvents.TRIDENT_THROW.value(), SoundSource.PLAYERS, 1f, 1.2f);
                if (!player.hasInfiniteMaterials()) player.getInventory().removeItem(stack);
            }
            player.awardStat(Stats.ITEM_USED.get(this));
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            return true;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            stack.hurtAndBreak(1, attacker, EquipmentSlot.MAINHAND);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "storm_quartz_spear");
        }
    }

    // ---------------------------------------------------------------- коса

    public static class Scythe extends SwordItem implements Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 8,5 (1 + 3,5 + 4), скорость 1. */
        public Scythe(Properties properties) {
            super(BLIGHT, properties.attributes(SwordItem.createAttributes(BLIGHT, 4, -3.0f)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            super.postHurtEnemy(stack, target, attacker);
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, WEAKNESS_TICKS, 0), attacker);
            if (target instanceof ServerPlayer sp) Warp.addEvent(sp, 1);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "blightglass_scythe");
        }
    }

    /**
     * Взмах косы: все в дуге {@link #REAP_ARC}° перед косарём в {@link #REAP_RANGE} блоках (кроме главной цели) получают
     * {@link #REAP_SHARE} его урона. Возвращает число задетых.
     */
    public static int reap(Player p, Entity main) {
        float dmg = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE) * REAP_SHARE;
        Vec3 look = p.getViewVector(1f).multiply(1, 0, 1);
        if (look.lengthSqr() < 1e-6) return 0;
        look = look.normalize();
        double cos = Math.cos(Math.toRadians(REAP_ARC / 2));
        int n = 0;
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(REAP_RANGE, 1.0, REAP_RANGE))) {
            if (e == main || !fair(p, e)) continue;
            Vec3 d = e.position().subtract(p.position()).multiply(1, 0, 1);
            double dist = d.length();
            if (dist > REAP_RANGE || dist < 1e-3 || d.scale(1 / dist).dot(look) < cos) continue;
            if (e.hurt(p.damageSources().playerAttack(p), dmg)) {
                e.knockback(0.35, -look.x, -look.z);
                n++;
            }
        }
        if (p.level() instanceof ServerLevel level) {
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1f, 0.7f);
            Vec3 c = p.position().add(look.scale(1.6)).add(0, p.getBbHeight() * 0.45, 0);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 3, 0.9, 0.05, 0.9, 0);
        }
        return n;
    }

    @SubscribeEvent
    static void onAttack(AttackEntityEvent event) {
        Player p = event.getEntity();
        if (p.level().isClientSide || !(p.getMainHandItem().getItem() instanceof Scythe)) return;
        if (p.getAttackStrengthScale(0.5f) < 0.9f) return;
        reap(p, event.getTarget());
    }

    /** Коса пьёт кровь: косарь лечится на 20 % урона, нанесённого косой (и главной цели, и задетым взмахом). */
    @SubscribeEvent
    static void onDamaged(LivingDamageEvent.Post event) {
        if (!(event.getSource().getDirectEntity() instanceof Player p) || event.getSource().getEntity() != p) return;
        if (!(p.level() instanceof ServerLevel level) || !(p.getMainHandItem().getItem() instanceof Scythe)) return;
        float heal = event.getNewDamage() * LIFESTEAL;
        if (heal <= 0f) return;
        p.heal(heal);
        LivingEntity t = event.getEntity();
        Vec3 from = t.position().add(0, t.getBbHeight() * 0.6, 0), to = p.position().add(0, p.getBbHeight() * 0.6, 0);
        Fx.send(level, Fx.Kind.DRAIN, from, to.subtract(from), BLIGHT_COLOR, 0.5f);
    }

    /** Убийство косой оставляет на косаре временное Помутнение. */
    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getSource().getDirectEntity() instanceof ServerPlayer p && event.getSource().getEntity() == p
                && p.getMainHandItem().getItem() instanceof Scythe) {
            Warp.addEvent(p, 1);
        }
    }

    // ---------------------------------------------------------------- молот

    public static class Hammer extends TieredItem implements Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 11, скорость 0,75; не горит в лаве. */
        public Hammer(Properties properties) {
            super(ASH, properties.fireResistant().attributes(attributes(11.0, 0.75, 0)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
            return !player.isCreative();
        }

        @Override
        public UseAnim getUseAnimation(ItemStack stack) {
            return UseAnim.SPEAR;
        }

        @Override
        public int getUseDuration(ItemStack stack, LivingEntity entity) {
            return 72000;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }

        @Override
        public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
            if (!(entity instanceof Player player) || getUseDuration(stack, entity) - timeLeft < SLAM_CHARGE) return;
            player.getCooldowns().addCooldown(this, SLAM_COOLDOWN);
            if (level instanceof ServerLevel server) {
                InteractionHand hand = player.getUsedItemHand();
                slam(server, player);
                stack.hurtAndBreak(SLAM_WEAR, player, LivingEntity.getSlotForHand(hand));
                player.swing(hand, true);
            }
            player.awardStat(Stats.ITEM_USED.get(this));
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            return true;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            stack.hurtAndBreak(1, attacker, EquipmentSlot.MAINHAND);
            target.igniteForSeconds(3f);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "ash_iron_hammer");
        }
    }

    /**
     * Удар молота о землю: все в {@link #SLAM_RADIUS} блоках получают до {@link #SLAM_DAMAGE} (к краю — на 40 % меньше),
     * их подбрасывает и отталкивает, они загораются на 2 с. Возвращает число задетых.
     */
    public static int slam(ServerLevel level, Player p) {
        Vec3 c = p.position();
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(SLAM_RADIUS, 1.5, SLAM_RADIUS))) {
            if (!fair(p, e)) continue;
            Vec3 d = e.position().subtract(c).multiply(1, 0, 1);
            double dist = d.length();
            if (dist > SLAM_RADIUS) continue;
            float k = 1f - 0.4f * (float) (dist / SLAM_RADIUS);
            if (e.hurt(p.damageSources().playerAttack(p), SLAM_DAMAGE * k)) {
                Vec3 push = dist < 1e-3 ? Vec3.ZERO : d.scale(0.65 / dist);
                e.push(push.x, 0.5 * k + 0.15, push.z);
                e.hurtMarked = true;
                e.igniteForSeconds(2f);
                n++;
            }
        }
        Fx.send(level, Fx.Kind.SLAM, c, EMBER, 1.15f);
        // огонь кольцом вокруг, а не у ног и без дыма: FIREBURST (дым, белая вспышка) закрывал обзор от первого лица
        Fx.send(level, Fx.Kind.EMBERS, c, EMBER, (float) SLAM_FIRE_R);
        level.playSound(null, p.blockPosition(), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1f, 0.75f);
        level.playSound(null, p.blockPosition(), Reg.sfx("fx.slam"), SoundSource.PLAYERS, 0.8f, 1.1f);
        return n;
    }

    // ---------------------------------------------------------------- янтарь

    /** Смола бережёт: из amount единиц износа каждая с шансом {@link #AMBER_SAVE} не тратится. */
    public static int amberWear(int amount, RandomSource random) {
        int out = 0;
        for (int i = 0; i < amount; i++) if (random.nextFloat() >= AMBER_SAVE) out++;
        return out;
    }

    private static RandomSource random(LivingEntity e) {
        return e != null ? e.getRandom() : RandomSource.create();
    }

    public static class AmberPickaxe extends PickaxeItem implements Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public AmberPickaxe(Properties properties) {
            super(AMBER, properties.attributes(PickaxeItem.createAttributes(AMBER, 1.0f, -2.8f)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, T entity, java.util.function.Consumer<Item> onBroken) {
            return amberWear(amount, random(entity));
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "amber_tool");
        }
    }

    public static class AmberAxe extends AxeItem implements Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public AmberAxe(Properties properties) {
            super(AMBER, properties.attributes(AxeItem.createAttributes(AMBER, 5.5f, -3.05f)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, T entity, java.util.function.Consumer<Item> onBroken) {
            return amberWear(amount, random(entity));
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "amber_tool");
        }
    }

    public static class AmberShovel extends ShovelItem implements Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public AmberShovel(Properties properties) {
            super(AMBER, properties.attributes(ShovelItem.createAttributes(AMBER, 1.5f, -3.0f)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, T entity, java.util.function.Consumer<Item> onBroken) {
            return amberWear(amount, random(entity));
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "amber_tool");
        }
    }

    /** Янтарный амулет: аксессуар шеи. */
    public static class AmberCharm extends Item {
        public AmberCharm(Properties properties) {
            super(properties.stacksTo(1));
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "amber_charm");
        }
    }

    /** Враги в {@link #CHARM_RANGE} блоках от носителя амулета вязнут: Замедление I, обновляется раз в секунду. */
    public static int charmPulse(Player p) {
        int n = 0;
        for (Mob m : p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(CHARM_RANGE),
                m -> m instanceof Enemy && m.isAlive() && m.distanceToSqr(p) <= CHARM_RANGE * CHARM_RANGE)) {
            m.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, CHARM_SLOW, 0, true, true), p);
            n++;
        }
        return n;
    }

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        Player p = event.getEntity();
        if (p.level().isClientSide || p.tickCount % 20 != 0 || !Accessories.wears(p, Reg.AMBER_CHARM.get())) return;
        charmPulse(p);
    }

    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Player p && !p.level().isClientSide && event.getSource().getEntity() instanceof LivingEntity attacker
                && attacker != p && Accessories.wears(p, Reg.AMBER_CHARM.get())) {
            attacker.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, CHARM_RETALIATE, 1), p);
        }
    }
}
