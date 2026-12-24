package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.machine.ThreadReelBlockEntity;
import arcanum.machine.logic.ArmMath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

/** Нитевод (п. 4.133): катушка крутится, пока по нити едут вещи; нить провисает между глазками, вещи качаются на ней. */
public class ThreadReelRenderer extends GeoBlockRenderer<ThreadReelBlockEntity> {
    static final int COLOR = 0xA9C8FF;

    public ThreadReelRenderer() {
        super(new GeoModel<>() {
            private static final ResourceLocation GEO = ArcanumMod.rl("geo/entity/thread_reel.geo.json"), TEXTURE = ArcanumMod.rl("textures/entity/thread_reel.png"),
                    ANIMATION = ArcanumMod.rl("animations/entity/thread_reel.animation.json");

            @Override
            public ResourceLocation getModelResource(ThreadReelBlockEntity be) {
                return GEO;
            }

            @Override
            public ResourceLocation getTextureResource(ThreadReelBlockEntity be) {
                return TEXTURE;
            }

            @Override
            public ResourceLocation getAnimationResource(ThreadReelBlockEntity be) {
                return ANIMATION;
            }
        });
    }

    /** Модель стоит на полу; на стене и потолке её верх смотрит от опоры. */
    @Override
    protected void rotateBlock(Direction facing, PoseStack pose) {
        pose.translate(0, 0.5f, 0);
        pose.mulPose(facing.getRotation());
        pose.translate(0, -0.5f, 0);
    }

    @Override
    public void renderRecursively(PoseStack pose, ThreadReelBlockEntity be, GeoBone bone, RenderType type, MultiBufferSource buffers, VertexConsumer buffer,
                                  boolean reRender, float partialTick, int light, int overlay, int colour) {
        if (bone.getName().equals("bobbin")) bone.setRotX(Mth.lerp(partialTick, be.lastSpin, be.spin));
        if (bone.getName().equals("thread")) {
            if (be.target() != null || be.leader() >= 0) light = DeviceFx.FULL;
            colour = 0xFF000000 | DeviceFx.mix(0xFFFFFF, COLOR, 0.3f);
        }
        super.renderRecursively(pose, be, bone, type, buffers, buffer, reRender, partialTick, light, overlay, colour);
    }

    @Override
    public void render(ThreadReelBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        super.render(be, partial, pose, buffers, light, overlay);
        if (be.getLevel() == null) return;
        BlockPos pos = be.getBlockPos();
        Vec3 o = Vec3.atLowerCornerOf(pos), a = ThreadReelBlockEntity.eye(pos, be.facing()).subtract(o);
        float t = be.getLevel().getGameTime() % 72000L + partial;
        if (!be.filter().isEmpty()) { // образец висит над глазком
            Vec3 at = a.add(Vec3.atLowerCornerOf(be.facing().getNormal()).scale(0.2));
            item(be, be.filter(), at, 0.24f, t * 1.4f, pose, buffers, light);
        }
        if (be.leader() >= 0 && be.getLevel().getEntity(be.leader()) instanceof Player p) {
            Vec3 b = hand(p, partial).subtract(o);
            double len = a.distanceTo(b);
            ThreadFx.draw(pose, buffers, a, b, 0.12 + len * 0.05, pieces(len), 0.018f, COLOR, t * 0.35f, len > ThreadReelBlockEntity.REACH ? 0.2f : 1);
        }
        if (be.target() == null) return;
        var other = be.getLevel().getBlockState(be.target());
        if (!other.hasProperty(arcanum.machine.ThreadReelBlock.FACING)) return;
        Vec3 b = ThreadReelBlockEntity.eye(be.target(), other.getValue(arcanum.machine.ThreadReelBlock.FACING)).subtract(o);
        double len = a.distanceTo(b), sag = ArmMath.sag(len);
        boolean busy = !be.rides().isEmpty();
        ThreadFx.draw(pose, buffers, a, b, sag, pieces(len), 0.02f, COLOR, busy ? t * 0.3f : t * 0.08f, busy ? 1 : 0.45f);
        int time = be.time(), i = 0;
        for (var r : be.rides()) {
            float k = Math.min(1, (r.age + (r.age < time ? partial : 0)) / time);
            Vec3 at = ThreadFx.at(a, b, sag, k).subtract(0, 0.13, 0);
            float grow = Mth.clamp(Math.min(k * 8, r.age >= time ? 1 : (1 - k) * 8 + 0.35f), 0, 1);
            BlockPos on = BlockPos.containing(o.add(at));
            item(be, r.stack, at, 0.42f * grow, t * 2.4f + 50 * i++, pose, buffers, LevelRenderer.getLightColor(be.getLevel(), on));
        }
    }

    private static int pieces(double len) {
        return Mth.clamp((int) (len * 6), 8, 96);
    }

    /** Рука, что держит конец нити; у себя от первого лица — перед глазами, справа внизу. */
    private static Vec3 hand(Player p, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (p == mc.player && mc.options.getCameraType().isFirstPerson()) {
            Vec3 look = p.getViewVector(partial), right = look.cross(new Vec3(0, 1, 0)).normalize();
            return p.getEyePosition(partial).add(look.scale(0.75)).add(right.scale(0.6)).subtract(right.cross(look).scale(0.47));
        }
        float yaw = Mth.lerp(partial, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
        return p.getPosition(partial).add(-Mth.cos(yaw) * 0.38 - Mth.sin(yaw) * 0.25, 0.82, -Mth.sin(yaw) * 0.38 + Mth.cos(yaw) * 0.25);
    }

    private static void item(ThreadReelBlockEntity be, ItemStack stack, Vec3 at, float size, float yaw, PoseStack pose, MultiBufferSource buffers, int light) {
        if (stack.isEmpty() || size < 0.02f) return;
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.scale(size, size, size);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, pose, buffers, be.getLevel(), 0);
        pose.popPose();
    }

    /** Нить видна, даже если сам нитевод за кадром. */
    @Override
    public AABB getRenderBoundingBox(ThreadReelBlockEntity be) {
        AABB box = new AABB(be.getBlockPos()).inflate(be.leader() >= 0 ? ThreadReelBlockEntity.REACH + 4 : 1);
        return be.target() == null ? box : box.minmax(new AABB(be.target()).inflate(1));
    }

    @Override
    public int getViewDistance() {
        return 80;
    }
}
