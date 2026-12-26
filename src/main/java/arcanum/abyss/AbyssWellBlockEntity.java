package arcanum.abyss;

import arcanum.abyss.logic.AbyssMath;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Колодец Бездны: ждёт, пока на нём постоят, строит первый этаж и роняет туда всех, кто стоит. */
public class AbyssWellBlockEntity extends BlockEntity {
    /** Сколько стоять до падения. */
    public static final int CHARGE = 40;

    private int start = 1, charge;
    /** Только что вернулись: пока не сойдут, колодец их не тронет. */
    private final Set<UUID> sated = new HashSet<>();

    public AbyssWellBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ABYSS_WELL_BE.get(), pos, state);
    }

    public int start() {
        return start;
    }

    public int charge() {
        return charge;
    }

    void sate(ServerPlayer p) {
        sated.add(p.getUUID());
    }

    private GlobalPos here(Level level) {
        return GlobalPos.of(level.dimension(), worldPosition);
    }

    /** Следующий этаж начала из открытых этому игроку. */
    void turn(ServerPlayer p) {
        Descent d = Abyss.from(here(p.level()));
        if (d != null) {
            p.displayClientMessage(Component.translatable("message.arcanum.abyss.well_busy", d.floor()), true);
            return;
        }
        int mastered = AbyssRecord.of(p).mastered(), was = start;
        start = AbyssMath.nextStart(start, mastered);
        setChanged();
        p.level().playSound(null, worldPosition, Reg.sfx("abyss.turn"), SoundSource.BLOCKS, 0.8f, 1f);
        p.displayClientMessage(start == was && mastered < AbyssMath.STEP ? Component.translatable("message.arcanum.abyss.well_first", AbyssRecord.of(p).best())
                : Component.translatable("message.arcanum.abyss.well_start", start), true);
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, AbyssWellBlockEntity be) {
        if (level instanceof ServerLevel server) be.tick(server);
    }

    private void tick(ServerLevel level) {
        List<ServerPlayer> on = level.getEntitiesOfClass(ServerPlayer.class, new AABB(worldPosition).inflate(-0.1, 0, -0.1).setMaxY(worldPosition.getY() + 1.4),
                p -> p.isAlive() && !p.isSpectator() && p.getY() >= worldPosition.getY() + 0.5);
        if (!sated.isEmpty()) sated.removeIf(id -> on.stream().noneMatch(p -> p.getUUID().equals(id)));
        List<ServerPlayer> ready = on.stream().filter(p -> !sated.contains(p.getUUID())).toList();
        if (ready.isEmpty() || Abyss.is(level)) {
            charge = 0;
            return;
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            if (level.getGameTime() % 40 == 0) ready.forEach(p -> p.displayClientMessage(Component.translatable("message.arcanum.abyss.peaceful"), true));
            return;
        }
        Descent d = Abyss.from(here(level));
        if (charge++ == 0) {
            if (d == null) {
                if (ready.stream().noneMatch(p -> AbyssRecord.of(p).unlocked(start))) start = 1;
                d = Abyss.open(level.getServer(), here(level), start, level.random.nextLong());
                if (d == null) {
                    charge = 0;
                    return;
                }
            }
            Vec3 top = Vec3.atBottomCenterOf(worldPosition).add(0, AbyssWellBlock.HEIGHT / 16.0, 0);
            AbyssFx.send(level, AbyssFx.PULL, top, new Vec3(CHARGE, 0, 0), 1);
            level.playSound(null, worldPosition, Reg.sfx("abyss.pull"), SoundSource.BLOCKS, 1.4f, 1f);
        }
        if (charge < CHARGE || d == null || !d.ready()) return;
        charge = 0;
        for (ServerPlayer p : ready) Abyss.enter(p, d);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Start", start);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        start = Math.max(1, tag.getInt("Start"));
    }
}
