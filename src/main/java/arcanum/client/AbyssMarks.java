package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.abyss.AbyssAltarBlock;
import arcanum.abyss.AbyssMarkBlockEntity;
import arcanum.abyss.AbyssSealBlock;
import arcanum.abyss.AbyssThreadBlock;
import arcanum.abyss.AbyssWellBlockEntity;
import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.client.DeviceFx.F;
import arcanum.core.Reg;
import arcanum.core.SigilArt.Element;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static arcanum.client.SigilShapes.fade;
import static arcanum.client.SigilShapes.fixed;

/** Колодец, воронка люка, нить домой, печать и дары на алтарях (п. 4.145). Координаты — пиксели блока, как в {@link DeviceFx}. */
final class AbyssMarks {
    private AbyssMarks() {}

    private static final ResourceLocation WHIRL = ArcanumMod.rl("textures/fx/whirl.png");
    private static final ResourceLocation SLEEPING = ArcanumMod.rl("block/abyss_seal"), AWAKE = ArcanumMod.rl("block/abyss_seal_awake"), BROKEN = ArcanumMod.rl("block/abyss_seal_broken");
    private static final float SEAL = 1.6f;
    private static final int VIOLET = 0x9A6BFF, PALE = 0xDCC8FF, GOLD = 0xF8D860;

    /** Рендер метки: воронке и нити нужен простор, остальным хватает блока. */
    record Renderer<T extends BlockEntity>(DeviceFx.Draw<T> draw, DeviceFx.Tick<T> tick) implements BlockEntityRenderer<T> {
        @Override
        public void render(T be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            DeviceFx.render(be, partial, pose, buffers, light, draw, tick);
        }

        @Override
        public AABB getRenderBoundingBox(T be) {
            BlockState s = be.getBlockState();
            return new AABB(be.getBlockPos()).inflate(2.5, 0, 2.5).expandTowards(0, s.is(Reg.ABYSS_THREAD.get()) ? 12 : s.is(Reg.ABYSS_RIFT.get()) ? 6 : 3, 0);
        }

        @Override
        public boolean shouldRenderOffScreen(T be) {
            return be.getBlockState().is(Reg.ABYSS_RIFT.get());
        }
    }

    // ---------- воронка ----------

    /** Диски один под другим: чем глубже, тем уже, быстрее и ярче, — сверху видна глубина. */
    private static void vortex(F f, float cx, float cz, float top, float depth, float r0, float r1, int n, float speed, float k) {
        for (int i = 0; i < n; i++) {
            float u = i / (n - 1f), r = Mth.lerp(u, r0, r1);
            disc(f, DeviceFx.mix(VIOLET, PALE, u * u), k * (0.28f + 0.5f * u), cx, top - depth * u, cz, r, -(f.t * speed * (22 + 60 * u) + i * 41));
        }
        f.pool(PALE, 0.55f * k + 0.12f * Mth.sin(f.t * 2.1f), cx, top - depth - 0.2f, cz, r1 * 1.5f);
    }

    private static void disc(F f, int rgb, float k, float cx, float y, float cz, float r, float deg) {
        f.pose.pushPose();
        f.pose.translate(cx, y, cz);
        f.pose.mulPose(Axis.YP.rotationDegrees(deg));
        f.pose.mulPose(Axis.XP.rotationDegrees(90));
        DeviceFx.flat(f.pose.last(), f.buffers.getBuffer(RenderType.eyes(WHIRL)), r, DeviceFx.scaled(rgb, k));
        f.pose.popPose();
    }

    static void well(AbyssWellBlockEntity be, F f) {
        float pull = AbyssArt.pull(be.getBlockPos(), f.level.getGameTime());
        vortex(f, 8, 8, 8.4f, 7.2f, 5.9f, 2.2f, 7, 1 + 2.5f * pull, 0.75f + 0.25f * pull);
        f.halo(VIOLET, 0.16f + 0.05f * Mth.sin(f.t * 1.3f) + 0.35f * pull, 8, 10, 8, 14 + 6 * pull);
        if (pull > 0) disc(f, VIOLET, 0.5f * pull, 8, 10.6f, 8, 14 + 8 * pull, -f.t * 160);
    }

