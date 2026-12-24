package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.brew.Brew;
import arcanum.brew.BrewEffects;
import arcanum.brew.Kitchen;
import arcanum.brew.ThrownFlask;
import arcanum.brew.logic.BrewMath;
import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.EtherStore;
import arcanum.warp.Warp;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

/** Зелья и медовая кухня (п. 4.126): настой в Тигле, что делает каждый эликсир и каждая колба, блюда и пирог. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class BrewGameTests {
    private BrewGameTests() {}

    private static final BlockPos HEAT = new BlockPos(2, 1, 2), POT = new BlockPos(2, 2, 2);
    private static final int UP = 40;

    // ---------- Тигель ----------

    /** Раствор становится настоем на три порции: склянкой — эликсир, метательной колбой — колба, потом Тигель пуст. */
    @GameTest(template = "empty", timeoutTicks = 300)
    public static void brewFillsBottlesAndFlasks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerKnowledge.of(player).doneEntries.add(ArcanumMod.rl("alchemy/brewing"));
        helper.setBlock(HEAT, Blocks.MAGMA_BLOCK);
        helper.setBlock(POT, Reg.CRUCIBLE.get());
        CrucibleBlockEntity be = (CrucibleBlockEntity) helper.getBlockEntity(POT);
        be.init(CrucibleBlockEntity.MAX_WATER, player.getUUID());
        be.addEssences(new EssenceList(Map.of(ArcanumMod.rl("saxum"), 8, ArcanumMod.rl("tutela"), 6, ArcanumMod.rl("aqua"), 4)));
        helper.spawnItem(Reg.ASH_THISTLE.get().asItem(), 2.5f, 2.6f, 2.5f);
        BlockPos at = helper.absolutePos(POT);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(be.brew() == Brew.STONESKIN, "настой не вышел: " + be.solution()))
                .thenExecute(() -> {
                    helper.assertTrue(be.portions() == BrewMath.PORTIONS && be.total() == 0, "порций " + be.portions() + ", осталось эссенций " + be.total());
                    // настой переживает сохранение
                    var tag = be.saveWithoutMetadata(level.registryAccess());
                    CrucibleBlockEntity copy = new CrucibleBlockEntity(at, level.getBlockState(at));
                    copy.loadWithComponents(tag, level.registryAccess());
                    helper.assertTrue(copy.brew() == Brew.STONESKIN && copy.portions() == BrewMath.PORTIONS, "сохранение: " + tag);
                    // пока настой в Тигле, предметы в нём не растворяются
                    helper.spawnItem(Items.IRON_INGOT, 2.5f, 2.6f, 2.5f);
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertItemEntityPresent(Items.IRON_INGOT, POT, 2.0);
                    helper.assertTrue(be.total() == 0 && be.brew() == Brew.STONESKIN, "железо растворилось в настое");
                    pour(helper, player, at, Items.GLASS_BOTTLE);
                    helper.assertTrue(has(player, Reg.ELIXIRS.get(Brew.STONESKIN).get()) && be.portions() == 2, "склянка: осталось " + be.portions());
                    pour(helper, player, at, Reg.THROWING_FLASK.get());
                    helper.assertTrue(has(player, Reg.FLASKS.get(Brew.STONESKIN).get()) && be.portions() == 1, "колба: осталось " + be.portions());
                    pour(helper, player, at, Items.GLASS_BOTTLE);
                    helper.assertTrue(be.brew() == null && be.portions() == 0 && be.water() == 0, "Тигель должен опустеть: " + be.brew() + ", вода " + be.water());
                })
                .thenSucceed();
    }

    private static void pour(GameTestHelper helper, ServerPlayer player, BlockPos at, Item vessel) {
        ServerLevel level = helper.getLevel();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(vessel));
        level.getBlockState(at).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
    }

    private static boolean has(ServerPlayer p, Item item) {
        return p.getInventory().contains(s -> s.is(item));
    }

    // ---------- площадка ----------

    /** Площадки в небе перекрываются с соседними тестами и отпускают их чанки, поэтому у каждой — своя очередь (batch). */
    private static void force(ServerLevel level, BlockPos at, boolean on) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) ArcanumGameTests.hold(level, (at.getX() >> 4) + x, (at.getZ() >> 4) + z, on);
    }

    private static BlockPos yard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).above(UP);
        force(level, c, true);
        level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(16), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) {
            level.setBlock(c.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 0; y <= 6; y++) if (!level.getBlockState(c.offset(x, y, z)).isAir()) level.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        return c;
    }

    private static void whenReady(GameTestHelper helper, BlockPos c, Runnable run) {
        helper.runAfterDelay(10, () -> awake(helper, c, run));
    }

    private static void awake(GameTestHelper helper, BlockPos c, Runnable run) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) if (!helper.getLevel().isPositionEntityTicking(c.offset(x * 10, 0, z * 10))) {
            helper.runAfterDelay(2, () -> awake(helper, c, run));
            return;
        }
        run.run();
    }

    private static void finish(GameTestHelper helper, BlockPos c) {
        ServerLevel level = helper.getLevel();
        level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(16), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        force(level, c, false);
        helper.succeed();
    }

    /** Кадавр без брони на 200 здоровья; {@code still} — совсем без ИИ, иначе просто без желаний (но его можно толкать). */
    private static Mob husk(ServerLevel level, BlockPos c, double x, double z, boolean still) {
        Mob m = EntityType.HUSK.create(level);
        if (still) m.setNoAi(true);
        m.goalSelector.removeAllGoals(g -> true);
        m.targetSelector.removeAllGoals(g -> true);
        m.setPersistenceRequired();
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        m.setHealth(200);
        m.getAttribute(Attributes.ARMOR).setBaseValue(0);
        m.moveTo(c.getX() + 0.5 + x, c.getY(), c.getZ() + 0.5 + z, 0, 0);
        level.addFreshEntity(m);
        return m;
    }

    private static float lost(LivingEntity e) {
        return e.getMaxHealth() - e.getHealth();
    }

    // ---------- эликсиры ----------

    /** Каменная кожа режет урон, медовый покров липнет к бьющему, громовая жила перескакивает на двоих. */
    @GameTest(template = "empty", batch = "brew_fight", timeoutTicks = 200)
    public static void brewElixirsInFight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            Mob stone = husk(level, c, -8, -8, true);
            BrewEffects.drink(stone, Brew.STONESKIN);
            stone.hurt(level.damageSources().generic(), 10);
            helper.assertTrue(Math.abs(lost(stone) - 7) < 0.01, "каменная кожа: " + lost(stone));

            Mob ward = husk(level, c, 8, -8, true), rude = husk(level, c, 8, -7, true);
            BrewEffects.drink(ward, Brew.HONEYWARD);
            ward.hurt(level.damageSources().mobAttack(rude), 2);
            helper.assertTrue(rude.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && rude.hasEffect(MobEffects.WEAKNESS), "бьющий не увяз в меду");

            Mob by = husk(level, c, -8, 8, true), a = husk(level, c, -6.5, 8, true), b = husk(level, c, -3.5, 8, true), d = husk(level, c, -0.5, 8, true), e = husk(level, c, 2.5, 8, true);
            a.hurt(level.damageSources().mobAttack(by), 2);
            helper.assertTrue(lost(b) == 0, "без настоя молнии нет");
            BrewEffects.drink(by, Brew.STORMBLOOD);
            a.invulnerableTime = 0;
            a.hurt(level.damageSources().mobAttack(by), 2);
            helper.assertTrue(Math.abs(lost(b) - BrewMath.STORM_DAMAGE) < 0.01 && Math.abs(lost(d) - BrewMath.STORM_DAMAGE) < 0.01, "двое рядом: " + lost(b) + ", " + lost(d));
            helper.assertTrue(lost(e) == 0 && lost(by) == 0 && Math.abs(lost(a) - 4) < 0.01, "третьего, хозяина и самого битого молния не трогает: " + lost(e) + ", " + lost(by) + ", " + lost(a));
            finish(helper, c);
        });
    }

    /** Искра Феникса: вместо смерти — вспышка, и только один раз. */
    @GameTest(template = "empty", batch = "brew_phoenix", timeoutTicks = 200)
    public static void brewPhoenixSavesOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            Mob hero = husk(level, c, 0, 0, true), foe = husk(level, c, 2, 0, true), far = husk(level, c, 9, 0, true);
            BrewEffects.drink(hero, Brew.PHOENIX);
            hero.hurt(level.damageSources().generic(), 5000);
            helper.assertTrue(hero.isAlive() && Math.abs(hero.getHealth() - BrewMath.PHOENIX_HEALTH) < 0.01, "не спасла: " + hero.getHealth());
            helper.assertTrue(!BrewEffects.has(hero, Brew.PHOENIX) && hero.hasEffect(MobEffects.FIRE_RESISTANCE), "искра должна сгореть");
            helper.assertTrue(foe.isOnFire() && lost(foe) > 0 && !far.isOnFire() && lost(far) == 0, "вспышка жжёт только близких: " + lost(foe) + ", " + lost(far));
            hero.invulnerableTime = 0;
            hero.hurt(level.damageSources().generic(), 5000);
            helper.assertTrue(!hero.isAlive(), "второй раз не спасает");
            finish(helper, c);
        });
    }

    /** Сумеречный плащ: издали не замечают, вплотную — да, с первым ударом спадает. Прыгучесть: без урона и вверх. */
    @GameTest(template = "empty", batch = "brew_cloak", timeoutTicks = 200)
    public static void brewCloakAndBounce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            Mob sly = husk(level, c, 0, 0, true), near = husk(level, c, 2, 0, true), far = husk(level, c, 8, 0, true);
            far.setTarget(sly);
            helper.assertTrue(far.getTarget() == sly, "до плаща цель видна");
            BrewEffects.drink(sly, Brew.UMBRAL);
            helper.assertTrue(far.getTarget() == null && sly.hasEffect(MobEffects.INVISIBILITY), "плащ сбивает со следа");
            far.setTarget(sly);
            near.setTarget(sly);
            helper.assertTrue(far.getTarget() == null && near.getTarget() == sly, "издали не видят, вплотную чуют");
            near.hurt(level.damageSources().mobAttack(sly), 2);
            helper.assertTrue(!BrewEffects.has(sly, Brew.UMBRAL) && !sly.hasEffect(MobEffects.INVISIBILITY), "удар снимает плащ");

            Mob ball = husk(level, c, 0, 6, true);
            BrewEffects.drink(ball, Brew.BOUNCE);
            ball.causeFallDamage(12, 1, level.damageSources().fall());
            helper.assertTrue(lost(ball) == 0 && ball.getDeltaMovement().y > 0.9, "отскок: " + lost(ball) + ", " + ball.getDeltaMovement());
            finish(helper, c);
        });
    }

    /** Эфирный прилив понемногу наполняет батарею. */
    @GameTest(template = "empty")
    public static void brewTideFillsBattery(GameTestHelper helper) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        ItemStack battery = new ItemStack(Reg.ETHER_BATTERY.get());
        EtherStore.set(battery, 3);
        p.getInventory().setItem(5, battery);
        helper.assertTrue(BrewEffects.tide(p) == BrewMath.TIDE_RATE && EtherStore.ether(p.getInventory().getItem(5)) == 3 + BrewMath.TIDE_RATE, "прилив: " + EtherStore.ether(p.getInventory().getItem(5)));
        EtherStore.set(p.getInventory().getItem(5), EtherStore.capacity(battery));
        helper.assertTrue(BrewEffects.tide(p) == 0, "полная батарея не переполняется");
        helper.succeed();
    }

    // ---------- колбы ----------

    /** Брошенная колба разбивается и действует: камень держит, пламя жжёт, молния скачет, мёд растекается, прыгун подбрасывает. */
    @GameTest(template = "empty", batch = "brew_flasks", timeoutTicks = 260)
    public static void brewFlasksBurst(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            // настоящая летящая колба
            Mob rock = husk(level, c, -8, -8, true);
            ThrownFlask flask = new ThrownFlask(Reg.THROWN_FLASK.get(), level);
            flask.setPos(rock.getX(), rock.getY() + 5, rock.getZ());
            flask.setItem(new ItemStack(Reg.FLASKS.get(Brew.STONESKIN).get()));
            level.addFreshEntity(flask);

            Mob burnt = husk(level, c, 8, -8, true), cold = husk(level, c, 2, -8, true);
            ThrownFlask.burst(level, burnt.position(), null, Brew.PHOENIX);
            helper.assertTrue(burnt.isOnFire() && Math.abs(lost(burnt) - BrewMath.FIRE_DAMAGE) < 0.01 && lost(cold) == 0, "пламя: " + lost(burnt) + ", в шести блоках " + lost(cold));

            Mob[] line = new Mob[4];
            for (int i = 0; i < 4; i++) line[i] = husk(level, c, -8 + i * 4, 8, true);
            int n = ThrownFlask.burst(level, line[0].position(), null, Brew.STORMBLOOD);
            helper.assertTrue(n == 4 && lost(line[3]) > 0, "цепь: " + n + ", последнему " + lost(line[3]));

            Mob seen = husk(level, c, 8, 3, true);
            seen.setTarget(cold);
            ThrownFlask.burst(level, seen.position(), null, Brew.TRUESIGHT);
            helper.assertTrue(seen.hasEffect(MobEffects.GLOWING) && seen.hasEffect(MobEffects.BLINDNESS) && seen.getTarget() == null, "вспышка слепит и подсвечивает");
            seen.discard();

            Mob up = husk(level, c, 8, 3, true);
            ThrownFlask.burst(level, up.position(), null, Brew.BOUNCE);
            helper.assertTrue(up.getDeltaMovement().y > 0.9, "подброс: " + up.getDeltaMovement());

            ThrownFlask.burst(level, Vec3.atBottomCenterOf(c), null, Brew.HONEYWARD);
            helper.assertTrue(level.getBlockState(c).is(Reg.HONEY_FILM.get()) && level.getBlockState(c.offset(2, 0, 1)).is(Reg.HONEY_FILM.get()) && level.getBlockState(c.offset(4, 0, 0)).isAir(), "лужа мёда");

            helper.runAfterDelay(50, () -> {
                helper.assertTrue(flask.isRemoved() && rock.hasEffect(Reg.STASIS), "колба не долетела: " + flask.isRemoved() + " " + rock.getActiveEffects());
                finish(helper, c);
            });
        });
    }

    /** Воронка стягивает к середине, сумрак слепит и сбивает с цели. */
    @GameTest(template = "empty", batch = "brew_clouds", timeoutTicks = 260)
    public static void brewCloudsPullAndBlind(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            Mob west = husk(level, c, -5, -4, false), east = husk(level, c, 5, -4, false);
            Vec3 mid = Vec3.atBottomCenterOf(c.offset(0, 0, -4));
            Mob lost = husk(level, c, 0, 8, true);
            lost.setTarget(west);
            helper.runAfterDelay(5, () -> {
                ThrownFlask.burst(level, mid, null, Brew.ETHER_TIDE);
                ThrownFlask.burst(level, lost.position(), null, Brew.UMBRAL);
            });
            helper.runAfterDelay(5 + BrewMath.PULL_TICKS, () -> {
                double a = west.position().distanceTo(mid), b = east.position().distanceTo(mid);
                helper.assertTrue(a < 2.5 && b < 2.5, "воронка не стянула: " + a + ", " + b);
                helper.assertTrue(lost.hasEffect(MobEffects.BLINDNESS) && lost.getTarget() == null, "сумрак не ослепил");
                finish(helper, c);
            });
        });
    }

    // ---------- кухня ----------

    /** Блюда дают своё, похлёбка возвращает миску, вечерний настой снимает Помутнение, пирог — ровно шесть кусков. */
    @GameTest(template = "empty")
    public static void brewKitchenFeeds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.getAbilities().instabuild = false; // иначе блюдо не тратится и миска не остаётся
        for (Kitchen.Dish d : Kitchen.Dish.values()) {
            p.removeAllEffects();
            ItemStack dish = new ItemStack(Reg.DISHES.get(d).get());
            Warp.add(p, Warp.Layer.TEMPORARY, 5);
            int before = Warp.of(p).temporary;
            ItemStack left = dish.getItem().finishUsingItem(dish, level, p);
            d.effects().forEach(e -> helper.assertTrue(p.hasEffect(e.getEffect()), d.id + " не дало " + e.getEffect()));
            if (d == Kitchen.Dish.STEW) helper.assertTrue(left.is(Items.BOWL) || has(p, Items.BOWL), "миска пропала");
            if (d == Kitchen.Dish.TEA) helper.assertTrue(Warp.of(p).temporary == before - Kitchen.TEA_WARP, "настой не успокоил");
        }
        p.removeAllEffects();
        BlockPos at = new BlockPos(2, 2, 2);
        helper.setBlock(at.below(), Blocks.STONE);
        helper.setBlock(at, Reg.HONEY_CAKE.get());
        BlockPos abs = helper.absolutePos(at);
        for (int i = 0; i < Kitchen.HoneyCake.SLICES; i++) {
            helper.assertTrue(level.getBlockState(abs).is(Reg.HONEY_CAKE.get()), "пирог кончился на куске " + i);
            Kitchen.HoneyCake.eat(level, abs, level.getBlockState(abs), p);
        }
        helper.assertTrue(level.getBlockState(abs).isAir() && p.hasEffect(Reg.COZY), "шесть кусков — и пусто");
        helper.setBlock(at, Reg.HONEY_CAKE.get());
        helper.setBlock(at.below(), Blocks.AIR);
        helper.assertTrue(level.getBlockState(abs).isAir(), "без опоры пирог не висит");
        helper.succeed();
    }
}
