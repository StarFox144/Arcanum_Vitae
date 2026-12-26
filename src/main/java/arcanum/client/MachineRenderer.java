package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.essence.Essences;
import arcanum.machine.AssemblyStandBlockEntity;
import arcanum.machine.Blueprint;
import arcanum.machine.BlueprintItem;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineKind;
import arcanum.machine.logic.ArmMath;
import arcanum.machine.logic.BuildPlan;
import arcanum.machine.OreCallerBlockEntity;
import arcanum.machine.ReaperBlockEntity;
import arcanum.machine.logic.MachineMath;
import arcanum.machine.logic.ReaperMath;
import arcanum.machine.logic.RigMath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.ItemStackHandler;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

import java.util.List;
import java.util.Map;

/**
 * Большие машины (п. 4.132, вид и движения — п. 4.139): кости двигаются по ходу работы, без ключевых кадров. У жерновов
 * катки катятся по ложу без проскальзывания и подскакивают на зерне, воронка трясётся, заслонка выпускает помол; у горна
 * дышат мехи, пляшет пламя, кипит тигель, а колпак трубы парит над дымом; руки стана и без дела находят себе занятие;
 * камни-зовы клонятся к колодцу, пока он тянет. Фонарь показывает, что с машиной. Только что поставленная машина
 * складывается снизу вверх, часть за частью (кости p_*).
 */
public class MachineRenderer extends GeoBlockRenderer<MachineBlockEntity> {
    /** Порядок сборки: что встаёт за чем. */
    private static final Map<MachineKind, List<String>> PARTS = Map.of(
            MachineKind.MILLSTONES, List.of("p_base", "p_basin", "p_column", "p_rotor", "p_chalice", "stand"),
            MachineKind.FURNACE, List.of("p_base", "p_mouth", "p_course_0", "p_course_1", "p_course_2", "p_course_3", "p_course_4", "p_course_5", "p_neck", "p_crown", "p_bellows", "stand"),
            MachineKind.ASSEMBLY, List.of("p_base", "p_table", "p_tray", "p_posts", "p_spool", "p_arms", "p_lectern", "stand"),
            MachineKind.CALLER, List.of("p_base", "p_well", "p_tray", "p_menhir_0", "p_menhir_1", "p_menhir_2", "p_sample", "stand", "p_bob"),
            MachineKind.REAPER, List.of("p_base", "p_mast", "p_bed", "p_tray", "p_seeds", "p_sheaf_0", "p_sheaf_1", "p_head", "stand", "p_sickle_0", "p_sickle_1", "p_sickle_2"));
    /** Каток катится по кругу радиуса 11, сам он радиуса 9. */
    private static final float ROLL = 11f / 9f;
    /** Плечи рук стана: x (по обе стороны), высота, глубина — как в GenArt. */
    private static final double SHOULDER_X = 18, SHOULDER_Y = 24, SHOULDER_Z = 28;

    private float partial, power, turn;
    /** Стан: позы правой и левой руки, раскрытие пальцев 0…1 и точки запястий (px модели). */
    private final ArmMath.Pose[] arms = new ArmMath.Pose[2];
    private final float[] grip = new float[2];
    private final double[][] wrist = new double[2][3];

    public MachineRenderer() {
        super(new Model());
    }

    private static final class Model extends GeoModel<MachineBlockEntity> {
        private static final Map<MachineKind, ResourceLocation[]> FILES = Map.of(MachineKind.MILLSTONES, files(MachineKind.MILLSTONES), MachineKind.FURNACE, files(MachineKind.FURNACE), MachineKind.ASSEMBLY, files(MachineKind.ASSEMBLY), MachineKind.CALLER, files(MachineKind.CALLER),
                MachineKind.REAPER, files(MachineKind.REAPER));

        private static ResourceLocation[] files(MachineKind k) {
            return new ResourceLocation[]{ArcanumMod.rl("geo/entity/" + k.id + ".geo.json"), ArcanumMod.rl("textures/entity/" + k.id + ".png"), ArcanumMod.rl("animations/entity/" + k.id + ".animation.json")};
        }

        @Override
        public ResourceLocation getModelResource(MachineBlockEntity be) {
            return FILES.get(be.kind())[0];
        }

        @Override
        public ResourceLocation getTextureResource(MachineBlockEntity be) {
            return FILES.get(be.kind())[1];
        }

        @Override
        public ResourceLocation getAnimationResource(MachineBlockEntity be) {
            return FILES.get(be.kind())[2];
        }
    }

    /** Один класс на все виды машин: тип блока-сущности у каждого свой. */
    @SuppressWarnings("unchecked")
    <T extends MachineBlockEntity> net.minecraft.client.renderer.blockentity.BlockEntityRenderer<T> as() {
        return (net.minecraft.client.renderer.blockentity.BlockEntityRenderer<T>) (Object) this;
    }

    /** Угол водила жерновов, рад. */
    static float turn(MachineBlockEntity be, float partial) {
        return Mth.lerp(partial, be.lastAngle, be.angle) * 0.095f;
    }

    /** Вдох мехов 0…1. */
    static float breath(MachineBlockEntity be, float partial) {
        return 0.5f + 0.5f * Mth.sin(Mth.lerp(partial, be.lastAngle, be.angle) * 0.17f);
    }

