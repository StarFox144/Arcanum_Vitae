package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.machine.MachineBlock;
import arcanum.machine.MachineKind;
import arcanum.machine.MachinePattern;
import arcanum.machine.logic.BuildPlan;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Призрачный чертёж машины (п. 4.136): прозрачные блоки там, где их ещё нет, красным — где стоит чужое. Ярче всего нижний
 * недостроенный слой. Живёт только на клиенте: что собирать, решает сервер по настоящим блокам.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class BuildGhost {
    private BuildGhost() {}

    private static final int FAR = 48;
    private static MachineKind kind = MachineKind.MILLSTONES;
    @Nullable
    private static BlockPos master;
    private static Direction facing = Direction.NORTH;
    @Nullable
    private static ResourceKey<Level> where;
    private static long since, wholeSince;
    @Nullable
    private static MachinePattern.Fit fit;

    // ---------- управление ----------

    private static boolean known(MachineKind k) {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && (p.getAbilities().instabuild || ClientHooks.knowledge.isDone(MachinePattern.of(k).research));
    }

    private static Component name(MachineKind k) {
        return Component.translatable(MachinePattern.block(k).getDescriptionId());
    }

    private static void say(Component c) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(c, true);
    }

    private static void sound(BlockPos pos, String id, float volume, float pitch) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, Reg.sfx(id), SoundSource.PLAYERS, volume, pitch, false);
    }

    /** Показать другую машину: из тех, что изучены. */
    public static void next() {
        MachineKind[] all = MachineKind.values();
        for (int i = 1; i <= all.length; i++) {
            MachineKind k = all[(kind.ordinal() + i) % all.length];
            if (!known(k)) continue;
            kind = k;
            since = Util.getMillis();
            refresh();
            say(Component.translatable("message.arcanum.mallet.kind", name(k), MachinePattern.of(k).plan.blocks()));
            LocalPlayer p = Minecraft.getInstance().player;
            sound(p.blockPosition(), "item.mallet.ghost", 0.5f, 1.15f);
            return;
        }
        say(Component.translatable("message.arcanum.mallet.none"));
    }

    /** Убрать чертёж. false — убирать было нечего. */
    public static boolean clear() {
        if (master == null) return false;
        master = null;
        fit = null;
        say(Component.translatable("message.arcanum.mallet.cleared"));
        return true;
    }

    /** Удар по блоку: готовую постройку соберёт сервер, недостроенную узнаём и подсвечиваем, иначе кладём чертёж на землю. */
    public static void strike(BlockPos pos, Direction face) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Direction look = mc.player.getDirection().getOpposite();
        BlockState s = mc.level.getBlockState(pos);
        MachinePattern.Fit near = MachinePattern.used(s) ? MachinePattern.nearest(mc.level, pos, look) : null;
        if (near != null && near.whole()) return;
        if (master != null && inside(pos)) {
            refresh();
            progress();
            sound(pos, "item.mallet.dull", 0.6f, 1f);
            return;
        }
        if (near != null && known(near.kind()) && near.right() >= 4 && near.right() * 5 >= MachinePattern.of(near.kind()).plan.blocks() * 2) {
            show(near.kind(), near.master(), near.facing());
            progress();
            return;
        }
        if (!known(kind)) {
            next();
            if (!known(kind)) return;
        }
        show(kind, s.canBeReplaced() ? pos : pos.relative(face), look);
        say(Component.translatable("message.arcanum.mallet.kind", name(kind), MachinePattern.of(kind).plan.blocks()));
    }

    /** Положить чертёж. */
    public static void show(MachineKind k, BlockPos at, Direction f) {
        kind = k;
        master = at.immutable();
        facing = f;
        where = Minecraft.getInstance().level.dimension();
        since = Util.getMillis();
        wholeSince = 0;
        refresh();
        sound(at, "item.mallet.ghost", 0.8f, 1f);
    }

    private static void progress() {
        if (fit == null) return;
        int all = MachinePattern.of(kind).plan.blocks();
        say(fit.bad() > 0 ? Component.translatable("message.arcanum.mallet.wrong", name(kind), fit.right(), all, fit.bad())
                : Component.translatable("message.arcanum.mallet.progress", name(kind), fit.right(), all));
    }

    private static boolean inside(BlockPos pos) {
        return MachinePattern.block(kind).kind().bounds(master, facing).contains(Vec3.atCenterOf(pos));
    }

    /** Сверка с миром или null, если чертежа нет. */
    @Nullable
    static MachinePattern.Fit fit() {
        return master == null ? null : fit;
    }

    static long since() {
        return since;
    }

    // ---------- жизнь ----------

    private static void refresh() {
        ClientLevel level = Minecraft.getInstance().level;
        fit = master == null || level == null ? null : MachinePattern.of(kind).fit(level, master, facing);
        if (fit != null && fit.whole()) {
            if (wholeSince == 0) wholeSince = Util.getMillis();
        } else wholeSince = 0;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (master == null) return;
        if (mc.level == null || mc.player == null || mc.level.dimension() != where || mc.player.blockPosition().distManhattan(master) > FAR
                || mc.level.getBlockState(master).getBlock() instanceof MachineBlock) { // машина уже стоит — чертёж исполнен
            master = null;
            fit = null;
            return;
        }
        boolean was = fit != null && fit.whole();
        if (mc.level.getGameTime() % 4 == 0) refresh();
        if (fit == null || !fit.whole()) return;
        int c = MachinePattern.block(kind).kind().color;
        RandomSource r = mc.level.random;
        AABB box = kind.bounds(master, facing);
        if (!was) {
            sound(master, "item.mallet.ready", 0.9f, 1f);
            say(Component.translatable("message.arcanum.mallet.ready"));
            for (int i = 0; i < 26; i++) spark(mc.level, box, c, r, 0.05);
        }
        if (r.nextInt(2) == 0) spark(mc.level, box, c, r, 0.02);
    }

    /** Искра у стенки постройки. */
    private static void spark(ClientLevel level, AABB b, int c, RandomSource r, double up) {
        boolean along = r.nextBoolean(), low = r.nextBoolean();
        double u = r.nextDouble(), x = along ? Mth.lerp(u, b.minX, b.maxX) : low ? b.minX - 0.1 : b.maxX + 0.1, z = along ? low ? b.minZ - 0.1 : b.maxZ + 0.1 : Mth.lerp(u, b.minZ, b.maxZ);
        MagicLight.glow(level, r.nextInt(3) == 0 ? 0xFFFFFF : c, x, b.minY + 0.1 + r.nextDouble() * 1.2, z, 0, up * (0.5 + r.nextDouble()), 0, 0.7f);
    }

    // ---------- картинка ----------

    /** Чертёжные чернила: блок своего цвета, но прозрачный и чуть голубее. */
    private record Ink(VertexConsumer to, float red, float green, float blue, float alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor((int) (r * red), (int) (g * green), (int) (b * blue), (int) (a * alpha));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || master == null || fit == null || fit.whole()) return;
        Minecraft mc = Minecraft.getInstance();
        MachinePattern p = MachinePattern.of(kind);
        Vec3 cam = event.getCamera().getPosition();
        float t = (Util.getMillis() - since) / (1000f * UiMotion.slow), breath = 0.92f + 0.08f * Mth.sin(Util.getMillis() / 420f);
        int low = p.plan.height();
        for (int i = 0; i < fit.cells().length; i++) if (fit.cells()[i] != MachinePattern.State.RIGHT) low = Math.min(low, i / 9);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS);
        VertexConsumer vc = buffers.getBuffer(type);
        List<BlockPos> bad = new ArrayList<>();
        PoseStack pose = new PoseStack();
        for (int y = 0; y < p.plan.height(); y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            MachinePattern.State st = fit.cells()[BuildPlan.index(x, y, z)];
            if (st == MachinePattern.State.RIGHT) continue;
            BlockPos at = MachineKind.cell(master, facing, x, y, z);
            if (st != MachinePattern.State.MISSING) {
                bad.add(at);
                continue;
            }
            float in = Mth.clamp((t - 0.10f * y - 0.02f * BuildPlan.index(x, 0, z)) / 0.28f, 0, 1);
            if (in <= 0) continue;
            float near = Mth.clamp((float) ((Vec3.atCenterOf(at).distanceTo(cam) - 0.9) / 1.4), 0.12f, 1f); // стоя внутри чертежа, видно и дальше
            float a = (y == low ? 0.8f : 0.56f) * breath * in * near, s = 0.9f * (0.6f + 0.4f * out(in));
            pose.pushPose();
            pose.translate(at.getX() - cam.x + 0.5, at.getY() - cam.y + 0.5 + 0.25 * (1 - in), at.getZ() - cam.z + 0.5);
            pose.scale(s, s, s);
            pose.translate(-0.5f, -0.5f, -0.5f);
            Ink ink = new Ink(vc, 0.8f, 0.92f, 1f, a);
            mc.getBlockRenderer().renderSingleBlock(p.look(x, y, z, facing), pose, q -> ink, DeviceFx.FULL, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            pose.popPose();
        }
        buffers.endBatch(type);
        if (!bad.isEmpty()) red(bad, cam, 0.26f + 0.12f * Mth.sin(Util.getMillis() / 260f));
    }

    private static float out(float t) {
        float u = 1 - t;
        return 1 - u * u * u;
    }

    /** Чужой блок на чужом месте: красная плёнка поверх. */
    private static void red(List<BlockPos> cells, Vec3 cam, float alpha) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder fill = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        PoseStack pose = new PoseStack();
        for (BlockPos p : cells) OreSight.box(fill, pose, new AABB(p).inflate(0.012).move(-cam.x, -cam.y, -cam.z), 0xFF4A3C, alpha);
        BufferUploader.drawWithShader(fill.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }
}
