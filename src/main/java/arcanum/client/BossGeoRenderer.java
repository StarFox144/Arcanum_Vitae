package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Slime;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;
import software.bernie.geckolib.util.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Существа на GeckoLib: боссы (п. 4.50) и порченые мобы (п. 4.54). Модель {@code geo/entity/<имя>.geo.json},
 * анимации {@code animations/entity/…} (из {@code tools/GenGeo.py}), текстура и слой свечения {@code _glow} — из GenArt.
 * <ul>
 *   <li>варианты по UUID существа: текстура (окрас), одна из групп костей (вид рогов), разброс размера;</li>
 *   <li>скрытые кости (у часовых — корона, обелиски и орбита Стража);</li>
 *   <li>на клиенте: вздрагивание при ударе (по hurtTime) и «причуды», пока существо стоит без дела;</li>
 *   <li>голову поворачивает взгляд (кость head), хореография — у кости neck над ней.</li>
 * </ul>
 */
public class BossGeoRenderer<T extends Mob & GeoEntity> extends GeoEntityRenderer<T> {
    private final String name;
    private final List<ResourceLocation> textures = new ArrayList<>(), glows = new ArrayList<>();
    private final List<String[]> oneOf = new ArrayList<>();
    private final List<String> hidden = new ArrayList<>();
    private float jitter;
    private boolean translucent;
    private ToIntFunction<T> colour = e -> -1;
    private Predicate<T> visible = e -> true;
    private ToIntFunction<T> skin;
    private boolean pitch;
    private int minLight;
    private java.util.function.Function<T, String> modelBy;
    private final List<java.util.Map.Entry<Predicate<T>, String[]>> hiddenWhen = new ArrayList<>();
    private final Map<T, long[]> ticks = new WeakHashMap<>();

    public BossGeoRenderer(EntityRendererProvider.Context ctx, String name, String texture, float scale, float shadow) {
        super(ctx, new Model<>(name));
        this.name = name;
        ((Model<T>) getGeoModel()).owner = this;
        textures(texture);
        withScale(scale);
        shadowRadius = shadow;
        addRenderLayer(new Glow<>(this));
    }

    /** Окрасы-варианты: каждое существо получает один по своему UUID. */
    public BossGeoRenderer<T> textures(String... names) {
        textures.clear();
        glows.clear();
        for (String n : names) {
            textures.add(ArcanumMod.rl("textures/entity/" + n + ".png"));
            ResourceLocation glow = ArcanumMod.rl("textures/entity/" + n + "_glow.png");
            glows.add(Minecraft.getInstance().getResourceManager().getResource(glow).isPresent() ? glow : null);
        }
        return this;
    }

    /** Группа костей, из которых видна одна (по UUID). */
    public BossGeoRenderer<T> oneOf(String... bones) {
        oneOf.add(bones);
        return this;
    }

    public BossGeoRenderer<T> hide(String... bones) {
        hidden.addAll(List.of(bones));
        return this;
    }

    /** Разброс размера ±jitter по UUID. */
    public BossGeoRenderer<T> jitter(float jitter) {
        this.jitter = jitter;
        return this;
    }

    public BossGeoRenderer<T> translucent(ToIntFunction<T> colour) {
        this.translucent = true;
        this.colour = colour;
        return this;
    }

    public BossGeoRenderer<T> visibleWhen(Predicate<T> visible) {
        this.visible = visible;
        return this;
    }

    static int variant(Mob e, int salt, int n) {
        return BossAnims.variant(e, salt, n);
    }

    /** Окрас не по UUID, а по состоянию существа (п. 4.75: стихия Друзника) — номер в списке textures. */
    public BossGeoRenderer<T> skinBy(ToIntFunction<T> skin) {
        this.skin = skin;
        return this;
    }

    /** Кости, скрытые, пока у существа выполняется условие (п. 4.86: сброшенный доспех Стража в фазе 3). */
    public BossGeoRenderer<T> hideWhen(Predicate<T> when, String... bones) {
        hiddenWhen.add(java.util.Map.entry(when, bones));
        return this;
    }

