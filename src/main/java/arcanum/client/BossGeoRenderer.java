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
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.data.EntityModelData;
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
    private boolean translucent, shell;
    private ToIntFunction<T> colour = e -> -1;
    private Predicate<T> visible = e -> true;
    private ToIntFunction<T> skin, glowTint = e -> -1;
    private java.util.function.ToDoubleFunction<T> drowsy = e -> 0;
    private boolean pitch;
    private float bank;
    private java.util.function.BiConsumer<T, java.util.function.Function<String, java.util.Optional<software.bernie.geckolib.cache.object.GeoBone>>> custom;
    /** Крен летуна: прошлый и нынешний тик, градусы. */
    private final Map<T, float[]> banks = new WeakHashMap<>();
    private int minLight;
    private float lean;
    /** Наклон по ходу: прошлый и нынешний тик — вперёд, вбок (градусы). */
    private final Map<T, float[]> leans = new WeakHashMap<>();
    /** Последний удар: когда и в какую сторону качнуло. */
    private final Map<T, float[]> flinches = new WeakHashMap<>();
    /** Когда босс начал появляться. */
    private final Map<T, Float> risen = new WeakHashMap<>();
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

    /** Просвечивающим деталям — только наружная стенка: внутренние грани брусков не видны (п. 4.158). */
    public BossGeoRenderer<T> shell() {
        this.shell = true;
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

    /** Цвет слоя свечения по состоянию существа (п. 4.113: ядро голема — у каждой профессии своё, без эфира тусклое). */
    public BossGeoRenderer<T> glowTint(ToIntFunction<T> glowTint) {
        this.glowTint = glowTint;
        return this;
    }

    /** Насколько прикрыты глаза (0…1) по состоянию существа (п. 4.113: голем без эфира дремлет). */
    public BossGeoRenderer<T> drowsy(java.util.function.ToDoubleFunction<T> drowsy) {
        this.drowsy = drowsy;
        return this;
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

    /** Крен на повороте (п. 4.114): летун ложится на крыло внутрь виража, не круче {@code degrees}. */
    public BossGeoRenderer<T> bank(float degrees) {
        this.bank = degrees;
        return this;
    }

    /** Парящий босс ложится на ход (п. 4.118): вперёд — носом вниз, вбок — плечом, не круче {@code degrees}. */
    public BossGeoRenderer<T> lean(float degrees) {
        this.lean = degrees;
        return this;
    }

    /** Размер модели в мире: блоков на 16 пикселей. */
    float modelScale(T e) {
        return scaleWidth * e.getScale();
    }

    /**
     * Удар по боссу (п. 4.118) — толчок поверх того, что он делает: корпус и голова отшатываются и возвращаются пружиной,
     * а замах или песня не обрываются, как от отдельной анимации «hurt».
     */
    private void flinch(T e, java.util.function.Function<String, java.util.Optional<software.bernie.geckolib.cache.object.GeoBone>> bones, float partial) {
        float[] f = flinches.get(e);
        if (f == null || e.isDeadOrDying()) return;
        float t = (e.tickCount + partial - f[0]) / 20f;
        if (t < 0f || t > 1.2f) return;
        float k = (float) (Math.exp(-5.5 * t) * Math.sin(13 * t)) * 1.7f, side = f[1];
        push(bones, "torso", -0.13f * k, 0.05f * side * k, 0.05f * side * k);
        push(bones, "neck", -0.17f * k, 0.12f * side * k, 0.09f * side * k);
        push(bones, "arm_r", -0.14f * k, 0f, 0.1f * k);
        push(bones, "arm_l", -0.14f * k, 0f, -0.1f * k);
    }

    /** Довернуть кость (Java-знаки: x > 0 — вперёд) поверх анимации. */
    private static void push(java.util.function.Function<String, java.util.Optional<software.bernie.geckolib.cache.object.GeoBone>> bones, String name, float x, float y, float z) {
        bones.apply(name).ifPresent(b -> {
            b.setRotX(b.getRotX() - x);
            b.setRotY(b.getRotY() - y);
            b.setRotZ(b.getRotZ() + z);
            b.resetStateChanges();
        });
    }

    /** Глаза гибнущего босса: широко открыты — и закрываются к середине сцены. */
    private float fading(T e, float partial) {
        float all = arcanum.boss.BossStage.deathTicks(modelName(e));
        return Mth.clamp((e.deathTime + partial - all * 0.45f) / (all * 0.15f), 0f, 1f);
    }

    /** Появляется: глаза закрыты, пока не собрался, и открываются за треть секунды. */
    private float asleep(T e, float partial) {
        if (!((arcanum.boss.BossStage.Staged) e).arising()) {
            risen.remove(e);
            return 0f;
        }
        float now = e.tickCount + partial, since = now - risen.computeIfAbsent(e, k -> now);
        return 1f - Mth.clamp((since - 0.52f * arcanum.boss.BossStage.ariseTicks(modelName(e))) / 6f, 0f, 1f);
    }

    /** Ещё одно движение поверх анимаций: кости уже стоят по кадру, правка — абсолютная (п. 4.114: глаза Опухоли). */
    public BossGeoRenderer<T> custom(java.util.function.BiConsumer<T, java.util.function.Function<String, java.util.Optional<software.bernie.geckolib.cache.object.GeoBone>>> custom) {
        this.custom = custom;
        return this;
    }

    /**
     * Глаза на стебельках следят за ближайшим игроком (п. 4.114): каждый доворачивается своим темпом, без игрока —
     * смотрят вперёд. Поворот — поверх качания из «idle», которое задаёт кость каждый кадр.
     */
    public static <E extends Mob> java.util.function.BiConsumer<E, java.util.function.Function<String, java.util.Optional<software.bernie.geckolib.cache.object.GeoBone>>> watchfulStalks(
            int n, double range) {
        Map<E, float[]> looks = new WeakHashMap<>();
        return (e, bones) -> {
            float[] f = looks.computeIfAbsent(e, k -> new float[n + 1]);
            float t = e.tickCount + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false), dt = Mth.clamp(t - f[n], 0f, 5f);
            f[n] = t;
            if (e.isDeadOrDying()) return;
            var p = e.level().getNearestPlayer(e.getX(), e.getY(), e.getZ(), range, x -> !x.isSpectator());
            float want = p == null ? 0f : Mth.clamp(Mth.wrapDegrees((float) (Mth.atan2(p.getZ() - e.getZ(), p.getX() - e.getX()) * Mth.RAD_TO_DEG) - 90f - e.yBodyRot), -140f, 140f);
            for (int i = 0; i < n; i++) {
                f[i] += (want - f[i]) * (1f - (float) Math.exp(-dt * (0.12f + 0.07f * i)));
                float turn = -f[i] * Mth.DEG_TO_RAD;
                bones.apply("stalk_" + i).ifPresent(b -> b.setRotY(b.getRotY() + turn));
            }
        };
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
        float[] roll = bank > 0 ? banks.get(entity) : null;
        if (roll != null && !entity.isDeadOrDying()) pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(net.minecraft.util.Mth.lerp(partialTick, roll[0], roll[1])));
        float[] l = lean > 0 ? leans.get(entity) : null;
        if (l != null) { // вокруг середины тела: парящий ложится на ход весь, а не от пола
            float half = entity.getBbHeight() * 0.5f / Math.max(0.01f, nativeScale);
            pose.translate(0, half, 0);
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-net.minecraft.util.Mth.lerp(partialTick, l[0], l[1])));
            pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-net.minecraft.util.Mth.lerp(partialTick, l[2], l[3])));
            pose.translate(0, -half, 0);
        }
    }

    @Override
    public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!visible.test(entity) || entity instanceof arcanum.boss.BossStage.Staged s && s.arrival() == 2) return;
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
        boolean idle = e.isDeadOrDying() || e instanceof arcanum.boss.BossStage.Staged s && s.arising();
        if (lean > 0) {
            float[] l = leans.computeIfAbsent(e, k -> new float[4]);
            l[0] = l[1];
            l[2] = l[3];
            double vx = e.getX() - e.xo, vz = e.getZ() - e.zo;
            boolean leap = idle || vx * vx + vz * vz > 4; // телепорт — не ход
            float yaw = e.yBodyRot * Mth.DEG_TO_RAD;
            float ahead = leap ? 0f : (float) (vz * Mth.cos(yaw) - vx * Mth.sin(yaw)), right = leap ? 0f : (float) (-vx * Mth.cos(yaw) - vz * Mth.sin(yaw));
            l[1] += (lean * (float) Math.tanh(ahead * 2.6f) - l[1]) * 0.16f;
            l[3] += (lean * (float) Math.tanh(right * 2.6f) - l[3]) * 0.16f;
        }
        if (idle) return;
        if (bank > 0) {
            float[] r = banks.computeIfAbsent(e, k -> new float[2]);
            r[0] = r[1];
            boolean still = e instanceof BossAnims.Posed p && "perch".equals(p.pose()) || e.onGround();
            float turn = still ? 0f : Mth.clamp(Mth.wrapDegrees(e.yBodyRot - e.yBodyRotO) * 5f, -bank, bank);
            r[1] += (turn - r[1]) * 0.15f;
        }
        if (e.hurtTime > 0 && e.hurtTime >= e.hurtDuration - 2 && now - t[1] > 6) {
            t[1] = now;
            if (e instanceof arcanum.boss.BossStage.Staged) flinches.put(e, new float[]{e.tickCount, e.getRandom().nextBoolean() ? 1f : -1f});
            else e.triggerAnim(BossAnims.REACT, "hurt");
            return;
        }
        var spec = BossAnims.SPECS.get(modelName(e));
        if (spec == null || spec.fidgets().isEmpty() || e.getRandom().nextInt(260) != 0) return;
        var fidgets = spec.fidgets();
        if (e instanceof BossAnims.Posed p) {
            if (p.pose() != null) return; // висит, зарылся, пеплом — без причуд
            fidgets = p.fidgets(fidgets);
        }
        if (e.isAggressive()) return; // в бою не до того
        // летун почти всегда в движении — причуды и на лету (п. 4.114): до этого бочка ската и трепет мотылька не играли никогда
        if (!BossAnims.FLYERS.contains(modelName(e)) && e.getDeltaMovement().horizontalDistanceSqr() > 0.002) return;
        var action = e.getAnimatableInstanceCache().getManagerForId(e.getId()).getAnimationControllers().get(BossAnims.ACTION);
        if (action != null && action.isPlayingTriggeredAnimation()) return;
        e.triggerAnim(BossAnims.ACTION, fidgets.get(e.getRandom().nextInt(fidgets.size())));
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

    /** Грани моделей, сложенные для быстрого вывода (п. 4.153): своя раскладка у каждой текстуры и у каждого слоя свечения. */
    private final Map<ResourceLocation, GeoCubes> cubes = new java.util.HashMap<>();
    private GeoCubes pass;
    private boolean glowing, triangles;
    private int cull;
    /** Студень (п. 4.153): изнанку просвечивающих брусков не рисовать — цвет гуще не становится, а граней вдвое меньше. */
    static int jelly = 2;
    /** Сейчас рисуется мир из глаз игрока (а не окно): камера — в начале координат, отвёрнутые грани можно не выводить. */
    private static boolean inWorld;
    /** Отладочный замер ({@code bench}): вывод обычным путём GeckoLib. */
    static boolean plain;

    static void world(boolean on) {
        inWorld = on;
    }

    static void onStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        var stage = event.getStage();
        if (stage == net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) inWorld = true;
        else if (stage == net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || stage == net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL) inWorld = false;
    }

    private GeoCubes cubes(ResourceLocation texture, boolean glow) {
        return cubes.computeIfAbsent(texture, t -> new GeoCubes(t, glow, shell));
    }

    @Override
    public void actuallyRender(PoseStack pose, T entity, BakedGeoModel model, @org.jetbrains.annotations.Nullable RenderType type, MultiBufferSource buffers,
                               @org.jetbrains.annotations.Nullable VertexConsumer buffer, boolean isReRender, float partialTick, int light, int overlay, int colour) {
        if (!glowing) pass = cubes(texture(entity), false);
        // у шейдеров есть проход теней: там смотрят от солнца; тающее существо просвечивает целиком
        cull = !inWorld || glowing || Shaders.on() || (colour >>> 24) < 0xE0 ? 0 : jelly;
        triangles = type instanceof GeoCubes.Triangles;
        super.actuallyRender(pose, entity, model, type, buffers, buffer, isReRender, partialTick, light, overlay, colour);
    }

    @Override
    public void renderRecursively(PoseStack pose, T entity, software.bernie.geckolib.cache.object.GeoBone bone, RenderType type, MultiBufferSource buffers,
                                  VertexConsumer buffer, boolean isReRender, float partialTick, int light, int overlay, int colour) {
        if (glowing && !plain && !pass.any(bone)) return; // ветка, где ничего не светится
        super.renderRecursively(pose, entity, bone, type, buffers, buffer, isReRender, partialTick, light, overlay, colour);
    }

    @Override
    public void renderCubesOfBone(PoseStack pose, software.bernie.geckolib.cache.object.GeoBone bone, VertexConsumer buffer, int light, int overlay, int colour) {
        if (plain) super.renderCubesOfBone(pose, bone, buffer, light, overlay, colour);
        else if (!bone.isHidden()) pass.render(pose.last(), bone, buffer, light, overlay, colour, cull, triangles);
    }

    @Override
    public RenderType getRenderType(T entity, ResourceLocation texture, MultiBufferSource buffers, float partialTick) {
        RenderType type = translucent ? RenderType.entityTranslucent(texture) : RenderType.entityCutoutNoCull(texture);
        // у обводки «Свечения» своя пара к обычному виду вывода, поэтому таких существ не трогаем
        return Shaders.on() && !Shaders.shadow() && !plain && !Minecraft.getInstance().shouldEntityAppearGlowing(entity) ? GeoCubes.Triangles.of(type) : type;
    }

    @Override
    public Color getRenderColor(T entity, float partialTick, int light) {
        return new Color(colour.applyAsInt(entity));
    }

    /** Долгая гибель босса (п. 4.118) — в своих цветах: красным вспыхивает только сам удар, а не все три секунды. */
    @Override
    public int getPackedOverlay(T entity, float u, float partialTick) {
        return entity instanceof arcanum.boss.BossStage.Staged ? OverlayTexture.pack(OverlayTexture.u(u), OverlayTexture.v(entity.hurtTime > 0))
                : super.getPackedOverlay(entity, u, partialTick);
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
            face(entity, state);
            if (owner.custom != null) owner.custom.accept(entity, this::getBone);
            if (entity instanceof arcanum.boss.BossStage.Staged) owner.flinch(entity, this::getBone, state.getPartialTick());
            Sway.apply(entity, owner.modelName(entity), this::getBone, state.getPartialTick(), owner.modelScale(entity));
        }

        /**
         * Мимика (п. 4.105) — у всех моделей с костями набора лица из GenArt (eye_kit, brow_pair):
         * <ul>
         *   <li>{@code blink_r/l} — моргание: глаз сплющивается по вертикали; у каждого существа свой ритм
         *       (раз в 2,6–5,8 с, иногда дважды подряд); у умирающих и спящих глаза закрыты;</li>
         *   <li>{@code look_r/l} — радужка со зрачком: взгляд перескакивает с точки на точку (саккады раз в 1,4–2,3 с)
         *       и опускается вслед за наклоном головы;</li>
         *   <li>{@code brow_r/l} — брови: в бою (isAggressive или только что ранен) внутренние концы опускаются.</li>
         * </ul>
         */
        private void face(T entity, AnimationState<T> state) {
            if (getBone("blink_r").isEmpty() && getBone("brow_r").isEmpty()) return;
            float t = (entity.tickCount + state.getPartialTick()) / 20f;
            int id = entity.getId();
            boolean staged = entity instanceof arcanum.boss.BossStage.Staged;
            float shut = debugShut >= 0 ? debugShut : staged && entity.isDeadOrDying() ? owner.fading(entity, state.getPartialTick())
                    : entity.isDeadOrDying() || entity.isSleeping() ? 1f
                    : Math.max(Math.max(blink(id, t), (float) owner.drowsy.applyAsDouble(entity)), staged ? owner.asleep(entity, state.getPartialTick()) : 0f);
            float sy = 1f - 0.94f * shut;
            float period = 1.4f + 0.9f * hash01(id, 3);
            int k = Mth.floor(t / period);
            float a = Mth.clamp((t - k * period) / 0.07f, 0f, 1f);
            float lx = Mth.lerp(a, hash01(id * 31 + k - 1, 5), hash01(id * 31 + k, 5)) * 2f - 1f;
            float ly = Mth.lerp(a, hash01(id * 17 + k - 1, 9), hash01(id * 17 + k, 9)) * 2f - 1f;
            EntityModelData data = state.getData(DataTickets.ENTITY_MODEL_DATA);
            float pitch = data == null ? 0f : Mth.clamp(data.headPitch() / 40f, -1f, 1f);
            float px = lx * 0.15f, py = ly * 0.05f - pitch * 0.07f;
            float[] f = owner.faces.computeIfAbsent(entity, e -> new float[]{0f, t});
            float dt = Mth.clamp(t - f[1], 0f, 0.5f);
            f[1] = t;
            // гибнущий босс: брови домиком — боль, а не злость (п. 4.118)
            float target = staged && entity.isDeadOrDying() ? -0.8f : entity.isAggressive() || entity.hurtTime > 0 ? 1f : 0f;
            f[0] += (target - f[0]) * (1f - (float) Math.exp(-dt * 7f));
            float anger = debugAnger >= 0 ? debugAnger : f[0];
            for (int side = 0; side < 2; side++) {
                String s = side == 0 ? "r" : "l";
                float dir = side == 0 ? 1f : -1f;
                getBone("blink_" + s).ifPresent(b -> b.setScaleY(sy));
                getBone("look_" + s).ifPresent(b -> {
                    b.setPosX(px);
                    b.setPosY(py);
                });
                // в GenArt у brow_r поворот z < 0 опускает наружный конец (мягкое лицо) — значит, > 0 опускает внутренний
                getBone("brow_" + s).ifPresent(b -> {
                    b.setRotZ(b.getInitialSnapshot().getRotZ() + dir * anger * 0.32f);
                    b.setPosY(-anger * 0.16f);
                });
            }
        }
    }

    final Map<T, float[]> faces = new WeakHashMap<>();
    /** Отладочная сцена faces (п. 4.105): ≥ 0 — у всех глаза закрыты на эту долю, брови нахмурены на эту долю. */
    public static float debugShut = -1f, debugAnger = -1f;

    /** Доля закрытия глаза 0…1 в момент t (с): короткое моргание в начале своего цикла, иногда второе следом. */
    static float blink(int id, float t) {
        float period = 2.6f + 3.2f * hash01(id, 1);
        float ph = t + period * hash01(id, 2);
        int k = Mth.floor(ph / period);
        float x = ph - k * period, dur = 0.17f;
        float v = x < dur ? Mth.sin(Mth.PI * x / dur) : 0f;
        if (hash01(id + k * 7919, 4) < 0.25f && x >= 0.26f && x < 0.26f + dur) v = Mth.sin(Mth.PI * (x - 0.26f) / dur);
        return Math.min(1f, v * 1.5f);
    }

    /** Псевдослучайное 0…1 по паре чисел — у одного существа один и тот же ритм на всех кадрах. */
    static float hash01(int a, int b) {
        int h = a * 0x9E3779B1 + b * 0x85EBCA6B;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return (h >>> 8) / (float) (1 << 24);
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
            owner.glowing = true;
            owner.pass = owner.cubes(glow, true);
            try {
                getRenderer().reRender(model, pose, buffers, entity, type, buffers.getBuffer(type), partialTick, 0xF00000,
                        OverlayTexture.NO_OVERLAY, owner.glowTint.applyAsInt(entity));
            } finally {
                owner.glowing = false;
            }
        }
    }

    /** Слизи (Ползучая, Матерь): студень полупрозрачный, размер и «сплющивание» — как у ванильной слизи. */
    public static final class Slimy<T extends Slime & GeoEntity> extends BossGeoRenderer<T> {
        private final float shadowPerSize;

        public Slimy(EntityRendererProvider.Context ctx, String name, float shadowPerSize) {
            super(ctx, name, name, 1f, 0.25f);
            translucent(e -> -1);
            shell();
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
