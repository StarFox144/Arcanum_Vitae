package arcanum.abyss;

import arcanum.ArcanumMod;
import arcanum.abyss.logic.AbyssLayout.Room;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.abyss.logic.AbyssMath.Curse;
import arcanum.boss.ChoirSinger;
import arcanum.boss.HiveQueen;
import arcanum.boss.MadMage;
import arcanum.boss.SlimeDaughter;
import arcanum.boss.ThresholdGuardian;
import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.fate.Reweaving;
import arcanum.gear.BossTrophies;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Один спуск в Бездну (п. 4.145): кто бы ни вошёл в тот же колодец, попадёт сюда же. Этажи строятся на двух площадках по
 * очереди: пока игроки на одной, на другой растёт следующий. Дары общие на всех. Последний ушёл или погиб — спуск окончен.
 */
public final class Descent {
    /** Между площадками: соседнюю не видно и не слышно. */
    public static final int PAD_STEP = 256;
    public static final int VIOLET = 0x9A6BFF, GOLD = 0xF8D860;
    private static final int CLOSE_DELAY = 24, SUMMON = 24, PULL = 200, GLOW = 3600;
    /** Сколько ждём вышедших из игры внутри Бездны. */
    private static final int ASLEEP = 6000;

    final ServerLevel level;
    final int slot;
    final BlockPos base;
    public final GlobalPos well;
    public final long seed;
    private final int[] boons = new int[Boon.values().length];

    Stage now;
    /** Следующий этаж: строится или готов. */
    @Nullable
    Stage next;
    /** Прежний этаж, пока с него тянет отставших. */
    @Nullable
    private Stage last;
    private int pull, age, empty;
    private boolean visited;
    boolean over;
    final Set<UUID> asleep = new HashSet<>();
    private final Map<Integer, Fight> fights = new HashMap<>();
    @Nullable
    private ServerBossEvent bar;

    Descent(ServerLevel level, int slot, BlockPos base, GlobalPos well, long seed, int floor) {
        this.level = level;
        this.slot = slot;
        this.base = base;
        this.well = well;
        this.seed = seed;
        now = new Stage(level, base, seed, floor);
        now.plan();
        var gifts = AbyssMath.offer(seed ^ 0x61F7L, floor);
        for (int i = 0; i < AbyssMath.headStart(floor); i++) boons[gifts.get(i % gifts.size()).ordinal()]++;
    }

