package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.familiar.Bond;
import arcanum.familiar.BondCharmItem;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.Familiars;
import arcanum.familiar.logic.BondMath;
import arcanum.mob.EtherMoth;
import arcanum.mob.FrostStag;
import arcanum.mob.MistHeron;
import arcanum.mob.MoonLynx;
import arcanum.mob.VoidRay;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Фамильяры п. 4.121: приручение и приказы, кулон уз и возвращение погибшего, умения пятерых зверей, седло и правило арены.
 * Умения действуют по округе — пакеты свои, а игроков после теста уводим далеко.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class FamiliarGameTests {
    private FamiliarGameTests() {}

    private static ServerPlayer player(GameTestHelper helper, BlockPos at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(helper.absolutePos(at).getBottomCenter());
        return p;
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.SMOOTH_STONE);
    }

    private static void hold(ServerPlayer p, Item item, int n) {
        p.setItemInHand(InteractionHand.MAIN_HAND, n == 0 ? ItemStack.EMPTY : new ItemStack(item, n));
    }

    private static boolean click(ServerPlayer p, Entity e, boolean sneak) {
        p.setShiftKeyDown(sneak);
        boolean done = e.interact(p, InteractionHand.MAIN_HAND).consumesAction();
        p.setShiftKeyDown(false);
        return done;
    }

    private static <T extends Mob> T tamed(GameTestHelper helper, EntityType<T> type, BlockPos at, ServerPlayer owner, int level) {
        T m = helper.spawn(type, at);
        Familiars.tame((Familiar) m, owner);
        if (level > 1) ((Familiar) m).bond().gain(BondMath.threshold(level));
        return m;
    }

    private static void finish(GameTestHelper helper, Entity... es) {
        for (Entity e : es) {
            if (e instanceof ServerPlayer p) {
                p.stopRiding();
                p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
            } else e.discard();
        }
        helper.succeed();
    }

    /** Лакомство из рук крадущегося приручает не позже odds + 2; стоя — не берёт; приказы слушает только хозяина; свой не ранит. */
    @GameTest(template = "empty", batch = "familiars", timeoutTicks = 60)
    public static void familiarTamesAndObeys(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3)), stranger = player(helper, new BlockPos(1, 1, 3));
        MoonLynx lynx = helper.spawn(Reg.MOON_LYNX.get(), new BlockPos(1, 1, 1));
        lynx.setNoAi(true);
        hold(p, Items.RABBIT, 16);
        helper.assertTrue(!click(p, lynx, false) && p.getMainHandItem().getCount() == 16, "стоящему лакомство не скормить");
        int fed = 0;
        while (!lynx.isBonded() && fed < 20) {
            helper.assertTrue(click(p, lynx, true), "лакомство не взяла");
            fed++;
        }
        helper.assertTrue(lynx.isBonded() && fed <= FamiliarKind.MOON_LYNX.odds + 2, "приручение заняло " + fed + " угощений");
        helper.assertTrue(p.getMainHandItem().getCount() == 16 - fed, "угощения не потрачены: осталось " + p.getMainHandItem().getCount());
        helper.assertTrue(lynx.getOwner() == p && lynx.bond().follows() && lynx.isPersistenceRequired(), "не признала хозяина");

        hold(p, Items.AIR, 0);
        click(p, lynx, false);
        helper.assertTrue(lynx.bond().stays(), "щелчок пустой рукой — ждать");
        click(stranger, lynx, false);
        helper.assertTrue(lynx.bond().stays(), "послушалась чужого");
        Familiars.onCard(stranger, lynx.getId(), 2);
        helper.assertTrue(lynx.bond().stays(), "чужой приказал через карточку");
        Familiars.onCard(p, lynx.getId(), 2);
        helper.assertTrue(lynx.bond().roams() && lynx.hasRestriction(), "карточка: стеречь место");
        click(p, lynx, false);
        click(p, lynx, false);
        helper.assertTrue(lynx.bond().follows() && !lynx.hasRestriction(), "снова следом");

        float hp = lynx.getHealth(), max = lynx.getMaxHealth();
        lynx.hurt(helper.getLevel().damageSources().playerAttack(p), 5f);
        helper.assertTrue(lynx.getHealth() == hp, "хозяин ранил своего зверя");
        lynx.hurt(helper.getLevel().damageSources().playerAttack(stranger), 5f);
        helper.assertTrue(lynx.getHealth() < hp, "удар чужого не прошёл");
        Familiars.gain(lynx, BondMath.threshold(3));
        helper.assertTrue(lynx.bond().level() == 3 && lynx.getMaxHealth() == max + 2 * FamiliarKind.MOON_LYNX.healthPerLevel,
                "уровень " + lynx.bond().level() + ", здоровье " + lynx.getMaxHealth());
        hp = lynx.getHealth();
        hold(p, Items.COOKED_RABBIT, 2);
        helper.assertTrue(click(p, lynx, false) && lynx.getHealth() > hp, "угощение не лечит");
        Familiars.onCard(p, lynx.getId(), 3);
        helper.assertTrue(!lynx.isBonded(), "не отпустили на волю");
        finish(helper, lynx, p, stranger);
    }

    /** Кулон: забрал и выпустил с тем же уровнем и именем; погибший вернулся потускневшим и ожил от эфира чанка. */
    @GameTest(template = "empty", batch = "familiars", timeoutTicks = 60)
    public static void bondCharmStoresAndRevives(GameTestHelper helper) {
        floor(helper);
        ServerLevel level = helper.getLevel();
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        FrostStag stag = tamed(helper, Reg.FROST_STAG.get(), new BlockPos(1, 1, 1), p, 3);
        stag.setCustomName(Component.literal("Иней"));
        stag.bond().saddle(true);
        hold(p, Reg.BOND_CHARM.get(), 1);
        helper.assertTrue(p.getMainHandItem().getItem().interactLivingEntity(p.getMainHandItem(), p, stag, InteractionHand.MAIN_HAND).consumesAction(), "кулон не сработал");
        ItemStack charm = p.getMainHandItem();
        helper.assertTrue(stag.isRemoved() && BondCharmItem.kind(charm) == FamiliarKind.FROST_STAG && !BondCharmItem.faded(charm), "в кулоне пусто");
        helper.assertTrue(charm.getHoverName().getString().contains("Иней"), "имя: " + charm.getHoverName().getString());
        Vec3 at = helper.absoluteVec(new Vec3(2, 1, 2));
        helper.assertTrue(BondCharmItem.release(level, charm, p, at) instanceof FrostStag, "не вышел из кулона");
        FrostStag out = level.getEntitiesOfClass(FrostStag.class, p.getBoundingBox().inflate(6)).get(0);
        helper.assertTrue(out.bond().ownedBy(p) && out.bond().level() == 3 && out.bond().saddled() && out.getMaxHealth() == stag.getMaxHealth(),
                "вышел не тем: уровень " + out.bond().level() + ", здоровье " + out.getMaxHealth());

        hold(p, Items.AIR, 0);
        out.kill();
        ItemStack faded = ItemStack.EMPTY;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++)
            if (BondCharmItem.faded(p.getInventory().getItem(i))) faded = p.getInventory().getItem(i);
        helper.assertTrue(!faded.isEmpty(), "погибший не вернулся в кулон");
        helper.assertTrue(BondCharmItem.release(level, faded, p, at) == null, "потускневший кулон не должен выпускать");
        var aura = ChunkAura.get(level, p.blockPosition());
        ChunkAura.set(level, p.blockPosition(), aura.withEther(BondCharmItem.REVIVE_ETHER - 5));
        helper.assertTrue(!BondCharmItem.revive(level, p, faded), "ожил без эфира");
        ChunkAura.set(level, p.blockPosition(), aura.withEther(BondCharmItem.REVIVE_ETHER + 5));
        helper.assertTrue(BondCharmItem.revive(level, p, faded) && !BondCharmItem.faded(faded), "эфир не вернул к жизни");
        helper.assertTrue(ChunkAura.get(level, p.blockPosition()).ether() < 6, "эфир не потрачен");
        ChunkAura.set(level, p.blockPosition(), aura);
        Mob again = BondCharmItem.release(level, faded, p, at);
        helper.assertTrue(again != null && again.isAlive() && again.getHealth() > 0, "оживший не вышел");
        finish(helper, again, p);
    }

    /** Рысь: по приказу прыгает на цель (на 5 уровне та светится), сама вступается за хозяина; крипера не трогает. */
    @GameTest(template = "empty", batch = "familiar_lynx", timeoutTicks = 200)
    public static void lynxFightsBesideOwner(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, new BlockPos(0, 1, 0));
        MoonLynx lynx = tamed(helper, Reg.MOON_LYNX.get(), new BlockPos(1, 1, 1), p, 5);
        Mob husk = helper.spawnWithNoFreeWill(EntityType.HUSK, new BlockPos(4, 1, 4));
        Mob creeper = helper.spawnWithNoFreeWill(EntityType.CREEPER, new BlockPos(4, 1, 0));
        helper.assertTrue(!lynx.familiarAbility(p, creeper), "бросилась на крипера");
        helper.assertTrue(Familiars.ability(p, husk.getId()), "приём не начался");
        helper.assertTrue(lynx.getTarget() == husk && husk.hasEffect(MobEffects.GLOWING) && lynx.bond().cooldown() > 0, "цель не взята");
        helper.assertTrue(!Familiars.ability(p, husk.getId()), "приём без отдыха");
        boolean[] hit = {false};
        helper.succeedWhen(() -> {
            if (!hit[0]) {
                helper.assertTrue(husk.getHealth() < husk.getMaxHealth(), "рысь ещё не ударила");
                hit[0] = true;
                husk.discard();
                lynx.setTarget(null);
                Mob other = helper.spawnWithNoFreeWill(EntityType.HUSK, new BlockPos(4, 1, 3));
                p.setLastHurtMob(other);
            }
            helper.assertTrue(lynx.getTarget() != null && lynx.getTarget() != husk && lynx.getTarget().getType() == EntityType.HUSK, "не вступилась за хозяина");
            creeper.discard();
            lynx.getTarget().discard();
            lynx.discard();
            p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        });
    }

    /** Мотылёк под крышей светит и уносит свет с собой; чует узел силы и ведёт к нему. */
    @GameTest(template = "empty", batch = "familiar_moth", timeoutTicks = 200)
    public static void mothLightsAndGuides(GameTestHelper helper) {
        floor(helper);
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
        ServerPlayer p = player(helper, new BlockPos(2, 1, 2));
        EtherMoth moth = tamed(helper, Reg.ETHER_MOTH.get(), new BlockPos(1, 2, 1), p, 1);
        var node = Reg.AURA_NODE.get().create(helper.getLevel());
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 13.5));
        node.moveTo(at.x, at.y, at.z);
        BlockPos[] light = {null};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertTrue(moth.lightPos() != null, "не светит");
                    helper.assertTrue(helper.getLevel().getBlockState(moth.lightPos()).is(Reg.MOTH_LIGHT.get()), "блока света нет");
                })
                .thenExecute(() -> {
                    helper.getLevel().addFreshEntity(node);
                    light[0] = moth.lightPos();
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(moth.familiarAbility(p, null) && moth.guiding() != null, "не чует узел");
                    helper.assertTrue(moth.guiding().closerThan(node.blockPosition(), 1.5), "ведёт не туда: " + moth.guiding() + " вместо " + node.blockPosition());
                    BlockPos was = moth.lightPos();
                    moth.discard();
                    helper.assertTrue(was == null || helper.getLevel().getBlockState(was).isAir(), "свет остался без мотылька");
                    finish(helper, node, p);
                });
    }

    /** Цапля: улов падает к хозяину и крепит узы; на 5 уровне туман сбивает преследователей. */
    @GameTest(template = "empty", batch = "familiar_heron", timeoutTicks = 60)
    public static void heronFishesAndCovers(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        MistHeron heron = tamed(helper, Reg.MIST_HERON.get(), new BlockPos(1, 1, 1), p, 1);
        heron.setNoAi(true);
        ItemStack got = heron.haul();
        helper.assertTrue(got != null && !got.isEmpty() && heron.bond().xp() == 6, "улова нет, опыт " + heron.bond().xp());
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, heron.getBoundingBox().inflate(3), e -> e.getItem().is(got.getItem()));
        helper.assertTrue(!drops.isEmpty(), "улов не упал");
        drops.forEach(Entity::discard);
        Mob husk = helper.spawnWithNoFreeWill(EntityType.HUSK, new BlockPos(4, 1, 1));
        husk.setTarget(p);
        helper.assertTrue(husk.getTarget() == p, "кадавр не взял цель");
        helper.assertTrue(heron.cover(p) >= 1 && husk.getTarget() == null && p.hasEffect(MobEffects.INVISIBILITY), "туман не укрыл");
        finish(helper, heron, husk, p);
    }

    /** Под седоком место оленя приходит пакетами (absMoveTo равняет и xo) — вода под копытами всё равно мёрзнет. */
    @GameTest(template = "empty", batch = "familiar_ice", timeoutTicks = 60)
    public static void riddenStagFreezesWater(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.SMOOTH_STONE);
            helper.setBlock(new BlockPos(x, 1, z), z < 2 || x == 0 || x == 4 || z == 4 ? Blocks.SMOOTH_STONE : Blocks.WATER);
        }
        ServerPlayer p = player(helper, new BlockPos(2, 2, 0));
        FrostStag stag = tamed(helper, Reg.FROST_STAG.get(), new BlockPos(2, 2, 0), p, 1);
        stag.bond().saddle(true);
        helper.assertTrue(Familiars.mount(stag, p), "не сел верхом");
        Vec3 from = helper.absolutePos(new BlockPos(2, 2, 0)).getBottomCenter();
        helper.onEachTick(() -> {
            if (!stag.isRemoved()) stag.absMoveTo(from.x, from.y, from.z + 0.1 * (stag.tickCount % 10), 0f, 0f);
        });
        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.FROSTED_ICE, new BlockPos(2, 1, 2));
            finish(helper, stag, p);
        });
    }

    /** Олень: обычное седло, посадка щелчком, рывок сбивает встречных, но не своих; снятое седло падает. */
    @GameTest(template = "empty", batch = "familiar_stag", timeoutTicks = 60)
    public static void stagCarriesAndTramples(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, new BlockPos(4, 1, 4));
        FrostStag stag = tamed(helper, Reg.FROST_STAG.get(), new BlockPos(2, 1, 1), p, 1);
        stag.setNoAi(true);
        MoonLynx mate = tamed(helper, Reg.MOON_LYNX.get(), new BlockPos(1, 1, 3), p, 1);
        mate.setNoAi(true);
        helper.assertTrue(!Familiars.mount(stag, p), "без седла не сесть");
        hold(p, Items.SADDLE, 1);
        helper.assertTrue(click(p, stag, false) && stag.bond().saddled() && p.getMainHandItem().isEmpty(), "седло не надето");
        helper.assertTrue(click(p, stag, false) && p.getVehicle() == stag && stag.getControllingPassenger() == p, "не сел верхом");
        helper.assertTrue(Familiars.ability(p, -1) && stag.bond().dashing(), "рывка нет");
        Mob pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 1, 3));
        Vec3 ahead = stag.position().add(Vec3.directionFromRotation(0, stag.getYRot()).scale(1.4));
        pig.moveTo(ahead);
        mate.moveTo(ahead);
        float hp = pig.getHealth(), mine = mate.getHealth();
        int n = stag.trample();
        helper.assertTrue(n >= 1 && pig.getHealth() < hp, "рывок никого не сбил");
        helper.assertTrue(mate.getHealth() == mine && p.getHealth() == p.getMaxHealth(), "задел своих");
        helper.assertTrue(stag.trample() == 0, "второй раз за рывок того же не бьёт");
        Familiars.onCard(p, stag.getId(), 4);
        helper.assertTrue(p.getVehicle() == null && !stag.bond().saddled(), "седло не снято");
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, stag.getBoundingBox().inflate(3), e -> e.getItem().is(Items.SADDLE));
        helper.assertTrue(!drops.isEmpty(), "седло пропало");
        drops.forEach(Entity::discard);
        finish(helper, stag, mate, pig, p);
    }

    /** Скат: упряжь; с третьего уровня подхватывает падающего хозяина и гасит падение. */
    @GameTest(template = "empty", batch = "familiar_ray", timeoutTicks = 100)
    public static void rayCatchesFallingOwner(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        VoidRay ray = tamed(helper, Reg.VOID_RAY.get(), new BlockPos(1, 1, 1), p, 3);
        hold(p, Items.SADDLE, 1);
        click(p, ray, false);
        helper.assertTrue(!ray.bond().saddled(), "обычное седло скату не подходит");
        hold(p, Reg.RAY_HARNESS.get(), 1);
        helper.assertTrue(click(p, ray, false) && ray.bond().saddled(), "упряжь не надета");
        hold(p, Items.AIR, 0);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(p.getVehicle() == null, "подхватил стоящего");
            p.fallDistance = 12;
            ray.bondTick(p);
            helper.assertTrue(p.getVehicle() == ray && p.fallDistance == 0, "не подхватил падающего");
            helper.assertTrue(ray.familiarAbility(p, null) && ray.bond().dashing(), "рывка нет");
            finish(helper, ray, p);
        });
    }

    /** Рядом с живым боссом арены верхом нельзя. */
    @GameTest(template = "empty", batch = "familiar_arena", timeoutTicks = 60)
    public static void noRidingNearArenaBoss(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        FrostStag stag = tamed(helper, Reg.FROST_STAG.get(), new BlockPos(1, 1, 1), p, 1);
        stag.setNoAi(true);
        stag.bond().saddle(true);
        helper.assertTrue(Familiars.mount(stag, p), "без босса сесть можно");
        p.stopRiding();
        var boss = Reg.THRESHOLD_GUARDIAN.get().create(helper.getLevel());
        boss.setNoAi(true);
        Vec3 at = helper.absoluteVec(new Vec3(2, 12, 2));
        boss.moveTo(at.x, at.y, at.z);
        boss.setNoGravity(true);
        helper.getLevel().addFreshEntity(boss);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(Familiars.arenaNear(p) && !Familiars.mount(stag, p) && p.getVehicle() == null, "верхом против босса");
            finish(helper, stag, boss, p);
        });
    }
}
