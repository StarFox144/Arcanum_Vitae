package arcanum.boss;

import arcanum.ArcanumMod;
import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.logistics.JarData;
import arcanum.mob.CreepingSlime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Матерь Слизи (19.2, п. 4.82) — женщина из порченого студня ростом в три с половиной блока: подол — лужа слизи,
 * в груди светится ядро, внутри плавают зародыши, на голове — венец. Живёт в своём чертоге в Изнанке и просыпается,
 * когда в колыбель вкладывают Сердце Выводка. 500 здоровья (+50 % за каждого лишнего игрока).
 * <ul>
 *   <li>всегда: хлыст рукой (8 урона в дуге перед ней), три сгустка слизи по дуге, <b>объятие</b> — бросается
 *       и поглощает игрока: держит в себе до 4 секунд, по 2 урона раз в полсекунды; вырваться — нанести ей 30 урона
 *       (бьют друзья снаружи или сам пойманный изнутри);</li>
 *   <li>ниже 60 %: <b>выводок</b> — рожает трёх Ползучих слизней и время от времени зовёт их к себе: добравшийся
 *       до неё ребёнок вливается обратно и лечит её на 15; <b>растворение</b> — уходит в пол (неуязвима), плывёт лужей
 *       под игрока и выныривает: 9 урона и подброс в 3 блоках, кольцо слизи;</li>
 *   <li>ниже 30 %: <b>слизистый дождь</b> — 3 секунды с потолка падают сгустки (за секунду до удара — круг на
 *       полу), паузы между действиями короче.</li>
 * </ul>
 * Боится Пламени (урон ×2) и Света (огонёк Фонаря жжёт). Дроп — Банка 64 эссенции Скверны и Ядро Порчи (для
 * Великого ритуала). Эхо (фаза 3 Ткача) — ослабленная копия без выводка и дропа. Чертог пуст полминуты — Матерь
 * уходит в колыбель, Сердце Выводка возвращается.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public class MotherOfSlime extends SlimeMaiden implements Echo {
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/mother_of_slime");
    public static final ResourceLocation CORRUPTIO = ArcanumMod.rl("corruptio");
    /** Тег выводка: UUID матери в постоянных данных Ползучей слизи. */
    public static final String BROOD_TAG = "arcanum:brood_of";
    private static final EntityDataAccessor<Boolean> MELTED = SynchedEntityData.defineId(MotherOfSlime.class, EntityDataSerializers.BOOLEAN);

    private boolean echo;
    @Nullable
    private UUID held;
    private int heldTicks;
    private float heldDamage;
    private boolean releasing;
    private int meltTicks, rainLeft, idle;
    private final List<long[]> rainDrops = new ArrayList<>(); // [x, y, z (биты double), тик падения]

    public MotherOfSlime(EntityType<? extends MotherOfSlime> type, Level level) {
        super(type, level, BossEvent.BossBarColor.GREEN);
        leash = BossMath.CHAMBER_LEASH;
        xpReward = 80;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BossMath.MOTHER_HEALTH)
                .add(Attributes.ATTACK_DAMAGE, BossMath.LASH_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.85)
                .add(Attributes.FOLLOW_RANGE, 40)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MELTED, false);
    }

    @Override
    protected String modelName() {
        return "mother_of_slime";
    }

    @Override
    protected float baseHealth() {
        return BossMath.MOTHER_HEALTH;
    }

    @Override
    protected float lashDamage() {
        return BossMath.LASH_DAMAGE;
    }

    public int phase() {
        return BossMath.motherPhase(getHealth(), getMaxHealth());
    }

    @Override
    protected int pause() {
        return phase() >= 3 ? 10 : 20;
    }

    @Override
    protected int cooldown(Action a) {
        int c = super.cooldown(a);
        return phase() >= 3 ? Math.round(c * 0.7f) : c;
    }

    @Override
    protected int globs() {
        return phase() >= 3 ? 5 : 3;
    }

    /** Светлячки — бледно-зелёные, капли — фиолетовые слёзы; растворённая в полу — без них; у короны — искры. */
    @Override
    protected int fxColor() {
        return random.nextBoolean() ? 0xC8FF90 : 0xC888E0;
    }

    @Override
    protected net.minecraft.core.particles.ParticleOptions drip() {
        return net.minecraft.core.particles.ParticleTypes.FALLING_OBSIDIAN_TEAR;
    }

    @Override
    protected void clientFx() {
        if (melted()) return;
        super.clientFx();
        if (random.nextInt(6) == 0) {
            double a = random.nextDouble() * Math.PI * 2;
            level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(), (170 << 24) | 0xE8FFD0),
                    getX() + Math.cos(a) * 0.35, getY() + getBbHeight() * 0.97, getZ() + Math.sin(a) * 0.35, 0, 0.02, 0);
        }
    }

    /** Растворена в полу: модель не видна, урон не проходит. */
    public boolean melted() {
        return entityData.get(MELTED);
    }

    @Override
    protected boolean leashExempt() {
        return melted();
    }

    @Override
    protected boolean busy() {
        return held != null || melted() || meltTicks > 0;
    }

    @Override
    protected Action chooseAction(ServerLevel level, LivingEntity target, double d) {
        int phase = phase();
        if (phase >= 3 && ready(Action.RAIN)) return Action.RAIN;
        if (phase >= 2 && !echo && ready(Action.BIRTH) && brood(level).size() < BossMath.BROOD_MAX) return Action.BIRTH;
        if (phase >= 2 && ready(Action.MELT) && d > 4 && random.nextFloat() < 0.6f) return Action.MELT;
        if (d < 4.5 && ready(Action.LASH)) return Action.LASH;
        if (d < 7 && ready(Action.EMBRACE) && target instanceof Player) return Action.EMBRACE;
        if (d >= 3.5 && ready(Action.SPIT)) return Action.SPIT;
        return Action.NONE;
    }

    @Override
    protected void perform(ServerLevel level, @Nullable LivingEntity target, Action a, int t) {
        super.perform(level, target, a, t);
        switch (a) {
            case EMBRACE -> {
                if (t == 8 && target != null) { // бросок
                    Vec3 to = target.position().subtract(position()).multiply(1, 0, 1);
                    if (to.lengthSqr() > 1e-4) setDeltaMovement(to.normalize().scale(Math.min(1.1, to.length() * 0.28)).add(0, 0.15, 0));
                    hurtMarked = true;
                }
                if (t >= 10 && t <= 16 && held == null && target instanceof Player p && distanceTo(p) < 2.6) grab(level, p);
            }
            case BIRTH -> {
                if (t == 16) birth(level, 3);
            }
            case MELT -> {
                if (t == 14) {
                    entityData.set(MELTED, true);
                    meltTicks = 40;
                    level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.HOSTILE, 1.5f, 0.5f);
                }
            }
            case RAIN -> {
                if (t == 8) {
                    rainLeft = BossMath.RAIN_TICKS;
                    tellArena(level, Component.translatable("message.arcanum.mother_rain"));
                }
            }
            default -> {
            }
        }
    }

    @Override
    protected String animOf(Action a) {
        return a == Action.BIRTH ? "birth" : super.animOf(a);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive()) return;
        tickHold(level);
        tickMelt(level);
        tickRain(level);
        if (tickCount % 10 == 0) tickBrood(level);
        tickIdle(level);
    }

    // ---------- объятие ----------

    /** Поглотить игрока: он внутри неё (едет на ней), не может выйти сам. */
    public boolean grab(ServerLevel level, Player p) {
        if (held != null || !p.isAlive() || p.isPassenger()) return false;
        if (!p.startRiding(this, true)) return false;
        held = p.getUUID();
        heldTicks = 0;
        heldDamage = 0;
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_FALL, SoundSource.HOSTILE, 1.5f, 0.5f);
        p.displayClientMessage(Component.translatable("message.arcanum.mother_embrace"), true);
        return true;
    }

    @Nullable
    public Player held() {
        return held == null ? null : level().getPlayerByUUID(held);
    }

    private void tickHold(ServerLevel level) {
        if (held == null) return;
        Player p = held();
        if (p == null || !p.isAlive() || p.getVehicle() != this) {
            held = null;
            return;
        }
        heldTicks++;
        if (heldTicks % BossMath.EMBRACE_HURT_INTERVAL == 0) {
            p.hurt(damageSources().mobAttack(this), BossMath.EMBRACE_DAMAGE);
            level.sendParticles(ParticleTypes.ITEM_SLIME, p.getX(), p.getY() + 1, p.getZ(), 8, 0.3, 0.4, 0.3, 0.05);
        }
        if (BossMath.embraceBroken(heldTicks, heldDamage)) release(level);
    }

    /** Отпустить пойманного: выплёвывает его прочь от себя. */
    public void release(ServerLevel level) {
        Player p = held();
        held = null;
        if (p == null) return;
        releasing = true;
        p.stopRiding();
        releasing = false;
        Vec3 out = p.position().subtract(position()).multiply(1, 0, 1);
        if (out.lengthSqr() < 1e-3) out = Vec3.directionFromRotation(0, getYRot());
        out = out.normalize().scale(1.1);
        p.setPos(getX() + out.x, getY() + 0.3, getZ() + out.z);
        p.setDeltaMovement(out.x, 0.55, out.z);
        p.hurtMarked = true;
        level.sendParticles(ParticleTypes.ITEM_SLIME, p.getX(), p.getY() + 1, p.getZ(), 30, 0.5, 0.6, 0.5, 0.15);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.HOSTILE, 1.6f, 0.4f);
    }

    /** Пойманный — у неё в груди. */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity entity, EntityDimensions dimensions, float partialTick) {
        return new Vec3(0, 1.05, 0);
    }

    /** Пойманный может бить её изнутри. */
    @Override
    public boolean canRiderInteract() {
        return true;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().isEmpty() && passenger instanceof Player;
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return null;
    }

    /** Сам не выберешься (Shift не помогает): только когда она отпустит. */
    @SubscribeEvent
    static void onMount(EntityMountEvent event) {
        if (event.isDismounting() && event.getEntityBeingMounted() instanceof MotherOfSlime m && !m.releasing && m.isAlive()
                && m.held != null && m.held.equals(event.getEntityMounting().getUUID())) {
            event.setCanceled(true);
        }
    }

    // ---------- выводок ----------

    /** Родить детей — Ползучих слизней у подола. */
    public List<CreepingSlime> birth(ServerLevel level, int n) {
        List<CreepingSlime> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            CreepingSlime c = Reg.CREEPING_SLIME.get().create(level);
            if (c == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            c.moveTo(getX() + Math.cos(a) * 1.4, getY() + 0.3, getZ() + Math.sin(a) * 1.4, random.nextFloat() * 360f, 0f);
            c.setSize(random.nextFloat() < 0.35f ? 2 : 1, true);
            c.getPersistentData().putUUID(BROOD_TAG, getUUID());
            c.setDeltaMovement(Math.cos(a) * 0.35, 0.35, Math.sin(a) * 0.35);
            level.addFreshEntity(c);
            out.add(c);
        }
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 40, 0.8, 0.5, 0.8, 0.12);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.6f);
        tellArena(level, Component.translatable("message.arcanum.mother_brood"));
        return out;
    }

    public List<CreepingSlime> brood(ServerLevel level) {
        return level.getEntitiesOfClass(CreepingSlime.class, new AABB(home()).inflate(32),
                c -> c.isAlive() && c.getPersistentData().hasUUID(BROOD_TAG) && c.getPersistentData().getUUID(BROOD_TAG).equals(getUUID()));
    }

    /** Раз в полсекунды: добравшийся ребёнок вливается в неё и лечит; раз в 2 секунды она зовёт детей к себе. */
    private void tickBrood(ServerLevel level) {
        for (CreepingSlime c : brood(level)) {
            if (c.tickCount > 60 && c.distanceTo(this) < 1.9) {
                c.discard();
                heal(BossMath.BROOD_HEAL);
                level.sendParticles(ParticleTypes.HEART, getX(), getY() + 2.4, getZ(), 2, 0.3, 0.2, 0.3, 0);
                level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1.2, getZ(), 16, 0.4, 0.5, 0.4, 0.05);
                level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 1.5f, 0.6f);
                continue;
            }
            if (tickCount % 40 == 0 && c.tickCount > 60 && c.onGround()) { // зов: прыжок к матери
                Vec3 to = position().subtract(c.position()).multiply(1, 0, 1);
                if (to.lengthSqr() > 1e-3) c.setDeltaMovement(to.normalize().scale(0.42).add(0, 0.42, 0));
                c.hurtMarked = true;
            }
        }
    }

    // ---------- растворение ----------

    private void tickMelt(ServerLevel level) {
        if (!melted()) return;
        LivingEntity target = getTarget();
        Vec3 goal = target != null ? target.position() : Vec3.atBottomCenterOf(home());
        Vec3 to = goal.subtract(position()).multiply(1, 0, 1);
        meltTicks--;
        if (to.length() > 0.8 && meltTicks > 0) {
            Vec3 step = to.normalize().scale(Math.min(0.42, to.length()));
            setPos(getX() + step.x, getY(), getZ() + step.z);
            setDeltaMovement(Vec3.ZERO);
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.1, getZ(), 5, 0.6, 0.02, 0.6, 0.02);
            level.sendParticles(Reg.CORRUPTION_PARTICLE.get(), getX(), getY() + 0.1, getZ(), 2, 0.5, 0.02, 0.5, 0.01);
            if (tickCount % 6 == 0) layOoze(level, blockPosition());
            return;
        }
        erupt(level);
    }

    /** Вынырнуть из пола: 9 урона и подброс в 3 блоках, кольцо слизи, волна. */
    public void erupt(ServerLevel level) {
        entityData.set(MELTED, false);
        meltTicks = 0;
        BossAnims.play(this, "rise");
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.ERUPT_RADIUS, 1.5, BossMath.ERUPT_RADIUS), this::foe)) {
            if (e.distanceTo(this) > BossMath.ERUPT_RADIUS + 0.5) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.ERUPT_DAMAGE);
            Vec3 out = e.position().subtract(position()).multiply(1, 0, 1);
            out = out.lengthSqr() < 1e-3 ? Vec3.ZERO : out.normalize().scale(0.5);
            e.setDeltaMovement(e.getDeltaMovement().add(out.x, 0.75, out.z));
            e.hurtMarked = true;
        }
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            layOoze(level, BlockPos.containing(getX() + Math.cos(a) * 2.2, getY() + 0.2, getZ() + Math.sin(a) * 2.2));
        }
        Fx.send(level, Fx.Kind.QUAKE, position(), Vec3.ZERO, 0x9CE070, 4f);
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 60, 1.2, 0.8, 1.2, 0.2);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_BLOCK_FALL, SoundSource.HOSTILE, 2f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 1.5f, 0.6f);
    }

    // ---------- слизистый дождь ----------

    private void tickRain(ServerLevel level) {
        if (rainLeft > 0) {
            rainLeft--;
            if (rainLeft % BossMath.RAIN_INTERVAL == 0) {
                List<Player> players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(leash + 2, 6, leash + 2), this::foe);
                Vec3 spot;
                if (!players.isEmpty() && random.nextFloat() < 0.75f) {
                    Player p = players.get(random.nextInt(players.size()));
                    spot = p.position().add((random.nextDouble() - 0.5) * 4, 0, (random.nextDouble() - 0.5) * 4);
                } else {
                    double a = random.nextDouble() * Math.PI * 2, r = random.nextDouble() * leash;
                    spot = Vec3.atBottomCenterOf(home()).add(Math.cos(a) * r, 0, Math.sin(a) * r);
                }
                Fx.circle(level, spot.add(0, 0.08, 0), new Vec3(0, 1, 0), 0x9CE070, 1.1f);
                rainDrops.add(new long[]{Double.doubleToLongBits(spot.x), Double.doubleToLongBits(spot.y), Double.doubleToLongBits(spot.z), tickCount + 16});
            }
        }
        for (int i = rainDrops.size() - 1; i >= 0; i--) {
            long[] d = rainDrops.get(i);
            if (tickCount < d[3]) continue;
            rainDrops.remove(i);
            double x = Double.longBitsToDouble(d[0]), y = Double.longBitsToDouble(d[1]), z = Double.longBitsToDouble(d[2]);
            level.addFreshEntity(SlimeGlob.falling(level, this, x, y + 7, z, BossMath.RAIN_DAMAGE));
        }
    }

    // ---------- чертог пуст ----------

    /** Полминуты никого у чертога — Матерь уходит в колыбель, Сердце Выводка ложится у колыбели. */
    private void tickIdle(ServerLevel level) {
        if (echo || heart == null || tickCount % 20 != 0) return;
        boolean anyone = !level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(32), p -> !p.isSpectator()).isEmpty();
        idle = anyone ? 0 : idle + 20;
        if (idle < BossMath.CHAMBER_IDLE_RESET) return;
        for (CreepingSlime c : brood(level)) c.discard();
        net.minecraft.world.entity.item.ItemEntity back = new net.minecraft.world.entity.item.ItemEntity(level, heart.getX() + 0.5,
                heart.getY() + 1.2, heart.getZ() + 0.5, new ItemStack(Reg.BROOD_HEART.get()));
        level.addFreshEntity(back);
        discard();
    }

    // ---------- урон и смерть ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (melted() && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        float before = getHealth();
        boolean hurt = super.hurt(source, amount);
        if (hurt && held != null) heldDamage += Math.max(0, before - getHealth());
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        if (level() instanceof ServerLevel level) {
            release(level);
            for (CreepingSlime c : brood(level)) c.discard();
        }
        super.die(source);
        if (!wasAlive || echo || !(level() instanceof ServerLevel level)) return;
        ItemStack jar = new ItemStack(Reg.ESSENCE_JAR_ITEM.get());
        jar.set(Reg.JAR_DATA.get(), new JarData(Optional.of(CORRUPTIO), BossMath.MOTHER_REWARD_ESSENCE, Optional.empty()));
        spawnAtLocation(jar);
        spawnAtLocation(new ItemStack(Reg.CORRUPTION_CORE.get()));
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(48))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            arcanum.research.ResearchLogic.grant(sp, RESEARCH);
            sp.displayClientMessage(Component.translatable("message.arcanum.mother_defeated"), false);
            arcanum.warp.Warp.bossReward(sp, arcanum.warp.logic.WarpMath.BOSS_PERMANENT_TIER4, arcanum.warp.logic.WarpMath.BOSS_FORBIDDEN_TIER4);
        }
    }

    @Override
    protected boolean shouldDropLoot() {
        return !echo;
    }

    // ---------- эхо ----------

    @Override
    public boolean echo() {
        return echo;
    }

    @Override
    public void setEcho(boolean echo) {
        this.echo = echo;
        if (echo) {
            Component name = Component.translatable("entity.arcanum.echo", Component.translatable("entity.arcanum.mother_of_slime"));
            setCustomName(name);
            bar.setName(name);
        }
    }

    // ---------- сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Echo", echo);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.getBoolean("Echo")) setEcho(true);
    }

    /** Для тестов: сколько урона уже нанесли, пока она держит пойманного. */
    public float heldDamage() {
        return heldDamage;
    }
}
