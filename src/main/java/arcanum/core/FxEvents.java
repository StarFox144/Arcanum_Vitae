package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.boss.ChoirSinger;
import arcanum.boss.MotherOfSlime;
import arcanum.boss.ThresholdGuardian;
import arcanum.boss.WorldWeaver;
import arcanum.gear.EtherTools;
import arcanum.gear.VoidGear;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/** Отклик мира на события (п. 4.55): гибель боссов, удары оружием Эфирной стали и Пустоты. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class FxEvents {
    private FxEvents() {}

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        LivingEntity e = event.getEntity();
        if (!(e.level() instanceof ServerLevel level)) return;
        int color;
        float strength = 1f;
        if (e instanceof ThresholdGuardian) color = 0xC860F0;
        else if (e instanceof WorldWeaver) {
            color = 0xF8D860;
            strength = 1.3f;
        } else if (e instanceof ChoirSinger c) color = c.voice().tint;
        else if (e instanceof MotherOfSlime) {
            color = 0xB0FF80;
            strength = 1.4f;
        } else if (e instanceof arcanum.boss.SlimeDaughter d) {
            color = d.kind().color;
            strength = 1.0f;
        } else return;
        Fx.send(level, Fx.Kind.BOSS_DEATH, e.position(), color, strength);
        level.playSound(null, e.blockPosition(), Reg.sfx("fx.boss_death"), SoundSource.HOSTILE, 1.5f * strength, 1f);
    }

    @SubscribeEvent
    static void onHit(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level) || !(event.getSource().getEntity() instanceof Player p)
                || event.getSource().getDirectEntity() != p) return;
        Item held = p.getMainHandItem().getItem();
        int color;
        if (held instanceof EtherTools.Sword || held instanceof EtherTools.Axe) color = 0x7FE0FF;
        else if (held instanceof VoidGear.Sword || held instanceof VoidGear.Axe) color = 0xD070FF;
        else if (held instanceof arcanum.gear.Weapons.Dagger) color = arcanum.gear.Weapons.LUMINITE_COLOR;
        else if (held instanceof arcanum.gear.Weapons.Spear) color = arcanum.gear.Weapons.STORM_COLOR;
        else if (held instanceof arcanum.gear.Weapons.Scythe) color = arcanum.gear.Weapons.BLIGHT_COLOR;
        else if (held instanceof arcanum.gear.Weapons.Hammer || held instanceof arcanum.gear.Weapons.AmberAxe) {
            color = held instanceof arcanum.gear.Weapons.Hammer ? arcanum.gear.Weapons.EMBER : arcanum.gear.Weapons.AMBER_COLOR;
        } else return;
        Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
        // п. 4.81: удар топора — тяжелее: росчерк и сноп крупнее (п. 4.111: молот и коса — тоже)
        boolean axe = held instanceof EtherTools.Axe || held instanceof VoidGear.Axe || held instanceof arcanum.gear.Weapons.Hammer
                || held instanceof arcanum.gear.Weapons.Scythe || held instanceof arcanum.gear.Weapons.AmberAxe;
        Fx.send(level, Fx.Kind.HIT, at, at.subtract(p.getEyePosition()).normalize(), color, axe ? 1.35f : 1f);
        level.playSound(null, target.blockPosition(), Reg.sfx("fx.impact"), SoundSource.PLAYERS, 0.6f, 0.9f + p.getRandom().nextFloat() * 0.25f);
    }
}
