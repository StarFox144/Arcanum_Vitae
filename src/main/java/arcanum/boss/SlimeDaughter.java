package arcanum.boss;

import arcanum.ArcanumMod;
import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.mob.CreepingSlime;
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
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Дочь Матери (п. 4.82) — мини-босс арены лабиринта: дева из студня поменьше Матери, 160 здоровья (+50 % за каждого
 * лишнего игрока). Все бьют хлыстом; у каждой своя сила и своя часть Сердца Выводка в добыче:
 * <ul>
 *   <li><b>Едкая</b> — мечет едкие сгустки (Отравление), роняет Едкую каплю;</li>
 *   <li><b>Тинная</b> — тянет всех в 9 блоках к себе и вязнет их (Замедление II), роняет Тинный узел;</li>
 *   <li><b>Плодовитая</b> — рожает Ползучих слизней (до 4) и вбирает вернувшихся (+10 здоровья), роняет Зародыш выводка.</li>
 * </ul>
 * Какая дочь у лабиринта — решает его начало ({@link BossMath#daughterVariant}). Боится огня и Света, как мать.
 */
public class SlimeDaughter extends SlimeMaiden {
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/slime_daughters");
    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(SlimeDaughter.class, EntityDataSerializers.INT);

    /** Три дочери: окрас (для частиц) и что роняет. */
    public enum Kind {
        CAUSTIC(0xC8E040), MIRE(0x8A7A40), BROOD(0xE070B0);

        public final int color;

        Kind(int color) {
            this.color = color;
        }

        public Item piece() {
            return switch (this) {
                case CAUSTIC -> Reg.CAUSTIC_DROP.get();
                case MIRE -> Reg.MIRE_KNOT.get();
                case BROOD -> Reg.BROOD_SEED.get();
            };
        }
    }

    public SlimeDaughter(EntityType<? extends SlimeDaughter> type, Level level) {
        super(type, level, BossEvent.BossBarColor.GREEN);
        leash = BossMath.ARENA_LEASH;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BossMath.DAUGHTER_HEALTH)
                .add(Attributes.ATTACK_DAMAGE, BossMath.DAUGHTER_LASH_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.26)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.6)
                .add(Attributes.FOLLOW_RANGE, 32)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(KIND, 0);
    }

    public Kind kind() {
        return Kind.values()[Math.floorMod(entityData.get(KIND), Kind.values().length)];
    }

    public void setKind(Kind kind) {
        entityData.set(KIND, kind.ordinal());
    }

    /** Имя — «Едкая дочь Матери» и т. п. */
    @Override
    protected net.minecraft.network.chat.Component getTypeName() {
        return Component.translatable("entity.arcanum.slime_daughter." + kind().name().toLowerCase());
    }

    /** Светлячки и капли — по виду (п. 4.84): едкие капли слизи, комья ила, лепестки. */
    @Override
    protected int fxColor() {
        return kind().color;
    }

    @Override
    protected net.minecraft.core.particles.ParticleOptions drip() {
        return switch (kind()) {
            case CAUSTIC -> ParticleTypes.ITEM_SLIME;
            case MIRE -> new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.MUD));
            case BROOD -> new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
                    new ItemStack(net.minecraft.world.item.Items.PINK_PETALS));
        };
    }

    /** У каждой дочери своя модель (п. 4.83); ключи анимаций у всех трёх общие ({@link BossAnims#animName}). */
    @Override
    protected String modelName() {
        return "slime_daughter_" + kind().name().toLowerCase();
    }

    @Override
    protected float baseHealth() {
        return BossMath.DAUGHTER_HEALTH;
    }

    @Override
    protected float lashDamage() {
        return BossMath.DAUGHTER_LASH_DAMAGE;
    }

    @Override
    protected int lashHit() {
        return 9;
    }

    @Override
    protected int globs() {
        return 2;
    }

    @Override
    protected boolean globAcid() {
        return true;
    }

    @Override
    protected int cooldown(Action a) {
        return switch (a) {
            case SPIT -> 60;
            case BIRTH -> 160;
            default -> super.cooldown(a);
        };
    }

    @Override
    protected String animOf(Action a) {
        return a == Action.SPIT || a == Action.PULL || a == Action.BIRTH ? "cast" : super.animOf(a);
    }

    @Override
    protected Action chooseAction(ServerLevel level, LivingEntity target, double d) {
        if (d < 4.2 && ready(Action.LASH)) return Action.LASH;
        return switch (kind()) {
            case CAUSTIC -> d >= 3 && ready(Action.SPIT) ? Action.SPIT : Action.NONE;
            case MIRE -> d < BossMath.MIRE_PULL_RADIUS && d > 2.5 && ready(Action.PULL) ? Action.PULL : Action.NONE;
            case BROOD -> ready(Action.BIRTH) && brood(level).size() < BossMath.DAUGHTER_BROOD_MAX ? Action.BIRTH : Action.NONE;
        };
    }

    @Override
    protected void perform(ServerLevel level, @Nullable LivingEntity target, Action a, int t) {
        super.perform(level, target, a, t);
        if (a == Action.PULL && t == 9) pull(level);
        if (a == Action.BIRTH && t == 14) birth(level, 2);
    }

    /** Тинная: все в 9 блоках тянутся к ней по нитям тины и вязнут. */
    public int pull(ServerLevel level) {
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.MIRE_PULL_RADIUS), this::foe)) {
            if (e.distanceTo(this) > BossMath.MIRE_PULL_RADIUS) continue;
            Vec3 to = position().subtract(e.position());
            Vec3 h = to.multiply(1, 0, 1);
            if (h.lengthSqr() > 1e-3) e.setDeltaMovement(h.normalize().scale(Math.min(1.2, 0.35 + h.length() * 0.11)).add(0, 0.3, 0));
            e.hurtMarked = true;
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
            Vec3 from = position().add(0, getBbHeight() * 0.55, 0);
            Fx.send(level, Fx.Kind.BEAM, from, e.getBoundingBox().getCenter().subtract(from), Kind.MIRE.color, 1f);
            n++;
        }
        level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.HOSTILE, 1.5f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.HOSTILE, 1.2f, 0.5f);
        return n;
    }

    /** Плодовитая: дети у подола. */
    public List<CreepingSlime> birth(ServerLevel level, int n) {
        List<CreepingSlime> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            CreepingSlime c = Reg.CREEPING_SLIME.get().create(level);
            if (c == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            c.moveTo(getX() + Math.cos(a) * 1.2, getY() + 0.3, getZ() + Math.sin(a) * 1.2, random.nextFloat() * 360f, 0f);
            c.setSize(1, true);
            c.getPersistentData().putUUID(MotherOfSlime.BROOD_TAG, getUUID());
            level.addFreshEntity(c);
            out.add(c);
        }
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 24, 0.6, 0.4, 0.6, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.6f, 0.8f);
        return out;
    }

    public List<CreepingSlime> brood(ServerLevel level) {
        return level.getEntitiesOfClass(CreepingSlime.class, new AABB(home()).inflate(24), c -> c.isAlive()
                && c.getPersistentData().hasUUID(MotherOfSlime.BROOD_TAG) && c.getPersistentData().getUUID(MotherOfSlime.BROOD_TAG).equals(getUUID()));
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive() || kind() != Kind.BROOD || tickCount % 10 != 0) return;
        for (CreepingSlime c : brood(level)) {
            if (c.tickCount > 80 && c.distanceTo(this) < 1.6) {
                c.discard();
                heal(10f);
                level.sendParticles(ParticleTypes.HEART, getX(), getY() + 1.8, getZ(), 1, 0.2, 0.2, 0.2, 0);
            }
        }
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        if (level() instanceof ServerLevel level) for (CreepingSlime c : brood(level)) c.discard();
        super.die(source);
        if (!wasAlive || !(level() instanceof ServerLevel level)) return;
        spawnAtLocation(new ItemStack(kind().piece()));
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(40))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            arcanum.research.ResearchLogic.grant(sp, RESEARCH);
            sp.displayClientMessage(Component.translatable("message.arcanum.daughter_defeated", getDisplayName()), false);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Kind", kind().name().toLowerCase());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        for (Kind k : Kind.values()) if (k.name().equalsIgnoreCase(tag.getString("Kind"))) setKind(k);
    }
}
