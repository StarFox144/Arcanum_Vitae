package arcanum.mob;

import arcanum.aura.logic.CorruptionMath;
import arcanum.aura.logic.CorruptionMath.Stage;
import arcanum.core.Config;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Откуда берутся порченые мобы (13.2, 13.4). Вызывается тикером ауры для чанков со Скверной и из сбоев ритуала
 * и событий Помутнения. Спавн уважает правило {@code doMobSpawning}, мирную сложность и конфиг {@code corruption.mobs}.
 */
public final class CorruptedMobs {
    private CorruptedMobs() {}

    /** «Порча»+: в среднем раз в минуту одно животное чанка становится порченым зверем. */
    public static final double BEAST_SECONDS = 60;
    /** «Загрязнение»+ ночью: раз в 2 минуты — маленькая ползучая слизь (13.2: «шанс появления порченых мобов ночью»). */
    public static final double NIGHT_SLIME_SECONDS = 120;
    /** «Порча»+ ночью: раз в 2 минуты — Шепчущий (13.4: «ночью при r &gt; 0.6»). */
    public static final double WHISPERER_SECONDS = 120;
    /** «Прорыв»: раз в 90 секунд — слизь размера 2 (вместо «Пустоши Скверны»). */
    public static final double BREACH_SLIME_SECONDS = 90;
    /** Не больше стольких мобов одного вида в 48 блоках. */
    public static final int LOCAL_CAP = 3;

    /** Из тикера ауры: последствия стадии чанка для мобов. */
    public static void tickChunk(ServerLevel level, LevelChunk chunk, Stage stage, double cycles) {
        if (!Config.CORRUPTION_MOBS.get()) return;
        RandomSource rnd = level.random;
        if (stage.atLeast(Stage.ROT) && rnd.nextDouble() < CorruptionMath.chancePer(cycles, BEAST_SECONDS)) corruptAnimal(level, chunk, rnd);
        if (!canSpawn(level)) return;
        boolean night = level.isNight();
        if (night && stage.atLeast(Stage.POLLUTED) && rnd.nextDouble() < CorruptionMath.chancePer(cycles, NIGHT_SLIME_SECONDS)) {
            spawnInChunk(level, chunk, Reg.CREEPING_SLIME.get(), 1, rnd);
        }
        if (night && stage.atLeast(Stage.ROT) && rnd.nextDouble() < CorruptionMath.chancePer(cycles, WHISPERER_SECONDS)) {
            spawnInChunk(level, chunk, Reg.WHISPERER.get(), 0, rnd);
        }
        if (stage == Stage.BREACH && rnd.nextDouble() < CorruptionMath.chancePer(cycles, BREACH_SLIME_SECONDS)) {
            spawnInChunk(level, chunk, Reg.CREEPING_SLIME.get(), 2, rnd);
        }
    }

    public static boolean canSpawn(ServerLevel level) {
        return Config.CORRUPTION_MOBS.get() && level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
    }

    /** Животное чанка (не ручное, без имени и поводка, не детёныш) становится порченым зверем; возвращает его или null. */
    @Nullable
    public static CorruptedBeast corruptAnimal(ServerLevel level, LevelChunk chunk, RandomSource rnd) {
        var cp = chunk.getPos();
        AABB box = new AABB(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(), cp.getMaxBlockX() + 1, level.getMaxBuildHeight(), cp.getMaxBlockZ() + 1);
        List<Animal> animals = level.getEntitiesOfClass(Animal.class, box, a -> a.isAlive() && !a.isBaby() && !a.hasCustomName()
                && !a.isLeashed() && !(a instanceof TamableAnimal t && t.isTame()) && !a.isPersistenceRequired());
        if (animals.isEmpty()) return null;
        return convert(level, animals.get(rnd.nextInt(animals.size())));
    }

    @Nullable
    public static CorruptedBeast convert(ServerLevel level, Animal animal) {
        CorruptedBeast beast = Reg.CORRUPTED_BEAST.get().create(level);
        if (beast == null) return null;
        beast.moveTo(animal.getX(), animal.getY(), animal.getZ(), animal.getYRot(), animal.getXRot());
        var health = animal.getAttribute(Attributes.MAX_HEALTH);
        beast.setHealthFrom(health == null ? 10f : (float) health.getValue());
        level.addFreshEntity(beast);
        level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), animal.getX(), animal.getY() + 0.8, animal.getZ(), 20, 0.4, 0.4, 0.4, 0.05);
        animal.discard();
        return beast;
    }

    /** Моб на поверхности случайного столбца чанка, если рядом нет игрока ближе 12 блоков и не набран предел. */
    @Nullable
    public static Mob spawnInChunk(ServerLevel level, LevelChunk chunk, EntityType<? extends Mob> type, int slimeSize, RandomSource rnd) {
        var cp = chunk.getPos();
        int x = cp.getMinBlockX() + rnd.nextInt(16), z = cp.getMinBlockZ() + rnd.nextInt(16);
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        Vec3 at = new Vec3(x + 0.5, y, z + 0.5);
        if (level.getNearestPlayer(at.x, at.y, at.z, 12, false) != null) return null;
        if (level.getEntities(type, new AABB(BlockPos.containing(at)).inflate(48), e -> true).size() >= LOCAL_CAP) return null;
        return spawn(level, type, at, slimeSize);
    }

    @Nullable
    public static Mob spawn(ServerLevel level, EntityType<? extends Mob> type, Vec3 at, int slimeSize) {
        Mob mob = type.create(level);
        if (mob == null) return null;
        mob.moveTo(at.x, at.y, at.z, level.random.nextFloat() * 360f, 0f);
        if (!level.noCollision(mob)) return null;
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(BlockPos.containing(at)), MobSpawnType.EVENT, null);
        if (mob instanceof CreepingSlime slime && slimeSize > 0) slime.setSize(slimeSize, true);
        level.addFreshEntity(mob);
        return mob;
    }

    /** Сбой ритуала «Призыв» (11.4): порченый зверь или ползучая слизь размера 2 у алтаря. */
    @Nullable
    public static Mob summon(ServerLevel level, Vec3 at, RandomSource rnd) {
        if (!Config.CORRUPTION_MOBS.get() || level.getDifficulty() == Difficulty.PEACEFUL) return null;
        for (int attempt = 0; attempt < 8; attempt++) {
            Vec3 p = at.add(rnd.nextInt(5) - 2, 0, rnd.nextInt(5) - 2);
            Mob m = rnd.nextBoolean() ? spawn(level, Reg.CORRUPTED_BEAST.get(), p, 0) : spawn(level, Reg.CREEPING_SLIME.get(), p, 2);
            if (m != null) return m;
        }
        return null;
    }

    /** Событие Помутнения «Явление» (14.2): настоящий Шепчущий в 6–10 блоках от игрока; уважает doMobSpawning (14.4). */
    @Nullable
    public static Whisperer apparition(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!canSpawn(level)) return null;
        RandomSource rnd = player.getRandom();
        for (int attempt = 0; attempt < 10; attempt++) {
            double a = rnd.nextDouble() * Math.PI * 2, r = 6 + rnd.nextDouble() * 4;
            int x = (int) Math.floor(player.getX() + Math.cos(a) * r), z = (int) Math.floor(player.getZ() + Math.sin(a) * r);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (Math.abs(y - player.getY()) > 8) y = (int) Math.floor(player.getY());
            if (spawn(level, Reg.WHISPERER.get(), new Vec3(x + 0.5, y, z + 0.5), 0) instanceof Whisperer w) return w;
        }
        return null;
    }
}
