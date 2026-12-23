package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.gear.EtherArmorItem;
import arcanum.gear.GeoArmorItem;
import arcanum.gear.StarsilverGear;
import arcanum.gear.VoidGear;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.Item;

/**
 * Детали скина под бронёй мода (п. 4.122). {@link ArmorFit} прячет второй слой скина целиком — иначе он торчит сквозь
 * круглые шлемы и рукава, — но у многих скинов на этом слое нарисованы глаза, очки, пряди, перчатки: под капюшоном они
 * пропадали. Этот слой возвращает только то, что броня не закрывает:
 * <ul>
 *   <li>лицо — клетки внешнего слоя головы в проёме шлема; какие клетки открыты, считает по модели
 *   {@code tools/GenArmorFit.py} ({@code assets/arcanum/armor_fit.json});</li>
 *   <li>кисти — три нижних ряда руки с перчаткой скина под рукавом нагрудника;</li>
 *   <li>ноги — штанины над сапогами, когда надеты только сапоги, и ступни, когда надеты только поножи.</li>
 * </ul>
 * Слой рисуется раньше брони: полупрозрачная тень капюшона ложится поверх глаз.
 */
final class SkinDetails extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    /** Открытые клетки головы по модели шлема: [сторона][ряд сверху] — биты по столбцам развёртки. */
    private static Map<String, int[][]> windows;
    private static final int RIGHT = 0, FRONT = 1, LEFT = 2, BACK = 3;

    SkinDetails(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing,
                       float limbSwingAmount, float partial, float age, float headYaw, float headPitch) {
        if (p.isInvisible() || p.isSpectator()) return;
        boolean head = ArmorFit.hidesHat(p) && p.isModelPartShown(PlayerModelPart.HAT);
        boolean arms = ArmorFit.coversBody(p);
        boolean legs = ArmorFit.ours(p, EquipmentSlot.LEGS), feet = ArmorFit.ours(p, EquipmentSlot.FEET);
        if (!head && !arms && legs == feet) return;
        PlayerModel<AbstractClientPlayer> m = getParentModel();
        Skin skin = new Skin(pose, buffers.getBuffer(RenderType.entityTranslucent(p.getSkin().texture())), light,
                LivingEntityRenderer.getOverlayCoords(p, 0f));
        if (head) {
            int[][] open = windows().get(model(p.getItemBySlot(EquipmentSlot.HEAD).getItem()));
            if (open != null) {
                Box hat = new Box(-4, -8, -4, 8, 8, 8, 0.5f, 32, 0);
                pose.pushPose();
                m.head.translateAndRotate(pose);
                for (int side = 0; side < 4; side++) {
                    for (int row = 0; row < 8; row++) {
                        for (int a = 0; a < 8; a++) {
                            if ((open[side][row] >> a & 1) == 0) continue;
                            int b = a;
                            while (b < 7 && (open[side][row] >> (b + 1) & 1) != 0) b++;
                            skin.side(hat, side, a, b + 1, row, row + 1);
                            a = b;
                        }
                    }
                }
                pose.popPose();
            }
        }
        if (arms) {
            int w = ArmorFit.slimArms(p) ? 3 : 4;
            limb(skin, m.rightArm, new Box(w == 3 ? -2 : -3, -2, -2, w, 12, 4, 0f, 40, 16), 40, 32,
                    p.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE), 9, 12);
            limb(skin, m.leftArm, new Box(-1, -2, -2, w, 12, 4, 0f, 32, 48), 48, 48,
                    p.isModelPartShown(PlayerModelPart.LEFT_SLEEVE), 9, 12);
        }
        if (legs != feet) {
            // только сапоги: сама нога видна, вернуть штанину над голенищем; только поножи: вернуть ступни
            limb(skin, m.rightLeg, new Box(-2, 0, -2, 4, 12, 4, 0f, 0, 16), 0, 32,
                    p.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG), legs ? 8 : 0, legs ? 12 : 7);
            limb(skin, m.leftLeg, new Box(-2, 0, -2, 4, 12, 4, 0f, 16, 48), 0, 48,
                    p.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG), legs ? 8 : 0, legs ? 12 : 7);
        }
    }

    /** Ряды {@code from…to} конечности: сама рука или нога (если спрятана) и второй слой скина поверх. */
    private static void limb(Skin skin, ModelPart part, Box base, int u, int v, boolean outer, int from, int to) {
        skin.pose.pushPose();
        part.translateAndRotate(skin.pose);
        if (!part.visible) skin.rows(base, from, to);
        if (outer) skin.rows(new Box(base.x, base.y, base.z, base.w, base.h, base.d, 0.25f, u, v), from, to);
        skin.pose.popPose();
    }

    /** Коробка части тела: угол и размеры в пикселях, раздутие слоя, угол развёртки. */
    private record Box(int x, int y, int z, int w, int h, int d, float grow, int u, int v) {}

    private record Skin(PoseStack pose, VertexConsumer out, int light, int overlay) {
        void rows(Box b, int from, int to) {
            for (int side = 0; side < 4; side++) side(b, side, 0, side == FRONT || side == BACK ? b.w : b.d, from, to);
            if (to < b.h) return;
            float x0 = b.x - b.grow, x1 = b.x + b.w + b.grow, y = b.y + b.h + b.grow, z0 = b.z - b.grow, z1 = b.z + b.d + b.grow;
            float u0 = b.u + b.d + b.w, u1 = u0 + b.w, v0 = b.v, v1 = b.v + b.d;
            vertex(x0, y, z0, u0, v1, 0, 1, 0);
            vertex(x1, y, z0, u1, v1, 0, 1, 0);
            vertex(x1, y, z1, u1, v0, 0, 1, 0);
            vertex(x0, y, z1, u0, v0, 0, 1, 0);
        }

        /** Кусок боковой грани: столбцы {@code a…b} и ряды {@code from…to} её развёртки. */
        void side(Box b, int side, int a, int c, int from, int to) {
            boolean wide = side == FRONT || side == BACK;
            int n = wide ? b.w : b.d;
            float g = b.grow, s = (n + 2 * g) / n, t = (b.h + 2 * g) / b.h;
            float y0 = b.y - g + from * t, y1 = b.y - g + to * t;
            float p0 = a * s, p1 = c * s;
            int u = b.u + switch (side) {
                case RIGHT -> 0;
                case FRONT -> b.d;
                case LEFT -> b.d + b.w;
                default -> 2 * b.d + b.w;
            };
            float v0 = b.v + b.d + from, v1 = b.v + b.d + to;
            float left = b.x - g, right = b.x + b.w + g, front = b.z - g, back = b.z + b.d + g;
            switch (side) {
                case RIGHT -> wall(left, back - p0, left, back - p1, y0, y1, u + a, u + c, v0, v1, -1, 0);
                case FRONT -> wall(left + p0, front, left + p1, front, y0, y1, u + a, u + c, v0, v1, 0, -1);
                case LEFT -> wall(right, front + p0, right, front + p1, y0, y1, u + a, u + c, v0, v1, 1, 0);
                default -> wall(right - p0, back, right - p1, back, y0, y1, u + a, u + c, v0, v1, 0, 1);
            }
        }

        private void wall(float xa, float za, float xb, float zb, float y0, float y1, float ua, float ub, float v0, float v1,
                          float nx, float nz) {
            vertex(xb, y0, zb, ub, v0, nx, 0, nz);
            vertex(xa, y0, za, ua, v0, nx, 0, nz);
            vertex(xa, y1, za, ua, v1, nx, 0, nz);
            vertex(xb, y1, zb, ub, v1, nx, 0, nz);
        }

        private void vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz) {
            var last = pose.last();
            out.addVertex(last, x / 16f, y / 16f, z / 16f).setColor(-1).setUv(u / 64f, v / 64f).setOverlay(overlay)
                    .setLight(light).setNormal(last, nx, ny, nz);
        }
    }

    static String model(Item helmet) {
        if (helmet instanceof GeoArmorItem g) return g.model;
        if (helmet instanceof EtherArmorItem) return "ether_steel_armor";
        if (helmet instanceof VoidGear.Armor) return "void_armor";
        return helmet instanceof StarsilverGear.Armor ? "starsilver_armor" : "";
    }

    private static Map<String, int[][]> windows() {
        if (windows != null) return windows;
        Map<String, int[][]> map = new HashMap<>();
        try (var in = Minecraft.getInstance().getResourceManager().openAsReader(ArcanumMod.rl("armor_fit.json"))) {
            JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                int[][] sides = new int[4][8];
                String[] names = {"right", "front", "left", "back"};
                for (int s = 0; s < 4; s++) {
                    JsonArray rows = e.getValue().getAsJsonObject().getAsJsonArray(names[s]);
                    for (int r = 0; r < 8; r++) {
                        String row = rows.get(r).getAsString();
                        for (int c = 0; c < 8; c++) if (row.charAt(c) == '.') sides[s][r] |= 1 << c;
                    }
                }
                map.put(e.getKey(), sides);
            }
        } catch (java.io.IOException | RuntimeException ex) {
            ArcanumMod.LOG.warn("armor_fit.json: {}", ex.toString());
        }
        return windows = map;
    }
}
