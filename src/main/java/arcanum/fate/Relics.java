package arcanum.fate;

import arcanum.ArcanumMod;
import arcanum.accessory.Accessories;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.fate.logic.FateMath;
import arcanum.gear.BossTrophies;
import arcanum.gear.Weapons;
import arcanum.staff.Casting;
import arcanum.staff.StaffParts;
import arcanum.staff.StaffParts.Sigil;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Реликвии перевязанных боссов (п. 4.144): четыре кольца и два амулета для гнёзд аксессуаров. Действуют только надетыми;
 * перезарядка видна на самом предмете.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Relics {
    private Relics() {}

    public static final class Relic extends Item {
        private final String id;

        public Relic(String id, Properties p) {
            super(p.stacksTo(1).rarity(Rarity.EPIC).fireResistant());
            this.id = id;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable("tooltip.arcanum." + id).withStyle(ChatFormatting.GRAY));
        }
    }

    private static Item item(FateMath.Boss boss) {
        return Reg.RELICS.get(boss).get();
    }

    /** Надета и не остывает. */
    private static boolean ready(Player p, FateMath.Boss boss) {
        return Accessories.wears(p, item(boss)) && !p.getCooldowns().isOnCooldown(item(boss));
    }

    private static void spent(Player p, FateMath.Boss boss, int ticks) {
        p.getCooldowns().addCooldown(item(boss), ticks);
    }

    // ---------- Кольцо Порога: гасит один сильный удар ----------

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onIncoming(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Player p) || !(p.level() instanceof ServerLevel level) || event.getAmount() < FateMath.BAND_FROM) return;
        if (event.getSource().getEntity() == null || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY) || !ready(p, FateMath.Boss.GUARDIAN)) return;
        event.setCanceled(true);
        spent(p, FateMath.Boss.GUARDIAN, FateMath.BAND_COOLDOWN);
        Vec3 mid = p.position().add(0, 1, 0), src = event.getSource().getSourcePosition();
        Vec3 from = src == null ? p.getLookAngle() : src.subtract(p.position()).multiply(1, 0, 1).normalize();
        Fx.send(level, Fx.Kind.HIT, mid.add(from.scale(0.8)), from, BossTrophies.VIOLET, 1.3f);
        Fx.send(level, Fx.Kind.WARD, p.position(), BossTrophies.VIOLET, 1.3f);
        level.playSound(null, p.blockPosition(), Reg.sfx("relic.band"), SoundSource.PLAYERS, 1f, 1f);
        if (event.getSource().getDirectEntity() instanceof LivingEntity foe) foe.knockback(0.9, -from.x, -from.z);
    }

    // ---------- Слеза Матери: лечит на краю гибели; Перстень Королевы: рой отвечает обидчику ----------

    @SubscribeEvent
    static void onDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Player p) || !(p.level() instanceof ServerLevel level) || !p.isAlive() || event.getNewDamage() <= 0) return;
        if (p.getHealth() < p.getMaxHealth() * FateMath.TEAR_BELOW && ready(p, FateMath.Boss.MOTHER)) tear(level, p);
        if (event.getSource().getEntity() instanceof LivingEntity foe && foe.isAlive() && foe != p && foe.distanceTo(p) < BossTrophies.SWARM_RANGE
                && Weapons.fair(p, foe) && ready(p, FateMath.Boss.QUEEN)) {
            spent(p, FateMath.Boss.QUEEN, FateMath.SIGNET_COOLDOWN);
            BossTrophies.swarm(level, p, foe, FateMath.SIGNET_BEES);
        }
    }

    public static void tear(ServerLevel level, Player p) {
        spent(p, FateMath.Boss.MOTHER, FateMath.TEAR_COOLDOWN);
        p.heal(FateMath.TEAR_HEAL);
        for (LivingEntity foe : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(FateMath.TEAR_RADIUS), f -> Weapons.fair(p, f))) {
            foe.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 2), p);
            foe.knockback(0.6, p.getX() - foe.getX(), p.getZ() - foe.getZ());
        }
        Fx.send(level, Fx.Kind.SPLASH, p.position().add(0, 0.9, 0), BossTrophies.PINK, 1.5f);
        Fx.send(level, Fx.Kind.WAVE, p.position().add(0, 0.1, 0), new Vec3(3, 0, 0), BossTrophies.PINK, 1f);
        level.playSound(null, p.blockPosition(), Reg.sfx("relic.tear"), SoundSource.PLAYERS, 1f, 1f);
    }

    // ---------- Веретено Ткача: раз в десять минут спасает от смерти ----------

    private static final String SPINDLE = "arcanum_spindle";

    /** Когда веретено снова готово (игровое время): переживает смерть и выход из мира, в отличие от перезарядки предмета. */
    private static long spindleAt(Player p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getLong(SPINDLE);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Player p) || !(p.level() instanceof ServerLevel level) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        if (!Accessories.wears(p, item(FateMath.Boss.WEAVER)) || level.getGameTime() < spindleAt(p)) return;
        event.setCanceled(true);
        rewind(level, p);
    }

    public static void rewind(ServerLevel level, Player p) {
        CompoundTag root = p.getPersistentData(), tag = root.getCompound(Player.PERSISTED_NBT_TAG);
        tag.putLong(SPINDLE, level.getGameTime() + FateMath.SPINDLE_COOLDOWN);
        root.put(Player.PERSISTED_NBT_TAG, tag);
        spent(p, FateMath.Boss.WEAVER, FateMath.SPINDLE_COOLDOWN);
        p.setHealth(Math.min(p.getMaxHealth(), FateMath.SPINDLE_HEALTH));
        p.clearFire();
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 120, 1, false, false, true));
        Reweaving.fx(level, Reweaving.FateFx.SPOOL, p.position(), new Vec3(p.getId(), 0, 0), 1.4f);
        Fx.send(level, Fx.Kind.RITUAL, p.position().add(0, 0.1, 0), Reweaving.GOLD, 1f);
        level.playSound(null, p.blockPosition(), Reg.sfx("relic.spindle"), SoundSource.PLAYERS, 1.2f, 1f);
        if (p instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable("message.arcanum.fate.spindle").withStyle(ChatFormatting.GOLD), true);
    }

    // ---------- посох: Камертон Хора и Петля Безумца ----------

    private static final String FORK = "arcanum_fork";

    /** Пятая печать подряд — даром. Печати «за блок» не считаются: даром они покрыли бы полмира. */
    public static boolean free(ServerPlayer p, Sigil sigil) {
        return sigil.mode != StaffParts.Mode.PER_BLOCK && Accessories.wears(p, item(FateMath.Boss.CHOIR)) && p.getPersistentData().getInt(FORK) >= FateMath.FORK_EVERY - 1;
    }

    /** Повторить есть смысл только удару. */
    private static final Set<Sigil> TWICE = EnumSet.of(Sigil.SPARK, Sigil.GUST, Sigil.CHAIN_LIGHTNING, Sigil.FROST_LANCE, Sigil.MEND, Sigil.STONE_SPIKES, Sigil.VORTEX,
            Sigil.WIND_BLADES, Sigil.QUAKE, Sigil.DRAIN, Sigil.METEOR);

    /** Печать сработала. */
    public static void afterCast(ServerPlayer p, ItemStack staff, Sigil sigil, float power, boolean wasFree) {
        CompoundTag tag = p.getPersistentData();
        if (Accessories.wears(p, item(FateMath.Boss.CHOIR)) && sigil.mode != StaffParts.Mode.PER_BLOCK) {
            tag.putInt(FORK, wasFree ? 0 : tag.getInt(FORK) + 1);
            if (wasFree) {
                Fx.send(p.serverLevel(), Fx.Kind.CHORD, p.position().add(0, 0.1, 0), BossTrophies.BELL, 0.8f);
                p.serverLevel().playSound(null, p.blockPosition(), Reg.sfx("relic.fork"), SoundSource.PLAYERS, 0.9f, 1f);
            }
        }
        if (TWICE.contains(sigil) && Accessories.wears(p, item(FateMath.Boss.MAGE)) && p.getRandom().nextFloat() < FateMath.LOOP_CHANCE) again(p, staff, sigil, power);
    }

    /** Печать срабатывает ещё раз сама, через миг и даром. */
    public static void again(ServerPlayer p, ItemStack staff, Sigil sigil, float power) {
        ServerLevel level = p.serverLevel();
        BossTrophies.later(level, FateMath.LOOP_DELAY, () -> {
            if (!p.isAlive() || p.serverLevel() != level || !p.getMainHandItem().is(staff.getItem())) return;
            if (Casting.perform(p, sigil, power, arcanum.staff.StaffItem.data(p.getMainHandItem()).modsFor(sigil), 1) <= 0) return;
            Casting.echoFx(p, p.getMainHandItem(), sigil);
            level.playSound(null, p.blockPosition(), Reg.sfx("relic.twist"), SoundSource.PLAYERS, 0.9f, 1f);
        });
    }
}
