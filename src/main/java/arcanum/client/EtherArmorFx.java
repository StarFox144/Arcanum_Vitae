package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.gear.EtherArmorItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import static arcanum.client.WorldFx.lighter;
import static arcanum.client.WorldFx.spawn;

/**
 * Эффекты лат Эфирной стали (п. 4.71, 4.73), только на клиенте — у любого игрока в латах в 48 блоках: с рунного
 * пояска наручей срываются искры эфира, у нимба шлема рождаются знаки, в полном наборе шаги оставляют на земле
 * голубые искры, а удар по носителю вспыхивает рунным щитом — кольцо вокруг тела, искры и знаки.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
final class EtherArmorFx {
    private EtherArmorFx() {}

    static final int GLOW = 0x7FE0FF;

    static boolean worn(AbstractClientPlayer p, EquipmentSlot slot) {
        return p.getItemBySlot(slot).getItem() instanceof EtherArmorItem;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) return;
        RandomSource r = level.random;
        for (AbstractClientPlayer p : level.players()) {
            if (p.isInvisible() || p.isSpectator() || p.distanceToSqr(mc.player) > 48 * 48) continue;
            boolean head = worn(p, EquipmentSlot.HEAD), chest = worn(p, EquipmentSlot.CHEST);
            boolean full = head && chest && worn(p, EquipmentSlot.LEGS) && worn(p, EquipmentSlot.FEET);
            if (!head && !chest) continue;
            play(level, p, r, head, chest, full, p == mc.player && mc.options.getCameraType().isFirstPerson());
        }
    }

    private static void play(ClientLevel level, AbstractClientPlayer p, RandomSource r, boolean head, boolean chest, boolean full,
                             boolean firstPerson) {
        Vec3 at = p.position();
        float yaw = p.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 side = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        // п. 4.73: кристаллов над наплечниками больше нет — искры редко срываются с рунного пояска наруча
        if (chest && !firstPerson && r.nextInt(14) == 0) {
            Vec3 c = at.add(side.scale(r.nextBoolean() ? 0.4 : -0.4)).add(0, 0.95 + r.nextDouble() * 0.1, 0);
            spawn(level, Reg.SPARK_FX.get(), r.nextBoolean() ? GLOW : lighter(GLOW), c, new Vec3(0, 0.02 + r.nextDouble() * 0.02, 0), 0.6f);
        }
        // нимб шлема — знаки
        if (head && !firstPerson && r.nextInt(25) == 0) {
            double a = r.nextDouble() * Mth.TWO_PI;
            spawn(level, Reg.GLYPH_FX.get(), GLOW, at.add(Math.cos(a) * 0.25, 2.2, Math.sin(a) * 0.25), new Vec3(0, 0.02, 0));
        }
        // полный набор: шаги оставляют искры эфира
        if (full && Math.hypot(p.getX() - p.xo, p.getZ() - p.zo) > 0.08 && p.onGround() && level.getGameTime() % 6 == 0) {
            for (int i = 0; i < 3; i++) {
                spawn(level, Reg.SPARK_FX.get(), GLOW, at.add((r.nextDouble() - 0.5) * 0.5, 0.05, (r.nextDouble() - 0.5) * 0.5),
                        new Vec3(0, 0.01, 0), 0.6f);
            }
        }
        // удар — рунный щит вспыхивает
        if (chest && p.hurtTime > 0 && p.hurtTime == p.hurtDuration - 1) {
            Vec3 mid = at.add(0, 1.0, 0);
            SpellFx.ring(level, mid, new Vec3(0, 1, 0), GLOW, 0.8, 0.6f);
            if (!firstPerson) SpellFx.ring(level, mid.add(0, 0.3, 0), new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), lighter(GLOW), 0.65, 0.45f);
            for (int i = 0; i < 12; i++) {
                double a = Mth.TWO_PI * i / 12;
                Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
                spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : GLOW, mid.add(out.scale(0.5)), out.scale(0.08).add(0, 0.03, 0), 1.0f);
            }
            if (!firstPerson) for (int i = 0; i < 3; i++) {
                double a = r.nextDouble() * Mth.TWO_PI;
                spawn(level, Reg.GLYPH_FX.get(), GLOW, mid.add(Math.cos(a) * 0.6, r.nextDouble() * 0.6, Math.sin(a) * 0.6), new Vec3(0, 0.03, 0));
            }
        }
    }
}
