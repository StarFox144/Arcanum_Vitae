package arcanum.gate;

import arcanum.boss.ArenaBoss;
import arcanum.boss.ThresholdGuardian;
import arcanum.core.Fx;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.familiar.Familiar;
import arcanum.familiar.Familiars;
import arcanum.gate.logic.GateMath;
import arcanum.staff.EtherStore;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

/** Врата (п. 4.124): касания, руны, окно выбора пути, открытие и сам переход. */
public final class Gates {
    private Gates() {}

    public static final int OPEN = 0, UNLINK = 1, RENAME = 2, CLOSE = 3;
    static final int COOLDOWN = 30;
    private static final int NAME_MAX = 32;
    private static final double REACH = 8, BOSS_RANGE = 48;

    // ---------- окно ----------

    /** Одна тропа в окне: куда, имя и цвет вторых врат, цена. */
    public record Path(GlobalPos at, String name, int color, int cost) {
        static final StreamCodec<RegistryFriendlyByteBuf, Path> CODEC = StreamCodec.of((b, p) -> {
            GlobalPos.STREAM_CODEC.encode(b, p.at);
            b.writeUtf(p.name);
            b.writeInt(p.color);
            b.writeVarInt(p.cost);
        }, b -> new Path(GlobalPos.STREAM_CODEC.decode(b), b.readUtf(), b.readInt(), b.readVarInt()));
    }

    /** S→C: окно врат: show — открыть его, иначе только обновить уже открытое (имя уходит на сервер, когда окно закрывают). */
    public record View(BlockPos pos, String name, int color, float ether, boolean open, boolean show, List<Path> paths) implements CustomPacketPayload {
        public static final Type<View> TYPE = new Type<>(arcanum.ArcanumMod.rl("gate_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of((b, v) -> {
            b.writeBlockPos(v.pos);
            b.writeUtf(v.name);
            b.writeInt(v.color);
            b.writeFloat(v.ether);
            b.writeBoolean(v.open);
            b.writeBoolean(v.show);
            b.writeVarInt(v.paths.size());
            for (Path p : v.paths) Path.CODEC.encode(b, p);
        }, b -> {
            BlockPos pos = b.readBlockPos();
            String name = b.readUtf();
            int color = b.readInt();
            float ether = b.readFloat();
            boolean open = b.readBoolean(), show = b.readBoolean();
            int n = Math.min(b.readVarInt(), GateMath.LINKS);
            List<Path> list = new ArrayList<>();
            for (int i = 0; i < n; i++) list.add(Path.CODEC.decode(b));
            return new View(pos, name, color, ether, open, show, list);
        });

        /** То же самое, но с просьбой открыть окно. */
        public View shown() {
            return new View(pos, name, color, ether, open, true, paths);
        }

        @Override
        public Type<View> type() {
            return TYPE;
        }
    }

    /** C→S: открыть путь, разорвать его, назвать врата, закрыть проход. */
    public record Action(BlockPos pos, int action, int index, String text) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(arcanum.ArcanumMod.rl("gate_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of((b, a) -> {
            b.writeBlockPos(a.pos);
            b.writeVarInt(a.action);
            b.writeVarInt(a.index);
            b.writeUtf(a.text, NAME_MAX);
        }, b -> new Action(b.readBlockPos(), b.readVarInt(), b.readVarInt(), b.readUtf(NAME_MAX)));