    // ---------- сохранение ----------

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("Slot", slot);
        GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, well).result().ifPresent(w -> t.put("Well", w));
        t.putLong("Seed", seed);
        t.putInt("Floor", now.floor);
        t.putInt("Pad", pad());
        t.putInt("Broken", now.broken);
        t.putInt("Visited", now.visited);
        t.putBoolean("Gifted", now.gifted);
        t.putBoolean("Open", now.open);
        t.putBoolean("Mastered", now.mastered);
        t.putIntArray("Boons", boons.clone());
        return t;
    }

    @Nullable
    static Descent load(ServerLevel level, CompoundTag t) {
        var well = GlobalPos.CODEC.parse(NbtOps.INSTANCE, t.get("Well")).result();
        if (well.isEmpty()) return null;
        int slot = t.getInt("Slot");
        Descent d = new Descent(level, slot, Abyss.base(slot), well.get(), t.getLong("Seed"), Math.max(1, t.getInt("Floor")));
        d.now = new Stage(level, d.base.offset(0, 0, t.getInt("Pad") * PAD_STEP), d.seed, Math.max(1, t.getInt("Floor")));
        d.now.broken = t.getInt("Broken");
        d.now.visited = t.getInt("Visited");
        d.now.gifted = t.getBoolean("Gifted");
        d.now.mastered = t.getBoolean("Mastered");
        d.now.open = t.getBoolean("Open");
        int[] saved = t.getIntArray("Boons");
        System.arraycopy(saved, 0, d.boons, 0, Math.min(saved.length, d.boons.length));
        d.visited = true;
        d.waiting = true;
        if (d.now.open || d.cleared()) d.dig();
        return d;
    }

    /** Мир только что загружен: ждём хозяев столько же, сколько вышедших из игры. */
    private boolean waiting;

    // ---------- вопросы ----------

    private int pad() {
        return now.origin.equals(base) ? 0 : 1;
    }

    public Stage stage() {
        return now;
    }

    public int floor() {
        return now.floor;
    }

    public int boon(Boon b) {
        return boons[b.ordinal()];
    }

    public boolean has(Curse c) {
        return now.has(c);
    }

    public boolean ready() {
        return now.ready();
    }

    public boolean holds(Entity e) {
        return e.level() == level && e.getX() >= base.getX() - 8 && e.getX() < base.getX() + Stage.SPAN * 16 + 8
                && e.getZ() >= base.getZ() - 8 && e.getZ() < base.getZ() + PAD_STEP + Stage.SPAN * 16 + 8;
    }

    /** Этаж, на котором (или под которым) это место. */
    @Nullable
    Stage stageAt(Vec3 at) {
        for (Stage s : new Stage[]{now, next, last}) if (s != null && s.bounds().inflate(8).contains(at)) return s;
        return null;
    }

    /** Живые игроки внутри. */
    public List<ServerPlayer> players() {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) if (p.isAlive() && !p.isSpectator() && holds(p)) out.add(p);
        return out;
    }

    /** Все печати сломаны или хозяин повержен. */
    private boolean cleared() {
        return AbyssMath.master(now.floor) ? now.mastered : Integer.bitCount(now.broken) >= now.layout.all(Room.SEAL).size();
    }

    public boolean fighting() {
        return !fights.isEmpty();
    }

    // ---------- время ----------

    void tick() {
        age++;
        List<ServerPlayer> in = players();
        if (in.isEmpty()) {
            rest();
            if (over) return;
        } else {
            visited = true;
            waiting = false;
            empty = 0;
            in.forEach(p -> asleep.remove(p.getUUID()));
        }
        if (!now.ready()) {
            now.work();
            return;
        }
        if (next != null && !next.ready() && next.work()) opened();
        if (in.isEmpty()) return;
        for (ServerPlayer p : in) {
            if (p.level() != level || !p.isAlive()) continue;
            step(p);
        }
        for (Iterator<Map.Entry<Integer, Fight>> it = fights.entrySet().iterator(); it.hasNext(); ) if (it.next().getValue().tick(in)) it.remove();
        if (last != null && --pull <= 0) {
            for (ServerPlayer p : in) if (last.bounds().contains(p.position())) drop(p);
            forgetLast();
        }
        if (age % 10 == 0) in.forEach(this::buff);
        if (now.has(Curse.STORM) && age % 110 == 0) in.forEach(this::bolt);
        if (boon(Boon.SPRING) > 0 && age % 100 == 0) in.forEach(p -> p.heal(boon(Boon.SPRING)));
        if (age % 10 == 1) bar(in);
    }

    /** Внутри никого: вышедших из игры ждём, погибших и ушедших — нет. */
    private void rest() {
        empty++;
        if (!fights.isEmpty()) {
            fights.values().forEach(Fight::cancel);
            fights.clear();
        }
        int limit = waiting || !asleep.isEmpty() ? ASLEEP : visited ? 20 : 400;
        if (empty > limit) close();
    }

    void close() {
        over = true;
        fights.values().forEach(Fight::cancel);
        fights.clear();
        if (bar != null) bar.removeAllPlayers();
        now.sweep();
        if (last != null) last.sweep();
        Abyss.dirty(level);
    }

    /** Шаг игрока: где он и что там начинается. */
    private void step(ServerPlayer p) {
        Vec3 at = p.position();
        if (now.bounds().contains(at)) {
            if (at.y < now.origin.getY() - 2.5 && now.open && next != null && next.ready() && now.cellAt(at) == now.layout.exit()) {
                descend(p);
                return;
            }
            int i = now.cellAt(at);
            if (i < 0) {
                drop(p); // щель между комнатами и всё, чего быть не должно
                return;
            }
            enter(p, i);
        } else if (last == null || !last.bounds().contains(at)) drop(p);
    }

    private void enter(ServerPlayer p, int i) {
        if (p.isCreative() && !Abyss.testing(level)) return;
        Room room = now.layout.room(i);
        AABB inside = now.room(i).deflate(0.6, 0, 0.6);
        if (!inside.contains(p.position())) return;
        if (room == Room.ARENA) {
            if (!now.mastered) fights.computeIfAbsent(-1, k -> new Fight(i));
            return;
        }
        if (room == Room.SEAL) {
            if ((now.broken & 1 << i) == 0) fights.computeIfAbsent(i, Fight::new);
            return;
        }
        if ((now.visited & 1 << i) != 0) return;
        now.visited |= 1 << i;
        Abyss.dirty(level);
        int pack = switch (room) {
            case HALL -> 1 + Math.min(3, now.floor / 5);
            case TRAP -> now.floor < 3 ? 0 : 1 + Math.min(2, now.floor / 8);
            case TREASURE -> now.floor < 4 ? 0 : 1;
            default -> 0;
        };
        if (pack > 0) ambush(i, pack, room == Room.TREASURE, p);
    }

    /** Стая в проходной комнате: двери не закрываются. */
    private void ambush(int i, int count, boolean elite, ServerPlayer p) {
        Stage s = now;
        for (int k = 0; k < count; k++) {
            Vec3 at = s.spot(i, List.of(p), 5, elite);
            rise(at, elite);
            BossTrophies.later(level, SUMMON, () -> {
                if (over || now != s) return;
                AbyssFoes.spawn(level, elite ? AbyssFoes.elite(s.theme) : kind(s), at, s.floor, elite, s.has(Curse.FURY), p.isAlive() ? p : null);
            });
        }
    }

    private net.minecraft.world.entity.EntityType<? extends Mob> kind(Stage s) {
        var kinds = AbyssFoes.kinds(s.theme);
        return kinds.get(level.random.nextInt(kinds.size()));
    }

    /** Место, откуда вылезет враг: видно заранее. */
    private void rise(Vec3 at, boolean elite) {
        AbyssFx.send(level, AbyssFx.RISE, at, new Vec3(SUMMON, 0, 0), elite ? 1.4f : 0.9f);
        level.playSound(null, at.x, at.y, at.z, Reg.sfx("abyss.rise"), SoundSource.HOSTILE, 0.7f, 0.9f + level.random.nextFloat() * 0.2f);
    }

    // ---------- бой ----------

    /** Бой у печати или с хозяином: проёмы закрываются, волны идут одна за другой. */
    private final class Fight {
        final int cell;
        final boolean master;
        final Stage stage = now;
        final Set<UUID> foes = new HashSet<>();
        final List<Vec3> spots = new ArrayList<>();
        int wave = -1, wait = CLOSE_DELAY, time;
        boolean shut, summoned;
        @Nullable
        LivingEntity boss;

        Fight(int cell) {
            this.cell = cell;
            master = stage.layout.room(cell) == Room.ARENA;
            level.playSound(null, center().x, center().y, center().z, Reg.sfx("abyss.seal_wake"), SoundSource.HOSTILE, 1.3f, 1f);
            if (!master) AbyssSealBlock.set(level, stage.seal(cell), AbyssSealBlock.Mood.ACTIVE);
        }

        private Vec3 center() {
            return stage.room(cell).getCenter();
        }

        /** true — бой окончен. */
        boolean tick(List<ServerPlayer> all) {
            List<ServerPlayer> here = all.stream().filter(p -> p.isAlive() && stage.room(cell).inflate(0.4).contains(p.position())).toList();
            if (here.isEmpty()) {
                cancel();
                return true;
            }
            if (!shut && time >= CLOSE_DELAY) shut = gates(true);
            time++;
            if (--wait > 0) return false;
            if (!summoned) {
                if (wave < 0) {
                    wave = 0;
                    mark(here);
                } else summon(here);
                return false;
            }
            if (master) return fallen();
            if (time % 10 != 0) return false;
            List<Mob> alive = alive();
            for (Mob m : alive) {
                if (!stage.room(cell).inflate(1).contains(m.position())) {
                    Vec3 v = stage.spot(cell, here, 3, false); // выпал сквозь стену — вернуть
                    m.teleportTo(v.x, v.y, v.z);
                }
                if (m.getTarget() == null || !m.getTarget().isAlive()) m.setTarget(here.get(level.random.nextInt(here.size())));
                if (time > GLOW) m.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, false, false));
            }
            if (!alive.isEmpty()) return false;
            if (++wave < AbyssMath.waves(stage.floor)) {
                summoned = false;
                mark(here);
                return false;
            }
            sealBroken(cell, here);
            gates(false);
            return true;
        }

        private List<Mob> alive() {
            return level.getEntitiesOfClass(Mob.class, stage.room(cell).inflate(6), m -> m.isAlive()
                    && (foes.contains(m.getUUID()) || m instanceof Enemy && stage.room(cell).contains(m.position())));
        }

        private void mark(List<ServerPlayer> here) {
            wait = SUMMON;
            if (master) return;
            spots.clear();
            int n = AbyssMath.crowd(stage.floor, here.size(), stage.has(Curse.CROWD));
            for (int k = 0; k < n; k++) {
                boolean elite = k == 0 && AbyssMath.elite(stage.floor, wave);
                Vec3 v = stage.spot(cell, here, 4, elite);
                spots.add(v);
                rise(v, elite);
            }
        }

        private void summon(List<ServerPlayer> here) {
            summoned = true;
            if (master) {
                boss = master(here);
                return;
            }
            foes.clear();
            for (int k = 0; k < spots.size(); k++) {
                boolean elite = k == 0 && AbyssMath.elite(stage.floor, wave);
                Mob m = AbyssFoes.spawn(level, elite ? AbyssFoes.elite(stage.theme) : kind(stage), spots.get(k), stage.floor, elite, stage.has(Curse.FURY),
                        here.get(level.random.nextInt(here.size())));
                if (m != null) foes.add(m.getUUID());
            }
        }

        /** Хозяин пал, и сцена его гибели кончилась. */
        private boolean fallen() {
            if (boss == null) return true;
            if (!boss.isRemoved()) return false;
            if (boss.getHealth() > 0) { // исчез, не проиграв
                cancel();
                return true;
            }
            gates(false);
            masterBeaten();
            return true;
        }

        void cancel() {
            gates(false);
            if (boss != null && !boss.isRemoved()) boss.discard();
            for (Entity e : level.getEntities((Entity) null, stage.room(cell), e -> e instanceof Enemy || foes.contains(e.getUUID()))) e.discard();
            if (!master) AbyssSealBlock.set(level, stage.seal(cell), AbyssSealBlock.Mood.SLEEPING);
        }

        /** Проёмы: закрыть, как только в них никого, или открыть. */
        private boolean gates(boolean close) {
            List<BlockPos> cells = stage.gates(cell);
            if (close) {
                for (BlockPos p : cells) if (!level.getEntitiesOfClass(net.minecraft.world.entity.player.Player.class, new AABB(p)).isEmpty()) return false;
            }
            BlockPos corner = stage.cell(0);
            boolean any = false;
            for (BlockPos p : cells) {
                BlockState s = level.getBlockState(p);
                if (close && s.isAir()) level.setBlock(p, Reg.ABYSS_VEIL.get().at(p.subtract(corner)), 3);
                else if (!close && s.is(Reg.ABYSS_VEIL.get())) level.removeBlock(p, false);
                else continue;
                any = true;
                if (p.getY() == stage.origin.getY() + 2) AbyssFx.send(level, close ? AbyssFx.GATE_SHUT : AbyssFx.GATE_OPEN, Vec3.atCenterOf(p), Vec3.ZERO, 1);
            }
            if (any) level.playSound(null, center().x, center().y, center().z, Reg.sfx(close ? "abyss.gate_shut" : "abyss.gate_open"), SoundSource.BLOCKS, 1.4f, 1f);
            return true;
        }
    }

    /** Выпустить хозяина этажа. */
    private LivingEntity master(List<ServerPlayer> here) {
        BlockPos home = now.heart();
        Vec3 mid = Vec3.atBottomCenterOf(home);
        LivingEntity boss = switch (AbyssMath.masterOf(now.floor)) {
            case DAUGHTER -> {
                SlimeDaughter d = Reg.SLIME_DAUGHTER.get().create(level);
                d.setKind(SlimeDaughter.Kind.values()[now.master() % 3]);
                d.setArena(home, null, BossMath.ARENA_LEASH);
                d.moveTo(mid.x, mid.y, mid.z - 2, 0, 0);
                d.scaleHealth(level);
                level.addFreshEntity(d);
                d.arise();
                yield d;
            }
            case VOICE -> {
                ChoirSinger s = ChoirSinger.summonSolo(level, home, null, ChoirSinger.Voice.values()[now.master() % 3]);
                s.arise();
                yield s;
            }
            case GUARDIAN -> {
                ThresholdGuardian g = Reg.THRESHOLD_GUARDIAN.get().create(level);
                g.setHome(home, null);
                g.moveTo(mid.x, mid.y, mid.z, 90, 0);
                g.scaleHealth(level);
                level.addFreshEntity(g);
                g.arise();
                yield g;
            }
            case QUEEN -> {
                HiveQueen q = Reg.HIVE_QUEEN.get().create(level);
                q.setArena(home, null);
                q.moveTo(mid.x, mid.y + 3, mid.z, 90, 0);
                q.scaleHealth(level);
                level.addFreshEntity(q);
                q.arise();
                yield q;
            }
            case MAGE -> {
                MadMage m = Reg.MAD_MAGE.get().create(level);
                m.setArena(home, null);
                m.moveTo(mid.x, mid.y + MadMage.REST, mid.z, 90, 0);
                m.scaleHealth(level);
                level.addFreshEntity(m);
                m.arise();
                yield m;
            }
        };
        boss.addTag(AbyssFoes.TAG);
        AbyssFoes.toughen(boss, 1 + 0.03 * (now.floor - AbyssMath.STEP), 1 + 0.02 * (now.floor - AbyssMath.STEP));
        if (AbyssMath.grand(now.floor)) Reweaving.weave(level, boss, AbyssMath.coil(now.floor), AbyssMath.mix(seed, now.floor), false);
        return boss;
    }

    private void masterBeaten() {
        now.mastered = true;
        BlockPos home = now.heart();
        now.chest(home, "master", AbyssMath.mix(seed ^ 0xC4E5L, now.floor));
        level.setBlock(home.offset(0, 0, 3), Reg.ABYSS_THREAD.get().defaultBlockState(), 3);
        int shards = AbyssMath.shards(now.floor, boon(Boon.GREED)) + (AbyssMath.grand(now.floor) ? 8 : 4);
        for (ServerPlayer p : players()) {
            AbyssRecord.master(p, now.floor);
            give(p, new ItemStack(Reg.ABYSS_SHARD.get(), shards));
            p.displayClientMessage(Component.translatable("message.arcanum.abyss.mastered", now.floor + 1).withStyle(ChatFormatting.GOLD), false);
            Milestones.award(p, "abyss_master");
            if (AbyssMath.grand(now.floor)) Milestones.award(p, "abyss_grand");
            if (now.floor == AbyssMath.GRAND) relic(p);
        }
        dig();
    }

    /** Глаз Бездны — за первого великого хозяина; второй раз — если потерял. */
    private void relic(ServerPlayer p) {
        if (p.getInventory().contains(new ItemStack(Reg.ABYSS_EYE.get())) || arcanum.accessory.Accessories.wears(p, Reg.ABYSS_EYE.get())) return;
        give(p, new ItemStack(Reg.ABYSS_EYE.get()));
    }

    private static void give(ServerPlayer p, ItemStack s) {
        if (!p.getInventory().add(s)) p.drop(s, false);
    }

    private void sealBroken(int i, List<ServerPlayer> here) {
        now.broken |= 1 << i;
        BlockPos p = now.seal(i);
        AbyssSealBlock.set(level, p, AbyssSealBlock.Mood.BROKEN);
        AbyssFx.send(level, AbyssFx.SEAL_BREAK, Vec3.atLowerCornerOf(p).add(1, 0.9, 1), Vec3.ZERO, 1); // кристалл стоит посреди возвышения 2×2
        level.playSound(null, p, Reg.sfx("abyss.seal_break"), SoundSource.BLOCKS, 1.5f, 1f);
        ExperienceOrb.award(level, Vec3.atCenterOf(p).add(0, 0.6, 0), 12 + now.floor * 2);
        int shards = AbyssMath.shards(now.floor, boon(Boon.GREED));
        List<ServerPlayer> all = players();
        for (ServerPlayer q : all) give(q, new ItemStack(Reg.ABYSS_SHARD.get(), shards));
        int left = now.layout.all(Room.SEAL).size() - Integer.bitCount(now.broken);
        for (ServerPlayer q : all) q.displayClientMessage(left > 0 ? Component.translatable("message.arcanum.abyss.seal", left) : Component.translatable("message.arcanum.abyss.last_seal"), true);
        for (ServerPlayer q : here) Milestones.award(q, "abyss_seal");
        Abyss.dirty(level);
        if (left <= 0) dig();
    }

    /** Начать следующий этаж; люк откроется, когда он достроен. */
    private void dig() {
        next = new Stage(level, base.offset(0, 0, (1 - pad()) * PAD_STEP), seed, now.floor + 1);
        next.plan();
        Abyss.dirty(level);
    }

    private void opened() {
        boolean was = now.open;
        now.hatch();
        Vec3 at = Vec3.atBottomCenterOf(now.cell(now.layout.exit())).add(7.5, 0.5, 7.5);
        AbyssFx.send(level, AbyssFx.HATCH, at, Vec3.ZERO, 2);
        level.playSound(null, at.x, at.y, at.z, Reg.sfx("abyss.hatch"), SoundSource.BLOCKS, 3f, 1f);
        if (!was) players().forEach(p -> p.displayClientMessage(Component.translatable("message.arcanum.abyss.hatch").withStyle(ChatFormatting.LIGHT_PURPLE), true));
        Abyss.dirty(level);
    }

    /** Кто прыгнул первым, меняет этаж; остальных тянет следом через десять секунд. */
    private void descend(ServerPlayer p) {
        fights.values().forEach(Fight::cancel);
        fights.clear();
        last = now;
        now = next;
        next = null;
        pull = PULL;
        for (ServerPlayer q : players()) if (q != p) q.displayClientMessage(Component.translatable("message.arcanum.abyss.pull", p.getDisplayName()), true);
        Abyss.dirty(level);
        drop(p);
        if (players().stream().noneMatch(q -> last.bounds().contains(q.position()))) forgetLast();
    }

    /** Прежний этаж пуст: жильцы исчезают, пока его чанки ещё загружены. */
    private void forgetLast() {
        last.sweep();
        last = null;
    }

    /** Игрок падает на нынешний этаж. */
    void drop(ServerPlayer p) {
        Vec3 v = now.landing();
        p.stopRiding();
        p.fallDistance = 0;
        p.teleportTo(level, v.x, v.y, v.z, p.getYRot(), 20);
        p.setDeltaMovement(0, -0.1, 0);
        p.hurtMarked = true;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 45, 0, false, false));
        welcome(p);
    }

    void welcome(ServerPlayer p) {
        visited = true;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 45, 0, false, false));
        AbyssFx.send(level, AbyssFx.FALL, now.landing(), new Vec3(0, -6, 0), 1);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), Reg.sfx("abyss.fall"), SoundSource.PLAYERS, 1f, 1f);
        p.connection.send(new ClientboundSetTitlesAnimationPacket(8, 50, 16));
        p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle(now)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.translatable("abyss.arcanum.floor", now.floor).withStyle(ChatFormatting.LIGHT_PURPLE)));
        if (AbyssRecord.reach(p, now.floor)) {
            if (now.floor == 1) Milestones.award(p, "abyss_first");
            if (now.floor >= 25) Milestones.award(p, "abyss_deep");
        }
    }

    private static Component subtitle(Stage s) {
        MutableComponent c = Component.translatable("abyss.arcanum.theme." + s.theme.id).withStyle(ChatFormatting.GRAY);
        if (!s.curses.isEmpty()) c.append(Component.literal(" · ")).append(curses(s).withStyle(ChatFormatting.RED));
        return c;
    }

    private static MutableComponent curses(Stage s) {
        MutableComponent c = Component.empty();
        for (int i = 0; i < s.curses.size(); i++) {
            if (i > 0) c.append(", ");
            c.append(Component.translatable("abyss.arcanum.curse." + s.curses.get(i).id));
        }
        return c;
    }

    // ---------- дары, проклятия, полоса ----------

    /** Выбрать дар на алтаре. */
    boolean take(ServerPlayer p, Boon b) {
        if (now.gifted) return false;
        boons[b.ordinal()]++;
        now.spend();
        Abyss.dirty(level);
        for (ServerPlayer q : players()) {
            buff(q);
            q.displayClientMessage(Component.translatable("message.arcanum.abyss.boon", Component.translatable("abyss.arcanum.boon." + b.id).withStyle(ChatFormatting.GOLD),
                    Component.translatable("abyss.arcanum.boon." + b.id + ".info")), false);
            AbyssFx.send(level, AbyssFx.BOON, q.position(), new Vec3(q.getId(), b.ordinal(), 0), 1);
        }
        level.playSound(null, p.blockPosition(), Reg.sfx("abyss.boon"), SoundSource.PLAYERS, 1.2f, 1f);
        Milestones.award(p, "abyss_boon");
        return true;
    }

    private static final ResourceLocation VIGOR = ArcanumMod.rl("abyss_vigor"), HASTE = ArcanumMod.rl("abyss_haste");

    void buff(ServerPlayer p) {
        modify(p, Attributes.MAX_HEALTH, VIGOR, 4 * boon(Boon.VIGOR), AttributeModifier.Operation.ADD_VALUE);
        modify(p, Attributes.MOVEMENT_SPEED, HASTE, 0.07 * boon(Boon.HASTE), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        modify(p, Attributes.ATTACK_SPEED, HASTE, 0.07 * boon(Boon.HASTE), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
    }

    static void strip(ServerPlayer p) {
        modify(p, Attributes.MAX_HEALTH, VIGOR, 0, AttributeModifier.Operation.ADD_VALUE);
        modify(p, Attributes.MOVEMENT_SPEED, HASTE, 0, AttributeModifier.Operation.ADD_VALUE);
        modify(p, Attributes.ATTACK_SPEED, HASTE, 0, AttributeModifier.Operation.ADD_VALUE);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    private static void modify(ServerPlayer p, Holder<Attribute> a, ResourceLocation id, double v, AttributeModifier.Operation op) {
        var i = p.getAttribute(a);
        if (i == null) return;
        var was = i.getModifier(id);
        if (v == 0) {
            if (was != null) i.removeModifier(id);
        } else if (was == null || was.amount() != v) i.addOrUpdateTransientModifier(new AttributeModifier(id, v, op));
    }

    /** Гроза: метка под ногами, через секунду с небольшим — молния со свода. */
    private void bolt(ServerPlayer p) {
        int i = now.cellAt(p.position());
        if (i < 0 || i == now.layout.entrance() || now.layout.room(i) == Room.EXIT && now.open) return;
        Vec3 at = new Vec3(p.getX(), now.origin.getY() + 1, p.getZ());
        if (Math.abs(p.getY() - at.y) > 3) return;
        Stage s = now;
        AbyssFx.send(level, AbyssFx.STORM, at, new Vec3(26, 0, 0), 1.7f);
        BossTrophies.later(level, 26, () -> {
            if (over || now != s) return;
            Fx.send(level, Fx.Kind.ARC, at.add(0, AbyssRooms.TOP - 2, 0), new Vec3(0, 2 - AbyssRooms.TOP, 0), 0xC8B4FF, 1.6f);
            level.playSound(null, at.x, at.y, at.z, Reg.sfx("abyss.bolt"), SoundSource.HOSTILE, 1f, 0.95f + level.random.nextFloat() * 0.1f);
            for (ServerPlayer q : players()) if (Math.hypot(q.getX() - at.x, q.getZ() - at.z) < 1.8 && Math.abs(q.getY() - at.y) < 3) q.hurt(level.damageSources().magic(), 4);
        });
    }

    private void bar(List<ServerPlayer> in) {
        if (bar == null) bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
        int seals = now.layout.all(Room.SEAL).size(), done = Integer.bitCount(now.broken);
        MutableComponent name = Component.translatable("abyss.arcanum.floor", now.floor);
        if (AbyssMath.master(now.floor)) name.append(" · ").append(Component.translatable(now.mastered ? "abyss.arcanum.bar.open" : "abyss.arcanum.bar.master"));
        else name.append(" · ").append(now.open ? Component.translatable("abyss.arcanum.bar.open") : Component.translatable("abyss.arcanum.bar.seals", done, seals));
        if (!now.curses.isEmpty()) name.append(" · ").append(curses(now).withStyle(ChatFormatting.RED));
        bar.setName(name);
        bar.setProgress(AbyssMath.master(now.floor) ? now.mastered ? 1 : 0 : done / (float) Math.max(1, seals));
        bar.setCreateWorldFog(now.has(Curse.DARK));
        Set<ServerPlayer> keep = in.stream().collect(Collectors.toSet());
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!keep.contains(p)) bar.removePlayer(p);
        in.forEach(bar::addPlayer);
    }

    void forget(ServerPlayer p) {
        if (bar != null) bar.removePlayer(p);
    }

    /** Только для сцен и тестов: мгновенно достроить, сломать все печати. */
    public void rush() {
        long worst = 0, all = System.nanoTime();
        while (!now.ready()) {
            long t = System.nanoTime();
            now.work();
            worst = Math.max(worst, System.nanoTime() - t);
        }
        arcanum.ArcanumMod.LOG.info("Abyss: floor {} built in {} ms, slowest step {} ms", now.floor, (System.nanoTime() - all) / 1_000_000, worst / 1_000_000);
    }

    public void breakSeals() {
        for (int i : now.layout.all(Room.SEAL)) if ((now.broken & 1 << i) == 0) sealBroken(i, players());
    }

}
