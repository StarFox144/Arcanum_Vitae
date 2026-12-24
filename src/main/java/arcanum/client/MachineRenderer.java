package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.essence.Essences;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineKind;
import arcanum.machine.logic.MachineMath;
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
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.ItemStackHandler;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

import java.util.List;
import java.util.Map;

/**
 * Большие машины (п. 4.132): кости двигаются по ходу работы, без ключевых кадров. У жерновов катки катятся по ложу без
 * проскальзывания; у горна дышат мехи, разгораются угли и поднимается расплав. Только что поставленная машина
 * складывается снизу вверх, часть за частью (кости p_*).
 */
public class MachineRenderer extends GeoBlockRenderer<MachineBlockEntity> {
    /** Порядок сборки: что встаёт за чем. */
    private static final Map<MachineKind, List<String>> PARTS = Map.of(
            MachineKind.MILLSTONES, List.of("p_base", "p_basin", "p_column", "p_rotor", "p_chalice", "stand"),
            MachineKind.FURNACE, List.of("p_base", "p_mouth", "p_course_0", "p_course_1", "p_course_2", "p_course_3", "p_course_4", "p_course_5", "p_neck", "p_crown", "p_bellows", "stand"));
    /** Каток катится по кругу радиуса 11, сам он радиуса 9,35. */
    private static final float ROLL = 11f / 9.35f;

    private float partial, power, turn;

    public MachineRenderer() {
        super(new Model());
    }

    private static final class Model extends GeoModel<MachineBlockEntity> {
        private static final Map<MachineKind, ResourceLocation[]> FILES = Map.of(MachineKind.MILLSTONES, files(MachineKind.MILLSTONES), MachineKind.FURNACE, files(MachineKind.FURNACE));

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
            items(be, f, light);
            if (be.kind() == MachineKind.FURNACE) fire(be, f);
            else mill(be, f);
            drop(be, f);
        } else {
            float t = be.bornAge(partial) / MachineMath.ASSEMBLE;
            f.ripple(be.kind().color, 0.6f * Mth.sin(Mth.PI * t), 8, 0.5f, 8 + 16, 24 + 12 * t);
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
            case "rotor" -> bone.setRotY(turn);
            case "roller_r" -> bone.setRotX(turn * ROLL);
            case "roller_l" -> bone.setRotX(-turn * ROLL);
            case "orb" -> {
                float k = be.help() / (float) MachineMath.HELP_CAPACITY;
                int c = Essences.color(be.getLevel().registryAccess(), be.helper());
                if (be.help() == 0) return;
                float s = 0.45f + 0.55f * k;
                bone.updateScale(s, s * (1 + 0.05f * Mth.sin(time(be) * 0.09f)), s);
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
            case "melt" -> {
                float rise = be.working() ? Mth.clamp(be.done(partial) * 3, 0, 1) : Mth.clamp(1 - be.sinceDone / 14f, 0, 1);
                if (rise <= 0.02f) return;
                bone.setPosY(-3.2f * (1 - rise));
                colour = 0xFF000000 | DeviceFx.mix(0xFF8A2E, 0xFFE29A, 0.5f + 0.3f * Mth.sin(time(be) * 0.13f));
                light = DeviceFx.FULL;
            }
            case "fold" -> bone.setScaleY(1 - 0.42f * press(be));
            case "board" -> bone.setPosY(-0.42f * 6.6f * press(be));
            default -> {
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
        float chase;
        if (be.kind() == MachineKind.MILLSTONES) {
            float a = new float[]{45, 90, 135, 225, 270, 315}[i] * Mth.DEG_TO_RAD;
            chase = Math.abs(Mth.sin(turn - a));
        } else chase = 0.5f + 0.5f * Mth.cos(turn * 0.9f - i * Mth.TWO_PI / 5);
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
            // сырьё кружит над цветком и к концу работы уходит в горловину
            float sink = be.working() ? k * k : 0;
            item(be, f, in, 0, 44.5f - 5.5f * sink + 0.5f * Mth.sin(t * 0.08f), 16, 9f * (1 - 0.75f * sink), t * 2.2f, 0, light);
            item(be, f, out, 0, 10.9f, -4.6f, 6.2f, 180, 76, light);
        } else {
            if (be.working() && k < 0.34f) item(be, f, in, 0, 20.4f - 5.4f * k / 0.34f, 2.4f, 6.5f * Mth.clamp(1.5f - k * 2.6f, 0, 1), t * 1.6f, 0, DeviceFx.FULL); // опускается и тонет в расплаве
            item(be, f, out, 0, 7.9f, -5.2f, 6.2f, 180, 88, light);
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
        f.halo(0xFF8A3C, 0.3f * k, 8, 59, 24, 9);
        if (be.sinceDone < 14) {
            float d = (be.sinceDone + partial) / 14f;
            f.halo(0xFFE2A8, 0.8f * (1 - d), 8, 14, 8 - 5, 12 + 14 * d);
        }
    }

    /** Свечение капли эссенции в чаше. */
    private void drop(MachineBlockEntity be, DeviceFx.F f) {
        if (be.help() <= 0) return;
        float k = be.help() / (float) MachineMath.HELP_CAPACITY;
        f.halo(Essences.color(be.getLevel().registryAccess(), be.helper()), 0.16f + 0.16f * k + (be.helped() ? 0.12f + 0.06f * Mth.sin(f.t * 5) : 0), 8 + 19.4f, 13.1f, 8 - 3.4f, 6 + 3 * k);
    }

    // ---------- видимость ----------

    @Override
    public AABB getRenderBoundingBox(MachineBlockEntity be) {
        return be.kind().bounds(be.getBlockPos(), be.facing()).inflate(1);
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
