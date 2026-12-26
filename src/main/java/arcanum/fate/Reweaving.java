package arcanum.fate;

import arcanum.ArcanumMod;
import arcanum.boss.BossStage;
import arcanum.boss.ChoirSinger;
import arcanum.boss.Echo;
import arcanum.boss.HiveQueen;
import arcanum.boss.MadMage;
import arcanum.boss.MotherOfSlime;
import arcanum.boss.ThresholdGuardian;
import arcanum.boss.WorldWeaver;
import arcanum.core.Fx;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.fate.logic.FateMath;
import arcanum.fate.logic.FateMath.Boss;
import arcanum.fate.logic.FateMath.Pattern;
import arcanum.gear.BossTrophies;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Перевязанные боссы (п. 4.144): Узел судьбы вплетает в бой виток — босс крепче и злее, а поверх его собственных ударов
 * ложатся узоры ({@link Pattern}), одинаковые для всех боссов. Самих боссов это не меняет: всё живёт на событиях и вложении
 * {@link Weave}, поэтому перевязать можно любое существо ({@link #weave}).
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Reweaving {
    private Reweaving() {}

    public static final int GOLD = 0xF8D860, RED = 0xE8604A;
    /** Кто рядом с боссом — тот в бою: видит полосу витка и делит награду. */
    public static final double FIELD = 48;

    /** Ход бьёт сам узор, а не босс: на такие удары другие узоры не отвечают. */
    private static boolean own;
    /** Бои, за которые узел уже вернулся: у Хора исчезают три голоса сразу. */
    private static final Set<UUID> REFUNDED = new HashSet<>();

    // ---------- кого и как ----------

    /** Босс, которого берёт узел; null — не босс, эхо или голос-солист. */
    @Nullable
    public static Boss bossOf(@Nullable Entity e) {
        if (e instanceof Echo echo && echo.echo()) return null;
        return switch (e) {
            case ThresholdGuardian g -> Boss.GUARDIAN;
            case MotherOfSlime m -> Boss.MOTHER;
            case ChoirSinger s when !s.solo() -> Boss.CHOIR;
            case WorldWeaver w -> Boss.WEAVER;
            case HiveQueen q -> Boss.QUEEN;
            case MadMage m -> Boss.MAGE;
            case null, default -> null;
        };
    }

    public static boolean woven(@Nullable Entity e) {
        return e instanceof LivingEntity && e.hasData(Reg.WEAVE.get());
    }

    @Nullable
    public static Weave of(@Nullable Entity e) {
        return woven(e) ? e.getData(Reg.WEAVE.get()) : null;
    }

    /** Живые участники этого боя: весь Хор или один босс. */
    public static List<? extends LivingEntity> group(LivingEntity boss) {
        return boss instanceof ChoirSinger s && !s.solo() ? s.members() : boss.isAlive() ? List.of(boss) : List.of();
    }

    private static boolean leads(LivingEntity boss) {
        if (!(boss instanceof ChoirSinger s) || s.solo()) return true;
        return s.members().stream().min(Comparator.comparing(m -> m.voice().ordinal())).orElse(s) == s;
    }

    /** Перевязать судьбу: весь Хор разом. */
    public static void weave(ServerLevel level, LivingEntity boss, int coil, long seed, boolean knot) {
        weave(level, boss, coil, FateMath.patterns(seed, coil), knot);
    }

    public static void weave(ServerLevel level, LivingEntity boss, int coil, List<Pattern> patterns, boolean knot) {
        UUID id = UUID.randomUUID();
        Set<Pattern> set = patterns.isEmpty() ? EnumSet.noneOf(Pattern.class) : EnumSet.copyOf(patterns);
        for (LivingEntity e : group(boss)) {
            e.setData(Reg.WEAVE.get(), new Weave(coil, set, id, knot));
            coil(level, e, coil, false);
            Fx.send(level, Fx.Kind.RITUAL, e.position().add(0, 0.1, 0), GOLD, 1.2f);
        }
        level.playSound(null, boss.blockPosition(), Reg.sfx("fate.weave"), SoundSource.HOSTILE, 1.6f, 1f);
    }

    // ---------- бой ----------

    @SubscribeEvent
    static void onTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity boss) || !(boss.level() instanceof ServerLevel level) || !woven(boss)) return;
        Weave w = of(boss);
        if (!boss.isAlive()) {
            hide(w);
            return;
        }
        w.age++;
        if (w.age % COIL_EVERY == 1) coil(level, boss, w.coil, w.ward > 0);
        if (!leads(boss)) {
            hide(w);
            return;
        }
        if (w.age % 10 == 1) bar(level, boss, w);
        if (boss instanceof BossStage.Staged s && s.arising()) return;
        List<ServerPlayer> foes = foes(level, boss, 32);
        if (foes.isEmpty()) return;
        if (w.has(Pattern.NEEDLES) && ++w.needles >= FateMath.needleEvery(w.coil)) {
            w.needles = 0;
            for (ServerPlayer p : foes) needle(level, boss, p.position());
        }
        if (w.has(Pattern.TETHER)) tether(level, boss, w, foes);
    }

    private static final int COIL_EVERY = 48;

    /** Золотая нить вокруг тела; с коконом — плотная. Живёт чуть дольше {@link #COIL_EVERY}: витки сменяются без разрыва. */
    private static void coil(ServerLevel level, LivingEntity boss, int coil, boolean ward) {
        fx(level, FateFx.COIL, boss.position(), new Vec3(boss.getId(), ward ? 1 : 0, 0), coil);
    }

    /** Что рисует клиент: номер — в цвете пакета, остальное — у каждого своё (client/FateArt). */
    public static final class FateFx {
        private FateFx() {}

        /** dir = (номер существа, кокон 0/1, —), strength — виток */
        public static final int COIL = 0;
        /** dir = (кто тянет, кого, тики) */
        public static final int TETHER = 1;
        /** нить от точки на dir за миг: шип отвечает, strength — толщина */
        public static final int THORN = 2;
        /** красная нить от точки на dir: босс пьёт */
        public static final int LEECH = 3;
        /** кокон лопнул (dir.x — номер существа) */
        public static final int BREAK = 4;
        /** узел брошен: нити от точки на dir */
        public static final int KNOT = 5;
        /** метка эха на полу, strength — радиус, dir.x — тики до удара */
        public static final int ECHO = 6;
        /** эхо ударило, strength — радиус */
        public static final int ECHO_HIT = 7;
        /** нить обвила вещь или владельца реликвии: dir.x — номер существа */
        public static final int SPOOL = 8;
        /** кокон принял удар: точка, dir — откуда */
        public static final int GLANCE = 9;
    }

    static void fx(ServerLevel level, int kind, Vec3 at, Vec3 dir, float s) {
        Fx.send(level, Fx.Kind.FATE, at, dir, kind, s);
    }

    private static void bar(ServerLevel level, LivingEntity boss, Weave w) {
        var bar = w.bar();
        float ward = 0;
        for (LivingEntity e : group(boss)) if (of(e) instanceof Weave o) ward = Math.max(ward, o.ward / Math.max(1f, e.getMaxHealth() * FateMath.WARD_SHARE));
        bar.setProgress(Math.clamp(ward, 0f, 1f));
        List<ServerPlayer> near = foes(level, boss, FIELD);
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!near.contains(p)) bar.removePlayer(p);
        for (ServerPlayer p : near) bar.addPlayer(p);
    }

    private static void hide(Weave w) {
        if (w.bar != null) w.bar.removeAllPlayers();
    }

    private static List<ServerPlayer> foes(ServerLevel level, LivingEntity boss, double range) {
        return level.getEntitiesOfClass(ServerPlayer.class, boss.getBoundingBox().inflate(range), p -> p.isAlive() && !p.isSpectator() && p.distanceTo(boss) <= range);
    }

    private static void strike(ServerLevel level, LivingEntity boss, LivingEntity target, float damage) {
        own = true;
        try {
            target.hurt(level.damageSources().indirectMagic(boss, boss), damage);
        } finally {
            own = false;
        }
    }

    /** Игла: метка под ногами, через {@link FateMath#NEEDLE_DELAY} тиков — удар; отойти хватает двух шагов. */
    public static void needle(ServerLevel level, LivingEntity boss, Vec3 at) {
        Vec3 floor = floor(level, boss, at);
        var up = level.clip(new ClipContext(floor.add(0, 0.6, 0), floor.add(0, FateMath.NEEDLE_HEIGHT, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, boss));
        Vec3 height = new Vec3(0, up.getType() == HitResult.Type.MISS ? FateMath.NEEDLE_HEIGHT : Math.max(2, up.getLocation().y - floor.y), 0);
        Fx.send(level, Fx.Kind.NEEDLE, floor, height, GOLD, (float) -FateMath.NEEDLE_RADIUS);
        fx(level, FateFx.ECHO, floor, new Vec3(FateMath.NEEDLE_DELAY, 0, 0), (float) FateMath.NEEDLE_RADIUS); // петля стягивается ровно к удару
        BossTrophies.later(level, FateMath.NEEDLE_DELAY, () -> {
            if (!boss.isAlive() || boss.isRemoved()) return;
            Fx.send(level, Fx.Kind.NEEDLE, floor, height, GOLD, (float) FateMath.NEEDLE_RADIUS);
            level.playSound(null, floor.x, floor.y, floor.z, Reg.sfx("fate.needle"), SoundSource.HOSTILE, 0.9f, 0.9f + level.random.nextFloat() * 0.2f);
            for (ServerPlayer p : foes(level, boss, 64)) {
                if (Math.hypot(p.getX() - floor.x, p.getZ() - floor.z) <= FateMath.NEEDLE_RADIUS + 0.2 && Math.abs(p.getY() - floor.y) < 2.5) strike(level, boss, p, FateMath.NEEDLE_DAMAGE);
            }
        });
    }

    private static Vec3 floor(ServerLevel level, LivingEntity boss, Vec3 at) {
        var hit = level.clip(new ClipContext(at.add(0, 0.5, 0), at.add(0, -6, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, boss));
        return hit.getType() == HitResult.Type.MISS ? at : hit.getLocation();
    }

    /** Привязь: нить к одному из игроков; кто через три секунды дальше восьми шагов — того дёргает к боссу. */
    private static void tether(ServerLevel level, LivingEntity boss, Weave w, List<ServerPlayer> foes) {
        if (w.tethered == null) {
            if (++w.tethers < FateMath.tetherEvery(w.coil)) return;
            w.tethers = 0;
            List<ServerPlayer> near = foes.stream().filter(p -> p.distanceTo(boss) <= FateMath.TETHER_RANGE).toList();
            if (!near.isEmpty()) tie(level, boss, w, near.get(level.random.nextInt(near.size())));
            return;
        }
        if (--w.tetherLeft > 0) return;
        Entity e = level.getEntity(w.tethered);
        w.tethered = null;
        if (!(e instanceof ServerPlayer p) || !p.isAlive() || p.level() != level) return;
        double d = Math.hypot(p.getX() - boss.getX(), p.getZ() - boss.getZ());
        if (d <= FateMath.TETHER_SLACK) {
            level.playSound(null, p.blockPosition(), Reg.sfx("fate.snap"), SoundSource.HOSTILE, 0.7f, 1.2f);
            return;
        }
        Vec3 pull = boss.position().subtract(p.position()).multiply(1, 0, 1).normalize().scale(FateMath.tug(d));
        p.setDeltaMovement(pull.x, 0.42, pull.z);
        p.hurtMarked = true;
        strike(level, boss, p, FateMath.TETHER_DAMAGE);
        level.playSound(null, p.blockPosition(), Reg.sfx("fate.pull"), SoundSource.HOSTILE, 1.1f, 1f);
    }

    /** Нить от босса к игроку (и для сцен). */
    public static void tie(ServerLevel level, LivingEntity boss, Weave w, ServerPlayer p) {
        w.tethered = p.getUUID();
        w.tetherLeft = FateMath.TETHER_TICKS;
        fx(level, FateFx.TETHER, boss.position().add(0, boss.getBbHeight() * 0.55, 0), new Vec3(boss.getId(), p.getId(), FateMath.TETHER_TICKS), 1);
        level.playSound(null, p.blockPosition(), Reg.sfx("fate.tether"), SoundSource.HOSTILE, 1f, 1f);
        p.displayClientMessage(Component.translatable("message.arcanum.fate.tether").withStyle(ChatFormatting.GOLD), true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        // сами узоры бьют на всех витках одинаково: труднее бой делают удары босса и число узоров
        if (!own && of(event.getSource().getEntity()) instanceof Weave w && target != event.getSource().getEntity()) event.setAmount(event.getAmount() * FateMath.dealt(w.coil));
        if (!(of(target) instanceof Weave w)) return;
        event.setAmount(event.getAmount() * FateMath.taken(w.coil));
        if (w.ward <= 0) return;
        w.ward -= event.getAmount();
        event.setCanceled(true);
        Vec3 mid = target.position().add(0, target.getBbHeight() * 0.55, 0), from = from(event.getSource(), mid);
        if (w.ward > 0) {
            fx(level, FateFx.GLANCE, mid.add(from.scale(target.getBbWidth() * 0.5 + 0.5)), from, 1);
            level.playSound(null, target.blockPosition(), Reg.sfx("fate.glance"), SoundSource.HOSTILE, 0.8f, 0.9f + level.random.nextFloat() * 0.2f);
        } else {
            w.ward = 0;
            fx(level, FateFx.BREAK, mid, new Vec3(target.getId(), 0, 0), target.getBbHeight());
            level.playSound(null, target.blockPosition(), Reg.sfx("fate.break"), SoundSource.HOSTILE, 1.4f, 1f);
        }
    }

    private static Vec3 from(DamageSource source, Vec3 at) {
        Vec3 p = source.getSourcePosition();
        Vec3 d = p == null ? new Vec3(0, 1, 0) : p.add(0, 1, 0).subtract(at);
        return d.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : d.normalize();
    }

    @SubscribeEvent
    static void onDamaged(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        float damage = event.getNewDamage();
        if (own || damage <= 0 || !(target.level() instanceof ServerLevel level)) return;
        DamageSource source = event.getSource();
        if (of(target) instanceof Weave w && target.isAlive()) struck(level, target, w, source, damage);
        if (target instanceof Player p && source.getEntity() instanceof LivingEntity boss && of(boss) instanceof Weave w && boss.isAlive()) bitten(level, boss, w, p, damage);
    }

    /** Босса ранили: шипы и коконы. */
    private static void struck(ServerLevel level, LivingEntity boss, Weave w, DamageSource source, float damage) {
        if (w.has(Pattern.THORNS) && source.getEntity() instanceof Player p && source.getDirectEntity() == p) {
            Vec3 mid = boss.position().add(0, boss.getBbHeight() * 0.55, 0);
            fx(level, FateFx.THORN, mid, p.position().add(0, p.getBbHeight() * 0.6, 0).subtract(mid), 1);
            own = true;
            try {
                p.hurt(level.damageSources().thorns(boss), FateMath.thorns(damage));
            } finally {
                own = false;
            }
        }
        if (w.has(Pattern.WARD) && w.wards < FateMath.WARDS && w.wards < FateMath.wardsDue(boss.getHealth() / boss.getMaxHealth())) {
            w.wards = FateMath.wardsDue(boss.getHealth() / boss.getMaxHealth());
            cocoon(level, boss, w);
        }
    }

    public static void cocoon(ServerLevel level, LivingEntity boss, Weave w) {
        w.ward = boss.getMaxHealth() * FateMath.WARD_SHARE;
        coil(level, boss, w.coil, true);
        level.playSound(null, boss.blockPosition(), Reg.sfx("fate.cocoon"), SoundSource.HOSTILE, 1.4f, 1f);
    }

    /** Босс ранил игрока: жажда и эхо. */
    private static void bitten(ServerLevel level, LivingEntity boss, Weave w, Player p, float damage) {
        Vec3 chest = p.position().add(0, p.getBbHeight() * 0.6, 0);
        if (w.has(Pattern.LEECH) && boss.getHealth() < boss.getMaxHealth()) {
            boss.heal(FateMath.leech(damage, boss.getMaxHealth()));
            fx(level, FateFx.LEECH, chest, boss.position().add(0, boss.getBbHeight() * 0.55, 0).subtract(chest), 1);
        }
        long now = level.getGameTime();
        if (w.has(Pattern.ECHO) && now - w.echoed.getOrDefault(p.getUUID(), -1000L) >= FateMath.ECHO_REST) {
            w.echoed.put(p.getUUID(), now);
            echo(level, boss, floor(level, boss, p.position()));
        }
    }

    /** Эхо удара: круг на том же месте, через секунду — второй удар. */
    public static void echo(ServerLevel level, LivingEntity boss, Vec3 at) {
        fx(level, FateFx.ECHO, at, new Vec3(FateMath.ECHO_DELAY, 0, 0), (float) FateMath.ECHO_RADIUS);
        BossTrophies.later(level, FateMath.ECHO_DELAY, () -> {
            if (!boss.isAlive() || boss.isRemoved()) return;
            fx(level, FateFx.ECHO_HIT, at, Vec3.ZERO, (float) FateMath.ECHO_RADIUS);
            level.playSound(null, at.x, at.y, at.z, Reg.sfx("fate.echo"), SoundSource.HOSTILE, 1f, 0.95f + level.random.nextFloat() * 0.1f);
            for (ServerPlayer p : foes(level, boss, 64)) {
                if (Math.hypot(p.getX() - at.x, p.getZ() - at.z) <= FateMath.ECHO_RADIUS + 0.2 && Math.abs(p.getY() - at.y) < 2.5) strike(level, boss, p, FateMath.ECHO_DAMAGE);
            }
        });
    }

    // ---------- конец боя ----------

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onDeath(LivingDeathEvent event) {
        LivingEntity boss = event.getEntity();
        if (!(boss.level() instanceof ServerLevel level) || !(of(boss) instanceof Weave w)) return;
        hide(w);
        if (group(boss).stream().anyMatch(e -> e != boss)) return; // поют ещё не все
        Boss kind = bossOf(boss);
        if (kind != null) win(level, boss, kind, w);
    }

    private static void win(ServerLevel level, LivingEntity boss, Boss kind, Weave w) {
        level.playSound(null, boss.blockPosition(), Reg.sfx("fate.win"), SoundSource.HOSTILE, 1.4f, 1f);
        for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, boss.getBoundingBox().inflate(FIELD), p -> !p.isSpectator())) reward(p, kind, w.coil);
    }

    /** Награда победителю: нити, реликвия за первую победу над этим боссом (дальше — как повезёт), запись о витке. */
    public static void reward(ServerPlayer p, Boss kind, int coil) {
        FateRecord record = FateRecord.of(p);
        boolean first = record.best(kind) == 0;
        p.setData(Reg.FATE_RECORD.get(), record.with(kind, coil));
        int threads = FateMath.threads(coil);
        give(p, new ItemStack(Reg.FATE_THREAD.get(), threads));
        if (first || p.getRandom().nextFloat() < FateMath.relicAgain(coil)) {
            ItemStack relic = new ItemStack(Reg.RELICS.get(kind).get());
            p.displayClientMessage(Component.translatable("message.arcanum.fate.relic", relic.getHoverName()).withStyle(ChatFormatting.GOLD), false);
            give(p, relic);
        }
        p.displayClientMessage(Component.translatable("message.arcanum.fate.won", FateMath.roman(coil), threads).withStyle(ChatFormatting.GOLD), false);
        Milestones.award(p, "fate_first");
        if (coil >= FateMath.COILS) Milestones.award(p, "fate_last_coil");
    }

    static void give(ServerPlayer p, ItemStack stack) {
        if (!p.getInventory().add(stack)) p.drop(stack, false);
    }

    /** Босс исчез непобеждённым (игроки погибли, арена уснула) — узел возвращается на её середину. */
    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof LivingEntity boss) || !(event.getLevel() instanceof ServerLevel level) || !(of(boss) instanceof Weave w)) return;
        hide(w);
        if (!w.knot || boss.getRemovalReason() != Entity.RemovalReason.DISCARDED || boss.getHealth() <= 0 || !REFUNDED.add(w.group)) return;
        Vec3 at = boss instanceof arcanum.boss.ArenaBoss a ? Vec3.atBottomCenterOf(a.home()).add(0, 1, 0) : boss.position().add(0, 1, 0);
        BossTrophies.later(level, 1, () -> {
            ItemEntity drop = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Reg.FATE_KNOT.get()));
            drop.setDeltaMovement(0, 0.1, 0);
            drop.setGlowingTag(true);
            drop.setUnlimitedLifetime();
            level.addFreshEntity(drop);
        });
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        REFUNDED.clear();
    }
}
