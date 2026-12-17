package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import static arcanum.client.WorldFx.lighter;
import static arcanum.client.WorldFx.spawn;

/**
 * Эффекты оружия и инструментов (п. 4.107), только на клиенте: с клинка или бойка в руке у игрока (от третьего лица,
 * в 32 блоках) изредка срываются искры цвета металла — эфирные голубые, у Пустоты фиолетовые; при добыче блока
 * инструментом мода из точки удара брызжут искры, а удар по сущности уже вспыхивает следом и откликом (HandAnimations).
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
final class GearFx {
    private GearFx() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) return;
        RandomSource r = level.random;
        for (AbstractClientPlayer p : level.players()) {
            if (p.isInvisible() || p.isSpectator() || p.distanceToSqr(mc.player) > 32 * 32) continue;
            ItemStack held = p.getMainHandItem();
            if (!HandAnimations.modWeapon(held)) continue;
            int color = HandAnimations.weaponColor(held);
            boolean firstPerson = p == mc.player && mc.options.getCameraType().isFirstPerson();
            if (!firstPerson && r.nextInt(16) == 0) {
                // кулак — у бедра справа (у левши слева), клинок «наготове» — вперёд и вверх от него
                float yaw = p.yBodyRot * Mth.DEG_TO_RAD;
                Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), side = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
                double s = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
                Vec3 hand = p.position().add(side.scale(0.37 * s)).add(0, 0.72, 0).add(fwd.scale(0.25));
                double along = 0.25 + r.nextDouble() * 0.45;
                Vec3 at = hand.add(fwd.scale(along * 0.75)).add(0, along * 0.55, 0);
                spawn(level, Reg.SPARK_FX.get(), r.nextBoolean() ? color : lighter(color), at, new Vec3(0, 0.015 + r.nextDouble() * 0.02, 0), 0.5f);
            }
            // добыча: искры из точки удара, пока блок ломается
            if (p == mc.player && mc.gameMode != null && mc.gameMode.isDestroying() && mc.hitResult instanceof BlockHitResult hit
                    && hit.getType() == HitResult.Type.BLOCK && level.getGameTime() % 3 == 0) {
                Direction face = hit.getDirection();
                Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
                Vec3 at = hit.getLocation().add(n.scale(0.04));
                for (int i = 0; i < 2; i++) {
                    Vec3 v = n.scale(0.05 + r.nextDouble() * 0.05).add((r.nextDouble() - 0.5) * 0.08, 0.03 + r.nextDouble() * 0.05,
                            (r.nextDouble() - 0.5) * 0.08);
                    spawn(level, Reg.SPARK_FX.get(), i == 0 ? color : lighter(color), at, v, 0.55f);
                }
            }
        }
    }
}
