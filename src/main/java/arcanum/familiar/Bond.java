package arcanum.familiar;

import arcanum.ArcanumMod;
import arcanum.familiar.logic.BondMath;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Узы зверя с хозяином (п. 4.121). То, что нужно клиенту (хозяин, приказ, опыт, седло, откат приёма), лежит одним
 * синхронизируемым тегом; остальное — только на сервере. У дикого зверя тег пустой.
 */
public final class Bond {
    /** Приказ: идти следом, ждать на месте, гулять вокруг места (рысь — стеречь его, цапля — рыбачить). */
    public enum Order {
        FOLLOW, STAY, ROAM;

        public static Order of(int i) {
            return values()[Math.floorMod(i, values().length)];
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private static final ResourceLocation HEALTH = ArcanumMod.rl("bond_health"), ATTACK = ArcanumMod.rl("bond_attack");
    /** Дальше стольких блоков от места приказа гуляющий не уходит. */
    public static final int ROAM_RANGE = 12;
    private static final int FEED_PAUSE = 1200;

    private final Mob mob;
    private final EntityDataAccessor<CompoundTag> key;
    private CompoundTag seen;
    @Nullable
    private UUID owner;
    private Order order = Order.FOLLOW;
    private int xp;
    private boolean saddled;
    private long ready, dashUntil;

    // только на сервере
    private int fed;
    private long calmUntil, fedAt = -FEED_PAUSE;
    @Nullable
    private BlockPos home;
    @Nullable
    private Vec3 last;
    private double ridden;

    public Bond(Mob mob, EntityDataAccessor<CompoundTag> key) {
        this.mob = mob;
        this.key = key;
    }

    /** Разобрать тег, если он сменился. */
    private void read() {
        CompoundTag t = mob.getEntityData().get(key);
        if (t == seen) return;
        seen = t;
        owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
        order = Order.of(t.getInt("order"));
        xp = t.getInt("xp");
        saddled = t.getBoolean("saddled");
        ready = t.getLong("ready");
        dashUntil = t.getLong("dash");
    }

    private void write() {
        CompoundTag t = new CompoundTag();
        if (owner != null) {
            t.putUUID("owner", owner);
            t.putInt("order", order.ordinal());
            t.putInt("xp", xp);
            t.putBoolean("saddled", saddled);
            t.putLong("ready", ready);
            t.putLong("dash", dashUntil);
        }
        seen = t;
        mob.getEntityData().set(key, t);
    }

    public boolean tamed() {
        read();
        return owner != null;
    }

    @Nullable
    public UUID owner() {
        read();
        return owner;
    }

    public boolean ownedBy(@Nullable LivingEntity e) {
        return e != null && tamed() && e.getUUID().equals(owner);
    }

    public Order order() {
        read();
        return order;
    }

    public boolean follows() {
        return tamed() && order == Order.FOLLOW;
    }

    public boolean stays() {
        return tamed() && order == Order.STAY;
    }

    public boolean roams() {
        return tamed() && order == Order.ROAM;
    }

    public int xp() {
        read();
        return xp;
    }

    public int level() {
        return BondMath.level(xp());
    }

    /** Открыто ли умение уровня need. */
    public boolean has(int need) {
        return tamed() && level() >= need;
    }

    public boolean saddled() {
        read();
        return owner != null && saddled;
    }

    /** Сколько тиков до готовности приёма. */
    public int cooldown() {
        read();
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, ready - mob.level().getGameTime()));
    }

    /** Мчится рывком (приём скакуна и летуна). */
    public boolean dashing() {
        read();
        return mob.level().getGameTime() < dashUntil;
    }

    // ---------- сервер ----------

    public void adopt(Player p) {
        read();
        owner = p.getUUID();
        order = Order.FOLLOW;
        fed = 0;
        mob.setPersistenceRequired();
        mob.setTarget(null);
        write();
        stats();
        mob.setHealth(mob.getMaxHealth());
    }

    /** Отпустить на волю. */
    public void release() {
        read();
        owner = null;
        xp = 0;
        saddled = false;
        home = null;
        mob.clearRestriction();
        for (var a : java.util.List.of(Attributes.MAX_HEALTH, Attributes.ATTACK_DAMAGE)) {
            var i = mob.getAttribute(a);
            if (i != null) {
                i.removeModifier(HEALTH);
                i.removeModifier(ATTACK);
            }
        }
        mob.setHealth(Math.min(mob.getHealth(), mob.getMaxHealth()));
        write();
    }

