package arcanum.event;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.core.Fx;
import arcanum.core.Milestones;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.event.logic.EventMath;
import arcanum.mob.CorruptedMobs;
import arcanum.research.PlayerKnowledge;
import arcanum.research.Scanning;
import arcanum.tower.TowerHeartBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Багровая ночь (п. 4.142). К проснувшейся башне, у которой есть защитники, идут четыре волны порченых: они бьют игроков и
 * высасывают сердце. Устояло — защитники получают добычу, иссякло — сердце засыпает, и будить его придётся эфиром заново
 * (осколки остаются). Тех, кто далеко от башни, ночь встречает порчеными поодиночке.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class CrimsonNight {
    /** Метка в данных моба: он пришёл с этой ночью и с рассветом рассыплется. */
    public static final String TAG = "arcanum_crimson";
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl("gameplay/crimson_night"));
    public static final int COLOR = 0xE0364C, THEORY = 6;
    /** Шанс багровой слезы. */
    private static final float TEAR = 0.2f;
    /** Кто считается защитником и на каком расстоянии от сердца порченые его достают (по горизонтали). */
    private static final int DEFENDERS = 56;
    public static final double DRAIN = 9;
    /** Одиночные порченые вокруг игрока вдали от башни: как часто и сколько разом. */
    private static final int STRAY_EVERY = 320, STRAY_CAP = 5;

    private final Map<BlockPos, Siege> sieges = new LinkedHashMap<>();

    void begin() {
        sieges.clear();
    }

    @Nullable
    public Siege siege(BlockPos heart) {
        return sieges.get(heart);
    }

    void tick(ServerLevel level, WorldEvents w, long age) {
        if (age % 40 == 0 && age < EventMath.Kind.CRIMSON.length / 2)
            for (ServerPlayer p : level.players()) {
                BlockPos heart = p.isSpectator() ? null : TowerHeartBlockEntity.near(level, p.blockPosition(), DEFENDERS);
                if (heart != null && !sieges.containsKey(heart)) start(level, heart);
            }
        for (Siege s : sieges.values()) if (!s.over) s.tick(level);
        if (age % 20 == 0) {
            w.setDirty();
            for (ServerPlayer p : List.copyOf(level.players()))
                if (!p.isSpectator() && level.random.nextInt(STRAY_EVERY / 20) == 0 && TowerHeartBlockEntity.near(level, p.blockPosition(), DEFENDERS + 16) == null) stray(level, p);
        }
    }

    /** Начать осаду сердца; публичный — для игровых тестов. */
    public Siege start(ServerLevel level, BlockPos heart) {
        Siege s = new Siege(heart.immutable());
        sieges.put(s.heart, s);
        for (ServerPlayer p : s.defenders(level)) p.displayClientMessage(Component.translatable("message.arcanum.event.crimson_night.siege").withStyle(ChatFormatting.RED), false);
        return s;
    }

    /** Рассвет: кто дотянул до последней волны, тот выстоял; порченые этой ночи рассыпаются. */
    void end(ServerLevel level, boolean natural) {
        for (Siege s : sieges.values()) {
            if (!s.over && natural && s.wave == EventMath.WAVES - 1) s.win(level);
            s.close();
        }
        sieges.clear();
        List<Entity> gone = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e instanceof Mob && e.getPersistentData().getBoolean(TAG)) gone.add(e);
        for (Entity e : gone) {
            Fx.send(level, Fx.Kind.BURST, e.position().add(0, e.getBbHeight() / 2, 0), COLOR, 0.8f);
            e.discard();
        }
    }

    private static void stray(ServerLevel level, ServerPlayer p) {
        if (!CorruptedMobs.canSpawn(level) || level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(48), m -> m.getPersistentData().getBoolean(TAG)).size() >= STRAY_CAP) return;
        int kind = level.random.nextInt(4);
        Mob m = place(level, p.blockPosition(), kind < 2 ? Reg.CORRUPTED_BEAST.get() : kind == 2 ? Reg.WHISPERER.get() : Reg.CREEPING_SLIME.get(), 1);
        if (m != null) m.setTarget(p);
    }

    /** Застрявший проваливается в землю и вылезает в кольце у башни; публичный — для игровых тестов. */
    public static void dig(ServerLevel level, Mob mob, BlockPos heart) {
        BlockPos foot = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, heart.offset(10, 0, 0));
        BlockPos around = new BlockPos(heart.getX(), foot.getY(), heart.getZ());
        RandomSource r = level.random;
        for (int i = 0; i < 24; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = DRAIN + 2 + r.nextDouble() * 5;
            BlockPos at = around.offset((int) (Math.cos(a) * d), 0, (int) (Math.sin(a) * d));
            if (!level.hasChunkAt(at)) continue;
            BlockPos p = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            if (Math.abs(p.getY() - around.getY()) > 6 || !level.getFluidState(p.below()).isEmpty()) continue;
            Vec3 to = Vec3.atBottomCenterOf(p);
            if (!level.noCollision(mob, mob.getDimensions(mob.getPose()).makeBoundingBox(to))) continue;
            Fx.send(level, Fx.Kind.FIREBURST, mob.position().add(0, 0.6, 0), COLOR, 0.7f);
            mob.teleportTo(to.x, to.y, to.z);
            mob.getNavigation().stop();
            Fx.send(level, Fx.Kind.FIREBURST, to.add(0, 0.6, 0), COLOR, 0.7f);
            return;
        }
    }

    /** Порченый на земле в кольце вокруг точки; null — места не нашлось. */
    @Nullable
    private static Mob place(ServerLevel level, BlockPos around, EntityType<? extends Mob> type, int slime) {
        RandomSource r = level.random;
        for (int i = 0; i < 24; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = EventMath.RING_MIN + r.nextDouble() * (EventMath.RING_MAX - EventMath.RING_MIN);
            BlockPos at = around.offset((int) (Math.cos(a) * d), 0, (int) (Math.sin(a) * d));
            if (!level.hasChunkAt(at)) continue;
            BlockPos p = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            if (Math.abs(p.getY() - around.getY()) > 44 || !level.getFluidState(p.below()).isEmpty()) continue;
            Mob m = CorruptedMobs.spawn(level, type, Vec3.atBottomCenterOf(p), slime);
            if (m == null) continue;
            m.getPersistentData().putBoolean(TAG, true);
            m.setPersistenceRequired();
            Fx.send(level, Fx.Kind.FIREBURST, m.position().add(0, 0.6, 0), COLOR, 0.7f);
            return m;
        }
        return null;
    }

    /** Багровая слеза — с порченых этой ночи, которых добил игрок. */
    @SubscribeEvent
    static void onDrops(LivingDropsEvent event) {
        LivingEntity e = event.getEntity();
        if (!event.isRecentlyHit() || !e.getPersistentData().getBoolean(TAG) || e.getRandom().nextFloat() >= TEAR) return;
        event.getDrops().add(new ItemEntity(e.level(), e.getX(), e.getY() + 0.4, e.getZ(), new ItemStack(Reg.CRIMSON_TEAR.get())));
    }

    /** Порченый этой ночи проспал рассвет в выгруженном чанке — рассыпается при загрузке. */
    @SubscribeEvent
    static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getLevel() instanceof ServerLevel level && event.getEntity().getPersistentData().getBoolean(TAG)
                && WorldEvents.now(level) != EventMath.Kind.CRIMSON) event.setCanceled(true);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Siege s : sieges.values()) list.add(s.save());
        tag.put("sieges", list);
        return tag;
    }

    void load(CompoundTag tag) {
        sieges.clear();
        for (Tag t : tag.getList("sieges", Tag.TAG_COMPOUND)) {
            Siege s = Siege.load((CompoundTag) t);
            sieges.put(s.heart, s);
        }
    }

    // ---------- Осада ----------

    public static final class Siege {
        final BlockPos heart;
        private int wave = -1, timer = EventMath.PAUSE;
        private float resolve = EventMath.RESOLVE;
        private boolean over;
        /** Сколько тактов подряд кого-то из волны не видно и сколько его ждать. */
        private int lost;
        private static final int LOST = 100;
        private final Set<UUID> mobs = new LinkedHashSet<>();
        private final ServerBossEvent bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);

        Siege(BlockPos heart) {
            this.heart = heart;
        }

        public int wave() {
            return wave;
        }

        public float resolve() {
            return resolve;
        }

        public boolean over() {
            return over;
        }

        /** Сколько порченых нынешней волны ещё живы. */
        public int left() {
            return mobs.size();
        }

        public List<ServerPlayer> defenders(ServerLevel level) {
            double max = DEFENDERS * DEFENDERS;
            return level.players().stream().filter(p -> !p.isSpectator() && p.isAlive() && p.blockPosition().distSqr(heart) <= max).toList();
        }

        void tick(ServerLevel level) {
            if (!level.isLoaded(heart)) return;
            if (!(level.getBlockEntity(heart) instanceof TowerHeartBlockEntity be) || !be.awake()) { // сердце сняли
                over = true;
                close();
                return;
            }
            List<ServerPlayer> near = defenders(level);
            if (level.getGameTime() % 10 == 0) show(near);
            if (near.isEmpty()) return; // без защитников осада ждёт
            sweep(level);
            if (wave >= 0 && !mobs.isEmpty() && (timer < EventMath.WAVE_LIMIT || wave == EventMath.WAVES - 1)) {
                timer++;
                if (mobs.size() <= 2 && level.getGameTime() % 40 == 0) // последних видно сквозь стены
                    for (UUID id : mobs) if (level.getEntity(id) instanceof Mob m) m.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, false, false));
                return;
            }
            if (wave >= 0 && timer > EventMath.PAUSE) { // волна отбита — передышка
                timer = EventMath.PAUSE;
                resolve = Math.min(EventMath.RESOLVE, resolve + EventMath.MEND);
                if (wave == EventMath.WAVES - 1) {
                    win(level);
                    return;
                }
                level.playSound(null, heart, Reg.sfx("event.crimson_night.wave_done"), SoundSource.HOSTILE, 3f, 1f);
            }
            if (--timer <= 0) spawn(level, near.size());
        }

        /** Убитые — долой. Кого просто не видно (мир ещё грузится, чанк уснул), тех ждём: волна из-за этого не отбита. */
        private void sweep(ServerLevel level) {
            boolean missing = false;
            for (Iterator<UUID> it = mobs.iterator(); it.hasNext(); ) {
                Entity e = level.getEntity(it.next());
                if (e != null ? !e.isAlive() : lost >= LOST) it.remove();
                else missing |= e == null;
            }
            lost = missing ? lost + 1 : 0;
        }

        private void spawn(ServerLevel level, int players) {
            wave++;
            timer = EventMath.PAUSE + 1;
            EventMath.Wave w = EventMath.wave(wave, players);
            BlockPos foot = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, heart.offset(20, 0, 0));
            add(level, foot, Reg.CORRUPTED_BEAST.get(), w.beasts(), 0);
            add(level, foot, Reg.CREEPING_SLIME.get(), w.slimes(), 2);
            add(level, foot, Reg.WHISPERER.get(), w.whisperers(), 0);
            add(level, foot, Reg.ASH_REVENANT.get(), w.revenants(), 0);
            level.playSound(null, heart, Reg.sfx("event.crimson_night.wave"), SoundSource.HOSTILE, 4f, 0.9f + 0.05f * wave);
            for (ServerPlayer p : defenders(level)) p.displayClientMessage(Component.translatable("message.arcanum.event.crimson_night.wave", wave + 1, EventMath.WAVES).withStyle(ChatFormatting.RED), true);
        }

        private void add(ServerLevel level, BlockPos foot, EntityType<? extends Mob> type, int n, int slime) {
            BlockPos around = new BlockPos(heart.getX(), foot.getY(), heart.getZ());
            for (int i = 0; i < n; i++) {
                Mob m = place(level, around, type, slime);
                if (m == null) continue;
                m.getPersistentData().put("arcanum_siege", NbtUtils.writeBlockPos(heart));
                SiegeGoal.give(m);
                mobs.add(m.getUUID());
            }
        }

        /** Укус моба: сердце теряет стойкость, а иссякнув — засыпает. */
        public void drain(ServerLevel level, Mob by) {
            if (over) return;
            resolve -= EventMath.bite(by.getMaxHealth());
            Vec3 at = Vec3.atCenterOf(heart), to = by.getEyePosition();
            Fx.send(level, Fx.Kind.DRAIN, at, to.subtract(at), COLOR, 0.8f);
            level.playSound(null, heart, Reg.sfx("event.crimson_night.drain"), SoundSource.HOSTILE, 2f, 0.8f + 0.4f * resolve / EventMath.RESOLVE);
            if (resolve > 0) return;
            over = true;
            if (level.getBlockEntity(heart) instanceof TowerHeartBlockEntity be) be.overcome();
            Fx.send(level, Fx.Kind.BOSS_DEATH, at, COLOR, 1f);
            level.playSound(null, heart, Reg.sfx("event.crimson_night.lost"), SoundSource.HOSTILE, 4f, 1f);
            for (ServerPlayer p : defenders(level)) p.displayClientMessage(Component.translatable("message.arcanum.event.crimson_night.lost").withStyle(ChatFormatting.RED), false);
            close();
        }

        void win(ServerLevel level) {
            over = true;
            close();
            Vec3 at = Vec3.atCenterOf(heart);
            Fx.send(level, Fx.Kind.RITUAL, at, 0xFFD98A, 1.6f);
            level.playSound(null, heart, Reg.sfx("event.crimson_night.won"), SoundSource.HOSTILE, 4f, 1f);
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) ChunkAura.addCorruption(level, heart.offset(x * 16, 0, z * 16), -40f);
            for (ServerPlayer p : defenders(level)) {
                p.displayClientMessage(Component.translatable("message.arcanum.event.crimson_night.won", THEORY).withStyle(ChatFormatting.GOLD), false);
                PlayerKnowledge.of(p).addPoints(Scanning.BASICS, PlayerKnowledge.THEORY, THEORY);
                Net.syncKnowledge(p);
                LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, p.position()).withParameter(LootContextParams.THIS_ENTITY, p).create(LootContextParamSets.GIFT);
                level.getServer().reloadableRegistries().getLootTable(LOOT).getRandomItems(params).forEach(p.getInventory()::placeItemBackInInventory);
                Milestones.award(p, "crimson_dawn");
            }
        }

        private void show(List<ServerPlayer> near) {
            for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!near.contains(p)) bar.removePlayer(p);
            near.forEach(bar::addPlayer);
            bar.setProgress(Mth.clamp(resolve / EventMath.RESOLVE, 0, 1));
            bar.setName(wave < 0 || mobs.isEmpty() ? Component.translatable("bossbar.arcanum.siege.pause", wave + 2, EventMath.WAVES)
                    : Component.translatable("bossbar.arcanum.siege", wave + 1, EventMath.WAVES, mobs.size()));
        }

        void close() {
            bar.removeAllPlayers();
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.put("heart", NbtUtils.writeBlockPos(heart));
            tag.putInt("wave", wave);
            tag.putInt("timer", timer);
            tag.putFloat("resolve", resolve);
            tag.putBoolean("over", over);
            ListTag list = new ListTag();
            for (UUID id : mobs) list.add(NbtUtils.createUUID(id));
            tag.put("mobs", list);
            return tag;
        }

        static Siege load(CompoundTag tag) {
            Siege s = new Siege(NbtUtils.readBlockPos(tag, "heart").orElse(BlockPos.ZERO));
            s.wave = tag.getInt("wave");
            s.timer = tag.getInt("timer");
            s.resolve = tag.getFloat("resolve");
            s.over = tag.getBoolean("over");
            for (Tag t : tag.getList("mobs", Tag.TAG_INT_ARRAY)) s.mobs.add(NbtUtils.loadUUID(t));
            return s;
        }
    }
}
