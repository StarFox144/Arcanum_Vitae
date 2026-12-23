package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.mob.LivingTome;
import arcanum.mob.WanderingArcanist;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.tower.Alchemist;
import arcanum.tower.ArcanistVisits;
import arcanum.tower.MageLampBlock;
import arcanum.tower.MageTower;
import arcanum.tower.TowerHeartBlockEntity;
import arcanum.tower.TowerPlan;
import arcanum.tower.errand.Errand;
import arcanum.tower.errand.ErrandLog;
import arcanum.tower.errand.ErrandManager;
import arcanum.tower.errand.Errands;
import arcanum.tower.logic.ErrandMath;
import arcanum.tower.logic.TowerMath;
import arcanum.underside.build.Palette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Башня мага, странствующий арканист, живой том, житель-алхимик (п. 4.123). */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class TowerGameTests {
    private TowerGameTests() {}

    private static ServerPlayer player(GameTestHelper helper, BlockPos at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(helper.absolutePos(at).getBottomCenter());
        return p;
    }

    private static void floor(GameTestHelper helper, int r) {
        for (int x = 2 - r; x <= 2 + r; x++) for (int z = 2 - r; z <= 2 + r; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.SMOOTH_STONE);
    }

    private static void away(ServerPlayer p) {
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
    }

    private static void wipe(ServerLevel level, BoundingBox b) {
        for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()))
            if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
        level.getEntitiesOfClass(LivingTome.class, AABB.of(b)).forEach(net.minecraft.world.entity.Entity::discard);
    }

    /** Три окраса и четыре поворота: вход, ход по лестнице до сердца, сундуки с добычей, лампы погашены, книги спят. */
    @GameTest(template = "empty", batch = "tower_build", timeoutTicks = 200)
    public static void mageTowerStands(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Palette[] palettes = {Palette.TOWER_GREEN, Palette.TOWER_SNOW, Palette.TOWER_SAND};
        for (int i = 0; i < 3; i++) {
            BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(-6000 - i * 200, 0, 6000).atY(80);
            var piece = new MageTower.TowerPiece(palettes[i], c, i, 100 + i, i);
            piece.build(level, piece.getBoundingBox(), RandomSource.create(7 + i));
            String n = palettes[i] + ": ";
            helper.assertTrue(level.getBlockState(piece.at(0, TowerPlan.HEART_Y, 0)).is(Reg.TOWER_HEART.get()), n + "сердце наверху");
            boolean door = false;
            int chests = 0, lamps = 0, lit = 0;
            var b = piece.getBoundingBox();
            for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
                BlockState s = level.getBlockState(p);
                if (s.isAir()) continue;
                if (s.getBlock() instanceof DoorBlock) door = true;
                if (s.getBlock() instanceof MageLampBlock) {
                    lamps++;
                    if (s.getValue(MageLampBlock.LIT)) lit++;
                }
                if (level.getBlockEntity(p) instanceof RandomizableContainerBlockEntity r && r.getLootTable() != null) chests++;
            }
            helper.assertTrue(door, n + "дверь");
            helper.assertTrue(chests >= 3, n + "сундуков с добычей " + chests);
            helper.assertTrue(lamps >= 10 && lit == 0, n + "ламп " + lamps + ", горит " + lit);
            // ступени башенки: у каждой клетки круга над полом этажа — опора и два блока просвета
            int walk = 0;
            for (int y = 1; y <= TowerMath.HEART; y++) {
                boolean step = false;
                for (int x = TowerMath.TURRET_X - 2; x <= TowerMath.TURRET_X + 2 && !step; x++) for (int z = -2; z <= 2 && !step; z++) {
                    BlockPos p = piece.at(x, y, z);
                    step = !level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                            && level.getBlockState(p.above(2)).getCollisionShape(level, p.above(2)).isEmpty();
                }
                if (step) walk++;
            }
            helper.assertTrue(walk == TowerMath.HEART, n + "лестница проходима на " + walk + " высотах из " + TowerMath.HEART);
            // кровля целая до самого кончика: в каждом слое есть скат, над последним — громоотвод
            int top = TowerMath.EAVE + TowerMath.HAT.length, layers = 0;
            for (int y = TowerMath.EAVE; y < top; y++) {
                boolean any = false;
                for (int x = -9; x <= 9 && !any; x++) for (int z = -9; z <= 9 && !any; z++) any = !level.getBlockState(piece.at(x, y, z)).isAir();
                if (any) layers++;
            }
            helper.assertTrue(layers == TowerMath.HAT.length, n + "слоёв кровли " + layers + " из " + TowerMath.HAT.length);
            boolean rod = false;
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) rod |= level.getBlockState(piece.at(x, top + 1, z)).is(Blocks.LIGHTNING_ROD);
            helper.assertTrue(rod, n + "на кончике кровли нет громоотвода");
            var tomes = level.getEntitiesOfClass(LivingTome.class, AABB.of(b));
            helper.assertTrue(tomes.size() == 2 && tomes.stream().allMatch(LivingTome::asleep), n + "спящих книг " + tomes.size());
            wipe(level, b);
        }
        helper.succeed();
    }

    /** Сердце: шесть разных осколков, эфир посоха, пробуждение снизу вверх, зарядка посоха хозяина и покой вокруг. */
    @GameTest(template = "empty", batch = "tower_heart", timeoutTicks = 260)
    public static void towerHeartWakes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        floor(helper, 2);
        BlockPos at = new BlockPos(2, 2, 2), lamp = new BlockPos(1, 1, 1);
        helper.setBlock(at, Reg.TOWER_HEART.get());
        helper.setBlock(lamp, Reg.MAGE_LAMP.get());
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        TowerHeartBlockEntity heart = helper.getBlockEntity(at);
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 45f);
        heart.offer(p, staff);
        helper.assertTrue(heart.waking() == 0 && StaffItem.data(staff).ether() == 45f, "без осколков эфир не берёт");
        ItemStack ignis = new ItemStack(Reg.SHARDS.get("ignis").get(), 2);
        heart.offer(p, ignis);
        heart.offer(p, ignis);
        helper.assertTrue(ignis.getCount() == 1, "второй такой же осколок не нужен");
        for (String e : TowerHeartBlockEntity.ELEMENTS.subList(1, 6)) heart.offer(p, new ItemStack(Reg.SHARDS.get(e).get()));
        helper.assertTrue(TowerMath.complete(heart.shards()), "осколки собраны");
        ItemStack poor = StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.values()[0], "", 10f);
        heart.offer(p, poor);
        helper.assertTrue(heart.waking() == 0 && StaffItem.data(poor).ether() < 0.01f, "десять эфира влиты, но этого мало");
        heart.offer(p, staff);
        helper.assertTrue(heart.waking() > 0 && Math.abs(StaffItem.data(staff).ether() - (45f - (TowerMath.WAKE_ETHER - 10f))) < 0.01f, "просыпается, ушёл только остаток");
        p.getInventory().setItem(3, staff);
        float before = StaffItem.data(staff).ether();
        helper.succeedWhen(() -> {
            helper.assertTrue(heart.awake() && p.getUUID().equals(heart.owner()), "проснулось, хозяин записан");
            helper.assertTrue(helper.getBlockState(lamp).getValue(MageLampBlock.LIT), "лампа зажглась");
            helper.assertTrue(StaffItem.data(p.getInventory().getItem(3)).ether() > before, "посох рядом заряжается");
            BlockPos abs = helper.absolutePos(at);
            helper.assertTrue(abs.equals(TowerHeartBlockEntity.near(level, abs.offset(20, 0, 0), TowerMath.REACH)), "сердце слышно в 20 блоках");
            var zombie = EntityType.ZOMBIE.create(level);
            zombie.moveTo(abs.offset(10, 0, 0).getBottomCenter());
            var natural = net.neoforged.neoforge.event.EventHooks.checkSpawnPosition(zombie, level, MobSpawnType.NATURAL);
            helper.assertTrue(!natural, "монстр не появится у проснувшейся башни");
            helper.setBlock(at, Blocks.AIR);
            helper.assertTrue(TowerHeartBlockEntity.near(level, abs, TowerMath.REACH) == null, "снятое сердце не бережёт");
            away(p);
        });
    }

    /** Поручения: предложены три, взять можно три, сбор тратит вещи, охота считает победы, известность растёт. */
    @GameTest(template = "empty", batch = "arcanist", timeoutTicks = 60)
    public static void arcanistErrands(GameTestHelper helper) {
        floor(helper, 2);
        helper.assertTrue(ErrandManager.INSTANCE.all().size() >= 17, "поручений загружено " + ErrandManager.INSTANCE.all().size());
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        Errands.setLog(p, ErrandLog.EMPTY);
        p.getInventory().clearContent();
        WanderingArcanist who = helper.spawn(Reg.WANDERING_ARCANIST.get(), new BlockPos(1, 1, 1));
        who.setNoAi(true);
        List<ResourceLocation> offers = Errands.offers(p, who.visit());
        helper.assertTrue(offers.size() == ErrandMath.OFFERS, "предложено " + offers.size());
        helper.assertTrue(offers.stream().allMatch(id -> ErrandManager.INSTANCE.all().get(id).renown() == 0), "незнакомцу — только простые");
        helper.assertTrue(!Errands.accept(p, who.visit(), ArcanumMod.rl("prismatite")), "взял непредложенное");
        // два известных поручения — напрямую, чтобы не зависеть от выбора гостя
        ResourceLocation ink = ArcanumMod.rl("ink"), bones = ArcanumMod.rl("bones");
        Errands.setLog(p, ErrandLog.EMPTY.accept(ink).accept(bones));
        p.getInventory().add(new ItemStack(Items.INK_SAC, 5));
        helper.assertTrue(!Errands.turnIn(p, who, ink), "пяти чернил мало");
        p.getInventory().add(new ItemStack(Items.INK_SAC, 3));
        helper.assertTrue(Errands.turnIn(p, who, ink), "сдал чернила");
        helper.assertTrue(p.getInventory().countItem(Items.INK_SAC) == 2 && p.getInventory().countItem(Items.EMERALD) == 3, "вещи ушли, награда пришла");
        helper.assertTrue(Errands.log(p).renown() == 1 && !Errands.log(p).has(ink), "известность 1");
        Errand hunt = ErrandManager.INSTANCE.all().get(bones);
        for (int i = 0; i < hunt.count(); i++) {
            Skeleton s = helper.spawn(EntityType.SKELETON, new BlockPos(1, 1, 3));
            s.hurt(helper.getLevel().damageSources().playerAttack(p), 1000f);
        }
        helper.assertTrue(Errands.log(p).progress(bones) == hunt.count(), "побед засчитано " + Errands.log(p).progress(bones));
        helper.assertTrue(Errands.turnIn(p, who, bones) && Errands.log(p).renown() == 2 && ErrandMath.tier(2) == 1, "охота сдана, ступень 1");
        who.discard();
        away(p);
        helper.succeed();
    }

    /** Товары: ступени по известности; обиженный переносится и не торгует, со второго удара уходит. */
    @GameTest(template = "empty", batch = "arcanist_trade", timeoutTicks = 120)
    public static void arcanistTradesAndBlinks(GameTestHelper helper) {
        floor(helper, 16);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        ArcanumGameTests.forceAround(helper, home, 32, true); // отскакивает на 8–14 блоков, в соседнем чанке он бы замер
        ServerPlayer p = player(helper, new BlockPos(3, 1, 3));
        Errands.setLog(p, ErrandLog.EMPTY);
        WanderingArcanist who = helper.spawn(Reg.WANDERING_ARCANIST.get(), new BlockPos(1, 1, 1));
        int[] tiers = who.tierSizes();
        helper.assertTrue(tiers.length == 3 && tiers[0] >= 5 && tiers[1] > tiers[0] && tiers[2] > tiers[1], "ступени " + java.util.Arrays.toString(tiers));
        who.setTradingPlayer(p);
        for (int renown : new int[]{0, 2, 5}) {
            Errands.setLog(p, ErrandLog.EMPTY.withRenown(renown));
            helper.assertTrue(who.getOffers().size() == tiers[ErrandMath.tier(renown)], "известность " + renown + ": товаров " + who.getOffers().size());
        }
        helper.assertTrue(who.stock().stream().noneMatch(o -> o.getResult().isEmpty()), "пустой товар");
        who.setTradingPlayer(null);
        Vec3 from = who.position();
        who.hurt(helper.getLevel().damageSources().playerAttack(p), 5f);
        helper.assertTrue(who.getHealth() == who.getMaxHealth() && who.vanishing(), "удар не ранит, а гонит прочь");
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(who.isAlive() && who.position().distanceTo(from) > 5, "появился поодаль: " + who.position().distanceTo(from));
            who.interact(p, InteractionHand.MAIN_HAND);
            helper.assertTrue(!who.talkingWith(p), "с обидчиком не говорит");
            who.hurt(helper.getLevel().damageSources().playerAttack(p), 5f);
        });
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(who.isRemoved(), "после второго удара ушёл");
            helper.assertTrue(Errands.log(p).renown() == 4, "известность упала");
            ArcanumGameTests.forceAround(helper, home, 32, false);
            away(p);
            helper.succeed();
        });
    }

    /** Живой том: спит, пока крадутся; будит обычный шаг; кусает; чернила слепят всех, кроме книг. */
    @GameTest(template = "empty", batch = "living_tome", timeoutTicks = 100)
    public static void livingTomeWakesAndBites(GameTestHelper helper) {
        floor(helper, 2);
        ServerPlayer p = player(helper, new BlockPos(3, 1, 2));
        LivingTome tome = helper.spawn(Reg.LIVING_TOME.get(), new BlockPos(1, 1, 2)), other = helper.spawn(Reg.LIVING_TOME.get(), new BlockPos(1, 1, 4));
        tome.setAsleep(true);
        other.setAsleep(true);
        other.hurt(helper.getLevel().damageSources().generic(), 1f);
        helper.assertTrue(!other.asleep(), "удар будит");
        other.setNoAi(true);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 1, 1));
        pig.setNoAi(true);
        float hp = pig.getHealth();
        helper.assertTrue(other.snap(pig) && pig.getHealth() < hp, "укусил");
        helper.assertTrue(other.splash() >= 1 && pig.hasEffect(MobEffects.BLINDNESS) && !tome.hasEffect(MobEffects.BLINDNESS), "чернила слепят свинью, но не книгу");
        p.setShiftKeyDown(true);
        p.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        helper.assertTrue(tome.asleep(), "сама не просыпается");
        tome.wake();
        helper.assertTrue(!tome.asleep(), "проснулся");
        tome.discard();
        other.discard();
        pig.discard();
        away(p);
        helper.succeed();
    }

    /** Арканист приходит к игроку и встаёт на твёрдое. */
    @GameTest(template = "empty", batch = "arcanist_visit", timeoutTicks = 40)
    public static void arcanistVisits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // площадка в стороне: гость ищет место в 16–40 блоках от хозяина
        BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(-3000, 0, -3000).atY(150);
        for (int x = -42; x <= 42; x++) for (int z = -42; z <= 42; z++) level.setBlock(c.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 2 | 16);
        ServerPlayer p = player(helper, BlockPos.ZERO);
        p.moveTo(c.getBottomCenter());
        WanderingArcanist who = ArcanistVisits.visit(level, p, null);
        helper.assertTrue(who != null, "места не нашлось");
        double d = Math.sqrt(who.distanceToSqr(p));
        helper.assertTrue(d > 14 && d < 44 && Math.abs(who.getY() - c.getY()) < 0.01, "встал в " + d + " блоках на высоте " + who.getY());
        who.discard();
        for (int x = -42; x <= 42; x++) for (int z = -42; z <= 42; z++) level.setBlock(c.offset(x, -1, z), Blocks.AIR.defaultBlockState(), 2 | 16);
        away(p);
        helper.succeed();
    }

    /** Дом алхимика есть в пулах всех деревень и строится целым: тигель на огне, кровать, сундук, стык с улицей. */
    @GameTest(template = "empty", batch = "alchemist_houses", timeoutTicks = 60)
    public static void alchemistHouses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pools = level.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        for (int i = 0; i < Alchemist.STYLES.size(); i++) {
            String style = Alchemist.STYLES.get(i);
            for (String pool : new String[]{"village/" + style + "/houses", "village/" + style + "/zombie/houses"}) {
                long n = pools.get(ResourceLocation.withDefaultNamespace(pool)).templates.stream().filter(e -> e.toString().contains(style + "_alchemist")).count();
                helper.assertTrue(n >= 1, "нет дома в " + pool);
            }
            BlockPos at = helper.absolutePos(BlockPos.ZERO).offset(3000 + i * 20, 0, -3000).atY(120);
            var template = level.getStructureManager().getOrCreate(ArcanumMod.rl("village/" + style + "_alchemist"));
            var size = template.getSize();
            helper.assertTrue(size.getX() > 5, "шаблон пуст: " + style);
            template.placeInWorld(level, at, at, new StructurePlaceSettings().setKnownShape(true).addProcessor(BlockIgnoreProcessor.STRUCTURE_AND_AIR)
                    .addProcessor(JigsawReplacementProcessor.INSTANCE), RandomSource.create(1), 2);
            BlockPos crucible = null;
            int beds = 0, jars = 0, doors = 0;
            boolean loot = false;
            for (BlockPos p : BlockPos.betweenClosed(at, at.offset(size))) {
                BlockState s = level.getBlockState(p);
                if (s.is(Reg.CRUCIBLE.get())) crucible = p.immutable();
                if (s.is(net.minecraft.tags.BlockTags.BEDS)) beds++;
                if (s.is(Reg.ESSENCE_JAR.get()) && s.getValue(arcanum.logistics.EssenceJarBlock.FILL) > 0) jars++;
                if (s.getBlock() instanceof DoorBlock) doors++;
                if (level.getBlockEntity(p) instanceof RandomizableContainerBlockEntity r && r.getLootTable() != null) loot = true;
                helper.assertTrue(!s.is(Blocks.JIGSAW), style + ": стык не заменён");
            }
            helper.assertTrue(crucible != null && arcanum.content.CrucibleBlockEntity.heatBelow(level, crucible) == 1f, style + ": тигель на огне");
            helper.assertTrue(beds == 2 && doors == 2 && jars >= 4 && loot, style + ": кровать " + beds + ", дверь " + doors + ", банок " + jars + ", сундук " + loot);
            wipe(level, new BoundingBox(at.getX(), at.getY(), at.getZ(), at.getX() + size.getX(), at.getY() + size.getY(), at.getZ() + size.getZ()));
        }
        helper.succeed();
    }

    /** Безработный житель у тигля становится алхимиком и торгует. */
    @GameTest(template = "empty", batch = "alchemist_job", timeoutTicks = 400)
    public static void villagerBecomesAlchemist(GameTestHelper helper) {
        floor(helper, 3);
        for (int x = -1; x <= 5; x++) for (int z = -1; z <= 5; z++) if (x == -1 || z == -1 || x == 5 || z == 5)
            for (int y = 1; y <= 2; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.SMOOTH_STONE);
        helper.setBlock(new BlockPos(1, 1, 1), Reg.CRUCIBLE.get());
        helper.setDayTime(3000);
        Villager v = helper.spawn(EntityType.VILLAGER, new BlockPos(3, 1, 3));
        helper.succeedWhen(() -> {
            helper.assertTrue(v.getVillagerData().getProfession() == Alchemist.ALCHEMIST.get(), "профессия " + v.getVillagerData().getProfession());
            helper.assertTrue(v.getOffers().size() == 2, "товаров " + v.getOffers().size());
            v.discard();
        });
    }
}
