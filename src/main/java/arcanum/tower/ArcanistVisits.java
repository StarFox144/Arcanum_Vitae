package arcanum.tower;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.mob.WanderingArcanist;
import arcanum.research.PlayerKnowledge;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Когда арканист приходит (п. 4.123): раз в день бросается жребий — 40 % и на 25 % больше после каждого дня без гостя
 * (с проснувшейся башней рядом — сразу 75 %). К тому, кто уже открыл в журнале хоть одну запись; гость один на мир.
 * Подчиняется правилу игры doTraderSpawning.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class ArcanistVisits extends SavedData {
    static final int CHECK = 1200, DAY = 24000, CHANCE = 40, STEP = 25, AT_TOWER = 75, TOWER_RANGE = 96;
    private static final String NAME = "arcanum_arcanist";

    private int delay = DAY, chance = CHANCE;
    @Nullable private UUID guest;

    static ArcanistVisits of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(ArcanistVisits::new, ArcanistVisits::load), NAME);
    }

    private static ArcanistVisits load(CompoundTag tag, HolderLookup.Provider regs) {
        ArcanistVisits v = new ArcanistVisits();
        v.delay = tag.getInt("delay");
        v.chance = tag.getInt("chance");
        v.guest = tag.hasUUID("guest") ? tag.getUUID("guest") : null;
        return v;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider regs) {
        tag.putInt("delay", delay);
        tag.putInt("chance", chance);
        if (guest != null) tag.putUUID("guest", guest);
        return tag;
    }

    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD || level.getGameTime() % CHECK != 0) return;
        if (!level.getGameRules().getBoolean(GameRules.RULE_DO_TRADER_SPAWNING)) return;
        ArcanistVisits v = of(level);
        v.setDirty();
        if ((v.delay -= CHECK) > 0) return;
        v.delay = DAY;
        if (v.guest != null && level.getEntity(v.guest) instanceof WanderingArcanist) return; // прежний ещё гостит
        List<ServerPlayer> mages = level.players().stream().filter(p -> !p.isSpectator() && !PlayerKnowledge.of(p).doneEntries.isEmpty()).toList();
        if (mages.isEmpty()) return;
        ServerPlayer host = mages.get(level.random.nextInt(mages.size()));
        BlockPos tower = TowerHeartBlockEntity.near(level, host.blockPosition(), TOWER_RANGE);
        if (level.random.nextInt(100) >= (tower != null ? Math.max(AT_TOWER, v.chance) : v.chance)) {
            v.chance = Math.min(100, v.chance + STEP);
            return;
        }
        WanderingArcanist a = visit(level, host, tower);
        if (a == null) return;
        v.guest = a.getUUID();
        v.chance = CHANCE;
    }

    /** Поставить гостя у игрока или у его башни; null — подходящего места не нашлось. */
    @Nullable
    public static WanderingArcanist visit(ServerLevel level, ServerPlayer host, @Nullable BlockPos tower) {
        BlockPos around = tower != null ? tower : host.blockPosition();
        double lo = tower != null ? 10 : 16, hi = tower != null ? 16 : 40;
        for (int i = 0; i < 24; i++) {
            double a = level.random.nextDouble() * Mth.TWO_PI, r = lo + level.random.nextDouble() * (hi - lo);
            BlockPos at = around.offset((int) (Math.cos(a) * r), 0, (int) (Math.sin(a) * r));
            if (!level.hasChunkAt(at)) continue;
            BlockPos p = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            if (Math.abs(p.getY() - host.getY()) > 40 || !level.getFluidState(p.below()).isEmpty()
                    || !level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)
                    || !level.noCollision(Reg.WANDERING_ARCANIST.get().getSpawnAABB(p.getX() + 0.5, p.getY(), p.getZ() + 0.5))) continue;
            WanderingArcanist who = Reg.WANDERING_ARCANIST.get().spawn(level, p, MobSpawnType.EVENT);
            if (who == null) continue;
            who.restrictTo(tower != null ? p : host.blockPosition(), 16);
            BossAnims.play(who, "arrive");
            host.displayClientMessage(Component.translatable(tower != null ? "message.arcanum.arcanist.at_tower" : "message.arcanum.arcanist.came")
                    .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), false);
            return who;
        }
        return null;
    }
}
