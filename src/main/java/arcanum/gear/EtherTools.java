package arcanum.gear;

import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.golem.GolemWork;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.SimpleTier;

import java.util.List;

/**
 * Инструменты Эфирной стали (20.1): прочность 1400, скорость 9.0, уровень добычи — как у алмаза. Свойства набора:
 * кирка подсвечивает руды сквозь стены, топор с Shift валит дерево целиком, лопата копает 3×3, меч каждым 5-м
 * ударом пускает волну по линии.
 */
public final class EtherTools {
    private EtherTools() {}

    public static final Tier TIER = new SimpleTier(BlockTags.INCORRECT_FOR_DIAMOND_TOOL, 1400, 9.0f, 4.0f, 18,
            () -> Ingredient.of(Reg.ETHER_STEEL_INGOT.get()));

    /** Подсветка руд: радиус, цена в эфире посоха из инвентаря, сколько тиков видно, перезарядка. */
    public static final int REVEAL_RADIUS = 8;
    public static final float REVEAL_COST = 10f;
    public static final int REVEAL_TICKS = 200;
    public static final int REVEAL_COOLDOWN = 40;
    /** Волна меча: каждый 5-й удар, на 6 блоков вперёд, 75 % урона удара. */
    public static final int WAVE_EVERY = 5;
    public static final double WAVE_RANGE = 6;
    public static final float WAVE_FACTOR = 0.75f;

    /** Защита от рекурсии: блоки, сломанные свойством инструмента, сами свойство не запускают. */
    private static final ThreadLocal<Boolean> BUSY = ThreadLocal.withInitial(() -> false);

    private static void breakAll(ServerPlayer player, ItemStack tool, List<BlockPos> blocks) {
        BUSY.set(true);
        try {
            for (BlockPos p : blocks) {
                if (tool.isEmpty()) break;
                player.gameMode.destroyBlock(p);
            }
        } finally {
            BUSY.set(false);
        }
    }

    /** Взять эфир из первого посоха или Эфирной батареи в инвентаре, где его хватает. В творческом — бесплатно. */
    public static boolean payFromStaff(Player player, float cost) {
        if (player.getAbilities().instabuild) return true;
        for (ItemStack s : player.getInventory().items) {
            if (!arcanum.staff.EtherStore.holds(s)) continue;
            float ether = arcanum.staff.EtherStore.ether(s);
            if (ether + 1e-4f < cost) continue;
            arcanum.staff.EtherStore.set(s, ether - cost);
            return true;
        }
        return false;
    }