    static void wellTick(AbyssWellBlockEntity be, F f, RandomSource rnd) {
        if (rnd.nextInt(5) != 0) return;
        float a = rnd.nextFloat() * Mth.TWO_PI;
        f.glow(rnd.nextInt(4) == 0 ? PALE : VIOLET, 8 + 9 * Mth.cos(a), 12 + 4 * rnd.nextFloat(), 8 + 9 * Mth.sin(a), -Mth.cos(a + 0.7f) * 0.02, -0.012, -Mth.sin(a + 0.7f) * 0.02, 0.6f);
    }

    // ---------- метки ----------

    /** Печать помнит, когда сменила настрой: пробуждается не рывком. */
    private record Since(AbyssSealBlock.Mood mood, long at) {}

    private static final Map<BlockEntity, Since> MOODS = new WeakHashMap<>();

    static void mark(AbyssMarkBlockEntity be, F f) {
        BlockState s = be.getBlockState();
        if (s.is(Reg.ABYSS_RIFT.get())) {
            vortex(f, 16, 16, 74, 62, 31, 9, 12, 1, 0.95f); // дно ямы четыре на четыре: середина — в углу блока
            f.halo(VIOLET, 0.35f, 16, 40, 16, 40);
        } else if (s.getBlock() instanceof AbyssSealBlock) {
            f.pose.pushPose();
            f.pose.translate(16, 0, 16); // блок — угловой из четырёх, кристалл — посреди возвышения
            f.pose.scale(SEAL, SEAL, SEAL);
            f.pose.translate(-8, 0, -8);
            seal(be, f, s.getValue(AbyssSealBlock.MOOD));
            f.pose.popPose();
        } else if (s.getBlock() instanceof AbyssAltarBlock) altar(be, f);
        else if (s.getBlock() instanceof AbyssThreadBlock) {
            f.pool(GOLD, 0.3f + 0.05f * Mth.sin(f.t * 1.4f), 8, 0.3f, 8, 13);
            f.halo(GOLD, 0.22f + 0.06f * Mth.sin(f.t * 1.4f), 8, 18, 8, 9);
        }
    }

    static void markTick(AbyssMarkBlockEntity be, F f, RandomSource rnd) {
        BlockState s = be.getBlockState();
        if (s.is(Reg.ABYSS_RIFT.get())) {
            if (rnd.nextInt(2) == 0) {
                float a = rnd.nextFloat() * Mth.TWO_PI, r = 20 + 9 * rnd.nextFloat();
                f.glow(rnd.nextInt(3) == 0 ? PALE : VIOLET, 16 + r * Mth.cos(a), 78 + 10 * rnd.nextFloat(), 16 + r * Mth.sin(a),
                        -Mth.cos(a + 0.8f) * 0.05, -0.07, -Mth.sin(a + 0.8f) * 0.05, 0.9f);
            }
        } else if (s.getBlock() instanceof AbyssSealBlock) {
            if (s.getValue(AbyssSealBlock.MOOD) != AbyssSealBlock.Mood.ACTIVE || rnd.nextInt(2) != 0) return;
            float a = rnd.nextFloat() * Mth.TWO_PI, r = 14 + 10 * rnd.nextFloat();
            f.glow(rnd.nextInt(3) == 0 ? PALE : VIOLET, 16 + r * Mth.cos(a), 1 + 3 * rnd.nextFloat(), 16 + r * Mth.sin(a), -Mth.cos(a) * 0.012, 0.045, -Mth.sin(a) * 0.012, 0.8f);
        } else if (s.getBlock() instanceof AbyssAltarBlock) {
            if (be.boon() == null || rnd.nextInt(6) != 0) return;
            float a = rnd.nextFloat() * Mth.TWO_PI;
            f.glow(color(be.boon()), 8 + 4 * Mth.cos(a), 14, 8 + 4 * Mth.sin(a), 0, 0.025, 0, 0.6f);
        } else if (s.getBlock() instanceof AbyssThreadBlock) thread((ClientLevel) f.level, be.getBlockPos(), rnd);
    }

