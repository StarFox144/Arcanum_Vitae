package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.ChunkAura;
import arcanum.aura.NodeType;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.research.PlayerKnowledge;
import arcanum.research.Scanning;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Команды /arcanum для авторов модпаков и отладки. */
public final class Commands {
    private Commands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal(ArcanumMod.ID).requires(s -> s.hasPermission(2))
                .then(literal("essences").then(literal("dump").executes(Commands::dump)))
                .then(literal("knowledge")
                        .then(literal("reset").executes(Commands::reset))
                        .then(literal("points")
                                .then(argument("category", ResourceLocationArgument.id())
                                        .then(argument("kind", StringArgumentType.word())
                                                .suggests((c, b) -> {
                                                    b.suggest(PlayerKnowledge.OBSERVATION);
                                                    b.suggest(PlayerKnowledge.THEORY);
                                                    b.suggest(PlayerKnowledge.FORBIDDEN);
                                                    return b.buildFuture();
                                                })
                                                .then(argument("amount", IntegerArgumentType.integer())
                                                        .executes(Commands::addPoints))))))
                .then(literal("warp")
                        .executes(Commands::getWarp)
                        .then(literal("add").then(argument("layer", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    for (arcanum.warp.Warp.Layer l : arcanum.warp.Warp.Layer.values()) b.suggest(l.name().toLowerCase());
                                    return b.buildFuture();
                                })
                                .then(argument("amount", IntegerArgumentType.integer()).executes(Commands::addWarp))))
                        .then(literal("event").then(argument("event", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    for (arcanum.warp.logic.WarpMath.Event e : arcanum.warp.logic.WarpMath.Event.values()) {
                                        if (e.ready) b.suggest(e.name().toLowerCase());
                                    }
                                    return b.buildFuture();
                                })
                                .executes(Commands::warpEvent))))
                .then(literal("corruption")
                        .executes(Commands::getCorruption)
                        .then(literal("set").then(argument("value", FloatArgumentType.floatArg(0))
                                .executes(Commands::setCorruption))))
                .then(literal("worldgen")
                        .executes(ctx -> worldgenStats(ctx, 2, null, 0))
                        .then(argument("radius", IntegerArgumentType.integer(0, 6))
                                .executes(ctx -> worldgenStats(ctx, IntegerArgumentType.getInteger(ctx, "radius"), null, 0))
                                .then(argument("biome_tag", ResourceLocationArgument.id())
                                        .executes(ctx -> worldgenStats(ctx, IntegerArgumentType.getInteger(ctx, "radius"),
                                                ResourceLocationArgument.getId(ctx, "biome_tag"), 0))
                                        .then(argument("min_base", FloatArgumentType.floatArg(0))
                                                .executes(ctx -> worldgenStats(ctx, IntegerArgumentType.getInteger(ctx, "radius"),
                                                        ResourceLocationArgument.getId(ctx, "biome_tag"),
                                                        FloatArgumentType.getFloat(ctx, "min_base")))))))
                .then(literal("aura")
                        .executes(Commands::getAura)
                        .then(literal("ether").then(argument("value", FloatArgumentType.floatArg(0))
                                .executes(Commands::setEther))))
                .then(literal("boss").then(literal("threshold").executes(Commands::spawnGuardian))
                        .then(literal("mother").executes(Commands::spawnMother))
                        .then(literal("hive").executes(Commands::spawnHiveQueen))
                        .then(literal("mage").executes(Commands::spawnMadMage))
                        .then(literal("daughter").executes(c -> spawnDaughter(c, -1))
                                .then(literal("caustic").executes(c -> spawnDaughter(c, 0)))
                                .then(literal("mire").executes(c -> spawnDaughter(c, 1)))
                                .then(literal("brood").executes(c -> spawnDaughter(c, 2))))
                        .then(literal("choir").executes(Commands::spawnChoir))
                        .then(literal("voice").executes(c -> spawnVoice(c, -1))
                                .then(literal("silencer").executes(c -> spawnVoice(c, 0)))
                                .then(literal("herald").executes(c -> spawnVoice(c, 1)))
                                .then(literal("healer").executes(c -> spawnVoice(c, 2))))
                        .then(literal("weaver").executes(Commands::spawnWeaver)))
                .then(literal("event").then(literal("storm").executes(c -> worldEvent(c, arcanum.event.logic.EventMath.Kind.STORM)))
                        .then(literal("starfall").executes(c -> worldEvent(c, arcanum.event.logic.EventMath.Kind.STARFALL)))
                        .then(literal("crimson").executes(c -> worldEvent(c, arcanum.event.logic.EventMath.Kind.CRIMSON)))
                        .then(literal("stop").executes(c -> worldEvent(c, null))))
                .then(literal("node")
                        .then(argument("type", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    for (NodeType t : NodeType.values()) b.suggest(t.id);
                                    return b.buildFuture();
                                })
                                .executes(ctx -> spawnNode(ctx, NodeType.Brightness.NORMAL.id))
                                .then(argument("brightness", StringArgumentType.word())
                                        .suggests((c, b) -> {
                                            for (NodeType.Brightness br : NodeType.Brightness.values()) b.suggest(br.id);
                                            return b.buildFuture();
                                        })
                                        .executes(ctx -> spawnNode(ctx, StringArgumentType.getString(ctx, "brightness")))))));
    }

    /**
     * Генерация мода в квадрате чанков вокруг источника (недостающие чанки генерируются) — для баланса
     * раздела 17: Шардит, соль, деревья Серебрянника и база ауры. С {@code biome_tag} квадрат ставится у ближайшего
     * чанка с биомом из тега (например {@code minecraft:is_forest}) и естественной базой не ниже {@code min_base}.
     * Поиск идёт по шуму и источнику биомов, без генерации чанков. Итог пишется и в лог: так его видно, даже если
     * команду запустила load-функция data-pack'а.
     */
    private static int worldgenStats(CommandContext<CommandSourceStack> ctx, int radius, ResourceLocation biomeTag, float searchBase) {
        var source = ctx.getSource();
        var level = source.getLevel();
        var center = new net.minecraft.world.level.ChunkPos(BlockPos.containing(source.getPosition()));
        if (biomeTag != null) {
            var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, biomeTag);
            var found = findChunk(level, center, tag, searchBase, 128);
            if (found == null) {
                source.sendFailure(Component.literal("No chunk with #" + biomeTag + " and base >= " + searchBase + " within 128 chunks"));
                return 0;
            }
            center = found;
        }
        double minBase = silverwoodMinBase(level);
        Map<String, Integer> shardite = new java.util.TreeMap<>();
        Map<String, Integer> newOres = new java.util.TreeMap<>();  // п. 4.108
        int tagChunks = 0, tagOres = 0;  // чанки, чей поверхностный биом в теге поиска, и новые руды в них
        var searchTag = biomeTag == null ? null : net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, biomeTag);
        int salt = 0, chunks = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE, trees = 0, rich = 0, star = 0, mercury = 0, starChunks = 0;
        float baseMin = Float.MAX_VALUE, baseMax = 0f, baseSum = 0f;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                var chunk = level.getChunk(center.x + dx, center.z + dz);
                chunks++;
                float base = arcanum.aura.ChunkAura.get(level, chunk).base();
                baseMin = Math.min(baseMin, base);
                baseMax = Math.max(baseMax, base);
                baseSum += base;
                if (base >= minBase) rich++;
                var sections = chunk.getSections();
                int starHere = star;
                int newHere = newOres.values().stream().mapToInt(Integer::intValue).sum();
                for (int i = 0; i < sections.length; i++) {
                    var section = sections[i];
                    if (section.hasOnlyAir() || !section.maybeHas(Commands::isModOre)) continue;
                    int baseY = net.minecraft.core.SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        var state = section.getBlockState(x, y, z);
                        if (state.getBlock() instanceof arcanum.world.SharditeBlock b) {
                            shardite.merge(b.essence(), 1, Integer::sum);
                            minY = Math.min(minY, baseY + y);
                            maxY = Math.max(maxY, baseY + y);
                        } else if (state.is(Reg.SALT_ORE.get()) || state.is(Reg.DEEPSLATE_SALT_ORE.get())) {
                            salt++;
                        } else if (state.is(Reg.STAR_ORE.get())) {
                            star++;
                        } else if (state.is(Reg.MERCURY_STONE.get())) {
                            mercury++;
                        } else if (isNewOre(state)) {
                            newOres.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(), 1, Integer::sum);
                        } else if (state.is(Reg.SILVERWOOD_LOG.get())) {
                            // Дерево считается по нижнему бревну ствола.
                            BlockPos below = chunk.getPos().getBlockAt(x, baseY + y - 1, z);
                            if (!level.getBlockState(below).is(Reg.SILVERWOOD_LOG.get())) trees++;
                        }
                    }
                }
                if (star > starHere) starChunks++;
                if (searchTag != null) {
                    var mid = chunk.getPos().getMiddleBlockPosition(chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 8, 8));
                    if (level.getBiome(mid).is(searchTag)) {
                        tagChunks++;
                        tagOres += newOres.values().stream().mapToInt(Integer::intValue).sum() - newHere;
                    }
                }
            }
        }
        int total = shardite.values().stream().mapToInt(Integer::intValue).sum();
        Component ores = Component.literal(String.format("Star ore %d (%.2f/chunk, %d chunks with it), mercury stone %d (%.1f/chunk)",
                star, star / (double) chunks, starChunks, mercury, mercury / (double) chunks));
        int n = chunks;
        String heights = total == 0 ? "—" : minY + "…" + maxY;
        Component line = Component.translatable("command.arcanum.worldgen", n, total, String.format("%.1f", total / (double) n),
                shardite.toString(), heights, salt, String.format("%.1f", salt / (double) n));
        String biome = level.getBiome(center.getMiddleBlockPosition(64)).unwrapKey().map(k -> k.location().toString()).orElse("?");
        Component life = Component.translatable("command.arcanum.worldgen.life", center.x * 16, center.z * 16, biome, trees,
                String.format("%.0f", baseMin), String.format("%.0f", baseSum / n), String.format("%.0f", baseMax),
                String.format("%.0f", minBase), rich);
        ArcanumMod.LOG.info("Arcanum worldgen: {} | {} | {}", line.getString(), life.getString(), ores.getString());
        ArcanumMod.LOG.info("Arcanum new ores: {} {} at {} {} in {} chunks: {}; {} chunks in #{} with {} new ore blocks",
                level.dimension().location(), biome, center.x * 16, center.z * 16, chunks, newOres, tagChunks, biomeTag, tagOres);
        source.sendSuccess(() -> ores, false);
        source.sendSuccess(() -> line, false);
        source.sendSuccess(() -> life, false);
        return total;
    }

    /** Ближайший по кольцам чанк с биомом из тега и естественной базой ауры не ниже {@code minBase}. */
    private static net.minecraft.world.level.ChunkPos findChunk(net.minecraft.server.level.ServerLevel level,
            net.minecraft.world.level.ChunkPos from, net.minecraft.tags.TagKey<net.minecraft.world.level.biome.Biome> tag,
            float minBase, int maxRing) {
        for (int r = 0; r <= maxRing; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    var cp = new net.minecraft.world.level.ChunkPos(from.x + dx, from.z + dz);
                    var biome = level.getBiome(cp.getMiddleBlockPosition(64));
                    if (biome.is(tag) && arcanum.aura.ChunkAura.naturalBase(level.getSeed(), biome, cp.x, cp.z) >= minBase) return cp;
                }
            }
        }
        return null;
    }

    /** Порог базы для рощ Серебрянника — min_base фильтра aura_base из placed_feature/trees_silverwood.json. */
    private static double silverwoodMinBase(net.minecraft.server.level.ServerLevel level) {
        return level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE)
                .getOptional(ArcanumMod.rl("trees_silverwood"))
                .flatMap(f -> f.placement().stream().filter(m -> m instanceof arcanum.world.AuraBaseFilter)
                        .map(m -> ((arcanum.world.AuraBaseFilter) m).minBase()).findFirst())
                .orElse(Double.NaN);
    }

    private static boolean isNewOre(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(Reg.LUMINITE_ORE.get()) || state.is(Reg.PRISMATITE_ORE.get()) || state.is(Reg.ASH_IRON_ORE.get())
                || state.is(Reg.STORM_QUARTZ_ORE.get());
    }

    private static boolean isModOre(net.minecraft.world.level.block.state.BlockState state) {
        return state.getBlock() instanceof arcanum.world.SharditeBlock || isNewOre(state)
                || state.is(Reg.SALT_ORE.get()) || state.is(Reg.DEEPSLATE_SALT_ORE.get()) || state.is(Reg.SILVERWOOD_LOG.get())
                || state.is(Reg.STAR_ORE.get()) || state.is(Reg.MERCURY_STONE.get());
    }

    private static int getAura(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = BlockPos.containing(ctx.getSource().getPosition());
        ChunkAura aura = ChunkAura.get(ctx.getSource().getLevel(), pos);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.arcanum.aura",
                String.format("%.1f", aura.ether()), String.format("%.0f", aura.capacity()), String.format("%.0f", aura.base()),
                String.format("%+.0f%%", aura.boost() * 100), String.format("%.1f", aura.corruption())), false);
        return Math.round(aura.ether());
    }

    private static int setEther(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = BlockPos.containing(ctx.getSource().getPosition());
        ChunkAura aura = ChunkAura.get(ctx.getSource().getLevel(), pos);
        ChunkAura.set(ctx.getSource().getLevel(), pos, aura.withEther(FloatArgumentType.getFloat(ctx, "value")));
        return getAura(ctx);
    }

    /** Ставит узел в 2 блоках перед игроком — для проверки рендера, HUD и изучения. */
    private static int spawnNode(CommandContext<CommandSourceStack> ctx, String brightness) {
        var source = ctx.getSource();
        var level = source.getLevel();
        NodeType type = NodeType.byId(StringArgumentType.getString(ctx, "type"));
        AuraNode node = AuraNode.create(level, type, NodeType.Brightness.byId(brightness), level.getRandom());
        var look = source.getRotation();
        var dir = net.minecraft.world.phys.Vec3.directionFromRotation(0, look.y);
        var at = source.getPosition().add(dir.scale(2)).add(0, 1.2, 0);
        node.moveTo(at.x, at.y, at.z, 0f, 0f);
        level.addFreshEntity(node);
        source.sendSuccess(() -> Component.translatable("command.arcanum.node", node.describe()), true);
        return 1;
    }

    /** Выгружает таблицу составов в CSV (раздел 3.5 плана). */
    private static int dump(CommandContext<CommandSourceStack> ctx) {
        Map<Item, EssenceList> items = Compositions.INSTANCE.items(ctx.getSource().getServer());
        List<String> lines = new ArrayList<>();
        lines.add("item,total,essences");
        items.entrySet().stream()
                .sorted((a, b) -> BuiltInRegistries.ITEM.getKey(a.getKey()).compareTo(BuiltInRegistries.ITEM.getKey(b.getKey())))
                .forEach(e -> {
                    StringBuilder sb = new StringBuilder();
                    for (var en : e.getValue().sorted()) {
                        if (sb.length() > 0) sb.append(' ');
                        sb.append(en.getKey()).append('=').append(en.getValue());
                    }
                    lines.add(BuiltInRegistries.ITEM.getKey(e.getKey()) + "," + e.getValue().total() + "," + sb);
                });
        Path file = ctx.getSource().getServer().getServerDirectory().resolve("arcanum_essences.csv");
        try {
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            ctx.getSource().sendFailure(Component.literal(String.valueOf(ex.getMessage())));
            return 0;
        }
        int count = items.size();
        ctx.getSource().sendSuccess(() -> Component.translatable("command.arcanum.dump", count, file.toAbsolutePath().toString()), false);
        return count;
    }

    private static int reset(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        player.setData(Reg.KNOWLEDGE.get(), new PlayerKnowledge());
        Scanning.grantPrimals(player);
        Net.syncKnowledge(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.arcanum.reset"), false);
        return 1;
    }

    private static int addPoints(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ResourceLocation category = ResourceLocationArgument.getId(ctx, "category");
        String kind = StringArgumentType.getString(ctx, "kind");
        int amount = IntegerArgumentType.getInteger(ctx, "amount");
        PlayerKnowledge k = PlayerKnowledge.of(player);
        k.addPoints(category, kind, amount);
        Net.syncKnowledge(player);
        int now = k.points(category, kind);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.arcanum.points", category.toString(), kind, now), false);
        return now;
    }

    // ---------- Помутнение (раздел 14) ----------

    private static int getWarp(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var w = arcanum.warp.Warp.of(ctx.getSource().getPlayerOrException());
        ctx.getSource().sendSuccess(() -> Component.translatable("command.arcanum.warp", w.total(), w.temporary, w.sticky, w.permanent,
                arcanum.warp.logic.WarpMath.interval(w.total()) - w.timer), false);
        return w.total();
    }

    private static int addWarp(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String name = StringArgumentType.getString(ctx, "layer").toUpperCase();
        arcanum.warp.Warp.Layer layer;
        try {
            layer = arcanum.warp.Warp.Layer.valueOf(name);
        } catch (IllegalArgumentException e) {
            ctx.getSource().sendFailure(Component.translatable("command.arcanum.warp_unknown", name.toLowerCase()));
            return 0;
        }
        arcanum.warp.Warp.add(ctx.getSource().getPlayerOrException(), layer, IntegerArgumentType.getInteger(ctx, "amount"));
        return getWarp(ctx);
    }

    private static int warpEvent(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String name = StringArgumentType.getString(ctx, "event").toUpperCase();
        try {
            var event = arcanum.warp.logic.WarpMath.Event.valueOf(name);
            arcanum.warp.Warp.apply(ctx.getSource().getPlayerOrException(), event);
            return 1;
        } catch (IllegalArgumentException e) {
            ctx.getSource().sendFailure(Component.translatable("command.arcanum.warp_unknown", name.toLowerCase()));
            return 0;
        }
    }

    private static int getCorruption(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = BlockPos.containing(ctx.getSource().getPosition());
        ChunkAura aura = ChunkAura.get(ctx.getSource().getLevel(), pos);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.arcanum.corruption",
                String.format("%.1f", aura.corruption()), String.format("%.0f", aura.base())), false);
        return (int) aura.corruption();
    }

    private static int setCorruption(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = BlockPos.containing(ctx.getSource().getPosition());
        ChunkAura aura = ChunkAura.get(ctx.getSource().getLevel(), pos);
        ChunkAura.set(ctx.getSource().getLevel(), pos, aura.withCorruption(FloatArgumentType.getFloat(ctx, "value")));
        return getCorruption(ctx);
    }

    /** Страж Порога на месте игрока; центр его арены — здесь же (для проверки без структуры). */
    private static int spawnGuardian(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var level = player.serverLevel();
        var g = Reg.THRESHOLD_GUARDIAN.get().create(level);
        if (g == null) return 0;
        g.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot() + 180f, 0f);
        g.setHome(player.blockPosition(), null);
        level.addFreshEntity(g);
        g.arise();
        ctx.getSource().sendSuccess(() -> Component.translatable("entity.arcanum.threshold_guardian"), true);
        return 1;
    }

    /** Начать событие мира (п. 4.142); null — прервать нынешнее. */
    private static int worldEvent(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, arcanum.event.logic.EventMath.Kind kind) {
        var level = ctx.getSource().getServer().overworld();
        var events = arcanum.event.WorldEvents.of(level);
        if (kind == null) events.end(level, true);
        else events.begin(level, kind);
        ctx.getSource().sendSuccess(() -> Component.translatable(kind == null ? "commands.arcanum.event.stop" : "message.arcanum.event." + kind.id + ".begin"), true);
        return 1;
    }

    /** Безумный маг на месте игрока (п. 4.140). */
    private static int spawnMadMage(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var level = player.serverLevel();
        var m = Reg.MAD_MAGE.get().create(level);
        if (m == null) return 0;
        m.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot() + 180f, 0f);
        m.setArena(player.blockPosition(), null);
        level.addFreshEntity(m);
        m.arise();
        ctx.getSource().sendSuccess(() -> Component.translatable("entity.arcanum.mad_mage"), true);
        return 1;
    }

    /** Королева Улья на месте игрока (п. 4.125; без соты и дымарей — покров спадёт только в дыму). */
    private static int spawnHiveQueen(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var level = player.serverLevel();
        var q = Reg.HIVE_QUEEN.get().create(level);
        if (q == null) return 0;
        q.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot() + 180f, 0f);
        q.setArena(player.blockPosition(), null);
        level.addFreshEntity(q);
        q.arise();
        ctx.getSource().sendSuccess(() -> Component.translatable("entity.arcanum.hive_queen"), true);
        return 1;
    }

    /** Матерь Слизи на месте игрока (без Сердца: победа не закрывает лабиринт). */
    private static int spawnMother(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var level = player.serverLevel();
        var m = Reg.MOTHER_OF_SLIME.get().create(level);
        if (m == null) return 0;
        m.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot() + 180f, 0f);
        m.setArena(player.blockPosition(), null, arcanum.boss.logic.BossMath.CHAMBER_LEASH);
        m.scaleHealth(level);
        level.addFreshEntity(m);
        m.arise();
        ctx.getSource().sendSuccess(() -> Component.translatable("entity.arcanum.mother_of_slime"), true);
        return 1;
    }

    /** Дочь Матери на месте игрока (п. 4.82): kind −1 — какая выпадет. */
    private static int spawnDaughter(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, int kind)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var level = player.serverLevel();
        var d = Reg.SLIME_DAUGHTER.get().create(level);
        if (d == null) return 0;
        var kinds = arcanum.boss.SlimeDaughter.Kind.values();
        d.setKind(kinds[kind < 0 ? level.random.nextInt(kinds.length) : kind]);
        d.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot() + 180f, 0f);
        d.setArena(player.blockPosition(), null);
        d.scaleHealth(level);
        level.addFreshEntity(d);
        d.arise();
        ctx.getSource().sendSuccess(d::getDisplayName, true);
        return 1;
    }

    /** Ткач Миров над игроком (центр арены — здесь же). */
    private static int spawnWeaver(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var w = arcanum.underside.WorldHeart.summonWeaver(player.serverLevel(), player.blockPosition().below());
        if (w == null) return 0;
        w.arise();
        ctx.getSource().sendSuccess(() -> Component.translatable("entity.arcanum.world_weaver"), true);
        return 1;
    }

    /** Голос Хора — солист лабиринта (п. 4.85) — над игроком; без вида — случайный. */
    private static int spawnVoice(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, int voice)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        var voices = arcanum.boss.ChoirSinger.Voice.values();
        var s = arcanum.boss.ChoirSinger.summonSolo(player.serverLevel(), player.blockPosition(), null,
                voices[voice < 0 ? player.getRandom().nextInt(voices.length) : voice]);
        if (s == null) return 0;
        s.arise();
        ctx.getSource().sendSuccess(s::getDisplayName, true);
        return 1;
    }

    /** Безмолвный Хор над игроком. */
    private static int spawnChoir(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = ctx.getSource().getPlayerOrException();
        for (var s : arcanum.boss.ChoirSinger.summon(player.serverLevel(), player.blockPosition(), null)) s.arise(s.voice().ordinal() * 10);
        ctx.getSource().sendSuccess(() -> Component.translatable("entity.arcanum.choir_singer"), true);
        return 1;
    }
}