    /** Модель (и её анимации) по состоянию существа (п. 4.83: у каждой дочери Матери своя), а не одна на всех. */
    public BossGeoRenderer<T> modelBy(java.util.function.Function<T, String> modelBy) {
        this.modelBy = modelBy;
        return this;
    }

    String modelName(T e) {
        return modelBy == null ? name : modelBy.apply(e);
    }

    /**
     * п. 4.88: светится изнутри — освещённость модели не ниже level (0…15): студень Матери в тёмном Чертоге иначе
     * сливался с полом.
     */
    public BossGeoRenderer<T> minLight(int level) {
        this.minLight = level;
        return this;
    }

    @Override
    protected int getBlockLightLevel(T entity, net.minecraft.core.BlockPos pos) {
        return Math.max(minLight, super.getBlockLightLevel(entity, pos));
    }

    /** Наклон носом по движению (п. 4.75: скат пикирует и набирает высоту) — по xRot существа. */
    public BossGeoRenderer<T> pitchWithMotion() {
        this.pitch = true;
        return this;
    }

    private int skinIndex(T e) {
        return skin == null ? variant(e, 1, textures.size()) : Math.floorMod(skin.applyAsInt(e), textures.size());
    }

    ResourceLocation texture(T e) {
        return textures.get(skinIndex(e));
    }

    ResourceLocation glow(T e) {
        return glows.get(skinIndex(e));
    }