    private static void tooltip(List<Component> tooltip, String key) {
        tooltip.add(Component.translatable("tooltip.arcanum." + key).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    /** Кирка: ПКМ — подсветить руды в радиусе 8 сквозь стены на 10 секунд (10 эфира из посоха в инвентаре). */
    public static class Pickaxe extends PickaxeItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Pickaxe(Properties properties) {
            super(TIER, properties.attributes(PickaxeItem.createAttributes(TIER, 1.0f, -2.8f)));
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide) return InteractionResultHolder.success(stack);
            if (!payFromStaff(player, REVEAL_COST)) {
                player.displayClientMessage(Component.translatable("message.arcanum.ore_reveal_no_ether", (int) REVEAL_COST), true);
                return InteractionResultHolder.fail(stack);
            }
            player.getCooldowns().addCooldown(this, REVEAL_COOLDOWN);
            level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1f, 1.2f);
            if (player instanceof ServerPlayer sp) {
                Net.send(sp, new Net.OreReveal(player.blockPosition(), REVEAL_RADIUS, REVEAL_TICKS));
            }
            return InteractionResultHolder.consume(stack);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "ether_steel_pickaxe");
        }
    }

    /** Топор: с Shift валит всё дерево (связку брёвен с живой листвой, как у Дровосека). */
    public static class Axe extends AxeItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Axe(Properties properties) {
            super(TIER, properties.attributes(AxeItem.createAttributes(TIER, 5.0f, -3.0f)));
        }

        @Override
        public boolean mineBlock(ItemStack stack, Level level, BlockState state, BlockPos pos, LivingEntity miner) {
            boolean result = super.mineBlock(stack, level, state, pos, miner);
            if (!BUSY.get() && level instanceof ServerLevel server && miner instanceof ServerPlayer player
                    && player.isShiftKeyDown() && state.is(BlockTags.LOGS)) {
                breakAll(player, stack, GolemWork.tree(server, pos));
            }
            return result;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "ether_steel_axe");
        }
    }

    /** Лопата: копает 3×3 поперёк взгляда — только то, что берётся лопатой. С Shift — один блок. */
    public static class Shovel extends ShovelItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Shovel(Properties properties) {
            super(TIER, properties.attributes(ShovelItem.createAttributes(TIER, 1.5f, -3.0f)));
        }

        @Override
        public boolean mineBlock(ItemStack stack, Level level, BlockState state, BlockPos pos, LivingEntity miner) {
            boolean result = super.mineBlock(stack, level, state, pos, miner);
            if (!BUSY.get() && level instanceof ServerLevel && miner instanceof ServerPlayer player && !player.isShiftKeyDown()
                    && state.is(BlockTags.MINEABLE_WITH_SHOVEL)) {
                Direction.Axis axis = Direction.orderedByNearest(player)[0].getAxis();
                List<BlockPos> around = new java.util.ArrayList<>();
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                    if (a == 0 && b == 0) continue;
                    BlockPos p = switch (axis) {
                        case X -> pos.offset(0, a, b);
                        case Y -> pos.offset(a, 0, b);
                        case Z -> pos.offset(a, b, 0);
                    };
                    BlockState s = level.getBlockState(p);
                    if (s.is(BlockTags.MINEABLE_WITH_SHOVEL) && s.getDestroySpeed(level, p) >= 0) around.add(p);
                }
                breakAll(player, stack, around);
            }
            return result;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "ether_steel_shovel");
        }
    }

    /** Меч: каждый 5-й удар — волна по линии взгляда, бьющая всех на 6 блоков на 75 % урона. */
    public static class Sword extends SwordItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Sword(Properties properties) {
            super(TIER, properties.attributes(SwordItem.createAttributes(TIER, 3, -2.4f)));
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            boolean result = super.hurtEnemy(stack, target, attacker);
            if (attacker.level() instanceof ServerLevel level && attacker instanceof Player player) {
                int strikes = stack.getOrDefault(Reg.STRIKES.get(), 0) + 1;
                if (strikes >= WAVE_EVERY) {
                    strikes = 0;
                    wave(level, player, target);
                }
                stack.set(Reg.STRIKES.get(), strikes);
            }
            return result;
        }

        /** Волна: все живые на линии взгляда (кроме удара и самого игрока) получают 75 % урона. */
        public static int wave(ServerLevel level, Player player, LivingEntity struck) {
            Vec3 from = player.getEyePosition();
            Vec3 dir = player.getLookAngle();
            Vec3 to = from.add(dir.scale(WAVE_RANGE));
            float damage = (float) player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * WAVE_FACTOR;
            int hit = 0;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(1.0))) {
                if (e == player || e == struck || !e.isAlive()) continue;
                // Волна шириной в блок: линия взгляда проходит не дальше блока от тела.
                if (e.getBoundingBox().inflate(1.0).clip(from, to).isEmpty()) continue;
                if (e.hurt(level.damageSources().playerAttack(player), damage)) hit++;
            }
            // п. 4.130: волна — летящий серп света, а не шесть ванильных взмахов
            arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.BLADE, from.add(dir.scale(0.8)).add(0, -0.25, 0), dir.scale(WAVE_RANGE), 0x7FE0FF, 1.1f);
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1f, 0.7f);
            return hit;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "ether_steel_sword");
        }
    }
}
