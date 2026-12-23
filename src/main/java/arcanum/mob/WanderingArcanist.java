package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.tower.ArcanistTrades;
import arcanum.tower.errand.ErrandLog;
import arcanum.tower.errand.Errands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.InteractGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.LookAtTradingPlayerGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.TradeWithPlayerGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Странствующий арканист (п. 4.123): приходит на пару дней к тем, кто открыл журнал, а к хозяину проснувшейся башни —
 * чаще и прямо к порогу. Торгует (товары трёх ступеней по известности), даёт поручения, продаёт карту к ближайшей
 * башне. Ранить его нельзя: ударили — уходит в тень и появляется поодаль, ударили снова — уходит совсем и помнит обиду.
 */
public class WanderingArcanist extends AbstractVillager implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public static final int STAY = 48000;
    /** Тик исчезновения, на котором фигура уже сложилась в точку (анимация vanish, 0,8 с). */
    public static final int VANISH_TICKS = 16, GRUDGE_TICKS = 600;
    public static final double WALK = 0.35, TALK_RANGE = 8;
    public static final int COLOR = 0x8FA8FF;

    private int stay = STAY;
    /** Сколько товаров в списке до конца каждой ступени. */
    private int[] tiers = {};
    private boolean wholeStock;

    @Nullable private Player talkTo;
    private int vanish;
    private boolean leaving;
    @Nullable private Vec3 escape;
    @Nullable private UUID offender;
    private int grudge;
    private final Map<UUID, Integer> greeted = new HashMap<>();

    public WanderingArcanist(EntityType<? extends WanderingArcanist> type, Level level) {
        super(type, level);
        ((GroundPathNavigation) getNavigation()).setCanOpenDoors(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MOVEMENT_SPEED, 0.5).add(Attributes.MAX_HEALTH, 40).add(Attributes.FOLLOW_RANGE, 32);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "wandering_arcanist");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new TradeWithPlayerGoal(this));
        goalSelector.addGoal(1, new LookAtTradingPlayerGoal(this));
        goalSelector.addGoal(1, new TalkGoal());
        goalSelector.addGoal(3, new OpenDoorGoal(this, true));
        goalSelector.addGoal(4, new MoveTowardsRestrictionGoal(this, WALK));
        goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, WALK));
        goalSelector.addGoal(9, new InteractGoal(this, Player.class, 4f, 0.6f));
        goalSelector.addGoal(10, new LookAtPlayerGoal(this, Mob.class, 8f));
    }

    /** Пока говорят — стоит и смотрит на собеседника. */
    final class TalkGoal extends Goal {
        TalkGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return talkTo != null || vanish > 0;
        }

        @Override
        public void start() {
            getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (talkTo != null) getLookControl().setLookAt(talkTo, 30f, 30f);
        }
    }

    // ---------- Разговор и торговля ----------

    /** Зерно этого визита: по нему выбраны поручения. */
    public long visit() {
        return getUUID().getLeastSignificantBits();
    }

    public boolean talkingWith(Player player) {
        return talkTo == player || getTradingPlayer() == player;
    }

    public void endTalk() {
        talkTo = null;
    }

    public void answer(boolean yes) {
        BossAnims.play(this, yes ? "yes" : "no");
        playSound(Reg.sfx(yes ? "entity.wandering_arcanist.yes" : "entity.wandering_arcanist.no"), 1f, getVoicePitch());
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player.getItemInHand(hand).is(Items.NAME_TAG) || !isAlive() || vanish > 0) return super.mobInteract(player, hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (offender != null && offender.equals(player.getUUID())) {
            answer(false);
            player.displayClientMessage(Component.translatable("message.arcanum.arcanist.offended"), true);
            return InteractionResult.CONSUME;
        }
        if (isTrading() && getTradingPlayer() != player || talkTo != null && talkTo != player) {
            player.displayClientMessage(Component.translatable("message.arcanum.arcanist.busy"), true);
            return InteractionResult.CONSUME;
        }
        if (player instanceof ServerPlayer sp) {
            talkTo = player;
            greeted.put(player.getUUID(), tickCount);
            BossAnims.play(this, "talk");
            playSound(Reg.sfx("entity.wandering_arcanist.ambient"), 1f, getVoicePitch());
            Errands.show(sp, this);
        }
        return InteractionResult.CONSUME;
    }

    /** Показать товары: ступени — по известности этого игрока. */
    public void trade(ServerPlayer player) {
        if (isTrading() && getTradingPlayer() != player) return;
        setTradingPlayer(player);
        if (getOffers().isEmpty()) {
            setTradingPlayer(null);
            answer(false);
            return;
        }
        talkTo = null;
        BossAnims.play(this, "present");
        openTradingScreen(player, getDisplayName(), 1);
    }

    @Override
    public MerchantOffers getOffers() {
        MerchantOffers all = super.getOffers();
        if (wholeStock || !(getTradingPlayer() instanceof ServerPlayer p) || tiers.length == 0) return all;
        int n = Math.min(all.size(), tiers[Math.min(tiers.length - 1, arcanum.tower.logic.ErrandMath.tier(Errands.log(p).renown()))]);
        MerchantOffers seen = new MerchantOffers();
        seen.addAll(all.subList(0, n)); // те же предложения, что в полном списке: счёт покупок общий
        return seen;
    }

    @Override
    protected void updateTrades() {
        tiers = offers == null ? new int[0] : ArcanistTrades.fill(this, offers, random);
    }

    /** Весь запас — для тестов. */
    public MerchantOffers stock() {
        return super.getOffers();
    }

    public int[] tierSizes() {
        super.getOffers();
        return tiers.clone();
    }

    @Override
    public boolean showProgressBar() {
        return false;
    }

    @Override
    protected void rewardTradeXp(MerchantOffer offer) {
        if (offer.shouldRewardExp()) level().addFreshEntity(new ExperienceOrb(level(), getX(), getY() + 0.5, getZ(), 3 + random.nextInt(4)));
    }

    // ---------- Обида ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source, amount);
        if (level().isClientSide || vanish > 0 || !isAlive()) return false;
        if (source.getEntity() == null) { // лава, удушье, падение: просто переступает в сторону
            clearFire();
            if (tickCount % 20 == 0 || isInWall()) blink(false);
            return false;
        }
        boolean again = source.getEntity() instanceof Player p && p.getUUID().equals(offender);
        if (source.getEntity() instanceof ServerPlayer p) {
            offender = p.getUUID();
            grudge = GRUDGE_TICKS;
            if (again) {
                ErrandLog log = Errands.log(p);
                Errands.setLog(p, log.withRenown(log.renown() - 1));
                p.displayClientMessage(Component.translatable("message.arcanum.arcanist.left"), true);
            }
        }
        playSound(Reg.sfx("entity.wandering_arcanist.hurt"), 1f, getVoicePitch());
        blink(again);
        return false;
    }

    /** Исчезнуть: насовсем или с появлением поодаль (негде — тоже насовсем). */
    public void blink(boolean forGood) {
        if (vanish > 0) return;
        stopTrading();
        endTalk();
        getNavigation().stop();
        escape = forGood ? null : refuge();
        leaving = escape == null;
        vanish = VANISH_TICKS;
        BossAnims.play(this, "vanish");
    }

    public boolean vanishing() {
        return vanish > 0;
    }

    /** Свободное место в 8–14 блоках, примерно на той же высоте. */
    @Nullable
    private Vec3 refuge() {
        for (int i = 0; i < 24; i++) {
            double a = random.nextDouble() * Mth.TWO_PI, r = 8 + random.nextDouble() * 6;
            BlockPos at = BlockPos.containing(getX() + Math.cos(a) * r, getY(), getZ() + Math.sin(a) * r);
            if (!level().hasChunkAt(at)) continue;
            int top = level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
            BlockPos p = at.atY(Math.abs(top - getY()) <= 8 ? top : at.getY());
            if (!level().getBlockState(p.below()).isFaceSturdy(level(), p.below(), net.minecraft.core.Direction.UP)) continue;
            Vec3 v = Vec3.atBottomCenterOf(p);
            var box = getDimensions(getPose()).makeBoundingBox(v);
            if (level().noCollision(this, box) && !level().containsAnyLiquid(box)) return v;
        }
        return null;
    }

    private void puff(ServerLevel level) {
        Vec3 c = position().add(0, 1, 0);
        Fx.send(level, Fx.Kind.BURST, c, COLOR, 1f);
        level.sendParticles(Fx.spark(COLOR, 1.2f), c.x, c.y, c.z, 18, 0.35, 0.7, 0.35, 0.04);
        level.playSound(null, blockPosition(), Reg.sfx("entity.wandering_arcanist.blink"), getSoundSource(), 1f, 0.95f + random.nextFloat() * 0.1f);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel level)) return;
        if (vanish > 0 && --vanish == 0) {
            puff(level);
            if (leaving) {
                discard();
                return;
            }
            teleportTo(escape.x, escape.y, escape.z);
            escape = null;
            BossAnims.play(this, "arrive");
            puff(level);
            return;
        }
        if (vanish > 0) return;
        if (grudge > 0 && --grudge == 0) offender = null;
        if (talkTo != null && (!talkTo.isAlive() || talkTo.isRemoved() || distanceToSqr(talkTo) > TALK_RANGE * TALK_RANGE)) endTalk();
        if (stay > 0 && talkTo == null && !isTrading() && --stay == 0) {
            blink(true);
            return;
        }
        if (tickCount % 20 == 0 && talkTo == null && !isTrading()) greet();
    }

    /** Замеченному игроку снимает шляпу — не чаще раза в минуту каждому. */
    private void greet() {
        Player p = level().getNearestPlayer(this, 7);
        if (p == null || p.isSpectator() || p.getUUID().equals(offender) || !hasLineOfSight(p)) return;
        Integer last = greeted.get(p.getUUID());
        if (last != null && tickCount - last < 1200) return;
        greeted.put(p.getUUID(), tickCount);
        getLookControl().setLookAt(p, 60f, 30f);
        BossAnims.play(this, "greet");
        playSound(Reg.sfx("entity.wandering_arcanist.ambient"), 1f, getVoicePitch());
    }

    // ---------- Прочее ----------

    public int stay() {
        return stay;
    }

    public void setStay(int ticks) {
        stay = ticks;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        wholeStock = true; // пока открыт торг, getOffers отдаёт только видимую часть — в файл нужен весь запас
        super.addAdditionalSaveData(tag);
        wholeStock = false;
        tag.putInt("Stay", stay);
        tag.putIntArray("Tiers", tiers);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Stay")) stay = tag.getInt("Stay");
        tiers = tag.getIntArray("Tiers");
        setAge(Math.max(0, getAge()));
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return null;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return vanish <= 0 && super.isPushable();
    }

    @Override
    public int getAmbientSoundInterval() {
        return 300;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.wandering_arcanist.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.wandering_arcanist.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.wandering_arcanist.hurt");
    }

    @Override
    protected SoundEvent getTradeUpdatedSound(boolean yes) {
        return Reg.sfx(yes ? "entity.wandering_arcanist.yes" : "entity.wandering_arcanist.no");
    }

    @Override
    public SoundEvent getNotifyTradeSound() {
        return Reg.sfx("entity.wandering_arcanist.yes");
    }
}