    @Override
    public void render(MachineBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        partial = partialTick;
        power = Mth.lerp(partialTick, be.lastPower, be.power);
        turn = turn(be, partialTick);
        if (be.getLevel() != null) light = net.minecraft.client.renderer.LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().above(be.kind().height)); // клетки машины сами непрозрачны для света
        if (be.kind() == MachineKind.ASSEMBLY) reach((AssemblyStandBlockEntity) be);
        super.render(be, partialTick, pose, buffers, light, overlay);
        if (be.getLevel() == null) return;
        float yRot = yRot(be);
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        pose.mulPose(Axis.YP.rotationDegrees(-yRot));
        pose.translate(-0.5f, 0f, -0.5f);
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        DeviceFx.F f = new DeviceFx.F(pose, buffers, light, be.getLevel(), be.getBlockPos(), partialTick, yRot);
        if (be.bornAge(partial) >= MachineMath.ASSEMBLE) {
            if (be instanceof AssemblyStandBlockEntity stand) bench(stand, f, light);
            else if (be instanceof OreCallerBlockEntity well) well(well, f, light);
            else if (be instanceof ReaperBlockEntity reaper) garden(reaper, f, light);
            else items(be, f, light);
            if (be.kind() == MachineKind.FURNACE) fire(be, f);
            else if (be.kind() == MachineKind.MILLSTONES) mill(be, f);
            drop(be, f);
        } else {
            float t = Mth.clamp(be.bornAge(partial) / MachineMath.ASSEMBLE, 0, 1);
            f.ripple(be.kind().color, 0.6f * Mth.sin(Mth.PI * t), 8, 0.5f, 8 + 16, 24 + 12 * t);
            husk(be, f, light);
        }
        pose.popPose();
    }

    static float yRot(MachineBlockEntity be) {
        return switch (be.facing()) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
    }

    // ---------- кости ----------

    @Override
    public void renderRecursively(PoseStack pose, MachineBlockEntity be, GeoBone bone, RenderType type, MultiBufferSource buffers, VertexConsumer buffer,
                                  boolean reRender, float partialTick, int light, int overlay, int colour) {
        String name = bone.getName();
        boolean done = be.sinceDone < 12;
        switch (name) {
            case "rotor" -> {
                bone.setRotY(turn);
                bone.setPosY(0.45f * Math.min(1, power * 1.6f) * Math.abs(Mth.sin(turn * 3.1f)) * (0.6f + 0.4f * Mth.sin(turn * 1.7f))); // катки переваливаются через зёрна
            }
            case "roller_r" -> bone.setRotX(turn * ROLL);
            case "roller_l" -> bone.setRotX(-turn * ROLL);
            case "orb" -> {
                float k = be.help() / (float) MachineMath.HELP_CAPACITY;
                int c = Essences.color(be.getLevel().registryAccess(), be.helper());
                if (be.help() == 0) return;
                float s = 0.45f + 0.55f * k;
                bone.updateScale(s, s * (1 + 0.05f * Mth.sin(time(be) * 0.09f)), s);
                bone.setRotY(time(be) * (be.helped() ? 0.12f : 0.025f));
                bone.setPosY(0.5f + 0.5f * Mth.sin(time(be) * 0.06f));
                colour = 0xFF000000 | DeviceFx.mix(c, 0xFFFFFF, 0.12f);
                light = DeviceFx.FULL;
            }
            case "heart" -> {
                float k = be.ether() / MachineMath.CAPACITY, blink = be.status() == MachineBlockEntity.Status.NO_ETHER ? 0.25f + 0.25f * Mth.sin(time(be) * 0.2f) : 0;
                colour = 0xFF000000 | DeviceFx.mix(DeviceFx.mix(0x4A3A48, 0x7FE4FF, Math.min(1, 0.2f + 0.8f * k)), 0xFF5A4A, blink);
                if (k > 0 || blink > 0) light = DeviceFx.FULL;
            }
            case "coals" -> {
                float k = Mth.clamp(power * 1.25f, 0, 1), v = 0.36f + 0.64f * k * (0.93f + 0.07f * Mth.sin(time(be) * 0.31f));
                int g = (int) (255 * v);
                colour = 0xFF000000 | g << 16 | g << 8 | g;
                if (k > 0.05f) light = DeviceFx.FULL;
            }
            case "lamp" -> { // фонарь: работает — цвет машины, ждёт — тёплый огонёк, не хватает эфира — мигает красным
                float t = time(be), k = 1;
                int c;
                switch (be.status()) {
                    case WORKING -> c = DeviceFx.mix(be.kind().color, 0xFFFFFF, 0.25f + 0.15f * Mth.sin(t * 0.2f));
                    case NO_ETHER -> {
                        c = 0xFF5A4A;
                        k = 0.45f + 0.55f * Math.max(0, Mth.sin(t * 0.2f));
                    }
                    case STOPPED -> {
                        c = 0x5A6074;
                        k = 0;
                    }
                    case IDLE, LISTENING -> {
                        c = be.ether() > 0.5f ? 0xF2D8A2 : 0x5A6074;
                        k = be.ether() > 0.5f ? 0.8f + 0.06f * Mth.sin(t * 0.07f) : 0;
                    }
                    default -> {
                        c = 0xFFB24A;
                        k = 0.6f + 0.4f * Mth.sin(t * 0.12f);
                    }
                }
                if (done) c = DeviceFx.mix(c, 0xFFFFFF, 0.8f * (1 - be.sinceDone / 12f));
                colour = 0xFF000000 | DeviceFx.mix(0x3A3E4C, c, Math.max(0.25f, k));
                if (k > 0) light = DeviceFx.FULL;
            }
            case "hopper" -> { // воронку потряхивает, сырьё осыпается вниз
                float k = Math.min(1, power * 1.6f), t = time(be);
                bone.setRotZ(0.022f * k * Mth.sin(t * 2.1f));
                bone.setRotX(0.018f * k * Mth.sin(t * 1.7f + 1));
                bone.setPosY(0.25f * k * Math.abs(Mth.sin(t * 1.05f)));
            }
            case "gate" -> { // заслонка подскакивает, когда высыпается помол, и дребезжит на ходу
                float k = (be.sinceDone + partial) / 16f;
                bone.setPosY((k < 1 ? 3.6f * Mth.sin(Mth.PI * Mth.sqrt(k)) : 0) + 0.18f * power * Math.abs(Mth.sin(time(be) * 1.3f)));
            }
            case "pot" -> { // кипит: тигель подрагивает на углях
                float k = be.working() ? Mth.clamp(be.done(partial) * 2, 0, 1) : 0, t = time(be);
                bone.setPosY(0.22f * k * Math.abs(Mth.sin(t * 0.9f)));
                bone.setRotZ(0.02f * k * Mth.sin(t * 1.1f));
            }
            case "lid" -> { // колпак: в покое закрывает трубу, в работе висит над дымом и вздрагивает от каждого толчка мехов
                float k = Mth.clamp(power * 2.2f, 0, 1), t = time(be), lift = k * k * (3 - 2 * k);
                bone.setPosY(lift * (4.2f + 0.5f * Mth.sin(t * 0.08f)) + 1.3f * press(be));
                bone.setRotY(turn * 0.35f);
                bone.setRotZ(0.05f * lift * Mth.sin(t * 0.11f));
                bone.setRotX(0.05f * lift * Mth.sin(t * 0.09f + 2));
            }
            case "plate" -> bone.setRotY(-turn * 1.2f);
            case "melt" -> {
                float rise = be.working() ? Mth.clamp(be.done(partial) * 3, 0, 1) : Mth.clamp(1 - be.sinceDone / 14f, 0, 1);
                if (rise <= 0.02f) return;
                bone.setPosY(-3.2f * (1 - rise));
                colour = 0xFF000000 | DeviceFx.mix(0xFF8A2E, 0xFFE29A, 0.5f + 0.3f * Mth.sin(time(be) * 0.13f));
                light = DeviceFx.FULL;
            }
            case "fold" -> bone.setScaleY(1 - 0.42f * press(be));
            case "board" -> bone.setPosY(-0.42f * 6f * press(be));
            case "spool" -> bone.setRotX(-turn * 1.4f);
            case "thread" -> {
                if (be.kind() == MachineKind.ASSEMBLY) {
                    colour = 0xFF000000 | DeviceFx.mix(0xE4ECFF, 0x9CC2FF, 0.35f + 0.35f * power);
                    if (be.ether() > 0.5f) light = DeviceFx.FULL;
                }
            }
            case "bob" -> { // отвес: висит в воздухе, кружится, а когда тянет — опускается к колодцу и дрожит
                float k = be.working() ? be.done(partial) : 0, pull = pull(k) * Math.min(1, power * 2);
                bone.setRotY(turn * 0.8f);
                bone.setPosY(0.6f * Mth.sin(time(be) * 0.05f) - 3.4f * pull + (done ? 2.6f * Mth.sin(Mth.PI * (be.sinceDone + partial) / 12f) : 0) + 0.12f * pull * Mth.sin(time(be) * 2.3f));
            }
            case "orbit" -> {
                bone.setRotY(-turn * 0.5f - time(be) * 0.006f);
                bone.setPosY(0.8f * Mth.sin(time(be) * 0.04f + 1.4f));
            }
            case "crystal" -> {
                float k = 0.25f * Math.min(1, be.ether() / 20f) + 0.75f * Math.min(1, power * 1.6f) * (0.86f + 0.14f * Mth.sin(time(be) * 0.23f));
                colour = 0xFF000000 | DeviceFx.mix(DeviceFx.mix(0x4C6A48, be.kind().color, k), 0xFFFFFF, done ? 0.5f * (1 - be.sinceDone / 12f) : 0);
                if (k > 0.03f) light = DeviceFx.FULL;
            }
            case "sheet" -> {
                if (be instanceof AssemblyStandBlockEntity stand && stand.print() == null) return;
            }
            default -> {
                if (be.kind() == MachineKind.ASSEMBLY) arm(bone, name);
                if (be.kind() == MachineKind.CALLER) stones(be, bone, name);
                if (be instanceof ReaperBlockEntity reaper) field(reaper, bone, name);
                if (name.startsWith("flame_")) { // языки пламени: у каждого свой ритм, мехи раздувают их выше
                    int i = name.charAt(6) - '0';
                    float k = Mth.clamp(power * 1.5f, 0, 1), t = time(be);
                    if (k < 0.04f) return;
                    float h = k * (0.72f + 0.2f * Mth.sin(t * 0.47f + i * 2.1f) + 0.12f * Mth.sin(t * 1.13f + i * 1.3f) + 0.35f * press(be)), w = 0.75f + 0.25f * k + 0.08f * Mth.sin(t * 0.8f + i);
                    bone.updateScale(w, h, w);
                    bone.setRotZ(0.1f * Mth.sin(t * 0.33f + i * 1.7f));
                    light = DeviceFx.FULL;
                }
                if (name.startsWith("mark_")) {
                    float k = mark(be, name.charAt(5) - '0');
                    int c = be.kind().color;
                    colour = 0xFF000000 | DeviceFx.mix(DeviceFx.mix(be.kind() == MachineKind.FURNACE ? 0x6A443C : 0x5E7088, c, Math.min(1, k)), 0xFFFFFF, done ? 0.45f * (1 - be.sinceDone / 12f) : 0.12f * k);
                    if (k > 0.06f) light = DeviceFx.FULL;
                }
            }
        }
        float age = be.bornAge(partial);
        if (age < MachineMath.ASSEMBLE) {
            List<String> parts = PARTS.get(be.kind());
            int i = parts.indexOf(name);
            if (i >= 0) {
                float k = MachineMath.part(age, i, parts.size());
                if (k <= 0.01f) return;
                pose.pushPose();
                pose.translate(0, (1 - k) * 0.9f, 0);
                float px = bone.getPivotX() / 16f, py = bone.getPivotY() / 16f, pz = bone.getPivotZ() / 16f;
                pose.translate(px, py, pz);
                if (!name.equals("p_mouth") && !name.equals("p_bellows") && !name.equals("p_basin")) pose.mulPose(Axis.YP.rotation((1 - k) * 1.1f)); // ярусы довинчиваются на место
                float s = Mth.clamp(0.35f + 0.65f * k, 0, 1.06f);
                pose.scale(s, s, s);
                pose.translate(-px, -py, -pz);
                super.renderRecursively(pose, be, bone, type, buffers, buffer, reRender, partialTick, light, overlay, colour);
                pose.popPose();
                return;
            }
        }
        super.renderRecursively(pose, be, bone, type, buffers, buffer, reRender, partialTick, light, overlay, colour);
    }

    // ---------- жнец ----------

    /** Где серп i и куда повёрнут: {x, y, z в px модели, поворот в радианах}. */
    static float[] sickle(ReaperBlockEntity be, int i, float t, float partial) {
        float[] h = ReaperMath.home(i, t);
        float k = be.working() && be.turn() == i && be.target() != null ? be.done(partial) : 0, r = ReaperMath.reach(k);
        h[3] = -h[3];
        if (r <= 0) return h;
        double[] to = be.aim();
        float s = ReaperMath.sweep(k), wide = 7 * Mth.sin(Mth.PI * s), a = s * Mth.TWO_PI * 1.25f + i;
        h[0] = Mth.lerp(r, h[0], (float) to[0]) + wide * Mth.cos(a);
        h[1] = Mth.lerp(r, h[1], (float) to[1]) + 13 * ReaperMath.arc(k);
        h[2] = Mth.lerp(r, h[2], (float) to[2]) + wide * Mth.sin(a);
        h[3] += k * 16;
        return h;
    }

    private void field(ReaperBlockEntity be, GeoBone bone, String name) {
        float t = time(be);
        if (name.startsWith("sprig_")) { // ростки качаются, каждый в свой срок
            int i = name.charAt(6) - '0';
            bone.setRotX(0.10f * Mth.sin(t * 0.045f + i * 1.7f));
            bone.setRotZ(0.07f * Mth.sin(t * 0.031f + i * 2.3f));
        } else if (name.startsWith("sepal_tip_")) bone.setRotX(bone.getInitialSnapshot().getRotX() - 0.10f * power * (0.5f + 0.5f * Mth.sin(t * 0.09f)));
        else if (name.startsWith("sickle_")) {
            float[] p = sickle(be, name.charAt(7) - '0', t, partial);
            bone.setPosX(p[0]);
            bone.setPosY(p[1] - 38);
            bone.setPosZ(p[2] - 16);
            bone.setRotY(p[3]);
            bone.setRotX(0.12f * Mth.sin(t * 0.05f + p[3]));
        }
    }

    /** Свет бутона, круг на поле под серпом, семена в ящике и урожай на лотке. */
    private void garden(ReaperBlockEntity be, DeviceFx.F f, int light) {
        int c = be.kind().color;
        float t = time(be), p = Math.min(1, power * 1.6f);
        if (p > 0.02f) f.halo(c, 0.16f * p, 8, 39, 24, 13);
        if (be.working() && be.target() != null) {
            float k = be.done(partial), s = ReaperMath.sweep(k);
            double[] to = be.aim();
            if (s > 0 && s < 1) f.ripple(c, 0.55f * Mth.sin(Mth.PI * s), 8 - (float) to[0], (float) to[1] - 5.4f, 8 + (float) to[2], 5 + 5 * s);
        }
        item(be, f, first(be.output()), 0, 9.4f, -4.5f, 7.5f, 180, 0, light);
        List<ItemStack> seeds = new java.util.ArrayList<>();
        for (int i = 0; i < be.input().getSlots(); i++) if (!be.input().getStackInSlot(i).isEmpty()) seeds.add(be.input().getStackInSlot(i));
        for (int i = 0; i < Math.min(3, seeds.size()); i++) item(be, f, seeds.get(i), 16.4f + 2.6f * i, 13.4f + 0.3f * Mth.sin(t * 0.06f + i * 2), -3.6f + 1.2f * (i % 2), 4.2f, 20 * i - 20, 0, light);
    }

    // ---------- Рудный зов: камни ----------

    /** Пока колодец тянет, камни-зовы клонятся к нему и гудят, а камешки у отвеса сбегаются ближе и вертятся. */
    private void stones(MachineBlockEntity be, GeoBone bone, String name) {
        boolean stone = name.startsWith("menhir_"), moon = name.startsWith("moon_");
        if (!stone && !moon) return;
        float t = time(be), k = be.working() ? pull(be.done(partial)) * Math.min(1, power * 2) : 0;
        int i = name.charAt(stone ? 7 : 5) - '0';
        if (stone) {
            float base = bone.getInitialSnapshot().getRotX();
            bone.setRotX(base * (1 + 0.45f * k) + 0.006f * Mth.sin(t * 0.045f + i * 2) + 0.006f * k * Mth.sin(t * 2.3f + i * 2));
        } else {
            float a = (72 * i + 20) * Mth.DEG_TO_RAD, d = 3.4f * k;
            bone.setPosX(-d * Mth.sin(a));
            bone.setPosZ(d * Mth.cos(a));
            bone.setPosY(0.9f * Mth.sin(t * 0.06f + i * 1.3f));
            bone.setRotY(bone.getInitialSnapshot().getRotY() + t * 0.012f * (i % 2 == 0 ? 1 : -1) + turn * 0.6f);
            bone.setRotX(0.35f * Mth.sin(t * 0.021f + i));
        }
    }

    // ---------- стан: руки ----------

    /** Кость руки: плечо, предплечье, кисть, пальцы. */
    private void arm(GeoBone bone, String name) {
        int h = name.contains("_r") ? 0 : 1;
        ArmMath.Pose p = arms[h];
        if (p == null) return;
        if (name.equals("arm_r") || name.equals("arm_l")) {
            bone.setRotX(p.pitch());
            bone.setRotY(p.yaw());
        } else if (name.equals("fore_r") || name.equals("fore_l")) bone.setRotX(p.elbow());
        else if (name.equals("hand_r") || name.equals("hand_l")) bone.setRotX(p.hand());
        else if (name.startsWith("finger_")) bone.setRotX(bone.getInitialSnapshot().getRotX() * (0.3f + 1.0f * grip[h]));
    }

    /** Что лежит на столе: разные детали чертежа, не больше шести. */
    private static List<ItemStack> parts(AssemblyStandBlockEntity be) {
        Blueprint b = be.print();
        List<ItemStack> all = b == null ? List.of() : BlueprintItem.counted(b.grid());
        return all.size() > 6 ? all.subList(0, 6) : all;
    }

    /** Место детали i из n: у края стола — и к середине по мере u; дугой вверх. */
    private static double[] spot(int i, int n, float u) {
        double a = Math.PI * 2 * (i + 0.5) / n + (n == 1 ? -0.7 : 0), e = ArmMath.ease(u), r = 8.6 * (1 - e);
        return new double[]{r * Math.sin(a), 18.0 + 4.2 * Math.sin(Math.PI * u), 16 - r * Math.cos(a)};
    }

    /** Насколько сильно отвес тянет: к концу работы сильнее, с отдачей в конце. */
    private static float pull(float k) {
        return Mth.clamp(k * 1.4f, 0, 1) * Mth.clamp((1 - k) / 0.05f, 0, 1);
    }

    /** Колодец: свет со дна, волны вверх, глыба всплывает к отвесу и улетает на лоток; у входа — образцы. */
    private void well(OreCallerBlockEntity be, DeviceFx.F f, int light) {
        int c = be.kind().color;
        float t = time(be), k = be.working() ? be.done(partial) : 0, p = Math.min(1, power * 1.6f);
        boolean ear = be.status() == MachineBlockEntity.Status.LISTENING;
        float low = Math.max(p * 0.6f, ear ? 0.22f + 0.1f * Mth.sin(t * 0.16f) : 0);
        if (low > 0.01f) f.pool(c, low, 8, 3.2f, 24, 12);
        if (ear) for (int i = 0; i < 2; i++) { // слушает: редкие круги уходят вглубь
            float u = (t * 0.018f + i * 0.5f) % 1;
            f.ripple(c, 0.4f * Mth.sin(Mth.PI * u), 8, 13.8f - 10.4f * u, 24, 10.4f - 3 * u);
        }
        if (p > 0.02f) for (int i = 0; i < 3; i++) { // тянет: круги поднимаются к отвесу и сужаются
            float u = (t * 0.03f + i / 3f) % 1;
            f.ripple(c, 0.45f * p * Mth.sin(Mth.PI * u), 8, 4 + 22 * u, 24, 9.6f - 7 * u);
        }
        BlockState ore = be.working() && be.ore() != null ? be.ore() : null;
        float rise = RigMath.rise(k);
        if (ore != null && rise > 0) block(f, ore, 0, -3 + 22 * rise, 16, 8.6f, t * 3.2f, 7 * Mth.sin(t * 0.11f), light);
        float fly = (be.sinceDone + partial) / 12f;
        if (fly < 1 && be.shown != null) {
            float e = ArmMath.ease(fly);
            block(f, be.shown, 0, Mth.lerp(e, 19, 12) + 7 * Mth.sin(Mth.PI * e), Mth.lerp(e, 16, -3.6f), Mth.lerp(e, 8.6f, 5), t * 3.2f * (1 - e), 0, light);
            f.ripple(DeviceFx.mix(c, 0xFFFFFF, 0.4f), 0.6f * (1 - fly), 8, 14, 24, 9 + 9 * fly);
        } else item(be, f, first(be.output()), 0, 12.2f, -3.8f, 7.5f, 180, 0, light);
        if (p > 0.02f) f.halo(c, 0.16f * p, 8, 31, 24, 15);
        List<ItemStack> samples = new java.util.ArrayList<>();
        for (int i = 0; i < be.input().getSlots(); i++) if (!be.input().getStackInSlot(i).isEmpty()) samples.add(be.input().getStackInSlot(i));
        if (!samples.isEmpty()) item(be, f, samples.get((int) (t / 50) % samples.size()), 19, 12.8f + 0.4f * Mth.sin(t * 0.07f), -3, 5, t * 1.8f, 0, light);
    }

    /** Блоки постройки вздрагивают от удара, срываются с места и по спирали уходят в растущую машину. */
    private void husk(MachineBlockEntity be, DeviceFx.F f, int light) {
        float age = be.bornAge(partial) + BuildPlan.MERGE;
        int n = 0;
        for (int y = 0; y < be.kind().height; y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            BlockState s = be.husk(BuildPlan.index(x, y, z));
            if (s == null) continue;
            float u = BuildPlan.flight(age, x, y, z);
            if (u >= 1) continue;
            n++;
            float wait = Mth.clamp(age / BuildPlan.start(x, y, z), 0, 1), e = ArmMath.ease(u), a = 2.2f * e, c = Mth.cos(a), q = Mth.sin(a);
            float jolt = u > 0 ? 0 : 0.5f * wait * Mth.sin(age * 2.6f + x * 2 + z + y);
            float dx = x * 16 * (1 - e), dz = (z - 1) * 16 * (1 - e);
            block(f, s, dx * c - dz * q + jolt * 0.5f, y * 16 + 8 + 13 * Mth.sin(Mth.PI * Math.min(1, u * 1.1f)) + (u > 0 ? 0 : wait * 0.7f), 16 + dx * q + dz * c,
                    16 * (1 - e) + (u > 0 ? 0 : -0.35f * wait), -150 * e, 24 * e * (x == 0 ? 1 : x), light);
        }
        if (n == 0) return;
        float k = Mth.clamp(age / 6, 0, 1) * Mth.clamp(n / 6f, 0, 1);
        f.halo(be.kind().color, 0.4f * k, 8, 20, 24, 26);
        f.pool(be.kind().color, 0.7f * k, 8, 0.6f, 24, 30);
    }

    /** Глыба: настоящий блок, середина в точке модели. */
    private static void block(DeviceFx.F f, BlockState state, float x, float y, float z, float size, float yaw, float roll, int light) {
        PoseStack pose = f.pose;
        pose.pushPose();
        pose.translate(8 - x, y, 8 + z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.scale(size, size, size);
        pose.translate(-0.5f, -0.5f, -0.5f);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, pose, f.buffers, light, OverlayTexture.NO_OVERLAY, net.neoforged.neoforge.client.model.data.ModelData.EMPTY, null);
        pose.popPose();
    }

    /** Чья это деталь: правая рука берёт с правой половины стола. */
    private static int side(int i, int n) {
        return spot(i, n, 0)[0] >= 0 ? 0 : 1;
    }

    private static final double HOLD = 8.2; // от запястья до кончиков пальцев

    /** Куда тянется каждая рука при доле работы k. */
    private void reach(AssemblyStandBlockEntity be) {
        int n = Math.max(1, parts(be).size());
        float k = be.working() ? be.done(partial) : 0, t = time(be), blend = ArmMath.ease(Math.min(1, power / 0.35f));
        for (int h = 0; h < 2; h++) {
            double s = h == 0 ? 1 : -1;
            double[] rest = {s * 13.2, 26.2 + 0.35 * Math.sin(t * 0.05 + h * 2), 13.5}, up = {s * 9, 29.5, 13}, at = up;
            float g = 1, idle = 0.55f;
            // без дела: то протрёт сукно, то заглянет в чертёж, то побарабанит пальцами
            float u = (t + h * 150) % 300;
            if (u < 80) {
                double[] wipe = over(s * 5 + 3.4 * Math.cos(u * 0.22), 17.8, 13 + 3.4 * Math.sin(u * 0.22), 0);
                rest = mix(rest, wipe, ArmMath.ease(u / 14) * ArmMath.ease((80 - u) / 14));
                idle = Mth.lerp(ArmMath.ease(u / 14) * ArmMath.ease((80 - u) / 14), 0.55f, 0.95f);
            } else if (u > 150 && u < 230 && h == 0 && be.print() != null) {
                float k0 = ArmMath.ease((u - 150) / 16) * ArmMath.ease((230 - u) / 16);
                rest = mix(rest, new double[]{17, 27 + 0.5 * Math.sin(u * 0.3), 2.5 + 1.2 * Math.sin(u * 0.13)}, k0);
                idle = Mth.lerp(k0, 0.55f, 0.2f);
            } else if (u > 170 && u < 215) idle = 0.55f + 0.35f * Mth.sin(u * 0.9f) * ArmMath.ease((u - 170) / 8) * ArmMath.ease((215 - u) / 8);
            if (k >= ArmMath.GATHER) { // шьют: кружат над серединой навстречу друг другу
                float q = Math.min(1, (k - ArmMath.GATHER) / (ArmMath.SEW - ArmMath.GATHER));
                double a = q * Math.PI * 5 + (h == 0 ? 0 : Math.PI);
                double[] sew = {4.4 * Math.cos(a), 18.6 + HOLD + 1.6 * Math.sin(a * 2 + h), 16 - 4.4 * Math.sin(a) * (h == 0 ? 1 : 1)};
                float in = ArmMath.ease(q * 6), out = ArmMath.ease((k - ArmMath.SEW) / (1 - ArmMath.SEW));
                at = mix(mix(over(0, 18, 16, s * 1.8), sew, in), up, out);
                g = 0.15f + 0.85f * out;
            } else {
                double[] from = up;
                float left = 0;
                boolean set = false;
                for (int i = 0; i < n && !set; i++) {
                    if (side(i, n) != h) continue;
                    float w = ArmMath.GATHER / n, start = i * w, end = start + w;
                    if (k < start) { // идёт за следующей
                        double[] p = spot(i, n, 0);
                        at = mix(from, over(p[0], p[1], p[2], 0), ArmMath.ease((k - left) / Math.max(1e-3f, start - left)));
                        set = true;
                    } else if (k < end) { // несёт
                        double[] p = spot(i, n, (k - start) / w);
                        at = over(p[0], p[1], p[2], 0);
                        g = 0.1f + 0.9f * Math.max(0, 1 - (k - start) / w * 5);
                        set = true;
                    } else {
                        from = over(0, 18, 16, 0);
                        left = end;
                    }
                }
                if (!set) at = mix(from, over(0, 18, 16, s * 1.8), ArmMath.ease((k - left) / Math.max(1e-3f, ArmMath.GATHER - left)));
            }
            wrist[h] = mix(rest, at, blend);
            grip[h] = Mth.lerp(blend, idle, g);
            arms[h] = ArmMath.solve(wrist[h][0] - s * SHOULDER_X, wrist[h][1] - SHOULDER_Y, wrist[h][2] - SHOULDER_Z);
        }
    }

    private static double[] over(double x, double y, double z, double dx) {
        return new double[]{x + dx, y + HOLD, z};
    }

    private static double[] mix(double[] a, double[] b, double k) {
        double t = Mth.clamp(k, 0, 1);
        return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    /** Точка модели → координаты позы (x зеркален). */
    private static net.minecraft.world.phys.Vec3 px(double x, double y, double z) {
        return new net.minecraft.world.phys.Vec3(8 - x, y, 8 + z);
    }

    /** Стол: детали съезжаются в середину, руки сшивают их нитью с катушки, готовое улетает на лоток. */
    private void bench(AssemblyStandBlockEntity be, DeviceFx.F f, int light) {
        List<ItemStack> parts = parts(be);
        Blueprint print = be.print();
        boolean work = be.working();
        float k = work ? be.done(partial) : 0, t = time(be);
        int n = parts.size();
        for (int i = 0; i < n; i++) {
            if (!work && !has(be, parts.get(i))) continue;
            float u = work ? ArmMath.carried(k, i, n) : 0, end = ArmMath.GATHER * (i + 1) / n;
            double[] p = spot(i, n, u);
            float size = 5.6f * (u >= 1 ? 1 - Mth.clamp((k - end) / 0.12f, 0, 0.45f) - Mth.clamp((k - 0.66f) / 0.16f, 0, 0.6f) : 1);
            item(be, f, parts.get(i), (float) p[0], (float) p[1] + 0.05f * i, (float) p[2], size, i * 137f, 90, light);
        }
        if (print != null) item(be, f, print.result(), 19, 19.6f + 0.4f * Mth.sin(t * 0.07f), -1, 4.6f, t * 1.8f, 0, DeviceFx.FULL); // образ над чертежом
        int c = be.kind().color;
        if (work && k > ArmMath.GATHER) {
            float q = Mth.clamp((k - ArmMath.GATHER) / (ArmMath.SEW - ArmMath.GATHER), 0, 1), fade = Mth.clamp(q * 8, 0, 1) * Mth.clamp((1 - k) / 0.05f, 0, 1);
            for (int h = 0; h < 2; h++) {
                var tip = px(wrist[h][0], wrist[h][1] - HOLD + 0.6, wrist[h][2]);
                ThreadFx.draw(f.pose, f.buffers, px(h == 0 ? 3.4 : -3.4, 29.4, 24.2), tip, 1.2, 12, 0.16f, c, t * 0.6f, fade);
                ThreadFx.draw(f.pose, f.buffers, tip, px(0, 18.6 + 2.2 * q, 16), -0.7, 6, 0.13f, c, t * 0.6f, fade);
            }
            f.halo(c, 0.42f * fade, 8, 20.5f, 24, 8 + 3 * q);
            if (print != null) item(be, f, print.result(), 0, 18.6f + 2.6f * q, 16, 7.4f * ArmMath.ease((q - 0.3f) / 0.6f), 40 + 320 * ArmMath.ease(q), 0, light);
        }
        float fly = (be.sinceDone + partial) / 11f;
        if (fly < 1 && print != null) { // готовое — дугой на лоток
            float e = ArmMath.ease(fly);
            item(be, f, print.result(), 0, Mth.lerp(e, 21.2f, 8.4f) + 5 * Mth.sin(Mth.PI * e), Mth.lerp(e, 16, -4), Mth.lerp(e, 7.4f, 6), 180, 73 * e, light);
        } else item(be, f, first(be.output()), 0, 7.8f, -4, 6f, 180, 73, light);
        if (fly < 1.3f) f.ripple(DeviceFx.mix(c, 0xFFFFFF, 0.4f), 0.5f * (1 - fly / 1.3f), 8, 17.6f, 24, 4 + 8 * fly);
        if (power > 0.02f) f.halo(c, 0.12f * power, 8, 35, 24 + 12, 15);
    }

    private static boolean has(AssemblyStandBlockEntity be, ItemStack part) {
        for (int i = 0; i < be.input().getSlots(); i++) if (ItemStack.isSameItem(be.input().getStackInSlot(i), part)) return true;
        return false;
    }

    private float time(MachineBlockEntity be) {
        return be.getLevel().getGameTime() % 72000L + partial;
    }

    /** Мехи: медленный вдох, быстрый толчок; без работы стоят раздутые. */
    private float press(MachineBlockEntity be) {
        float b = breath(be, partial);
        return Math.min(1, power * 1.6f) * b * b;
    }

    /** Свет знака: у жерновов вспыхивает тот, мимо которого идёт каток, у горна огонь бежит вокруг горла. */
    private float mark(MachineBlockEntity be, int i) {
        float rest = be.ether() > 0.5f ? 0.45f + 0.07f * Mth.sin(time(be) * 0.05f + i * 1.7f) : 0;
        if (power <= 0.01f) return rest;
        float a = new float[]{45, 90, 135, 225, 270, 315}[i] * Mth.DEG_TO_RAD;   // по стенам, кроме передней
        float chase = be.kind() == MachineKind.MILLSTONES ? Math.abs(Mth.sin(turn - a)) : 0.5f + 0.5f * Mth.cos(turn * 0.9f - a);
        return Math.max(rest, rest + (0.6f * chase * chase + 0.12f) * Math.min(1, power * 1.5f));
    }

    // ---------- свет, пар, предметы ----------

    private static ItemStack first(ItemStackHandler h) {
        for (int i = 0; i < h.getSlots(); i++) if (!h.getStackInSlot(i).isEmpty()) return h.getStackInSlot(i);
        return ItemStack.EMPTY;
    }

    private void item(MachineBlockEntity be, DeviceFx.F f, ItemStack stack, float x, float y, float z, float size, float yaw, float pitch, int light) {
        if (stack.isEmpty() || size <= 0.05f) return;
        PoseStack pose = f.pose;
        pose.pushPose();
        pose.translate(8 - x, y, 8 + z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.scale(size, size, size);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, pose, f.buffers, be.getLevel(), 0);
        pose.popPose();
    }

    private void items(MachineBlockEntity be, DeviceFx.F f, int light) {
        ItemStack in = first(be.input()), out = first(be.output());
        float t = time(be), k = be.done(partial);
        if (be.kind() == MachineKind.MILLSTONES) {
            // сырьё кружит над воронкой и к концу работы уходит в горловину
            float sink = be.working() ? k * k : 0;
            item(be, f, in, 0, 48.5f - 6.5f * sink + 0.5f * Mth.sin(t * 0.08f), 16, 9f * (1 - 0.7f * sink), t * 2.2f, 0, light);
            item(be, f, out, 0, 8.7f, -6, 6f, 180, 76, light);
        } else {
            if (be.working() && k < 0.34f) item(be, f, in, 0, 20.4f - 5.4f * k / 0.34f, 2.4f, 6.5f * Mth.clamp(1.5f - k * 2.6f, 0, 1), t * 1.6f, 0, DeviceFx.FULL); // опускается и тонет в расплаве
            item(be, f, out, 0, 5.4f, -4.8f, 6.2f, 180, 90, light);
        }
    }

    private void mill(MachineBlockEntity be, DeviceFx.F f) {
        int c = be.kind().color;
        if (power > 0.02f) {
            f.ripple(c, 0.28f * power, 8, 11.3f, 24, 17.5f + 0.7f * Mth.sin(f.t * 2.2f));
            f.halo(c, 0.10f * power, 8, 16, 24, 26);
        }
        if (be.sinceDone < 14) {
            float k = (be.sinceDone + partial) / 14f;
            f.ripple(DeviceFx.mix(c, 0xFFFFFF, 0.4f), 0.5f * (1 - k), 8, 11.5f, 24, 8 + 13 * k);
        }
    }

    private void fire(MachineBlockEntity be, DeviceFx.F f) {
        if (power <= 0.01f) return;
        float b = breath(be, partial), k = Math.min(1, power * 1.3f) * (0.8f + 0.12f * b + 0.05f * Mth.sin(f.t * 9.1f) + 0.03f * Mth.sin(f.t * 23f));
        f.halo(0xFF7A2C, 0.6f * k, 8, 15f, 8 + 6.5f, 17); // зарево за тиглем: сам он остаётся тёмным силуэтом
        f.halo(0xFFC46A, 0.34f * k, 8, 8.4f, 8 - 3.4f, 7);
        f.pool(0xFF7A2C, 0.3f * k, 8, 0.4f, 8 - 13, 24); // отсвет на полу перед устьем
        f.halo(0xFF8A3C, 0.3f * k, 8, 55, 24, 11);
        if (be.sinceDone < 14) {
            float d = (be.sinceDone + partial) / 14f;
            f.halo(0xFFE2A8, 0.8f * (1 - d), 8, 14, 8 - 5, 12 + 14 * d);
        }
    }

    /** Свечение капли эссенции в чаше. */
    private void drop(MachineBlockEntity be, DeviceFx.F f) {
        if (be.help() <= 0) return;
        float k = be.help() / (float) MachineMath.HELP_CAPACITY;
        f.halo(Essences.color(be.getLevel().registryAccess(), be.helper()), 0.16f + 0.16f * k + (be.helped() ? 0.12f + 0.06f * Mth.sin(f.t * 5) : 0), 8 + 20, 13.5f, 8 - 4, 6 + 3 * k);
    }

    // ---------- видимость ----------

    @Override
    public AABB getRenderBoundingBox(MachineBlockEntity be) {
        return be instanceof ReaperBlockEntity reaper ? reaper.field() : be.kind().bounds(be.getBlockPos(), be.facing()).inflate(1);
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