    /** Кристалл печати: спит целым, в бою его ярусы расходятся и крутятся вразнобой, сломанный лежит осколками. */
    private static void seal(AbyssMarkBlockEntity be, F f, AbyssSealBlock.Mood mood) {
        long now = f.level.getGameTime();
        Since since = MOODS.get(be);
        if (since == null || since.mood != mood) MOODS.put(be, since = new Since(mood, since == null ? now - 100 : now));
        if (mood == AbyssSealBlock.Mood.BROKEN) {
            float[][] bits = {{8, 1.2f, 8, 2.2f, 1.2f, 1.5f, 20, 8}, {3.6f, 0.9f, 6, 1.2f, 0.9f, 1.6f, 70, -14}, {11.8f, 1, 4.8f, 1.5f, 1, 1.1f, -35, 12}, {11, 0.8f, 12, 1.1f, 0.8f, 1.7f, 15, 18},
                    {5, 0.7f, 12.2f, 0.9f, 0.7f, 0.9f, 50, 0}};
            for (float[] b : bits) {
                f.pose.pushPose();
                f.pose.translate(b[0], b[1], b[2]);
                f.pose.mulPose(Axis.YP.rotationDegrees(b[6]));
                f.pose.mulPose(Axis.ZP.rotationDegrees(b[7]));
                f.solid(BROKEN, -b[3], -b[4], -b[5], b[3], b[4], b[5]);
                f.pose.popPose();
            }
            f.pool(VIOLET, 0.1f, 8, 0.2f, 8, 10);
            return;
        }
        boolean active = mood == AbyssSealBlock.Mood.ACTIVE;
        float ease = Mth.clamp((now - since.at + (f.clock * 20 - (int) (f.clock * 20))) / 24f, 0, 1);
        ease = 1 - (1 - ease) * (1 - ease);
        float open = active ? ease : 1 - ease, beat = Math.max(0, 1 - Math.abs((f.t * 0.9f) % 1f - 0.15f) * 7);
        float[][] tiers = {{1.5f, 1, 3}, {3, 3, 5}, {4, 5, 10}, {3, 10, 12}, {1.5f, 12, 14}};
        for (int i = 0; i < tiers.length; i++) {
            float h = tiers[i][0], y0 = tiers[i][1], y1 = tiers[i][2], mid = (y0 + y1) / 2, half = (y1 - y0) / 2;
            float up = open * (4 + (i - 2) * 2.4f + 0.7f * Mth.sin(f.t * 2.2f + i * 1.3f)) + (1 - open) * 0.4f * Mth.sin(f.t * 0.9f);
            f.pose.pushPose();
            f.pose.translate(8, mid + up, 8);
            f.pose.mulPose(Axis.YP.rotationDegrees(45 + f.t * 12 + open * f.t * (i % 2 == 0 ? 70 : -95)));
            f.solid(open > 0.35f ? AWAKE : SLEEPING, -h, -half, -h, h, half, h, open > 0.35f ? DeviceFx.FULL : f.light);
            f.pose.popPose();
        }
        f.halo(VIOLET, 0.12f + open * (0.38f + 0.25f * beat), 8, 7.5f + 4 * open, 8, 11 + open * (7 + 4 * beat));
        if (open > 0.05f) {
            f.halo(PALE, open * (0.25f + 0.3f * beat), 8, 11.5f, 8, 6);
            disc(f, VIOLET, 0.6f * open, 8, 0.35f, 8, 17 * open, -f.t * 60);
            float wave = (f.t * 0.9f) % 1f;
            f.ripple(VIOLET, 0.45f * (1 - wave) * open, 8, 0.45f, 8, 8 + 26 * wave);
        }
    }

    static int color(Boon b) {
        return switch (b) {
            case MIGHT -> 0xFF9040;
            case SKIN -> 0xA8B6CA;
            case VIGOR -> 0xFF5468;
            case SPRING -> 0x6CE07C;
            case THIRST -> 0xD83048;
            case HASTE -> 0x9CF0DC;
            case THRIFT -> 0x5CB8FF;
            case GREED -> 0xFFD452;
        };
    }