    @Override
    protected void applyRotations(T entity, PoseStack pose, float ageInTicks, float rotationYaw, float partialTick, float nativeScale) {
        super.applyRotations(entity, pose, ageInTicks, rotationYaw, partialTick, nativeScale);
        if (pitch && !entity.isDeadOrDying()) {
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-net.minecraft.util.Mth.lerp(partialTick, entity.xRotO, entity.getXRot())));
        }
    }

    @Override
    public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!visible.test(entity)) return;
        reactions(entity);
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    /** Раз в тик: вздрогнуть от удара; изредка, стоя без дела, — причуда (вой, обнюхивание, разминка…). */
    private void reactions(T e) {
        if (Minecraft.getInstance().isPaused() || e.level() == null) return;
        long now = e.level().getGameTime();
        long[] t = ticks.computeIfAbsent(e, k -> new long[]{-1, -100});
        if (t[0] == now) return;
        t[0] = now;
        if (e.isDeadOrDying()) return;
        if (e.hurtTime > 0 && e.hurtTime >= e.hurtDuration - 2 && now - t[1] > 6) {
            t[1] = now;
            e.triggerAnim(BossAnims.REACT, "hurt");
            return;
        }
        var spec = BossAnims.SPECS.get(modelName(e));
        if (spec == null || spec.fidgets().isEmpty() || e.getRandom().nextInt(260) != 0) return;
        if (e instanceof BossAnims.Posed p && p.pose() != null) return; // висит, зарылся, пеплом — без причуд
        if (e.getDeltaMovement().horizontalDistanceSqr() > 0.002) return;
        var action = e.getAnimatableInstanceCache().getManagerForId(e.getId()).getAnimationControllers().get(BossAnims.ACTION);
        if (action != null && action.isPlayingTriggeredAnimation()) return;
        e.triggerAnim(BossAnims.ACTION, spec.fidgets().get(e.getRandom().nextInt(spec.fidgets().size())));
    }

    @Override
    public void preRender(PoseStack pose, T entity, BakedGeoModel model, MultiBufferSource buffers, VertexConsumer buffer,
                          boolean isReRender, float partialTick, int light, int overlay, int colour) {
        if (!isReRender && jitter > 0) {
            float k = 1f + jitter * (variant(entity, 7, 1001) / 500f - 1f);
            pose.scale(k, k, k);
        }
        if (!isReRender && entity.isBaby()) pose.scale(0.55f, 0.55f, 0.55f); // детёныши (п. 4.101: мохоспины)
        super.preRender(pose, entity, model, buffers, buffer, isReRender, partialTick, light, overlay, colour);
    }

    @Override
    public RenderType getRenderType(T entity, ResourceLocation texture, MultiBufferSource buffers, float partialTick) {
        return translucent ? RenderType.entityTranslucent(texture) : RenderType.entityCutoutNoCull(texture);
    }

    @Override
    public Color getRenderColor(T entity, float partialTick, int light) {
        return new Color(colour.applyAsInt(entity));
    }

    /** Смерть — своей анимацией (падение, растекание, нить света), без ванильного заваливания набок. */
    @Override
    protected float getDeathMaxRotation(T entity) {
        return 0f;
    }

    /** Модель по имени существа; текстура и видимые кости — по варианту существа. */
    static final class Model<T extends Mob & GeoEntity> extends DefaultedEntityGeoModel<T> {
        BossGeoRenderer<T> owner;

        Model(String name) {
            super(ArcanumMod.rl(name), true);
        }

        @Override
        public ResourceLocation getTextureResource(T entity) {
            return owner.texture(entity);
        }

        @Override
        public ResourceLocation getModelResource(T entity) {
            return owner.modelBy == null ? super.getModelResource(entity)
                    : ArcanumMod.rl("geo/entity/" + owner.modelName(entity) + ".geo.json");
        }

        @Override
        public ResourceLocation getAnimationResource(T entity) {
            return owner.modelBy == null ? super.getAnimationResource(entity)
                    : ArcanumMod.rl("animations/entity/" + owner.modelName(entity) + ".animation.json");
        }

        @Override
        public void setCustomAnimations(T entity, long instanceId, AnimationState<T> state) {
            super.setCustomAnimations(entity, instanceId, state);
            for (int g = 0; g < owner.oneOf.size(); g++) {
                String[] group = owner.oneOf.get(g);
                int chosen = variant(entity, 11 + g, group.length);
                for (int i = 0; i < group.length; i++) {
                    int k = i;
                    getBone(group[i]).ifPresent(b -> b.setHidden(k != chosen));
                }
            }
            for (String b : owner.hidden) getBone(b).ifPresent(bone -> bone.setHidden(true));
            for (var h : owner.hiddenWhen) {
                boolean hide = h.getKey().test(entity);
                for (String b : h.getValue()) getBone(b).ifPresent(bone -> bone.setHidden(hide));
            }
        }
    }

    /** Светящиеся части: та же модель с текстурой _glow своего окраса в полную яркость (как {@link GlowLayer}). */
    static final class Glow<T extends Mob & GeoEntity> extends GeoRenderLayer<T> {
        private final BossGeoRenderer<T> owner;

        Glow(BossGeoRenderer<T> owner) {
            super(owner);
            this.owner = owner;
        }

        @Override
        public void render(PoseStack pose, T entity, BakedGeoModel model, RenderType renderType, MultiBufferSource buffers,
                           VertexConsumer buffer, float partialTick, int light, int overlay) {
            ResourceLocation glow = owner.glow(entity);
            if (entity.isInvisible() || glow == null) return;
            RenderType type = RenderType.eyes(glow);
            getRenderer().reRender(model, pose, buffers, entity, type, buffers.getBuffer(type), partialTick, 0xF00000,
                    OverlayTexture.NO_OVERLAY, -1);
        }
    }

    /** Слизи (Ползучая, Матерь): студень полупрозрачный, размер и «сплющивание» — как у ванильной слизи. */
    public static final class Slimy<T extends Slime & GeoEntity> extends BossGeoRenderer<T> {
        private final float shadowPerSize;

        public Slimy(EntityRendererProvider.Context ctx, String name, float shadowPerSize) {
            super(ctx, name, name, 1f, 0.25f);
            translucent(e -> -1);
            this.shadowPerSize = shadowPerSize;
        }

        @Override
        public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
            shadowRadius = shadowPerSize * entity.getSize();
            super.render(entity, yaw, partialTick, pose, buffers, light);
        }

        @Override
        public void preRender(PoseStack pose, T entity, BakedGeoModel model, MultiBufferSource buffers, VertexConsumer buffer,
                              boolean isReRender, float partialTick, int light, int overlay, int colour) {
            if (!isReRender) {
                float size = entity.getSize();
                float squish = Mth.lerp(partialTick, entity.oSquish, entity.squish) / (size * 0.5f + 1f);
                float k = 1f / (squish + 1f);
                pose.scale(k * size, 1f / k * size, k * size);
            }
            super.preRender(pose, entity, model, buffers, buffer, isReRender, partialTick, light, overlay, colour);
        }
    }
}