    public void order(Order o) {
        read();
        order = o;
        home = o == Order.FOLLOW ? null : mob.blockPosition();
        if (o != Order.FOLLOW) mob.getNavigation().stop();
        restrict();
        write();
    }

    private void restrict() {
        if (roams() && home != null) mob.restrictTo(home, ROAM_RANGE);
        else mob.clearRestriction();
    }

    /** Место, где велено ждать или гулять. */
    @Nullable
    public BlockPos home() {
        return home;
    }

    public void home(BlockPos at) {
        home = at.immutable();
        restrict();
    }

    /** Прибавить опыт; true — вырос уровень (силы пересчитаны). */
    public boolean gain(int amount) {
        read();
        if (owner == null || amount <= 0) return false;
        int was = BondMath.level(xp);
        xp = Math.min(xp + amount, BondMath.threshold(BondMath.MAX_LEVEL));
        write();
        if (BondMath.level(xp) == was) return false;
        float missing = mob.getMaxHealth() - mob.getHealth();
        stats();
        mob.setHealth(mob.getMaxHealth() - missing);
        return true;
    }

    /** Здоровье и урон по уровню. */
    public void stats() {
        FamiliarKind k = ((Familiar) mob).familiarKind();
        var hp = mob.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.addOrReplacePermanentModifier(new AttributeModifier(HEALTH, BondMath.health(k.health, k.healthPerLevel, level()),
                AttributeModifier.Operation.ADD_VALUE));
        var dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) dmg.addOrReplacePermanentModifier(new AttributeModifier(ATTACK, level(), AttributeModifier.Operation.ADD_VALUE));
    }

    public void saddle(boolean on) {
        read();
        saddled = on;
        write();
    }

    public void startCooldown(int ticks) {
        read();
        ready = mob.level().getGameTime() + ticks;
        write();
    }

    public void dash(int ticks) {
        read();
        dashUntil = mob.level().getGameTime() + ticks;
        write();
    }

    /** Угощение дикому: сколько раз уже кормили, считая этот. */
    int feedWild() {
        calm(200);
        return ++fed;
    }

    /** Угощение приручённому: опыт — не чаще раза в минуту. */
    boolean feedTime() {
        long now = mob.level().getGameTime();
        if (now - fedAt < FEED_PAUSE) return false;
        fedAt = now;
        return true;
    }

    /** Успокоить: столько тиков ни на кого не бросается. */
    public void calm(int ticks) {
        calmUntil = mob.level().getGameTime() + ticks;
        mob.setTarget(null);
    }

    public boolean calmed() {
        return mob.level().getGameTime() < calmUntil;
    }

    /** Опыт за дорогу верхом: по одному за каждые 16 блоков. Возвращает, на сколько блоков сдвинулся с прошлого тика. */
    public double rideStep() {
        Vec3 now = mob.position();
        double d = last == null ? 0 : now.distanceTo(last);
        last = now;
        if (d > 4) return 0; // перенёсся, а не проехал
        ridden += d;
        if (ridden >= 16) {
            ridden -= 16;
            Familiars.gain((Familiar) mob, 1);
        }
        return d;
    }

    // ---------- запись ----------

    public void save(CompoundTag tag) {
        read();
        CompoundTag t = new CompoundTag();
        if (owner != null) {
            t.putUUID("owner", owner);
            t.putInt("order", order.ordinal());
            t.putInt("xp", xp);
            t.putBoolean("saddled", saddled);
            t.putInt("wait", cooldown()); // откат — остатком: время мира в кулоне и в другом мире своё
            if (home != null) t.put("home", NbtUtils.writeBlockPos(home));
        } else if (fed > 0) t.putInt("fed", fed);
        if (!t.isEmpty()) tag.put("bond", t);
    }

    public void load(CompoundTag tag) {
        CompoundTag t = tag.getCompound("bond");
        owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
        order = Order.of(t.getInt("order"));
        xp = t.getInt("xp");
        saddled = t.getBoolean("saddled");
        ready = mob.level().getGameTime() + t.getInt("wait");
        dashUntil = 0;
        fed = t.getInt("fed");
        home = NbtUtils.readBlockPos(t, "home").orElse(null);
        write();
        restrict();
    }
}
