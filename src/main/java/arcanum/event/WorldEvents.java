package arcanum.event;

import arcanum.ArcanumMod;
import arcanum.core.Config;
import arcanum.core.Milestones;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.event.logic.EventMath;
import arcanum.event.logic.EventMath.Kind;
import arcanum.mob.CorruptedMobs;
import arcanum.research.PlayerKnowledge;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * События мира (п. 4.142): эфирная буря, звездопад и багровая ночь. На рассвете бросается жребий ({@link EventMath#chance}) —
 * если в мире есть хоть один арканист с начатым журналом. Событие одно на Верхний мир; подчиняется правилу игры
 * doWeatherCycle и настройкам worldEvents.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class WorldEvents extends SavedData {
    private static final String NAME = "arcanum_events";
    /** Первые дни мира спокойны. */
    private static final int CALM_DAYS = 2;
    /** Начало пропустили (спали, перевели время) больше чем на столько — события в этот день не будет. */
    private static final int LATE = 2000;

    @Nullable private Kind now, last, planned;
    private long started, rolled = -1;
    private int plannedAt, quiet;
    /** До следующей звезды у каждого игрока; не сохраняется. */
    final Map<UUID, Integer> stars = new HashMap<>();
    public final CrimsonNight crimson = new CrimsonNight();

    public static WorldEvents of(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(new Factory<>(WorldEvents::new, WorldEvents::load), NAME);
    }

    private static WorldEvents load(CompoundTag tag, HolderLookup.Provider regs) {
        WorldEvents w = new WorldEvents();
        w.now = Kind.byId(tag.getString("now"));
        w.last = Kind.byId(tag.getString("last"));
        w.planned = Kind.byId(tag.getString("planned"));
        w.started = tag.getLong("started");
        w.rolled = tag.getLong("rolled");
        w.plannedAt = tag.getInt("planned_at");
        w.quiet = tag.getInt("quiet");
        w.crimson.load(tag.getCompound("crimson"));
        return w;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider regs) {
        if (now != null) tag.putString("now", now.id);
        if (last != null) tag.putString("last", last.id);
        if (planned != null) tag.putString("planned", planned.id);
        tag.putLong("started", started);
        tag.putLong("rolled", rolled);
        tag.putInt("planned_at", plannedAt);
        tag.putInt("quiet", quiet);
        tag.put("crimson", crimson.save());
        return tag;
    }

    // ---------- Что сейчас ----------

    /** Что происходит в измерении; события бывают только в Верхнем мире. */
    @Nullable
    public static Kind now(Level level) {
        return level instanceof ServerLevel s && s.dimension() == Level.OVERWORLD ? of(s).now : null;
    }

    public long age(ServerLevel level) {
        return now == null ? 0 : level.getGameTime() - started;
    }

    /** Множитель восстановления ауры: в бурю эфир прибывает вчетверо быстрее. */
    public static double regenFactor(ServerLevel level) {
        return now(level) == Kind.STORM ? EventMath.STORM_REGEN : 1;
    }

    /** Гроза или эфирная буря: заряжается всё, что заряжается от молний. */
    public static boolean stormy(Level level) {
        return level.isThundering() || (level.isClientSide ? clientStorm && level.dimension() == Level.OVERWORLD : now(level) == Kind.STORM);
    }

    /** На клиенте: идёт ли буря (ставит EventSky по пакету). */
    public static volatile boolean clientStorm;

    // ---------- Расписание ----------

    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        WorldEvents w = of(level);
        if (w.now != null) w.run(level);
        else if (level.getGameTime() % 20 == 0) w.schedule(level);
    }

    /** Жребий и начало задуманного; раз в секунду, пока небо спокойно. Публичный — для игровых тестов. */
    public void schedule(ServerLevel level) {
        if (!Config.WORLD_EVENTS.get() || !level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE)) return;
        long day = level.getDayTime() / EventMath.DAY;
        int t = (int) (level.getDayTime() % EventMath.DAY);
        if (planned != null) {
            if (day != rolled || t > plannedAt + LATE) { // проспали
                planned = null;
                quiet++;
                setDirty();
            } else if (t >= plannedAt) begin(level, planned);
            return;
        }
        if (day == rolled) return;
        rolled = day;
        setDirty();
        List<ServerPlayer> mages = mages(level);
        if (day < CALM_DAYS || mages.isEmpty()) return;
        if (level.random.nextDouble() >= EventMath.chance(quiet, Config.WORLD_EVENT_FREQUENCY.get())) {
            quiet++;
            return;
        }
        boolean dark = Config.CRIMSON_NIGHT.get() && CorruptedMobs.canSpawn(level) && mages.stream().anyMatch(p ->
                Milestones.has(p, "tower_awake") || PlayerKnowledge.of(p).isDone(ArcanumMod.rl("basics/corruption")));
        planned = EventMath.pick(level.random.nextDouble(), last, dark);
        plannedAt = EventMath.start(planned, level.random.nextDouble());
    }

    private static List<ServerPlayer> mages(ServerLevel level) {
        return level.players().stream().filter(p -> !p.isSpectator() && !PlayerKnowledge.of(p).doneEntries.isEmpty()).toList();
    }

    // ---------- Ход события ----------

    /** Начать событие сейчас же; прежнее обрывается. Ночным событиям нужна ночь: днём время переводится на сумерки. */
    public void begin(ServerLevel level, Kind kind) {
        if (now != null) end(level, false);
        long t = Math.floorMod(level.getDayTime(), (long) EventMath.DAY);
        if (kind != Kind.STORM && (t < 12500 || t > 20000)) level.setDayTime(level.getDayTime() - t + kind.earliest + (t > 20000 ? EventMath.DAY : 0));
        now = kind;
        started = level.getGameTime();
        planned = null;
        quiet = 0;
        stars.clear();
        setDirty();
        sync(level);
        announce(level, "begin");
        if (kind == Kind.CRIMSON) crimson.begin();
    }

    public void end(ServerLevel level, boolean natural) {
        Kind was = now;
        if (was == null) return;
        if (natural) announce(level, "end");
        now = null;
        last = was;
        setDirty();
        sync(level);
        if (was == Kind.CRIMSON) crimson.end(level, natural);
    }

    private void announce(ServerLevel level, String what) {
        ChatFormatting color = switch (now) {
            case STORM -> ChatFormatting.LIGHT_PURPLE;
            case STARFALL -> ChatFormatting.AQUA;
            case CRIMSON -> ChatFormatting.RED;
        };
        for (ServerPlayer p : level.players()) {
            p.displayClientMessage(Component.translatable("message.arcanum.event." + now.id + "." + what).withStyle(color, ChatFormatting.ITALIC), false);
            if (what.equals("begin")) p.playNotifySound(Reg.sfx("event." + now.id), SoundSource.AMBIENT, 1f, 1f);
        }
    }

    private void run(ServerLevel level) {
        long age = age(level);
        if (age < 0) started = level.getGameTime();
        long t = Math.floorMod(level.getDayTime(), (long) EventMath.DAY);
        if (age >= now.length || now != Kind.STORM && age > 40 && t < 12500) {
            end(level, true);
            return;
        }
        switch (now) {
            case STORM -> EtherStorm.tick(level, age);
            case STARFALL -> Starfall.tick(level, this, age);
            case CRIMSON -> crimson.tick(level, this, age);
        }
    }

    // ---------- Клиентам ----------

    private void sync(ServerLevel level) {
        for (ServerPlayer p : level.players()) send(p);
    }

    private static void send(Player who) {
        if (!(who instanceof ServerPlayer p)) return;
        WorldEvents w = of(p.serverLevel());
        boolean here = p.serverLevel().dimension() == Level.OVERWORLD && w.now != null;
        Net.send(p, new Net.WorldEvent(here ? w.now.ordinal() : -1, here ? (int) w.age(p.serverLevel()) : 0));
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        send(event.getEntity());
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        send(event.getEntity());
    }

    @SubscribeEvent
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        send(event.getEntity());
    }

    /** В багровую ночь не уснуть. */
    @SubscribeEvent
    static void onSleep(CanPlayerSleepEvent event) {
        if (event.getProblem() != null || now(event.getEntity().level()) != Kind.CRIMSON) return;
        event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
        event.getEntity().displayClientMessage(Component.translatable("message.arcanum.event.crimson_night.no_sleep").withStyle(ChatFormatting.RED), true);
    }
}
