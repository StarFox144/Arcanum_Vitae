package arcanum.warp;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.warp.logic.WarpMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * Провал (14.2, W ≥ 50): короткий «сон» — игрок на 30 сек оказывается в кармане Изнанки и возвращается точно туда,
 * откуда исчез. Помутнение не ломает мир (14.3): во сне урона нет, упавший с островка возвращается на него, а вход
 * после выхода из игры или смерти тоже возвращает домой.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Lapse {
    private Lapse() {}

    public static final ResourceLocation RESEARCH = ArcanumMod.rl("forbidden/lapse");
    /** Карманы сна — далеко от всего: x = 3 000 000 + 48·k, z = 3 000 000, y = 150. */
    public static final int POCKET_X = 3_000_000, POCKET_Z = 3_000_000, POCKET_Y = 150, POCKET_SPACING = 48, POCKETS = 64;

    /** Где был игрок и когда проснётся (игровое время уровня сна). */
    public record Dream(GlobalPos back, float yaw, float pitch, long until) {
        public static final Codec<Dream> CODEC = RecordCodecBuilder.create(i -> i.group(
                GlobalPos.CODEC.fieldOf("back").forGetter(Dream::back),
                Codec.FLOAT.fieldOf("yaw").forGetter(Dream::yaw),
                Codec.FLOAT.fieldOf("pitch").forGetter(Dream::pitch),
                Codec.LONG.fieldOf("until").forGetter(Dream::until)).apply(i, Dream::new));
    }

    /** Карман этого игрока: у каждого свой (по UUID), чтобы сны не встречались. */
    public static BlockPos pocket(ServerPlayer player) {
        int k = Math.floorMod(player.getUUID().hashCode(), POCKETS);
        return new BlockPos(POCKET_X + k * POCKET_SPACING, POCKET_Y, POCKET_Z);
    }

    public static boolean dreaming(ServerPlayer player) {
        return player.hasData(Reg.WARP_DREAM.get());
    }

    /** Начать сон в уровне sleep (обычно — Изнанка). false — нельзя: уже спит, верхом, в кровати или мёртв. */
    public static boolean begin(ServerPlayer player, @Nullable ServerLevel sleep) {
        if (sleep == null || dreaming(player) || player.isPassenger() || player.isSleeping() || player.isDeadOrDying()) return false;
        BlockPos at = pocket(player);
        build(sleep, at);
        player.setData(Reg.WARP_DREAM.get(), new Dream(GlobalPos.of(player.level().dimension(), player.blockPosition()),
                player.getYRot(), player.getXRot(), sleep.getGameTime() + WarpMath.LAPSE_TICKS));
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 8 * 20, 0, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 3 * 20, 0, false, false));
        player.teleportTo(sleep, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, Set.of(), player.getYRot(), 0f);
        player.displayClientMessage(Component.translatable("warp.arcanum.event.lapse").withStyle(ChatFormatting.DARK_PURPLE), false);
        arcanum.research.ResearchLogic.grant(player, RESEARCH);
        arcanum.core.Milestones.award(player, "lapse");
        sleep.playSound(null, at, SoundEvents.AMBIENT_SOUL_SAND_VALLEY_MOOD.value(), SoundSource.AMBIENT, 1f, 0.6f);
        return true;
    }

    /** Проснуться: туда, откуда исчез (уровень, место и поворот головы). */
    public static boolean wake(ServerPlayer player) {
        if (!dreaming(player)) return false;
        Dream d = player.getData(Reg.WARP_DREAM.get());
        player.removeData(Reg.WARP_DREAM.get());
        ServerLevel back = player.server.getLevel(d.back().dimension());
        if (back == null) back = player.server.overworld();
        BlockPos p = d.back().pos();
        player.teleportTo(back, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, Set.of(), d.yaw(), d.pitch());
        player.fallDistance = 0;
        player.displayClientMessage(Component.translatable("warp.arcanum.event.lapse_wake").withStyle(ChatFormatting.DARK_PURPLE), true);
        return true;
    }

    /** Островок сна: камень Изнанки и мох, бледные фонари; вокруг — пустота и туман. Готовый не трогает. */
    public static void build(ServerLevel level, BlockPos c) {
        if (level.getBlockState(c).is(Reg.UNDERSIDE_MOSS.get())) return;
        BlockState stone = Reg.UNDERSIDE_STONE.get().defaultBlockState(), moss = Reg.UNDERSIDE_MOSS.get().defaultBlockState();
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > 4.3) continue;
            level.setBlockAndUpdate(c.offset(dx, 0, dz), moss);
            for (int dy = 1; dy <= 2 && d < 4.3 - dy * 1.2; dy++) level.setBlockAndUpdate(c.offset(dx, -dy, dz), stone);
            for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(c.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(c.offset(3, 1, 0), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
        level.setBlockAndUpdate(c.offset(-3, 1, 1), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false));
        level.setBlockAndUpdate(c.offset(0, 1, -3), Reg.STEADFAST_RUNE.get().defaultBlockState());
    }

    // ---------- События ----------

    /** Раз в секунду: время вышло — проснуться; упал с островка — обратно на него. */
    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 10 != 0 || !dreaming(player)) return;
        tick(player);
    }

    public static void tick(ServerPlayer player) {
        Dream d = player.getData(Reg.WARP_DREAM.get());
        if (player.serverLevel().getGameTime() >= d.until() || player.serverLevel().getGameTime() < d.until() - WarpMath.LAPSE_TICKS - 20) {
            wake(player);
            return;
        }
        BlockPos at = pocket(player);
        if (player.getY() < at.getY() - 6) {
            player.teleportTo(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5);
            player.fallDistance = 0;
        }
    }

    /** Во сне не ранят. */
    @SubscribeEvent
    static void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && dreaming(player)) event.setCanceled(true);
    }

    /** Вышел из игры во сне — при входе проснётся дома. */
    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && dreaming(player)) wake(player);
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && dreaming(player)) player.removeData(Reg.WARP_DREAM.get());
    }
}
