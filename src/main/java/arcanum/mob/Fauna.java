package arcanum.mob;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import javax.annotation.Nullable;

/**
 * Существа мира (п. 4.75) — общие правила вне классов мобов: Хранители рощи злятся на того, кто рубит деревья рядом,
 * а скаты появляются в Изнанке возле игроков (у Изнанки нет естественного спавна: острова и лабиринты).
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Fauna {
    private Fauna() {}

    /** Раз в столько тиков — попытка ската у каждого игрока в Изнанке. */
    public static final int RAY_INTERVAL = 200;
    public static final float RAY_CHANCE = 0.5f;
    /** Не больше стольких скатов в 64 блоках от игрока. */
    public static final int RAY_CAP = 3;

    /** Разбитый рядом кристалл злит Призмовых медуз в стольких блоках (п. 4.101). */
    public static final double CRYSTAL_ALARM = 16;

    @SubscribeEvent
    static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var player = event.getPlayer();
        if (event.getState().is(BlockTags.LOGS)) {
            for (GroveKeeper k : level.getEntitiesOfClass(GroveKeeper.class, new AABB(event.getPos()).inflate(GroveKeeper.ALARM_RANGE))) {
                k.anger(player);
            }
        }
        if (isCrystal(event.getState())) {
            for (PrismJelly j : level.getEntitiesOfClass(PrismJelly.class, new AABB(event.getPos()).inflate(CRYSTAL_ALARM))) j.anger(player);
        }
    }

    /** Аметист (блок, почкующийся, друзы) и Шардит. */
    public static boolean isCrystal(net.minecraft.world.level.block.state.BlockState state) {
        return state.getBlock() instanceof net.minecraft.world.level.block.AmethystBlock || state.getBlock() instanceof arcanum.world.SharditeBlock;
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Underside.is(level) || level.getGameTime() % RAY_INTERVAL != 0) return;
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || level.random.nextFloat() >= RAY_CHANCE) continue;
            if (level.getEntitiesOfClass(VoidRay.class, p.getBoundingBox().inflate(64)).size() >= RAY_CAP) continue;
            spawnRayNear(level, p.position(), level.random);
        }
    }

    /**
     * Скат в 24–40 блоках от точки, на 4–14 выше, в воздухе и над открытой пустотой (над точкой нет блоков —
     * значит, не внутри лабиринта и не под островом). Возвращает его или null.
     */
    @Nullable
    public static VoidRay spawnRayNear(ServerLevel level, Vec3 at, RandomSource rnd) {
        for (int attempt = 0; attempt < 6; attempt++) {
            double a = rnd.nextDouble() * Math.PI * 2, r = 24 + rnd.nextDouble() * 16;
            double x = at.x + Math.cos(a) * r, z = at.z + Math.sin(a) * r;
            double y = Math.min(level.getMaxBuildHeight() - 8, at.y + 4 + rnd.nextInt(11));
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            if (top > y) continue;
            VoidRay ray = Reg.VOID_RAY.get().create(level);
            if (ray == null) return null;
            ray.moveTo(x, y, z, rnd.nextFloat() * 360f, 0f);
            if (!level.noCollision(ray)) continue;
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(ray, level, level.getCurrentDifficultyAt(ray.blockPosition()), MobSpawnType.EVENT, null);
            level.addFreshEntity(ray);
            return ray;
        }
        return null;
    }
}