        @Override
        public Type<Action> type() {
            return TYPE;
        }
    }

    /** Имя врат; безымянные зовутся по месту. */
    public static Component title(String name, BlockPos pos) {
        return name.isBlank() ? Component.translatable("gui.arcanum.gate.unnamed", pos.getX(), pos.getZ()) : Component.literal(name);
    }

    public static int defaultColor(@Nullable Level level) {
        if (level == null) return 0x8FE0C8;
        if (level.dimension() == Level.NETHER) return 0xFF9A5C;
        if (level.dimension() == Level.END) return 0xF2E6A8;
        return arcanum.underside.Underside.is(level) ? 0xB890FF : 0x8FE0C8;
    }

    @Nullable
    public static GateBlockEntity at(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof GateBlockEntity be ? be : null;
    }

    /** Врата, если их чанк загружен (сам не грузит). */
    @Nullable
    static GateBlockEntity loaded(MinecraftServer server, GlobalPos p) {
        ServerLevel level = server.getLevel(p.dimension());
        return level != null && level.isLoaded(p.pos()) ? at(level, p.pos()) : null;
    }

    public static View view(ServerPlayer player, GateBlockEntity be) {
        GateNetwork net = GateNetwork.get(player.server);
        GateNetwork.Gate g = net.gate(be.here());
        List<Path> paths = new ArrayList<>();
        if (g != null) for (GlobalPos p : g.links()) {
            GateNetwork.Gate to = net.gate(p);
            paths.add(new Path(p, to == null ? "" : to.name(), to == null ? 0x808080 : to.color(), (int) cost(be.here(), p)));
        }
        return new View(be.getBlockPos(), be.gateName(), be.color(), be.ether(), be.phase() != GateBlockEntity.Phase.IDLE, false, paths);
    }

    public static float cost(GlobalPos a, GlobalPos b) {
        double dx = a.pos().getX() - b.pos().getX(), dz = a.pos().getZ() - b.pos().getZ();
        return GateMath.cost(Math.sqrt(dx * dx + dz * dz), a.dimension() == b.dimension());
    }

    static InteractionResult use(Level level, BlockPos pos, Player player) {
        if (player instanceof ServerPlayer sp && at(level, pos) instanceof GateBlockEntity be) {
            if (be.whole()) Net.send(sp, view(sp, be).shown());
            else sp.displayClientMessage(Component.translatable("message.arcanum.gate.broken", GateMath.REPAIR - be.repair()), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static void onAction(ServerPlayer player, Action a) {
        if (player.distanceToSqr(Vec3.atCenterOf(a.pos)) > REACH * REACH || !player.level().isLoaded(a.pos)) return;
        GateBlockEntity be = at(player.level(), a.pos);
        if (be == null || !be.whole()) return;
        GateNetwork web = GateNetwork.get(player.server);
        GateNetwork.Gate g = web.gate(be.here());
        switch (a.action) {
            case RENAME -> be.rename(net.minecraft.util.StringUtil.filterText(a.text).strip());
            case CLOSE -> be.shut(true);
            case OPEN, UNLINK -> {
                if (g == null || a.index < 0 || a.index >= g.links().size()) return;
                GlobalPos to = g.links().get(a.index);
                if (a.action == UNLINK) unlink(player, be, to);
                else {
                    Component why = open(player, be, to);
                    if (why != null) player.displayClientMessage(why, true);
                }
            }
            default -> {
                return;
            }
        }
        Net.send(player, view(player, be));
    }

    // ---------- касания предметом ----------

    static ItemInteractionResult useItem(ItemStack stack, Level level, BlockPos pos, Player player) {
        GateBlockEntity be = at(level, pos);
        if (be == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        boolean ours = be.whole() ? stack.is(Reg.PATH_RUNE.get()) || stack.getItem() instanceof StaffItem || stack.getItem() instanceof DyeItem
                : stack.is(Reg.STARSILVER_INGOT.get());
        if (!ours) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer sp) {
            if (!be.whole()) mend(sp, be, stack);
            else if (stack.is(Reg.PATH_RUNE.get())) rune(sp, be, stack);
            else if (stack.getItem() instanceof DyeItem dye) {
                be.paint(shade(dye.getDyeColor().getTextureDiffuseColor()));
                stack.consume(1, sp);
                level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1f, 1f);
            } else pour(sp, be, stack);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Краситель → свет: завеса не бывает чёрной или грязной, поэтому тон остаётся, а яркость поднимается. */
    static int shade(int rgb) {
        float[] c = {(rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f};
        float hi = Math.max(0.05f, Math.max(c[0], Math.max(c[1], c[2])));
        int out = 0;
        for (int i = 0; i < 3; i++) out = out << 8 | Mth.clamp(Math.round((c[i] / hi * 0.8f + 0.2f) * 255), 0, 255);
        return out;
    }

    private static void mend(ServerPlayer player, GateBlockEntity be, ItemStack stack) {
        stack.consume(1, player);
        boolean whole = be.mend();
        player.displayClientMessage(whole ? Component.translatable("message.arcanum.gate.mended") : Component.translatable("message.arcanum.gate.broken", GateMath.REPAIR - be.repair()), true);
        if (whole) Fx.send(player.serverLevel(), Fx.Kind.RITUAL, Vec3.atBottomCenterOf(be.getBlockPos()).add(0, 1.2, 0), be.color(), 1.2f);
    }

    private static void pour(ServerPlayer player, GateBlockEntity be, ItemStack staff) {
        float take = player.getAbilities().instabuild ? GateMath.CAPACITY - be.ether() : GateMath.pour(EtherStore.ether(staff), be.ether());
        if (take > 0) {
            if (!player.getAbilities().instabuild) EtherStore.set(staff, EtherStore.ether(staff) - take);
            be.add(take);
            player.level().playSound(null, be.getBlockPos(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 0.7f + 0.6f * be.ether() / GateMath.CAPACITY);
        }
        player.displayClientMessage(Component.translatable("message.arcanum.gate.ether", (int) be.ether(), (int) GateMath.CAPACITY), true);
    }

    private static void rune(ServerPlayer player, GateBlockEntity be, ItemStack stack) {
        ServerLevel level = player.serverLevel();
        GateMark mark = stack.get(Reg.GATE_MARK.get());
        GlobalPos here = be.here();
        if (mark == null || mark.at().equals(here)) {
            ItemStack one = stack.copyWithCount(1);
            one.set(Reg.GATE_MARK.get(), new GateMark(here, be.gateName(), be.color()));
            if (stack.getCount() == 1) stack.set(Reg.GATE_MARK.get(), one.get(Reg.GATE_MARK.get()));
            else {
                stack.shrink(1);
                if (!player.getInventory().add(one)) player.drop(one, false);
            }
            level.playSound(null, be.getBlockPos(), Reg.sfx("block.gate.rune"), SoundSource.BLOCKS, 1f, 1.1f);
            player.displayClientMessage(Component.translatable("message.arcanum.gate.marked", title(be.gateName(), be.getBlockPos())), true);
            return;
        }
        GateNetwork.Link r = GateNetwork.get(level.getServer()).link(here, mark.at());
        Component name = title(mark.name(), mark.at().pos());
        player.displayClientMessage(Component.translatable("message.arcanum.gate.link." + r.name().toLowerCase(java.util.Locale.ROOT), name), true);
        if (r != GateNetwork.Link.OK) return;
        stack.consume(1, player);
        be.readLinks();
        GateNetwork.refresh(level.getServer(), mark.at());
        Vec3 top = Vec3.atBottomCenterOf(be.getBlockPos()).add(0, 3.6, 0);
        level.sendParticles(Fx.mote(mark.color(), 1.5f), top.x, top.y, top.z, 24, 0.9, 0.5, 0.9, 0.04);
        level.playSound(null, be.getBlockPos(), Reg.sfx("block.gate.link"), SoundSource.BLOCKS, 1.2f, 1f);
    }

    private static void unlink(ServerPlayer player, GateBlockEntity be, GlobalPos to) {
        if (to.equals(be.target())) be.shut(true);
        if (!GateNetwork.get(player.server).unlink(be.here(), to)) return;
        be.readLinks();
        GateNetwork.refresh(player.server, to);
        ItemStack back = new ItemStack(Reg.PATH_RUNE.get());
        if (!player.getAbilities().instabuild && !player.getInventory().add(back)) player.drop(back, false);
        player.level().playSound(null, be.getBlockPos(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
    }

    // ---------- открытие ----------

    /** Держать чанк вторых врат живым, пока проход открыт (как ванильный портал). */
    static void hold(ServerLevel level, BlockPos pos) {
        level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(pos), 3, pos);
    }

    /** Открыть путь к to за счёт этих врат; null — открывается, иначе причина отказа. */
    @Nullable
    public static Component open(ServerPlayer player, GateBlockEntity be, GlobalPos to) {
        ServerLevel level = player.serverLevel();
        if (be.phase() != GateBlockEntity.Phase.IDLE) return Component.translatable("message.arcanum.gate.busy");
        if (bossNear(level, be.getBlockPos())) return Component.translatable("message.arcanum.gate.boss");
        float cost = player.getAbilities().instabuild ? 0 : cost(be.here(), to);
        if (be.ether() + 1e-3f < cost) return Component.translatable("message.arcanum.gate.poor", (int) Math.ceil(cost - be.ether()));
        if (!clear(level, be)) return Component.translatable("message.arcanum.gate.blocked");
        ServerLevel there = player.server.getLevel(to.dimension());
        GateBlockEntity other = null;
        if (there != null) {
            hold(there, to.pos());
            there.getChunk(to.pos()); // вторые врата могли быть в спящем чанке
            other = at(there, to.pos());
        }
        if (other == null || !other.whole()) { // стёрты без следа (правкой мира): тропа рвётся, руна возвращается
            GateNetwork.get(player.server).remove(to);
            be.readLinks();
            player.getInventory().placeItemBackInInventory(new ItemStack(Reg.PATH_RUNE.get()));
            return Component.translatable("message.arcanum.gate.link.gone");
        }
        if (other.phase() != GateBlockEntity.Phase.IDLE) return Component.translatable("message.arcanum.gate.busy_there");
        if (bossNear(there, to.pos())) return Component.translatable("message.arcanum.gate.boss");
        if (!clear(there, other)) return Component.translatable("message.arcanum.gate.blocked_there");
        be.add(-cost);
        be.open(to, other.color());
        other.open(be.here(), be.color());
        return null;
    }

    /** Живой босс рядом: сбежать с арены вратами нельзя. */
    private static boolean bossNear(ServerLevel level, BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos).inflate(BOSS_RANGE), b -> (b instanceof ArenaBoss || b instanceof ThresholdGuardian) && b.isAlive()).isEmpty();
    }

    private static boolean clear(ServerLevel level, GateBlockEntity be) {
        for (int[] c : GateShape.HOLE) {
            BlockPos p = GateShape.cell(be.getBlockPos(), be.facing(), c[0], c[1]);
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) return false;
        }
        return true;
    }

    // ---------- переход ----------

    /** Кого врата не носят: боссов и то, что висит на стенах. */
    static boolean rooted(Entity e) {
        return e instanceof ArenaBoss || e instanceof ThresholdGuardian || e instanceof HangingEntity;
    }

    /** Провести существо (со всадниками) ко вторым вратам; возвращает его уже на той стороне. */
    @Nullable
    public static Entity pass(ServerLevel from, GateBlockEntity in, ServerLevel there, GateBlockEntity out, Entity e) {
        Direction fi = in.facing(), fo = out.facing();
        Vec3 rel = e.position().subtract(Vec3.atBottomCenterOf(in.getBlockPos()));
        Vec3 speed = e.getDeltaMovement(), nf = Vec3.atLowerCornerOf(fi.getNormal());
        // вошёл с лица — движется против взгляда врат; стоящего относим к той стороне, где он стоит
        double along = speed.x * nf.x + speed.z * nf.z;
        boolean front = Math.abs(along) > 0.02 ? along < 0 : rel.x * nf.x + rel.z * nf.z >= 0;
        double lift = Mth.clamp(rel.y - 3 / 16.0, 0, Math.max(0, 3.6 - e.getBbHeight()));
        Vec3 pos = spot(there, out, e, fo, lift);
        Vec3 side = pos.subtract(Vec3.atBottomCenterOf(out.getBlockPos()));
        boolean back = side.x * fo.getStepX() + side.z * fo.getStepZ() < -0.1; // с лица завалено — вышел с тыла и смотрит туда же
        float yaw = GateMath.exitYaw(e.getYRot(), fi.toYRot(), (back ? fo.getOpposite() : fo).toYRot(), front);
        Vec3 v = speed.yRot((float) Math.toRadians(e.getYRot() - yaw));
        List<ServerPlayer> riders = new ArrayList<>();
        if (e instanceof ServerPlayer p) riders.add(p);
        for (Entity r : e.getIndirectPassengers()) if (r instanceof ServerPlayer p) riders.add(p);
        List<List<Familiar>> pets = new ArrayList<>();
        for (ServerPlayer p : riders) pets.add(from == there ? Familiars.followers(p, 16).stream().filter(f -> f.beast() != e && !f.beast().isPassenger()).toList() : List.of());
        burst(from, e.position().add(0, e.getBbHeight() / 2, 0), in.targetColor());
        Entity moved = e.changeDimension(new DimensionTransition(there, pos, v, yaw, e.getXRot(), DimensionTransition.DO_NOTHING));
        if (moved == null) {
            e.setPortalCooldown(COOLDOWN);
            return null;
        }
        moved.setPortalCooldown(COOLDOWN);
        for (Entity r : moved.getIndirectPassengers()) r.setPortalCooldown(COOLDOWN);
        moved.resetFallDistance();
        burst(there, pos.add(0, e.getBbHeight() / 2, 0), in.targetColor());
        there.playSound(null, pos.x, pos.y, pos.z, Reg.sfx("block.gate.travel"), SoundSource.BLOCKS, 0.9f, 1f);
        for (int i = 0; i < riders.size(); i++) {
            ServerPlayer p = riders.get(i);
            arcanum.core.Milestones.award(p, "gate_travel");
            p.displayClientMessage(title(out.gateName(), out.getBlockPos()).copy().withStyle(s -> s.withColor(out.color())), true);
            for (Familiar f : pets.get(i)) Familiars.catchUp(f.beast(), p, f.beast() instanceof arcanum.mob.VoidRay || f.beast() instanceof arcanum.mob.EtherMoth);
        }
        return moved;
    }

    private static void burst(ServerLevel level, Vec3 at, int color) {
        level.sendParticles(Fx.mote(color, 1.3f), at.x, at.y, at.z, 18, 0.35, 0.6, 0.35, 0.06);
    }

    /** Место перед вратами; если с лица завалено — с тыла, иначе прямо в проёме. */
    private static Vec3 spot(ServerLevel level, GateBlockEntity out, Entity e, Direction facing, double lift) {
        Vec3 mid = Vec3.atBottomCenterOf(out.getBlockPos());
        double away = 0.75 + e.getBbWidth() / 2;
        for (int side : new int[]{1, -1})
            for (double up : new double[]{lift, 0.01, 0.5, 1.01}) {
                Vec3 p = mid.add(facing.getStepX() * away * side, up, facing.getStepZ() * away * side);
                if (level.noCollision(e, e.getDimensions(e.getPose()).makeBoundingBox(p))) return p;
            }
        return mid.add(0, 3.2 / 16, 0);
    }
}
