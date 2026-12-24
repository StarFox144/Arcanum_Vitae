package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.boss.ArenaBoss;
import arcanum.boss.ChoirSinger;
import arcanum.boss.SlimeDaughter;
import arcanum.core.Reg;
import arcanum.underside.LabyrinthHeartBlock.Phase;
import arcanum.underside.logic.LabyrinthLayout.Boss;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Сердце лабиринта: игрок в выживании в 6 блоках будит босса арены (19.3, п. 4.82) — одну из дочерей Матери Слизи
 * (Едкую, Тинную или Плодовитую — по началу лабиринта) или Безмолвный Хор, какой выпал лабиринту. Пали все части босса — лабиринт пройден: сундук с наградой у Сердца, отметка времени
 * прохождения (через час лабиринт закроется), запись журнала всем рядом. 30 сек без игроков — босс уходит, Сердце
 * снова спит.
 */
public class LabyrinthHeartBlockEntity extends BlockEntity {
    public static final ResourceKey<LootTable> REWARD = ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl("chests/labyrinth_heart"));
    public static final net.minecraft.resources.ResourceLocation RESEARCH = ArcanumMod.rl("underside/labyrinths");
    public static final double WAKE_RADIUS = 6;
    public static final double ARENA_RADIUS = 24;
    public static final int IDLE_RESET = 600;

    private long start;
    private Boss boss = Boss.DAUGHTER;
    private int idle;

    public LabyrinthHeartBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.LABYRINTH_HEART_BE.get(), pos, state);
    }

    public void setStart(long start) {
        this.start = start;
        setChanged();
    }

    public long start() {
        return start;
    }

    public void setBoss(Boss boss) {
        this.boss = boss;
        setChanged();
    }

    public Boss boss() {
        return boss;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LabyrinthHeartBlockEntity be) {
        if (!(level instanceof ServerLevel server) || level.getGameTime() % 20 != Math.floorMod(pos.asLong(), 20)) return;
        Phase phase = state.getValue(LabyrinthHeartBlock.PHASE);
        if (phase == Phase.DORMANT) {
            Player near = level.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, WAKE_RADIUS,
                    e -> e instanceof Player p && !p.isSpectator() && !p.getAbilities().invulnerable);
            if (near == null) return;
            be.wake(server);
            for (LivingEntity e : be.bosses(server)) { // п. 4.118: появляется на глазах
                if (e instanceof SlimeDaughter d) d.arise();
                if (e instanceof ChoirSinger s) s.arise();
            }
        } else if (phase == Phase.AWAKE) {
            be.tickFight(server);
        }
    }

    private List<Player> playersNear(ServerLevel level, double radius) {
        List<Player> out = new ArrayList<>();
        for (Player p : level.players()) {
            if (!p.isSpectator() && p.distanceToSqr(worldPosition.getCenter()) < radius * radius) out.add(p);
        }
        return out;
    }

    /** Какая дочь Матери у этого лабиринта (по его началу). */
    public SlimeDaughter.Kind daughter() {
        return SlimeDaughter.Kind.values()[arcanum.boss.logic.BossMath.daughterVariant(start)];
    }

    /** Какой голос Хора у этого лабиринта (по его началу, п. 4.85). */
    public ChoirSinger.Voice voice() {
        return ChoirSinger.Voice.values()[arcanum.boss.logic.BossMath.voiceVariant(start)];
    }

    /** Разбудить босса арены: дочь Матери — в 3 блоках к северу от Сердца, голос Хора — над ним. */
    public void wake(ServerLevel level) {
        if (boss == Boss.CHOIR) {
            ChoirSinger.summonSolo(level, worldPosition, worldPosition, voice());
        } else {
            SlimeDaughter d = Reg.SLIME_DAUGHTER.get().create(level);
            if (d != null) {
                d.setKind(daughter());
                d.setArena(worldPosition, worldPosition, arcanum.boss.logic.BossMath.ARENA_LEASH);
                d.moveTo(worldPosition.getX() + 0.5, worldPosition.getY(), worldPosition.getZ() - 2.5, level.random.nextFloat() * 360f, 0f);
                d.scaleHealth(level);
                level.addFreshEntity(d);
            }
        }
        idle = 0;
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(LabyrinthHeartBlock.PHASE, Phase.AWAKE));
        setChanged();
        level.playSound(null, worldPosition, SoundEvents.WARDEN_EMERGE, SoundSource.HOSTILE, 0.8f, 1.2f);
        String key = boss == Boss.CHOIR ? "message.arcanum.heart_wakes_choir" : "message.arcanum.heart_wakes_daughter";
        var research = boss == Boss.CHOIR ? ChoirSinger.VOICES : SlimeDaughter.RESEARCH;
        for (Player p : playersNear(level, ARENA_RADIUS)) {
            p.displayClientMessage(Component.translatable(key), true);
            // Запись о боссе — сразу при встрече: её можно прочесть посреди боя.
            if (p instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, research);
        }
    }

    /** Части босса этой арены (живые). */
    public List<LivingEntity> bosses(ServerLevel level) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(worldPosition).inflate(ARENA_RADIUS),
                e -> e.isAlive() && e instanceof ArenaBoss b && worldPosition.equals(b.heart()));
    }

    public int bossesAlive(ServerLevel level) {
        return bosses(level).size();
    }

    /** Босс сражён, но сцена гибели ещё идёт (п. 4.120): сундук вырос бы прямо в нём, а «пройдено» прозвучало бы раньше последней ноты. */
    private boolean fading(ServerLevel level) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(worldPosition).inflate(ARENA_RADIUS),
                e -> !e.isRemoved() && e.isDeadOrDying() && e instanceof ArenaBoss b && worldPosition.equals(b.heart())).isEmpty();
    }

    private void tickFight(ServerLevel level) {
        if (playersNear(level, ARENA_RADIUS).isEmpty()) {
            idle += 20;
            if (idle >= IDLE_RESET) reset(level);
            return;
        }
        idle = 0;
        if (bossesAlive(level) == 0 && !fading(level)) pass(level);
    }

    /** Все ушли — босс исчезает, Сердце засыпает до следующего гостя. */
    public void reset(ServerLevel level) {
        for (Entity e : bosses(level)) e.discard();
        idle = 0;
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(LabyrinthHeartBlock.PHASE, Phase.DORMANT));
        setChanged();
    }

    /** Победа: награда, отметка прохождения (час до закрытия), запись журнала. */
    public void pass(ServerLevel level) {
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(LabyrinthHeartBlock.PHASE, Phase.PASSED));
        setChanged();
        BlockPos chest = worldPosition.north(2);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        RandomizableContainer.setBlockEntityLootTable(level, level.random, chest, REWARD);
        LabyrinthData.get(level.getServer()).pass(start, System.currentTimeMillis());
        level.playSound(null, worldPosition, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.8f, 1f);
        for (Player p : playersNear(level, ARENA_RADIUS * 2)) {
            p.displayClientMessage(Component.translatable("message.arcanum.labyrinth_passed"), false);
            arcanum.core.Milestones.award(p, "labyrinth");
            if (p instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, RESEARCH);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("Start", start);
        tag.putInt("Idle", idle);
        tag.putString("Boss", boss.name().toLowerCase());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        start = tag.getLong("Start");
        idle = tag.getInt("Idle");
        boss = "choir".equals(tag.getString("Boss")) ? Boss.CHOIR : Boss.DAUGHTER; // и старое «mother» — теперь дочь
    }
}
