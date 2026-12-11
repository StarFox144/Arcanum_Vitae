package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.gear.VoidGear;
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
 * Эффекты Мантии Пустоты (п. 4.70), только на клиенте — у любого игрока в мантии в 48 блоках:
 * <ul>
 *   <li>у подола тлеют искры Пустоты и стелется лиловая дымка (ночью и в Изнанке — гуще);</li>
 *   <li>на ходу за спиной тянется шлейф теней, на бегу — с искрами;</li>
 *   <li>в полном наборе ночью над плечами поднимаются знаки;</li>
 *   <li>удар по носителю выбивает из мантии сноп искр и знаков.</li>
 * </ul>
 * Сама мантия (плащ, рукава, кончик капюшона) колышется в анимациях GeckoLib, кант и руны светятся.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
final class VoidMantleFx {
    private VoidMantleFx() {}

    static final int GLOW = 0xD070FF, MIST = 0x2A1A40, SHADOW = 0x140C22;

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) return;
        RandomSource r = level.random;
        boolean night = VoidGear.night(level);
        for (AbstractClientPlayer p : level.players()) {
            if (p.isInvisible() || p.isSpectator() || p.distanceToSqr(mc.player) > 48 * 48) continue;
            if (!(p.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof VoidGear.Armor)) continue;
            play(level, p, r, night, p == mc.player && mc.options.getCameraType().isFirstPerson());
        }
    }

    private static void play(ClientLevel level, AbstractClientPlayer p, RandomSource r, boolean night, boolean firstPerson) {
        Vec3 at = p.position();
        float yaw = p.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 back = new Vec3(Mth.sin(yaw), 0, -Mth.cos(yaw));
        // подол: искры поднимаются, дымка стелется
        if (r.nextInt(night ? 3 : 6) == 0 && !(firstPerson && r.nextBoolean())) {
            double a = r.nextDouble() * Mth.TWO_PI, rr = 0.35 + r.nextDouble() * 0.2;
            Vec3 hem = at.add(Math.cos(a) * rr, 0.1 + r.nextDouble() * 0.35, Math.sin(a) * rr);
            spawn(level, Reg.SPARK_FX.get(), r.nextBoolean() ? GLOW : lighter(GLOW), hem, new Vec3(0, 0.02 + r.nextDouble() * 0.03, 0), 0.7f);
        }
        if (r.nextInt(night ? 4 : 7) == 0) {
            double a = r.nextDouble() * Mth.TWO_PI;
            Vec3 hem = at.add(Math.cos(a) * 0.4, 0.08, Math.sin(a) * 0.4);
            spawn(level, Reg.PUFF_FX.get(), MIST, hem, new Vec3(Math.cos(a) * 0.01, 0.004, Math.sin(a) * 0.01), 0.7f);
        }
        // шлейф теней на ходу; позиция — по сдвигу за тик (у чужих игроков скорость на клиенте не известна)
        double moved = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo);
        if (moved > 0.08 && level.getGameTime() % 2 == 0) {
            Vec3 trail = at.add(back.scale(0.45)).add((r.nextDouble() - 0.5) * 0.5, 0.15 + r.nextDouble() * 0.9, (r.nextDouble() - 0.5) * 0.5);
            spawn(level, Reg.PUFF_FX.get(), SHADOW, trail, back.scale(0.012), p.isSprinting() ? 1.2f : 0.9f);
            if (p.isSprinting() && r.nextBoolean()) spawn(level, Reg.SPARK_FX.get(), GLOW, trail, back.scale(0.02), 0.8f);
        }
        // полный набор ночью: знаки поднимаются над плечами
        if (night && !firstPerson && VoidGear.fullSet(p) && r.nextInt(30) == 0) {
            double a = r.nextDouble() * Mth.TWO_PI;
            spawn(level, Reg.GLYPH_FX.get(), GLOW, at.add(Math.cos(a) * 0.5, 1.35 + r.nextDouble() * 0.3, Math.sin(a) * 0.5), new Vec3(0, 0.025, 0));
        }
        // взмах рукой (удар, применение) — из рукава вырывается тень с искрами (п. 4.72)
        if (p.swinging && p.swingTime == 1) {
            Vec3 hand = at.add(new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw)).scale(p.swingingArm == net.minecraft.world.InteractionHand.MAIN_HAND ? 0.35 : -0.35))
                    .add(new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)).scale(0.45)).add(0, 1.15, 0);
            for (int i = 0; i < 5; i++) {
                spawn(level, Reg.PUFF_FX.get(), SHADOW, hand, new Vec3(r.nextDouble() - 0.5, r.nextDouble() * 0.4, r.nextDouble() - 0.5).scale(0.06), 0.9f);
            }
            for (int i = 0; i < 4; i++) spawn(level, Reg.SPARK_FX.get(), GLOW, hand, new Vec3(r.nextDouble() - 0.5, r.nextDouble() * 0.5, r.nextDouble() - 0.5).scale(0.12), 0.8f);
        }
        // крадучись мантия стелется тенью: кольцо дымки у ног
        if (p.isCrouching() && level.getGameTime() % 8 == 0) {
            for (int i = 0; i < 6; i++) {
                double a = Mth.TWO_PI * i / 6 + r.nextDouble() * 0.4;
                spawn(level, Reg.PUFF_FX.get(), SHADOW, at.add(Math.cos(a) * 0.55, 0.05, Math.sin(a) * 0.55),
                        new Vec3(Math.cos(a) * 0.01, 0.002, Math.sin(a) * 0.01), 0.8f);
            }
        }
        // удар по носителю — сноп искр из мантии
        if (p.hurtTime > 0 && p.hurtTime == p.hurtDuration - 1) {
            Vec3 chest = at.add(0, 1.0, 0);
            for (int i = 0; i < 12; i++) {
                Vec3 v = new Vec3(r.nextDouble() - 0.5, r.nextDouble() * 0.6, r.nextDouble() - 0.5).scale(0.3);
                spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? lighter(GLOW) : GLOW, chest, v, 1.1f);
            }
            if (!firstPerson) for (int i = 0; i < 2; i++) spawn(level, Reg.GLYPH_FX.get(), GLOW, chest.add(r.nextDouble() - 0.5, 0, r.nextDouble() - 0.5), new Vec3(0, 0.04, 0));
            for (int i = 0; i < 3; i++) spawn(level, Reg.PUFF_FX.get(), SHADOW, chest.add((r.nextDouble() - 0.5) * 0.6, -0.3, (r.nextDouble() - 0.5) * 0.6), new Vec3(0, 0.02, 0), 1.0f);
        }
    }
}
