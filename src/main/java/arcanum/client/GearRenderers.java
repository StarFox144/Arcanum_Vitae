package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoArmorRenderer;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.util.List;
import java.util.Map;

/**
 * Оружие, инструменты и броня на GeckoLib (п. 4.51). Геометрия {@code geo/item|armor/<имя>.geo.json}, ключевые кадры
 * {@code animations/item|armor/…} — из {@code tools/GenGeo.py}; текстура {@code textures/geo/<имя>.png} и слой
 * свечения {@code _glow} (как у мобов, {@code RenderType.eyes}) — из GenArt.
 * <ul>
 *   <li>оружие и инструменты: 3D-модель в руке, на земле и в рамке; в инвентаре — прежний спрайт
 *       ({@code neoforge:separate_transforms} в модели предмета);</li>
 *   <li>броня: кости {@code armorHead … armorLeftBoot} GeckoLib повторяют позу ванильной модели (игрок, стойка,
 *       зомби). У {@code armorBody} две ветви: {@code chest_plate} видна с кирасой, {@code belt} — с поножами
 *       (GeckoLib для поножей показывает только ноги, а пояс нужен на туловище).</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class GearRenderers {
    private GearRenderers() {}

    static ResourceLocation texture(String name) {
        return ArcanumMod.rl("textures/geo/" + name + ".png");
    }

    /** Пути без «умолчаний» GeckoLib: текстуры снаряжения лежат в textures/geo, вне атласа блоков. */
    static final class Model<T extends GeoAnimatable> extends GeoModel<T> {
        private final ResourceLocation geo, tex, anim;
        private final boolean armor;

        Model(String kind, String name) {
            this.armor = kind.equals("armor");
            this.geo = ArcanumMod.rl("geo/" + kind + "/" + name + ".geo.json");
            this.tex = texture(name);
            this.anim = ArcanumMod.rl("animations/" + kind + "/" + name + ".animation.json");
        }

        @Override
        public ResourceLocation getModelResource(T animatable) {
            return geo;
        }

        @Override
        public ResourceLocation getTextureResource(T animatable) {
            return tex;
        }

        @Override
        public ResourceLocation getAnimationResource(T animatable) {
            return anim;
        }

        /** Висящие детали брони — на физике (п. 4.73): повороты костей phys_* после анимаций; лук — натяжение (п. 4.111). */
        @Override
        public void setCustomAnimations(T animatable, long instanceId, software.bernie.geckolib.animation.AnimationState<T> state) {
            if (armor && state.getData(software.bernie.geckolib.constant.DataTickets.ENTITY) instanceof LivingEntity e) {
                ArmorPhysics.apply(this, e, state.getPartialTick());
            }
            if (animatable instanceof arcanum.gear.PrismBow) {
                BowPose.apply(this, state.getData(software.bernie.geckolib.constant.DataTickets.ITEMSTACK), state.getPartialTick());
            }
        }
    }

    /** Светящиеся части (руны, камни, кольца знаков) — та же модель с текстурой _glow в полную яркость. */
    static final class Glow<T extends GeoAnimatable> extends GeoRenderLayer<T> {
        private final ResourceLocation texture;
        private final int frames;

        Glow(GeoRenderer<T> renderer, ResourceLocation texture) {
            this(renderer, texture, 1);
        }

        /** {@code frames} — сколько кадров волны света стоит в текстуре столбиком (оружие, п. 4.122). */
        Glow(GeoRenderer<T> renderer, ResourceLocation texture, int frames) {
            super(renderer);
            this.texture = texture;
            this.frames = frames;
        }

        @Override
        public void render(PoseStack pose, T animatable, BakedGeoModel model, RenderType renderType, MultiBufferSource buffers,
                           VertexConsumer buffer, float partialTick, int light, int overlay) {
            RenderType glow = RenderType.eyes(texture);
            VertexConsumer out = buffers.getBuffer(glow);
            if (frames > 1) out = new FrameUv(out, (int) (net.minecraft.Util.getMillis() / FRAME_MS % frames), frames);
            getRenderer().reRender(model, pose, buffers, animatable, glow, out, partialTick, 0xF00000,
                    OverlayTexture.NO_OVERLAY, -1);
            if (frames > 1 && flash > 0.02f) { // п. 4.130: в ударе руны разгораются — тот же свет ещё раз поверх
                int v = Math.min(255, Math.round(flash * 255f));
                getRenderer().reRender(model, pose, buffers, animatable, glow, out, partialTick, 0xF00000, OverlayTexture.NO_OVERLAY,
                        0xFF000000 | v << 16 | v << 8 | v);
            }
        }
    }

    /** Насколько горят руны оружия, которое рисуется сейчас, сверх обычного (0…1). */
    static float flash;

    /** Кадров в волне света на рунах оружия (FRAMES в tools/GenPixelGear.py) и длина кадра. */
    static final int FRAMES = 12, FRAME_MS = 130;

    /** Развёртка на один кадр: v сжимается и сдвигается к нужному кадру столбика. */
    private record FrameUv(VertexConsumer out, int frame, int frames) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            out.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            out.setColor(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            out.setUv(u, (v + frame) / frames);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            out.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            out.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            out.setNormal(x, y, z);
            return this;
        }
    }

    static boolean hasGlow(String name) {
        return Minecraft.getInstance().getResourceManager().getResource(texture(name + "_glow")).isPresent();
    }

    public static final class ItemRenderer<T extends Item & GeoAnimatable> extends GeoItemRenderer<T> {
        public ItemRenderer(String name) {
            super(new Model<>("item", name));
            if (hasGlow(name)) addRenderLayer(new Glow<>(this, texture(name + "_glow"), FRAMES));
        }

        /**
         * От третьего лица оружие в ударе наклоняется в кулаке (п. 4.129): при уколе ложится остриём вперёд, в обороте
         * проворачивается. Поворот — в осях кисти, до трансформа вида: его отменяем, крутим и накладываем снова.
         */
        @Override
        public void renderByItem(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.ItemDisplayContext ctx, PoseStack pose,
                                 MultiBufferSource buffers, int light, int overlay) {
            boolean left = ctx == net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            var holder = left || ctx == net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND ? HandAnimations.rendering() : null;
            var arm = left || ctx == net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    ? net.minecraft.world.entity.HumanoidArm.LEFT : net.minecraft.world.entity.HumanoidArm.RIGHT;
            float tilt = HandAnimations.itemTilt(holder, arm, HandAnimations.partial());
            flash = ctx.firstPerson() ? HandAnimations.flash(Minecraft.getInstance().player, arm, HandAnimations.partial())
                    : holder != null ? HandAnimations.flash(holder, arm, HandAnimations.partial()) : 0f;
            if (tilt == 0f) {
                super.renderByItem(stack, ctx, pose, buffers, light, overlay);
                flash = 0f;
                return;
            }
            PoseStack view = new PoseStack();
            Minecraft.getInstance().getItemRenderer().getModel(stack, holder.level(), holder, 0).applyTransform(ctx, view, left);
            view.translate(-0.5f, -0.5f, -0.5f);
            org.joml.Matrix4f d = view.last().pose();
            pose.pushPose();
            pose.mulPose(new org.joml.Matrix4f(d).invert().mul(new org.joml.Matrix4f().rotationX(tilt)).mul(d));
            super.renderByItem(stack, ctx, pose, buffers, light, overlay);
            flash = 0f;
            pose.popPose();
        }

        /** Колокол кистеня — груз на цепи: как бы ни держали рукоять, он тянется вниз (п. 4.122). */
        @Override
        public void renderRecursively(PoseStack pose, T animatable, software.bernie.geckolib.cache.object.GeoBone bone, RenderType renderType,
                                      MultiBufferSource buffers, VertexConsumer buffer, boolean isReRender, float partialTick, int light, int overlay,
                                      int color) {
            boolean weight = bone.getName().equals("bell");
            float z = bone.getRotZ();
            if (weight) bone.setRotZ(z + hang(pose));
            super.renderRecursively(pose, animatable, bone, renderType, buffers, buffer, isReRender, partialTick, light, overlay, color);
            if (weight) bone.setRotZ(z);
        }

        /**
         * Поворот колокола к земле в плоскости оружия. Без поворота его устье смотрит вдоль +x модели; матрица позы — в осях
         * мира и в руке, и от первого лица, поэтому «вниз» — просто (0, −1, 0), приведённое в оси кости. Синус, а не сам угол:
         * когда рукоять переворачивают, колокол не перескакивает с боку на бок.
         */
        private static float hang(PoseStack pose) {
            org.joml.Vector3f down = new org.joml.Matrix3f(pose.last().pose()).invert().transform(new org.joml.Vector3f(0f, -1f, 0f));
            return down.lengthSquared() < 1e-6f ? 0f : 60f * net.minecraft.util.Mth.DEG_TO_RAD * down.normalize().y;
        }
    }

    public static final class ArmorRenderer<T extends Item & GeoItem> extends GeoArmorRenderer<T> {
        /** Вывод костей с мягким светом (п. 4.163): береты, рукава и наплечники сложены из ступеней, и свет шёл по ним полосами. */
        private final GeoCubes soft, shine;
        private GeoCubes pass;
        private boolean triangles;

        public ArmorRenderer(String name) {
            super(new Model<>("armor", name));
            soft = pass = new GeoCubes(texture(name), false, false);
            shine = hasGlow(name) ? new GeoCubes(texture(name + "_glow"), true, false) : null;
            if (shine != null) addRenderLayer(new Glow<>(this, texture(name + "_glow")));
            addRenderLayer(new FaceShade<>(this));
        }

        /**
         * С шейдерами — треугольниками, как у существ (п. 4.157). Зачарованная броня выводится сразу и в блеск чар, а «Свечение» —
         * в обводку: у обеих свой вид вывода четырёхугольниками, поэтому им остаётся обычный.
         */
        @Override
        public RenderType getRenderType(T animatable, ResourceLocation texture, MultiBufferSource buffers, float partialTick) {
            RenderType type = super.getRenderType(animatable, texture, buffers, partialTick);
            boolean own = Shaders.on() && !Shaders.shadow() && !BossGeoRenderer.plain && !getCurrentStack().hasFoil()
                    && !Minecraft.getInstance().shouldEntityAppearGlowing(getCurrentEntity());
            return own ? GeoCubes.Triangles.of(type) : type;
        }

        @Override
        public void actuallyRender(PoseStack pose, T animatable, BakedGeoModel model, RenderType type, MultiBufferSource buffers, VertexConsumer buffer,
                                   boolean isReRender, float partialTick, int light, int overlay, int colour) {
            pass = isReRender && shine != null && type == RenderType.eyes(shine.texture()) ? shine : soft;
            triangles = type instanceof GeoCubes.Triangles;
            super.actuallyRender(pose, animatable, model, type, buffers, buffer, isReRender, partialTick, light, overlay, colour);
        }

        @Override
        public void renderCubesOfBone(PoseStack pose, software.bernie.geckolib.cache.object.GeoBone bone, VertexConsumer buffer, int light, int overlay, int colour) {
            if (BossGeoRenderer.plain) super.renderCubesOfBone(pose, bone, buffer, light, overlay, colour);
            else if (!bone.isHidden()) pass.render(pose.last(), bone, buffer, light, overlay, colour, 0, triangles);
        }

        /**
         * Тонкие руки (п. 4.63, 4.65): широкая рука — x −8…−4 (правая), тонкая — −7…−4. Кость руки брони сужается до 3/4
         * вокруг плеча (x = −5) и сдвигается к телу на 1,25 · (1 − 3/4) = 0,3125: внутренний край наплечника (−3,75)
         * остаётся на месте и по-прежнему закрывает стык шеи и плеча, наружный ложится на тонкую руку. Сдвиг кости
         * GeckoLib положителен по x Minecraft (рендер брони зеркалит x дважды), к телу у правой руки — «+».
         * Рендерер один на всех, поэтому у широких рук масштаб явно возвращается к 1. {@code -PnoSlimFit} — отключить
         * (для сравнения в сцене armor).
         */
        @Override
        protected void applyBaseTransformations(net.minecraft.client.model.HumanoidModel<?> baseModel) {
            super.applyBaseTransformations(baseModel);
            boolean slim = ArmorFit.slimArms(getCurrentEntity()) && !Boolean.getBoolean("arcanum.noSlimFit");
            float s = slim ? 0.75f : 1f, shift = slim ? 1.25f * (1f - 0.75f) : 0f;
            if (rightArm != null) {
                rightArm.updateScale(s, 1f, 1f);
                rightArm.updatePosition(rightArm.getPosX() + shift, rightArm.getPosY(), rightArm.getPosZ());
            }
            if (leftArm != null) {
                leftArm.updateScale(s, 1f, 1f);
                leftArm.updatePosition(leftArm.getPosX() - shift, leftArm.getPosY(), leftArm.getPosZ());
            }
        }

        @Override
        protected void applyBoneVisibilityBySlot(EquipmentSlot slot) {
            super.applyBoneVisibilityBySlot(slot);
            if (slot == EquipmentSlot.LEGS && body != null) setBoneVisible(body, true);
            getGeoModel().getBone("chest_plate").ifPresent(b -> b.setHidden(slot != EquipmentSlot.CHEST));
            getGeoModel().getBone("belt").ifPresent(b -> b.setHidden(slot != EquipmentSlot.LEGS));
            // тень капюшона рисует только слой FaceShade — полупрозрачно; здесь «вырезающий» рендер сделал бы её чёрной
            getGeoModel().getBone("face_shade").ifPresent(b -> b.setHidden(true));
        }
    }

    /**
     * Тень открытого капюшона на лице (п. 4.72): кость {@code face_shade} — пластина перед лицом с полупрозрачной
     * текстурой (у козырька гуще, к низу тает). Броня рисуется «вырезающим» рендером, где полупрозрачность невозможна,
     * поэтому слой отдельно перерисовывает модель полупрозрачным рендером, спрятав всё, кроме тени.
     */
    static final class FaceShade<T extends Item & GeoItem> extends GeoRenderLayer<T> {
        FaceShade(GeoRenderer<T> renderer) {
            super(renderer);
        }

        @Override
        public void render(PoseStack pose, T animatable, BakedGeoModel model, RenderType renderType, MultiBufferSource buffers,
                           VertexConsumer buffer, float partialTick, int light, int overlay) {
            if (!(getRenderer() instanceof ArmorRenderer<?> armor) || armor.getCurrentSlot() != EquipmentSlot.HEAD) return;
            var shade = model.getBone("face_shade").orElse(null);
            if (shade == null) return;
            var hood = model.getBone("hood").orElse(null);
            boolean hidden = hood != null && hood.isHidden(), kids = hood != null && hood.isHidingChildren();
            if (hood != null) hood.setHidden(true);
            shade.setHidden(false);
            RenderType type = RenderType.entityTranslucent(getTextureResource(animatable));
            getRenderer().reRender(model, pose, buffers, animatable, type, buffers.getBuffer(type), partialTick, light, overlay, -1);
            shade.setHidden(true);
            if (hood != null) {
                hood.setHidden(hidden);
                hood.setChildrenHidden(kids);
            }
        }
    }

    static final List<DeferredItem<? extends Item>> TOOLS = List.of(Reg.ETHER_STEEL_SWORD, Reg.ETHER_STEEL_PICKAXE,
            Reg.ETHER_STEEL_AXE, Reg.ETHER_STEEL_SHOVEL, Reg.VOID_SWORD, Reg.VOID_PICKAXE, Reg.VOID_AXE, Reg.VOID_SHOVEL,
            Reg.STARSILVER_SWORD, Reg.STARSILVER_PICKAXE, Reg.STARSILVER_AXE, Reg.STARSILVER_SHOVEL,
            Reg.LUMINITE_DAGGER, Reg.STORM_QUARTZ_SPEAR, Reg.BLIGHTGLASS_SCYTHE, Reg.ASH_IRON_HAMMER,
            Reg.AMBER_PICKAXE, Reg.AMBER_AXE, Reg.AMBER_SHOVEL,
            Reg.THRESHOLD_SPEAR, Reg.JELLY_WHIP, Reg.TOLL_FLAIL, Reg.NEEDLE_RAPIER, Reg.SWARM_SCEPTER);

    @SubscribeEvent
    static void onAdditionalModels(ModelEvent.RegisterAdditional event) {
        StaffRenderer.registerModels(event);
        DecorRenderer.registerModels(event);
    }

    @SubscribeEvent
    @SuppressWarnings({"rawtypes", "unchecked"})
    static void onClientExtensions(RegisterClientExtensionsEvent event) {
        for (var item : TOOLS) {
            String name = item.getId().getPath();
            boolean sword = name.endsWith("_sword");
            event.registerItem(new IClientItemExtensions() {
                private GeoItemRenderer renderer;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (renderer == null) renderer = new ItemRenderer(name);
                    return renderer;
                }

                // как держат и бьют (п. 4.52): наготове от третьего лица, широкий удар от первого
                @Override
                public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                    return HandAnimations.BLADE.getValue();
                }

                @Override
                public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                                       float partial, float equip, float swing) {
                    return HandAnimations.weaponHand(pose, player, arm, stack, partial, equip, swing, sword);
                }
            }, item.get());
        }
        // Лук (п. 4.111, 4.122): четыре кадра натяжения, как у ванильного (BowPose); поза рук и рука от первого лица — ванильные
        event.registerItem(new IClientItemExtensions() {
            private GeoItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new ItemRenderer("prismatite_bow");
                return renderer;
            }
        }, Reg.PRISMATITE_BOW.get());
        // Посох (п. 4.52): 3D-модель, наклон по позе и аура — StaffRenderer; позы рук — HandAnimations.
        event.registerItem(new IClientItemExtensions() {
            private StaffRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new StaffRenderer();
                return renderer;
            }

            @Override
            public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
                boolean held = entity.isUsingItem() && entity.getUsedItemHand() == hand;
                return (held ? HandAnimations.STAFF_CHANNEL : HandAnimations.STAFF).getValue();
            }

            @Override
            public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                                   float partial, float equip, float swing) {
                return HandAnimations.staffHand(pose, player, arm, stack, partial, equip, swing);
            }
        }, Reg.STAFF.get());
        // п. 4.110: GeoArmorItem — модель по имени из самого предмета (наборы и одиночные трофеи)
        java.util.Map<String, java.util.List<? extends net.minecraft.world.item.Item>> sets = new java.util.HashMap<>();
        for (var set : Map.of("ether_steel_armor", Reg.ETHER_STEEL_ARMOR_ITEMS, "void_armor", Reg.VOID_ARMOR_ITEMS,
                "starsilver_armor", Reg.STARSILVER_ARMOR_ITEMS).entrySet()) {
            sets.put(set.getKey(), set.getValue().values().stream().map(d -> (net.minecraft.world.item.Item) d.get()).toList());
        }
        for (var item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
            if (item instanceof arcanum.gear.GeoArmorItem g) {
                var list = new java.util.ArrayList<net.minecraft.world.item.Item>(sets.getOrDefault(g.model, java.util.List.of()));
                list.add(item);
                sets.put(g.model, list);
            }
        }
        for (var set : sets.entrySet()) {
            for (var item : set.getValue()) {
                event.registerItem(new IClientItemExtensions() {
                    private GeoArmorRenderer renderer;

                    @Override
                    public HumanoidModel<?> getHumanoidArmorModel(LivingEntity entity, ItemStack stack, EquipmentSlot slot, HumanoidModel<?> original) {
                        if (renderer == null) renderer = new ArmorRenderer(set.getKey());
                        renderer.prepForRender(entity, stack, slot, original);
                        return renderer;
                    }
                }, item);
            }
        }
    }
}
