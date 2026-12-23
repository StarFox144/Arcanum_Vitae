package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.familiar.Familiar;
import arcanum.familiar.Familiars;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Фамильяры на экране (п. 4.121): клавиша V — приём, а в левом нижнем углу — медальоны тех, кто идёт следом (до трёх):
 * дуга вокруг — здоровье, тёмный сектор — откат приёма.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class FamiliarHud {
    private FamiliarHud() {}

    public static final KeyMapping ABILITY = new KeyMapping("key.arcanum.familiar_ability", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V, "key.categories.arcanum");
    private static final double AIM = 32;
    private static final int MAX = 3, SIZE = 20;
    private static final List<Familiar> NEAR = new ArrayList<>();

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        while (ABILITY.consumeClick()) if (p != null) PacketDistributor.sendToServer(new Net.FamiliarAbility(aim(p)));
        if (p == null || mc.level == null) {
            NEAR.clear();
            return;
        }
        if (p.tickCount % 10 != 0) return;
        NEAR.clear();
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof Familiar f && e.isAlive() && f.bond().ownedBy(p) && (f.bond().follows() || p.getVehicle() == e) && e.distanceToSqr(p) < 48 * 48) NEAR.add(f);
        NEAR.sort(Comparator.comparingInt((Familiar f) -> f.familiarKind().ordinal()).thenComparingInt(f -> f.beast().getId()));
    }

    /** На кого смотрит игрок: существо до 32 блоков, не за стеной. */
    private static int aim(LocalPlayer p) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle(), end = eye.add(look.scale(AIM));
        var wall = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double reach = wall.getLocation().distanceToSqr(eye);
        var hit = ProjectileUtil.getEntityHitResult(p, eye, wall.getLocation(), p.getBoundingBox().expandTowards(look.scale(AIM)).inflate(1),
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && e != p.getVehicle() && !Familiars.allied(p, e), reach);
        return hit == null ? -1 : hit.getEntity().getId();
    }

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null || NEAR.isEmpty()) return;
        int x = 5, y = g.guiHeight() - SIZE - 5, n = 0;
        for (Familiar f : NEAR) {
            Mob mob = f.beast();
            if (n >= MAX || !mob.isAlive()) continue;
            medal(g, f, x + n * (SIZE + 4), y, SIZE);
            n++;
        }
        if (NEAR.size() > MAX) g.drawString(mc.font, "+" + (NEAR.size() - MAX), x + n * (SIZE + 4), y + 6, 0xFFE8DCC0, true);
    }

    /** Медальон зверя: гнездо, портрет, дуга здоровья и сектор отката. */
    static void medal(GuiGraphics g, Familiar f, int x, int y, int size) {
        Mob mob = f.beast();
        float cx = x + size / 2f, cy = y + size / 2f, hp = Mth.clamp(mob.getHealth() / mob.getMaxHealth(), 0f, 1f);
        UiShapes.image(g, "hud_socket", x, y, size, size, 0xFFFFFFFF);
        UiShapes.image(g, "familiar_" + f.familiarKind().id, cx - size * 0.36f, cy - size * 0.36f, size * 0.72f, size * 0.72f, 0xFFFFFFFF);
        float wait = Mth.clamp(f.bond().cooldown() / (float) Math.max(1, Familiars.cooldown(f)), 0f, 1f);
        if (wait > 0f) UiShapes.arc(g, cx, cy, 0f, size * 0.39f, 1f - wait, 1f, 0xB0100C18);
        UiShapes.arc(g, cx, cy, size * 0.47f, size * 0.55f, 0f, 1f, 0x90100C18);
        UiShapes.arc(g, cx, cy, size * 0.47f, size * 0.55f, 0f, hp, hp < 0.3f ? 0xFFF05A6A : 0xFF000000 | f.familiarKind().color);
    }
}