    /** Дар парит над чашей лицом к игроку; вблизи видно имя, а под прицелом — что он даёт. */
    private static void altar(AbyssMarkBlockEntity be, F f) {
        Boon b = be.boon();
        if (b == null) return;
        Minecraft mc = Minecraft.getInstance();
        int rgb = color(b);
        float y = 23 + 1.1f * Mth.sin(f.t * 1.5f);
        f.pool(rgb, 0.4f, 8, 12.6f, 8, 6);
        f.halo(rgb, 0.42f + 0.08f * Mth.sin(f.t * 1.9f), 8, y, 8, 13);
        TextureAtlasSprite s = F.sprite(ArcanumMod.rl("item/abyss_boon_" + b.id));
        f.pose.pushPose();
        f.pose.translate(8, y, 8);
        f.pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        var vc = f.buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        float h = 6.5f;
        float[][] q = {{-h, h, s.getU0(), s.getV0()}, {-h, -h, s.getU0(), s.getV1()}, {h, -h, s.getU1(), s.getV1()}, {h, h, s.getU1(), s.getV0()}};
        for (float[] v : q) vc.addVertex(f.pose.last(), v[0], v[1], 0).setColor(-1).setUv(v[2], v[3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(DeviceFx.FULL).setNormal(f.pose.last(), 0, 1, 0);
        f.pose.popPose();
        if (mc.player == null) return;
        double d = mc.gameRenderer.getMainCamera().getPosition().distanceTo(Vec3.atCenterOf(be.getBlockPos()));
        if (d > 9) return;
        boolean aimed = mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(be.getBlockPos());
        text(f, mc.font, Component.translatable("abyss.arcanum.boon." + b.id), aimed ? 38.5f : 35, 0.42f, 0xFF000000 | DeviceFx.mix(rgb, 0xFFFFFF, 0.35f));
        if (aimed) text(f, mc.font, Component.translatable("abyss.arcanum.boon." + b.id + ".info"), 34, 0.3f, 0xFFF0ECFF);
    }

    private static void text(F f, Font font, Component c, float y, float scale, int argb) {
        f.pose.pushPose();
        f.pose.translate(8, y, 8);
        f.pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        f.pose.scale(scale, -scale, scale);
        font.drawInBatch8xOutline(c.getVisualOrderText(), -font.width(c) / 2f, -4, argb, 0xFF140C22, f.pose.last().pose(), f.buffers, DeviceFx.FULL);
        f.pose.popPose();
    }

    // ---------- нить домой ----------

    /** Золотой шнур со свода: свободный конец свернулся кольцами на полу, сам чуть качается. */
    private static void thread(ClientLevel level, BlockPos pos, RandomSource rnd) {
        if (rnd.nextInt(7) == 0) MagicLight.glow(level, GOLD, pos.getX() + 0.5 + (rnd.nextDouble() - 0.5) * 0.4, pos.getY() + 0.2 + rnd.nextDouble() * 2.5, pos.getZ() + 0.5 + (rnd.nextDouble() - 0.5) * 0.4, 0, 0.03, 0, 0.6f);
        if (level.getGameTime() % 10 != 0) return;
        String key = "abyss_thread" + pos.asLong();
        if (SigilFx.keep(key, 30)) return;
        int up = 1;
        while (up < 24 && level.getBlockState(pos.above(up)).getCollisionShape(level, pos.above(up)).isEmpty()) up++;
        double h = up;
        Vec3 foot = Vec3.atBottomCenterOf(pos);
        SigilShapes.Path path = (u, t) -> {
            if (u < 0.24) {
                double k = u / 0.24, a = k * 2.6 * Mth.TWO_PI, q = 0.46 - 0.3 * k;
                return foot.add(Math.cos(a) * q, 0.06 + 0.05 * k, Math.sin(a) * q);
            }
            double v = (u - 0.24) / 0.76, loose = 0.16 * Math.exp(-v * 9), sway = 0.1 * Math.sin(Math.PI * v), a = 2.6 * Mth.TWO_PI + v * 3;
            return foot.add(Math.cos(a) * loose + sway * Math.sin(t * 0.045 + v * 5), 0.11 + v * h, Math.sin(a) * loose + sway * Math.cos(t * 0.037 + v * 4));
        };
        List<SigilShapes.Shape> made = new ArrayList<>();
        for (boolean glow : new boolean[]{true, false}) {
            SigilShapes.Flow flow = new SigilShapes.Flow(level, fixed(foot.add(0, h / 2, 0)), (float) h / 2 + 1, 60, Element.GOLD, path, 90, 0.085f, (float) h + 5, 0.012f,
                    (t, left) -> 1f, (t, left) -> 0f, fade(8, 8, 1f), glow);
            flow.art = "sigil/cord";
            Minecraft.getInstance().particleEngine.add(flow);
            made.add(flow);
        }
        SigilFx.hold(key, made.toArray(new SigilShapes.Shape[0]));
    }
}
