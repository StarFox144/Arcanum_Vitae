package arcanum.gear;

import arcanum.ArcanumMod;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.staff.ElementSigils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.SimpleTier;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Трофеи боссов тира 4 (п. 4.112): по одному оружию с каждого, со свойством хозяина. Падают с босса (не с эха).
 * <ul>
 *   <li>Копьё Порога (Страж Порога) — долгий выпад (+2 блока), в руке не сбить с ног; зажать ПКМ и отпустить —
 *       разлом: трещина бежит по полу на 9 блоков вперёд, из неё блок за блоком растут каменные шипы, задетых
 *       подбрасывает;</li>
 *   <li>Студенистый хлыст (Матерь Слизи) — бьёт на 3 блока дальше, удар липнет (Медлительность); ПКМ — хлёст на
 *       12 блоков: существо притягивает к себе и оно вязнет, блок — подтягивает к нему самого;</li>
 *   <li>Набатный кистень (Безмолвный Хор) — колокол на цепи, тяжёлый; удар звенит и глушит (Слабость); зажать
 *       и отпустить — набат: звуковое кольцо на 7 блоков бьёт и отбрасывает врагов, отбивает летящие снаряды;</li>
 *   <li>Игла Ткача (Ткач Миров) — быстрая рапира; третий укол подряд по одной цели затягивает петлю (держит 2 с);
 *       ПКМ — стежок: рывок по нити на 8 блоков, все на пути ранены и связаны;</li>
 *   <li>Скипетр Роя (Королева Улья, п. 4.125) — булава, удар вязнет в меду; ПКМ — три пчелы летят к цели, жалят и исчезают.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class BossTrophies {
    private BossTrophies() {}

    public static final Tier THRESHOLD = new SimpleTier(BlockTags.INCORRECT_FOR_NETHERITE_TOOL, 1800, 8f, 5f, 15,
            () -> Ingredient.of(Reg.THRESHOLD_HEART.get()));
    public static final Tier MOTHER = new SimpleTier(BlockTags.INCORRECT_FOR_NETHERITE_TOOL, 1800, 8f, 3f, 18,
            () -> Ingredient.of(Reg.CORRUPTION_CORE.get()));
    public static final Tier CHOIR = new SimpleTier(BlockTags.INCORRECT_FOR_NETHERITE_TOOL, 1800, 8f, 5f, 15,
            () -> Ingredient.of(Reg.SILENT_SHARD.get()));
    public static final Tier WEAVER = new SimpleTier(BlockTags.INCORRECT_FOR_NETHERITE_TOOL, 1800, 8f, 3f, 20,
            () -> Ingredient.of(Reg.WORLD_THREAD.get()));

    /** Скипетр Королевы Улья слабее трофеев Изнанки: её можно победить раньше Стража Порога. */
    public static final Tier HIVE = new SimpleTier(BlockTags.INCORRECT_FOR_DIAMOND_TOOL, 1200, 7f, 3f, 18, () -> Ingredient.of(Reg.ROYAL_JELLY.get()));

    /** Цвета хозяев: фиолет Врат, розовый студень Матери, бледное золото колокола, золотая нить Ткача. */
    public static final int VIOLET = 0xB070F0, PINK = 0xFF8CD0, BELL = 0xF4DC9A, GOLD = 0xF8D860;

    public static final int RIFT_CHARGE = 12, RIFT_LENGTH = 9, RIFT_COOLDOWN = 160, RIFT_WEAR = 2;
    public static final float RIFT_DAMAGE = 9f;
    public static final double RIFT_WIDTH = 1.4;

    public static final int LASH_COOLDOWN = 50, STICKY_TICKS = 40;
    public static final double LASH_RANGE = 12;
    public static final float LASH_DAMAGE = 4f;

    public static final int TOLL_CHARGE = 10, TOLL_COOLDOWN = 200, TOLL_WEAR = 2, DAZE_TICKS = 60;
    public static final double TOLL_RADIUS = 7;
    public static final float TOLL_DAMAGE = 6f;

    public static final int STITCH_COOLDOWN = 120, STITCH_HITS = 3, STITCH_WINDOW = 60, SNARE_TICKS = 40;
    public static final double STITCH_RANGE = 8;
    public static final float STITCH_DAMAGE = 8f;

    public static final int BEES = 3, BEE_LIFE = 160, SWARM_COOLDOWN = 200;
    public static final double SWARM_RANGE = 16;
    public static final float BEE_STING = 4f;
    /** Метка пчёл скипетра: живут {@link #BEE_LIFE} тиков и не переживают выгрузку мира. */
    public static final String SWARM_TAG = "arcanum_swarm";

    private static void tooltip(List<Component> tooltip, String key) {
        tooltip.add(Component.translatable("tooltip.arcanum." + key).withStyle(ChatFormatting.GRAY));
    }

    private static ItemAttributeModifiers attributes(double damage, double speed, double reach, double steady) {
        ItemAttributeModifiers base = Weapons.attributes(damage, speed, reach);
        if (steady <= 0) return base;
        return base.withModifierAdded(Attributes.KNOCKBACK_RESISTANCE, new AttributeModifier(ArcanumMod.rl("trophy_steady"), steady,
                AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
    }

    // ---------------------------------------------------------------- отложенные шаги (разлом, волны набата)

    private record Task(ServerLevel level, long due, Runnable run) {}

    private static final List<Task> TASKS = new ArrayList<>();

    public static void later(ServerLevel level, int delay, Runnable run) {
        if (delay <= 0) run.run();
        else TASKS.add(new Task(level, level.getGameTime() + delay, run));
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (TASKS.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        List<Task> due = new ArrayList<>();
        for (Iterator<Task> it = TASKS.iterator(); it.hasNext(); ) {
            Task t = it.next();
            if (t.level == level && t.due <= now) {
                due.add(t);
                it.remove();
            }
        }
        for (Task t : due) t.run.run();
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        TASKS.clear();
    }

    /** Общая часть оружия, которое заряжают (зажать ПКМ и отпустить): поза трезубца, долгое удержание. */
    abstract static class Charged extends TieredItem implements Weapons.Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
        private final int charge;

        Charged(Tier tier, Properties properties, int charge) {
            super(tier, properties);
            this.charge = charge;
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
            if (!(entity instanceof Player player) || getUseDuration(stack, entity) - timeLeft < charge) return;
            player.getCooldowns().addCooldown(this, cooldown());
            if (level instanceof ServerLevel server) {
                InteractionHand hand = player.getUsedItemHand();
                release(server, player);
                stack.hurtAndBreak(wear(), player, LivingEntity.getSlotForHand(hand));
                player.swing(hand, true);
            }
            player.awardStat(Stats.ITEM_USED.get(this));
        }

        abstract void release(ServerLevel level, Player player);

        abstract int cooldown();

        abstract int wear();

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            return true;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            stack.hurtAndBreak(1, attacker, EquipmentSlot.MAINHAND);
        }
    }

    // ---------------------------------------------------------------- Копьё Порога

    public static class ThresholdSpear extends Charged {
        /** Урон 10, скорость 1, досягаемость +2; в руке — устойчивость к отбрасыванию 0,5. */
        public ThresholdSpear(Properties properties) {
            super(THRESHOLD, properties.fireResistant().attributes(attributes(10.0, 1.0, 2.0, 0.5))
                    .component(DataComponents.TOOL, TridentItem.createToolProperties()), RIFT_CHARGE);
        }

        @Override
        void release(ServerLevel level, Player player) {
            rift(level, player);
        }

        @Override
        int cooldown() {
            return RIFT_COOLDOWN;
        }

        @Override
        int wear() {
            return RIFT_WEAR;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "threshold_spear");
        }
    }

    /**
     * Разлом: от ног игрока вперёд (по взгляду, по горизонтали) бежит трещина на {@link #RIFT_LENGTH} блоков — до стены
     * или обрыва; каждый тик из неё растёт гребень шипов, задетых в полосе {@link #RIFT_WIDTH} подбрасывает
     * ({@link #RIFT_DAMAGE}, каждого — один раз). Возвращает длину трещины.
     */
    public static int rift(ServerLevel level, Player p) {
        Vec3 dir = Vec3.directionFromRotation(0f, p.getYRot());
        Vec3 start = new Vec3(p.getX(), p.getY(), p.getZ()).add(dir.scale(0.8));
        double y = p.getY();
        int stop = RIFT_LENGTH;
        for (int k = 1; k <= RIFT_LENGTH; k++) {
            Vec3 at = start.add(dir.scale(k));
            BlockPos pos = BlockPos.containing(at.x, y + 0.5, at.z);
            var shape = level.getBlockState(pos).getCollisionShape(level, pos);
            if (!shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.5 || level.getBlockState(pos.below()).isAir()) {
                stop = k - 1;
                break;
            }
        }
        Fx.send(level, Fx.Kind.FISSURE, start.add(0, 0.02, 0), dir.scale(Math.max(1, stop)), VIOLET, 1f);
        level.playSound(null, p.blockPosition(), SoundEvents.MACE_SMASH_GROUND, SoundSource.PLAYERS, 1f, 0.6f);
        level.playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.2f, 0.7f);
        Set<UUID> hit = new HashSet<>();
        final int length = stop;
        for (int k = 0; k <= length; k++) {
            final int step = k;
            later(level, k, () -> riftStep(level, p, start, dir, y, step, hit));
        }
        return length;
    }

    private static void riftStep(ServerLevel level, Player p, Vec3 start, Vec3 dir, double y, int k, Set<UUID> hit) {
        Vec3 at = start.add(dir.scale(k));
        var r = level.random;
        if (k >= 1) {
            double j = (r.nextDouble() - 0.5) * 0.4;
            BlockState body = (k % 3 == 0 ? Blocks.COBBLED_DEEPSLATE : Blocks.DEEPSLATE).defaultBlockState();
            ElementSigils.raiseSpike(level, at.x - dir.z * j, y, at.z + dir.x * j, 1.15f + r.nextFloat() * 0.3f + k * 0.03f,
                    body, Blocks.AMETHYST_BLOCK.defaultBlockState(), 16);
            if (k % 2 == 0) {
                double side = (k % 4 == 0 ? 0.75 : -0.75) + j;
                ElementSigils.raiseSpike(level, at.x - dir.z * side, y, at.z + dir.x * side, 0.75f + r.nextFloat() * 0.25f,
                        Blocks.TUFF.defaultBlockState(), Blocks.AMETHYST_BLOCK.defaultBlockState(), 12);
            }
            if (k % 2 == 1) level.playSound(null, BlockPos.containing(at), SoundEvents.POINTED_DRIPSTONE_LAND, SoundSource.PLAYERS, 1f,
                    0.7f + r.nextFloat() * 0.3f);
        }
        AABB box = new AABB(at.x - 1.2, y - 0.5, at.z - 1.2, at.x + 1.2, y + 2.4, at.z + 1.2).inflate(RIFT_WIDTH * 0.5, 0, RIFT_WIDTH * 0.5);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> Weapons.fair(p, e))) {
            if (hit.contains(e.getUUID()) || e.getY() - y > 2.2) continue;
            Vec3 d = e.position().subtract(start);
            double along = d.x * dir.x + d.z * dir.z, side = Math.abs(d.x * dir.z - d.z * dir.x);
            if (along < k - 1.2 || along > k + 1.2 || side > RIFT_WIDTH) continue;
            hit.add(e.getUUID());
            e.hurt(p.damageSources().playerAttack(p), RIFT_DAMAGE);
            e.setDeltaMovement(e.getDeltaMovement().add(dir.x * 0.2, 0.7, dir.z * 0.2));
            e.hurtMarked = true;
        }
    }

    // ---------------------------------------------------------------- Студенистый хлыст

    public static class JellyWhip extends TieredItem implements Weapons.Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 7, скорость 1,3, досягаемость +3. */
        public JellyWhip(Properties properties) {
            super(MOTHER, properties.attributes(attributes(7.0, 1.3, 3.0, 0)));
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
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
            player.getCooldowns().addCooldown(this, LASH_COOLDOWN);
            if (level instanceof ServerLevel server) {
                lash(server, player);
                stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            }
            player.swing(hand, true);
            player.awardStat(Stats.ITEM_USED.get(this));
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            return true;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            stack.hurtAndBreak(1, attacker, EquipmentSlot.MAINHAND);
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, STICKY_TICKS, 0), attacker);
            if (target.level() instanceof ServerLevel level) {
                Fx.send(level, Fx.Kind.SPLASH, target.position().add(0, target.getBbHeight() * 0.6, 0), PINK, 0.45f);
                level.playSound(null, target.blockPosition(), SoundEvents.SLIME_ATTACK, SoundSource.PLAYERS, 0.8f, 1.1f);
            }
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "jelly_whip");
        }
    }

    /** Что сделал хлёст. */
    public enum Lash { MISS, PULL, GRAPPLE }

    /**
     * Хлёст на {@link #LASH_RANGE} блоков по взгляду: первое живое на пути притягивает к игроку ({@link #LASH_DAMAGE},
     * Медлительность II 3 с); если на пути раньше блок — игрока самого тянет к нему (падение не считается).
     */
    public static Lash lash(ServerLevel level, Player p) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle(), end = eye.add(look.scale(LASH_RANGE));
        BlockHitResult wall = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        Vec3 stop = wall.getType() == HitResult.Type.MISS ? end : wall.getLocation();
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, p, eye, stop,
                p.getBoundingBox().expandTowards(look.scale(LASH_RANGE)).inflate(1), e -> e instanceof LivingEntity l && Weapons.fair(p, l), 0.4f);
        Vec3 hand = eye.add(look.scale(0.6)).add(0, -0.35, 0);
        Lash result;
        if (hit != null && hit.getEntity() instanceof LivingEntity target) {
            stop = target.position().add(0, target.getBbHeight() * 0.55, 0);
            Vec3 d = p.position().subtract(target.position());
            double dist = d.length();
            Vec3 v = dist < 1e-3 ? Vec3.ZERO : d.scale(1 / dist).scale(Math.min(1.7, 0.22 * dist + 0.4));
            target.hurt(p.damageSources().playerAttack(p), LASH_DAMAGE);
            target.setDeltaMovement(v.x, Math.max(0.3, v.y + 0.3), v.z);
            target.hurtMarked = true;
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), p);
            level.playSound(null, target.blockPosition(), SoundEvents.SLIME_ATTACK, SoundSource.PLAYERS, 1f, 0.8f);
            result = Lash.PULL;
        } else if (wall.getType() == HitResult.Type.BLOCK) {
            Vec3 d = stop.subtract(p.position());
            double dist = d.length();
            Vec3 v = dist < 1e-3 ? Vec3.ZERO : d.scale(1 / dist).scale(Math.min(1.9, 0.2 * dist + 0.6));
            p.setDeltaMovement(v.x, v.y + 0.35, v.z);
            p.hurtMarked = true;
            p.resetFallDistance();
            level.playSound(null, BlockPos.containing(stop), SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1f, 0.9f);
            result = Lash.GRAPPLE;
        } else {
            result = Lash.MISS;
        }
        Fx.send(level, Fx.Kind.BEAM, hand, stop.subtract(hand), PINK, 1f);
        if (result != Lash.MISS) Fx.send(level, Fx.Kind.SPLASH, stop, PINK, 0.7f);
        level.playSound(null, p.blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 1f, 1.13f);
        return result;
    }

    // ---------------------------------------------------------------- Набатный кистень

    public static class TollFlail extends Charged {
        /** Урон 11, скорость 0,9. */
        public TollFlail(Properties properties) {
            super(CHOIR, properties.attributes(attributes(11.0, 0.9, 0.5, 0)), TOLL_CHARGE);
        }

        @Override
        void release(ServerLevel level, Player player) {
            toll(level, player);
        }

        @Override
        int cooldown() {
            return TOLL_COOLDOWN;
        }

        @Override
        int wear() {
            return TOLL_WEAR;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            super.postHurtEnemy(stack, target, attacker);
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, DAZE_TICKS, 0), attacker);
            if (target.level() instanceof ServerLevel level) {
                level.playSound(null, target.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 0.7f, 1.05f + level.random.nextFloat() * 0.3f);
            }
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "toll_flail");
        }
    }

    /**
     * Набат: враги в {@link #TOLL_RADIUS} блоках получают до {@link #TOLL_DAMAGE} (к краю на 40 % меньше), их отбрасывает
     * от игрока, Медлительность II 2 с; чужие снаряды в круге летят обратно. Возвращает число задетых существ.
     */
    public static int toll(ServerLevel level, Player p) {
        Vec3 c = p.position();
        int n = 0;
        AABB box = p.getBoundingBox().inflate(TOLL_RADIUS, 2.5, TOLL_RADIUS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> Weapons.fair(p, e))) {
            Vec3 d = e.position().subtract(c).multiply(1, 0, 1);
            double dist = d.length();
            if (dist > TOLL_RADIUS) continue;
            float k = 1f - 0.4f * (float) (dist / TOLL_RADIUS);
            if (e.hurt(p.damageSources().playerAttack(p), TOLL_DAMAGE * k)) {
                Vec3 push = dist < 1e-3 ? Vec3.ZERO : d.scale(0.95 * k / dist);
                e.push(push.x, 0.3 * k + 0.1, push.z);
                e.hurtMarked = true;
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1), p);
                n++;
            }
        }
        deflect(level, p, TOLL_RADIUS);
        Vec3 bell = p.getEyePosition().add(p.getLookAngle().scale(0.8)).add(0, 0.4, 0);
        Fx.send(level, Fx.Kind.TOLL, bell, Vec3.ZERO, BELL, -1.4f);
        for (int i = 0; i < 6; i++) {
            final double r = 1.2 + i * 1.15;
            later(level, i * 2, () -> Fx.send(level, Fx.Kind.WAVE, c.add(0, 0.1, 0), new Vec3(r, 0, 0), BELL, 1.2f));
        }
        level.playSound(null, p.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 2f, 0.55f);
        level.playSound(null, p.blockPosition(), SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 1.2f, 0.8f);
        return n;
    }

    /** Чужие снаряды в радиусе летят обратно и становятся снарядами игрока. Возвращает их число. */
    public static int deflect(ServerLevel level, Player p, double radius) {
        int n = 0;
        for (Projectile pr : level.getEntitiesOfClass(Projectile.class, p.getBoundingBox().inflate(radius, 3, radius))) {
            if (pr.getOwner() == p || pr.distanceTo(p) > radius) continue;
            Vec3 v = pr.getDeltaMovement();
            Vec3 away = pr.position().subtract(p.getEyePosition()).normalize();
            double speed = Math.max(0.6, v.length());
            pr.setDeltaMovement(away.scale(speed));
            pr.setOwner(p);
            pr.hurtMarked = true;
            n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- Игла Ткача

    public static class NeedleRapier extends SwordItem implements Weapons.Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 7 (1 + 3 + 3), скорость 2, досягаемость +1. */
        public NeedleRapier(Properties properties) {
            super(WEAVER, properties.attributes(attributes(7.0, 2.0, 1.0, 0)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
            player.getCooldowns().addCooldown(this, STITCH_COOLDOWN);
            if (level instanceof ServerLevel server) {
                stitch(server, player);
                stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            }
            player.swing(hand, true);
            player.awardStat(Stats.ITEM_USED.get(this));
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            super.postHurtEnemy(stack, target, attacker);
            if (target.level() instanceof ServerLevel level && stitchHit(level, target)) snare(level, target, attacker);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "needle_rapier");
        }
    }

    // ---------------------------------------------------------------- Скипетр Роя (п. 4.125)

    public static class SwarmScepter extends TieredItem implements Weapons.Geo {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        /** Урон 8, скорость 1,1, досягаемость +0,5. */
        public SwarmScepter(Properties properties) {
            super(HIVE, properties.attributes(attributes(8.0, 1.1, 0.5, 0)));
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
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
            if (level instanceof ServerLevel server) {
                if (swarm(server, player).isEmpty()) { // некого жалить — заряд цел
                    player.displayClientMessage(Component.translatable("message.arcanum.scepter_idle"), true);
                    return InteractionResultHolder.fail(stack);
                }
                player.getCooldowns().addCooldown(this, SWARM_COOLDOWN);
                stack.hurtAndBreak(2, player, LivingEntity.getSlotForHand(hand));
                player.awardStat(Stats.ITEM_USED.get(this));
                player.swing(hand, true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            return true;
        }

        @Override
        public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            stack.hurtAndBreak(1, attacker, EquipmentSlot.MAINHAND);
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, STICKY_TICKS, 1), attacker);
            if (target.level() instanceof ServerLevel level) {
                Fx.send(level, Fx.Kind.SPLASH, target.position().add(0, target.getBbHeight() * 0.6, 0), arcanum.boss.HiveQueen.HONEY, 0.45f);
                level.playSound(null, target.blockPosition(), SoundEvents.HONEY_BLOCK_HIT, SoundSource.PLAYERS, 1f, 1.1f);
            }
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "swarm_scepter");
        }
    }

    /** Кого пошлёт рой: первый враг на линии взгляда, иначе ближайший к ней в {@link #SWARM_RANGE} блоках. */
    @org.jetbrains.annotations.Nullable
    private static LivingEntity prey(ServerLevel level, Player p) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        LivingEntity best = null;
        double score = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(SWARM_RANGE),
                e -> Weapons.fair(p, e) && !(e instanceof net.minecraft.world.entity.animal.Bee) && p.hasLineOfSight(e))) {
            Vec3 d = e.position().add(0, e.getBbHeight() * 0.5, 0).subtract(eye);
            double len = d.length(), cos = len < 1e-3 ? 1 : d.dot(look) / len;
            if (len > SWARM_RANGE || cos < 0.7) continue;
            double s = len * (1.3 - cos) + (e instanceof net.minecraft.world.entity.monster.Enemy ? 0 : 4);
            if (s < score) {
                score = s;
                best = e;
            }
        }
        return best;
    }

    /** Три пчелы вылетают из скипетра к цели; каждая жалит раз и пропадает, самое позднее через {@link #BEE_LIFE} тиков. */
    public static List<net.minecraft.world.entity.animal.Bee> swarm(ServerLevel level, Player p) {
        LivingEntity target = prey(level, p);
        return target == null ? new ArrayList<>() : swarm(level, p, target, BEES);
    }

    /** count пчёл — к названной цели (Перстень Королевы, п. 4.144). */
    public static List<net.minecraft.world.entity.animal.Bee> swarm(ServerLevel level, Player p, LivingEntity target, int count) {
        List<net.minecraft.world.entity.animal.Bee> out = new ArrayList<>();
        Vec3 from = p.getEyePosition().add(p.getLookAngle().scale(1.1));
        for (int i = 0; i < count; i++) {
            net.minecraft.world.entity.animal.Bee bee = net.minecraft.world.entity.EntityType.BEE.create(level);
            if (bee == null) break;
            double a = Mth.TWO_PI * i / count;
            bee.moveTo(from.x + Math.cos(a) * 0.5, from.y + 0.2 * i, from.z + Math.sin(a) * 0.5, p.getYRot(), 0);
            bee.addTag(SWARM_TAG);
            bee.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(BEE_STING);
            bee.getAttribute(Attributes.FLYING_SPEED).setBaseValue(1.0);
            bee.setPersistentAngerTarget(target.getUUID());
            bee.setRemainingPersistentAngerTime(BEE_LIFE);
            bee.setTarget(target);
            level.addFreshEntity(bee);
            out.add(bee);
            later(level, BEE_LIFE, () -> vanish(level, bee));
        }
        Fx.send(level, Fx.Kind.CHORD, from, arcanum.boss.HiveQueen.HONEY, 0.8f);
        level.playSound(null, p.blockPosition(), Reg.sfx("item.swarm_scepter.call"), SoundSource.PLAYERS, 1.2f, 1f);
        return out;
    }

    private static void vanish(ServerLevel level, Entity bee) {
        if (bee.isRemoved()) return;
        for (int i = 0; i < 4; i++) level.sendParticles(Fx.mote(arcanum.boss.HiveQueen.HONEY, 0.8f), bee.getX(), bee.getY() + 0.3, bee.getZ(), 1, 0.2, 0.2, 0.2, 0.02);
        bee.discard();
    }

    /** Ужалила — и пропала (умирающие потом пчёлы не нужны); из сохранения пчёлы скипетра не возвращаются. */
    @SubscribeEvent
    static void onBeeTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.animal.Bee bee && bee.level() instanceof ServerLevel level && bee.getTags().contains(SWARM_TAG)
                && (bee.hasStung() || bee.getTarget() == null && bee.tickCount > 10 || bee.tickCount > BEE_LIFE)) vanish(level, bee);
    }

    @SubscribeEvent
    static void onBeeLoad(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity().getTags().contains(SWARM_TAG)) event.setCanceled(true);
    }

    /** Ещё один укол по цели: третий подряд (без пауз дольше {@link #STITCH_WINDOW}) — true, счёт начинается заново. */
    public static boolean stitchHit(ServerLevel level, LivingEntity target) {
        CompoundTag tag = target.getPersistentData();
        long now = level.getGameTime();
        int count = now - tag.getLong("arcanum_stitch_t") > STITCH_WINDOW ? 0 : tag.getInt("arcanum_stitch");
        count++;
        tag.putLong("arcanum_stitch_t", now);
        tag.putInt("arcanum_stitch", count >= STITCH_HITS ? 0 : count);
        return count >= STITCH_HITS;
    }

    /** Петля Ткача: цель стоит {@link #SNARE_TICKS} тиков (Медлительность VII), золотые кольца у ног. */
    public static void snare(ServerLevel level, LivingEntity e, Entity source) {
        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SNARE_TICKS, 6), source);
        e.setDeltaMovement(0, Math.min(0, e.getDeltaMovement().y), 0);
        e.hurtMarked = true;
        for (double r : new double[]{0.9, 0.5}) Fx.send(level, Fx.Kind.WAVE, e.position().add(0, 0.1, 0), new Vec3(r, 0, 0), GOLD, 1f);
        level.playSound(null, e.blockPosition(), Reg.sfx("fx.chain"), SoundSource.PLAYERS, 1.2f, 1.15f);
    }

    /**
     * Стежок: рывок по взгляду до {@link #STITCH_RANGE} блоков (до стены), все в 1,3 блока от пути получают
     * {@link #STITCH_DAMAGE} и петлю; от старта до финиша тянется золотая нить. Возвращает число задетых.
     */
    public static int stitch(ServerLevel level, Player p) {
        Vec3 look = p.getLookAngle();
        Vec3 dir = new Vec3(look.x, Mth.clamp(look.y, -0.35, 0.35), look.z).normalize();
        Vec3 from = p.position(), mid = from.add(0, p.getBbHeight() * 0.5, 0);
        BlockHitResult wall = level.clip(new ClipContext(mid, mid.add(dir.scale(STITCH_RANGE)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        double len = wall.getType() == HitResult.Type.MISS ? STITCH_RANGE : Math.max(0, wall.getLocation().distanceTo(mid) - 0.7);
        Vec3 to = from.add(dir.scale(len));
        while (len > 0 && !level.noCollision(p, p.getBoundingBox().move(to.subtract(from)))) {
            len = Math.max(0, len - 0.5);
            to = from.add(dir.scale(len));
        }
        int n = 0;
        AABB path = p.getBoundingBox().expandTowards(dir.scale(len)).inflate(1.3);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, path, e -> Weapons.fair(p, e))) {
            Vec3 c = e.position().add(0, e.getBbHeight() * 0.5, 0).subtract(mid);
            double along = Mth.clamp(c.dot(dir), 0, len);
            if (c.subtract(dir.scale(along)).length() > 1.3 + e.getBbWidth() * 0.5) continue;
            if (e.hurt(p.damageSources().playerAttack(p), STITCH_DAMAGE)) {
                snare(level, e, p);
                n++;
            }
        }
        Vec3 a = mid, b = to.add(0, p.getBbHeight() * 0.5, 0);
        p.teleportTo(to.x, to.y, to.z);
        p.resetFallDistance();
        p.setDeltaMovement(dir.scale(0.25));
        p.hurtMarked = true;
        Fx.send(level, Fx.Kind.BEAM, a, b.subtract(a), GOLD, 1f);
        Fx.send(level, Fx.Kind.WAVE, from.add(0, 0.1, 0), new Vec3(0.8, 0, 0), GOLD, 1f);
        level.playSound(null, BlockPos.containing(from), Reg.sfx("fx.rush"), SoundSource.PLAYERS, 0.9f, 1.15f);
        level.playSound(null, BlockPos.containing(to), Reg.sfx("fx.chain"), SoundSource.PLAYERS, 0.8f, 1.15f);
        return n;
    }
}
