package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.mob.AshRevenant;
import arcanum.mob.EtherMoth;
import arcanum.mob.GroveKeeper;
import arcanum.mob.SunScarab;
import arcanum.mob.MoonLynx;
import arcanum.mob.MistHeron;
import arcanum.mob.HoneyBruin;
import arcanum.mob.FrostStag;
import arcanum.mob.MireLurker;
import arcanum.mob.Mossback;
import arcanum.mob.PrismJelly;
import arcanum.mob.Shardback;
import arcanum.mob.StormWisp;
import arcanum.mob.VeilStalker;
import arcanum.mob.VoidRay;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Игровые тесты существ мира (п. 4.75). Шаблон «empty» — 5×5×5: все точки внутри 0…4. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class FaunaGameTests {
    private FaunaGameTests() {}

    private static ServerPlayer survivor(GameTestHelper helper, BlockPos at) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absolutePos(at).getBottomCenter());
        return player;
    }

    /** Друзник: удар — прячется, второй удар проходит на 20 %; умирая, роняет осколки своей стихии. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void shardbackHidesAndDropsElement(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = survivor(helper, new BlockPos(3, 1, 3));
        Shardback sb = helper.spawn(Reg.SHARDBACK.get(), new BlockPos(1, 1, 1));
        sb.setElement("ignis");
        helper.assertTrue(!sb.isHiding(), "сначала не прячется");
        sb.hurt(level.damageSources().playerAttack(player), 6f);
        helper.assertTrue(sb.isHiding(), "после удара прячется в панцирь");
        sb.invulnerableTime = 0;
        float before = sb.getHealth();
        sb.hurt(level.damageSources().playerAttack(player), 10f);
        float taken = before - sb.getHealth();
        helper.assertTrue(taken > 0 && taken <= 10f * Shardback.HIDDEN_DAMAGE + 0.01f, "в панцире урон ×0.2: прошло " + taken);
        helper.assertTrue(sb.getLastHurtByMob() == player, "запоминает обидчика"); // цель ставит HurtByTargetGoal на следующем тике
        var at = sb.position();
        sb.kill();
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2),
                e -> e.getItem().is(Reg.SHARDS.get("ignis").get()));
        helper.assertTrue(!drops.isEmpty(), "нет осколков Пламени");
        helper.succeed();
    }

    /** Стихия Друзника — по месту, как у Шардита: у лавы — Пламя. */
    @GameTest(template = "empty")
    public static void shardbackElementFollowsPlace(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 1, 3), Blocks.LAVA);
        String e = Shardback.pickElement(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)), net.minecraft.util.RandomSource.create(1));
        helper.assertTrue(e.equals("ignis"), "у лавы ожидалось Пламя, а не " + e);
        helper.succeed();
    }

    /** Грозовик: молния бьёт цель и перескакивает на соседа; своей стихии не боится. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void stormWispZapsAndChains(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = survivor(helper, new BlockPos(3, 1, 3));
        StormWisp wisp = helper.spawn(Reg.STORM_WISP.get(), new BlockPos(1, 3, 1));
        wisp.setNoAi(true);
        var pig = helper.spawn(EntityType.PIG, new BlockPos(4, 1, 3));
        pig.setNoAi(true);
        helper.assertTrue(!wisp.hurt(level.damageSources().lightningBolt(), 5f), "молния Грозовику не страшна");
        helper.runAfterDelay(70, () -> { // после защиты нового игрока
            float hp = player.getHealth(), pigHp = pig.getHealth();
            boolean los = wisp.hasLineOfSight(player);
            double dist = wisp.distanceTo(player);
            boolean hit = wisp.zap(player);
            if (level.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) {
                helper.assertTrue(hit && player.getHealth() < hp, "молния не попала: " + hp + " → " + player.getHealth() + ", видит " + los
                        + ", до цели " + dist + ", сложность " + level.getDifficulty() + ", неуязв. " + player.getAbilities().invulnerable
                        + " " + player.invulnerableTime + ", свинья " + pigHp + " → " + pig.getHealth());
            }
            helper.assertTrue(pig.getHealth() < pigHp, "разряд не перескочил на свинью");
            helper.succeed();
        });
    }

    /** Хранитель рощи: рубка дерева рядом злит, корни замедляют, а без цели он растит траву и саженцы. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void groveKeeperAngersAndTends(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.GRASS_BLOCK);
        ServerPlayer player = survivor(helper, new BlockPos(4, 1, 4));
        GroveKeeper keeper = helper.spawn(Reg.GROVE_KEEPER.get(), new BlockPos(2, 1, 2));
        keeper.setNoAi(true);
        boolean tended = false;
        for (int i = 0; i < 12 && !tended; i++) tended = keeper.tend();
        helper.assertTrue(tended, "не нашёл, что растить, на траве 5×5");
        BlockPos log = helper.absolutePos(new BlockPos(4, 1, 0));
        level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
        NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, log, level.getBlockState(log), player));
        helper.assertTrue(keeper.isAngryAt(player) && keeper.getTarget() == player, "рубка дерева рядом не разозлила");
        keeper.snare();
        helper.assertTrue(player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "корни не замедлили");
        helper.succeed();
    }

    /** Скат: таран — урон и Тьма; удар по скату делает обидчика целью. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void voidRayRams(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = survivor(helper, new BlockPos(2, 1, 2));
        VoidRay ray = helper.spawn(Reg.VOID_RAY.get(), new BlockPos(2, 3, 2));
        ray.setNoAi(true);
        ray.hurt(level.damageSources().playerAttack(player), 1f);
        helper.assertTrue(ray.getTarget() == player, "удар по скату не сделал обидчика целью");
        helper.runAfterDelay(70, () -> {
            ray.ram(player);
            helper.assertTrue(player.hasEffect(MobEffects.DARKNESS), "таран не окутал Тьмой");
            helper.succeed();
        });
    }

    /** Мотылёк летит к свету: среди новых целей есть места у светокамня. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void etherMothSeeksLight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(4, 2, 4), Blocks.GLOWSTONE);
        EtherMoth moth = helper.spawn(Reg.ETHER_MOTH.get(), new BlockPos(1, 2, 1));
        moth.setNoAi(true);
        helper.assertTrue(moth.isNoGravity(), "мотылёк должен летать");
        helper.runAfterDelay(20, () -> { // свет разошёлся
            int lit = 0;
            for (int i = 0; i < 40; i++) {
                moth.pickTarget();
                if (moth.flightTarget() != null && level.getBrightness(LightLayer.BLOCK, moth.flightTarget()) >= 10) lit++;
            }
            helper.assertTrue(lit >= 5, "к свету полетел " + lit + " раз из 40");
            helper.succeed();
        });
    }

    /** У лабиринта и под островом скат не появляется: нужен открытый воздух над точкой. */
    @GameTest(template = "empty")
    public static void voidRayNeedsOpenAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var ray = arcanum.mob.Fauna.spawnRayNear(level, helper.absolutePos(new BlockPos(2, 1, 2)).getCenter(), net.minecraft.util.RandomSource.create(5));
        helper.assertTrue(ray == null || level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, ray.getBlockX(), ray.getBlockZ())
                <= ray.getY(), "скат появился под блоками");
        if (ray != null) ray.discard();
        helper.succeed();
    }

    // ---------- Обитатели Изнанки (п. 4.101) ----------

    private static net.minecraft.world.entity.animal.Pig dummy(GameTestHelper helper, BlockPos at) {
        var pig = helper.spawn(EntityType.PIG, at);
        pig.setNoAi(true);
        return pig;
    }

    /** Мохоспин: ножницы срезают садик (ковёр мха и светогрибы), удар пугает всё стадо, поев мха — садик отрастает. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void mossbackShearsAndHerdFlees(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Mossback a = helper.spawn(Reg.MOSSBACK.get(), new BlockPos(1, 1, 1));
        Mossback b = helper.spawn(Reg.MOSSBACK.get(), new BlockPos(3, 1, 3));
        a.setNoAi(true); // соседние тесты в той же партии: не бродить к ним
        b.setNoAi(true);
        helper.assertTrue(a.readyForShearing(), "взрослого с садиком можно стричь");
        a.shear(net.minecraft.sounds.SoundSource.PLAYERS);
        helper.assertTrue(a.isSheared() && !a.readyForShearing(), "после стрижки садика нет");
        var drops = level.getEntitiesOfClass(ItemEntity.class, a.getBoundingBox().inflate(3));
        helper.assertTrue(drops.stream().anyMatch(e -> e.getItem().is(Blocks.MOSS_CARPET.asItem())), "нет ковра мха");
        helper.assertTrue(drops.stream().anyMatch(e -> e.getItem().is(Reg.GLOWCAP_ITEM.get())), "нет светогрибов");
        a.ate();
        helper.assertTrue(!a.isSheared(), "поев мха, садик не отрос");
        a.hurt(level.damageSources().generic(), 1f);
        helper.assertTrue(a.isFleeing() && b.isFleeing(), "удар не напугал стадо: " + a.isFleeing() + "/" + b.isFleeing());
        a.discard();
        b.discard();
        helper.succeed();
    }

    /** Вуалевый ловчий: висит под сводом, удар сбивает его на обидчика — приземлившись, бьёт и ослепляет. */
    @GameTest(template = "empty_tall", timeoutTicks = 120)
    public static void veilStalkerHangsAndDrops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(2, 7, 2), Blocks.STONE);
        var pig = dummy(helper, new BlockPos(2, 1, 2));
        VeilStalker s = helper.spawn(Reg.VEIL_STALKER.get(), new BlockPos(2, 1, 2));
        helper.assertTrue(s.hangNow() && s.isHanging(), "под камнем в 6 блоках не повис");
        double gap = helper.absolutePos(new BlockPos(2, 7, 2)).getY() - (s.getY() + s.getBbHeight());
        helper.assertTrue(Math.abs(gap) < 0.05, "висит не вплотную к своду: " + gap);
        s.hurt(level.damageSources().mobAttack(pig), 1f);
        helper.assertTrue(!s.isHanging() && s.isPouncing() && s.getTarget() == pig, "удар не сбил ловчего на обидчика");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.hasEffect(MobEffects.BLINDNESS) && pig.getHealth() < pig.getMaxHealth(),
                        "ловчий не приземлился на добычу"))
                .thenExecute(() -> { // живой ловчий забрёл бы к соседним тестам партии
                    s.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Призмовая медуза: удар злит и соседку; веер из трёх осколков; резонанс бьёт и вызывает Тошноту. */
    @GameTest(template = "empty", batch = "fauna_prism", timeoutTicks = 60)
    public static void prismJellyShootsAndResonates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(2, 1, 4));
        PrismJelly j = helper.spawn(Reg.PRISM_JELLY.get(), new BlockPos(2, 2, 1));
        PrismJelly k = helper.spawn(Reg.PRISM_JELLY.get(), new BlockPos(4, 2, 1));
        j.setNoAi(true);
        k.setNoAi(true);
        helper.assertTrue(arcanum.mob.Fauna.isCrystal(Blocks.AMETHYST_CLUSTER.defaultBlockState())
                && arcanum.mob.Fauna.isCrystal(Reg.SHARDITE.values().iterator().next().get().defaultBlockState()), "кристаллы не злят медуз");
        j.hurt(level.damageSources().mobAttack(pig), 1f);
        helper.assertTrue(j.getTarget() == pig && k.getTarget() == pig, "звон не разошёлся по стайке");
        j.shoot(pig);
        int shards = level.getEntitiesOfClass(arcanum.mob.PrismShard.class, j.getBoundingBox().inflate(3)).size();
        helper.assertTrue(shards == 3, "осколков в веере: " + shards);
        int hits = j.resonance();
        helper.assertTrue(hits >= 1 && pig.hasEffect(MobEffects.CONFUSION), "резонанс не задел свинью в 3 блоках");
        j.discard();
        k.discard();
        helper.succeed();
    }

    /** Пепельный ревенант: первая смерть — груда пепла (неуязвим), потом встаёт с половиной здоровья; вторая — настоящая. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void ashRevenantCollapsesAndReforms(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AshRevenant r = helper.spawn(Reg.ASH_REVENANT.get(), new BlockPos(2, 1, 2));
        r.hurt(level.damageSources().generic(), 1000f);
        helper.assertTrue(r.isAlive() && r.isAsh(), "первая смерть не рассыпала его пеплом");
        helper.assertTrue(!r.hurt(level.damageSources().generic(), 5f), "груда пепла неуязвима");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!r.isAsh() && r.hasReformed(), "не встал из пепла"))
                .thenExecute(() -> {
                    helper.assertTrue(Math.abs(r.getHealth() - r.getMaxHealth() * 0.5f) < 1f, "встал не с половиной здоровья: " + r.getHealth());
                    r.invulnerableTime = 0;
                    r.hurt(level.damageSources().generic(), 1000f);
                    helper.assertTrue(!r.isAlive(), "вторая смерть — настоящая");
                })
                .thenSucceed();
    }

    /** Пепельный ревенант: удар сверху — огненная трещина бьёт и поджигает того, кто стоит на линии. */
    @GameTest(template = "empty", batch = "fauna_cleave", timeoutTicks = 40)
    public static void ashRevenantCleaves(GameTestHelper helper) {
        var pig = dummy(helper, new BlockPos(2, 1, 4));
        AshRevenant r = helper.spawn(Reg.ASH_REVENANT.get(), new BlockPos(2, 1, 0));
        r.setNoAi(true);
        r.setYRot(0f); // лицом на +z, к свинье
        int hits = r.cleave();
        helper.assertTrue(hits == 1 && pig.isOnFire() && pig.getHealth() < pig.getMaxHealth(), "трещина не задела свинью: " + hits);
        r.discard();
        pig.discard();
        helper.succeed();
    }

    /** Тинник: зарывшись, получает полурона; удар выгоняет его; язык бьёт и тянет к себе. */
    @GameTest(template = "empty", timeoutTicks = 60)
    public static void mireLurkerSubmergesAndPulls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(4, 1, 2));
        MireLurker m = helper.spawn(Reg.MIRE_LURKER.get(), new BlockPos(0, 1, 2));
        m.setNoAi(true);
        m.submerge();
        helper.assertTrue(m.isSubmerged(), "не зарылся");
        float before = m.getHealth();
        m.hurt(level.damageSources().mobAttack(pig), 8f);
        float taken = before - m.getHealth();
        helper.assertTrue(taken > 0 && taken <= 8f * MireLurker.SUBMERGED_DAMAGE + 0.01f, "зарытому прошло " + taken); // броня срезает ещё чуть-чуть
        helper.assertTrue(!m.isSubmerged(), "удар не выгнал его из ила");
        helper.assertTrue(m.tongue(pig), "язык не достал свинью в 4 блоках");
        double toward = pig.getDeltaMovement().x * Math.signum(m.getX() - pig.getX());
        helper.assertTrue(toward > 0.2 && pig.getHealth() < pig.getMaxHealth(), "язык не потянул свинью: " + toward);
        m.discard();
        pig.discard();
        helper.succeed();
    }

    // ---------- приёмы мобов (п. 4.101) ----------

    /** Порченый зверь: прыжок — толчок вверх и к цели, укус свиньи; вой — Скорость и Сила всей стае, сосед злится на свинью. */
    @GameTest(template = "empty", batch = "beast_moves", timeoutTicks = 80)
    public static void corruptedBeastPouncesAndHowls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(4, 1, 2));
        var beast = helper.spawn(Reg.CORRUPTED_BEAST.get(), new BlockPos(0, 1, 2));
        var mate = helper.spawn(Reg.CORRUPTED_BEAST.get(), new BlockPos(0, 1, 4));
        mate.setNoAi(true);
        beast.setTarget(pig);
        beast.startPounce();
        float hp = pig.getHealth();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(beast.leaping() || pig.getHealth() < hp, "не прыгнул"))
                .thenWaitUntil(() -> helper.assertTrue(pig.getHealth() < hp, "прыжок не достал свинью"))
                .thenExecute(() -> {
                    int pack = beast.howl(level, pig);
                    helper.assertTrue(pack == 2 && beast.howled(), "вой задел " + pack + " из двоих");
                    helper.assertTrue(mate.hasEffect(MobEffects.MOVEMENT_SPEED) && mate.hasEffect(MobEffects.DAMAGE_BOOST), "стая не ускорилась");
                    helper.assertTrue(mate.getTarget() == pig, "сосед не разозлился на свинью");
                    beast.discard();
                    mate.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Шепчущий: шаг за спину обидчика; проклятие — через 0.75 с Тошнота и Слабость. Под крышей — днём под небом он тает. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 60)
    public static void whispererBlinksAndCurses(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
        var pig = dummy(helper, new BlockPos(2, 1, 3));
        pig.setYRot(0f); // смотрит на +z — спина к z = 1
        pig.setYHeadRot(0f);
        var w = helper.spawn(Reg.WHISPERER.get(), new BlockPos(0, 1, 0));
        w.setNoAi(true);
        helper.assertTrue(w.blinkBehind(pig), "не нашёл места за спиной");
        BlockPos behind = helper.absolutePos(new BlockPos(2, 1, 1));
        double dx = w.getX() - (behind.getX() + 0.5), dz = w.getZ() - (behind.getZ() + 0.5);
        helper.assertTrue(dx * dx + dz * dz < 0.64, "встал не за спиной: " + w.position()); // по высоте — где пол
        w.startCurse(pig);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.hasEffect(MobEffects.CONFUSION) && pig.hasEffect(MobEffects.WEAKNESS), "проклятие не легло"))
                .thenExecute(() -> {
                    w.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Опухоль: хлыст бьёт и отбрасывает свинью рядом; споры травят её Ядом и Тошнотой. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 60)
    public static void tumorLashesAndSpores(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(2, 1, 4));
        var t = helper.spawn(Reg.TUMOR.get(), new BlockPos(2, 1, 1));
        int hit = t.lash(level);
        helper.assertTrue(hit == 1 && pig.getHealth() < pig.getMaxHealth(), "хлыст задел " + hit);
        t.burstSpores(level);
        helper.assertTrue(t.sporesAlive(), "облака спор нет");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.hasEffect(MobEffects.POISON) && pig.hasEffect(MobEffects.CONFUSION), "споры не отравили свинью"))
                .thenExecute(() -> {
                    t.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Друзник Воды выходит из панциря и стреляет осколками: свинья ранена и замедлена. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 40)
    public static void shardbackBurstsShards(GameTestHelper helper) {
        var pig = dummy(helper, new BlockPos(2, 1, 4));
        Shardback sb = helper.spawn(Reg.SHARDBACK.get(), new BlockPos(2, 1, 1));
        sb.setElement("aqua");
        sb.setNoAi(true);
        int hit = sb.burst(helper.getLevel());
        helper.assertTrue(hit == 1 && pig.getHealth() < pig.getMaxHealth() && pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "осколки задели " + hit);
        sb.discard();
        pig.discard();
        helper.succeed();
    }

    /** Грозовик: кто вплотную — разряд, урон и отброс. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 40)
    public static void stormWispNova(GameTestHelper helper) {
        var pig = dummy(helper, new BlockPos(2, 1, 3));
        StormWisp w = helper.spawn(Reg.STORM_WISP.get(), new BlockPos(2, 1, 1));
        w.setNoAi(true);
        int hit = w.nova(helper.getLevel());
        helper.assertTrue(hit == 1 && pig.getHealth() < pig.getMaxHealth(), "разряд задел " + hit);
        w.discard();
        pig.discard();
        helper.succeed();
    }

    /** Хранитель рощи ниже 40 % пускает корни: Сопротивление, лечится, кора колет того, кто бьёт вплотную. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 60)
    public static void groveKeeperTakesRoot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(2, 1, 4));
        GroveKeeper k = helper.spawn(Reg.GROVE_KEEPER.get(), new BlockPos(2, 1, 1)); // с ИИ: корни лечат в customServerAiStep
        k.setHealth(k.getMaxHealth() * 0.3f);
        k.hurt(level.damageSources().mobAttack(pig), 1f);
        helper.assertTrue(k.rooted() && k.hasEffect(MobEffects.DAMAGE_RESISTANCE), "не пустил корни");
        k.invulnerableTime = 0;
        k.hurt(level.damageSources().mobAttack(pig), 1f);
        helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "кора не уколола свинью");
        float hp = k.getHealth();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(k.getHealth() > hp, "корни не лечат"))
                .thenExecute(() -> {
                    k.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Скат: волна Пустоты падает туда, где стояла цель, — отошедшая цела, оставшаяся ранена и замедлена. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 40)
    public static void voidRayPulse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(0, 1, 0));
        VoidRay r = helper.spawn(Reg.VOID_RAY.get(), new BlockPos(2, 3, 2));
        r.setNoAi(true);
        r.markPulse(level, pig);
        pig.teleportTo(helper.absolutePos(new BlockPos(4, 1, 4)).getX() + 0.5, pig.getY(), helper.absolutePos(new BlockPos(4, 1, 4)).getZ() + 0.5);
        helper.assertTrue(r.pulse(level) == 0, "отошедшую свинью задело");
        r.markPulse(level, pig);
        helper.assertTrue(r.pulse(level) == 1 && pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "волна не задела свинью на месте");
        r.discard();
        pig.discard();
        helper.succeed();
    }

    /** Мотылёк летит к игроку с факелом и вьётся у его головы. */
    @GameTest(template = "empty", batch = "mob_moves", timeoutTicks = 40)
    public static void etherMothFollowsTorch(GameTestHelper helper) {
        ServerPlayer player = survivor(helper, new BlockPos(2, 1, 2)); // в середине: у стенки барьера места для полёта нет
        EtherMoth m = helper.spawn(Reg.ETHER_MOTH.get(), new BlockPos(0, 2, 0));
        helper.assertTrue(m.lampBearer() == null || m.lampBearer() != player, "без огня в руке не тянется");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TORCH));
        helper.assertTrue(EtherMoth.holdsLight(player) && m.lampBearer() == player, "факел не притягивает мотылька");
        m.pickTarget();
        helper.assertTrue(m.flightTarget().getCenter().distanceTo(player.getEyePosition()) < 2.6, "летит не к голове: " + m.flightTarget());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        m.discard();
        helper.succeed();
    }

    // ---------- Звери дальних земель (п. 4.102) ----------

    /** Медовик: ком мёда долетает и замедляет свинью; выедает мёд из гнезда и лечится. */
    @GameTest(template = "empty", batch = "far_beasts", timeoutTicks = 80)
    public static void honeyBruinThrowsAndRaids(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(4, 1, 2));
        HoneyBruin b = helper.spawn(Reg.HONEY_BRUIN.get(), new BlockPos(0, 1, 2));
        b.setNoAi(true);
        b.lookAt(pig, 360f, 30f);
        helper.assertTrue(b.throwGlob(pig) != null, "ком не брошен");
        BlockPos nest = new BlockPos(2, 1, 4);
        helper.setBlock(nest, Blocks.BEE_NEST.defaultBlockState().setValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL, 5));
        b.setHealth(b.getMaxHealth() - 10f);
        float hp = b.getHealth();
        helper.assertTrue(b.lootNest(helper.absolutePos(nest)), "мёд не выеден");
        helper.assertTrue(helper.getBlockState(nest).getValue(net.minecraft.world.level.block.BeehiveBlock.HONEY_LEVEL) == 0, "в гнезде остался мёд");
        helper.assertTrue(b.getHealth() > hp, "не подлечился мёдом");
        helper.assertTrue(!b.lootNest(helper.absolutePos(nest)), "пустое гнездо выедено второй раз");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "ком не попал: свинья не замедлена"))
                .thenExecute(() -> {
                    helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "ком не ранил");
                    b.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Медовик: угощение — забывает обиду и через миг дарит соты. */
    @GameTest(template = "empty", batch = "far_beasts", timeoutTicks = 100)
    public static void honeyBruinFeastsAndGifts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = dummy(helper, new BlockPos(4, 1, 4));
        HoneyBruin b = helper.spawn(Reg.HONEY_BRUIN.get(), new BlockPos(1, 1, 1));
        b.provoke(pig);
        helper.assertTrue(b.getTarget() == pig, "не разозлился");
        b.feast();
        helper.assertTrue(b.fedRecently() && b.getTarget() == null && b.busy(), "угощение не успокоило");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, b.getBoundingBox().inflate(3),
                        e -> e.getItem().is(net.minecraft.world.item.Items.HONEYCOMB)).size() > 0, "нет подаренных сот"))
                .thenExecute(() -> {
                    b.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Солнечный скарабей: смотрит ли игрок на шар (конус взгляда); рывок с разгона бьёт свинью. */
    @GameTest(template = "empty", batch = "far_beasts", timeoutTicks = 100)
    public static void sunScarabLooksAndRams(GameTestHelper helper) {
        ServerPlayer player = survivor(helper, new BlockPos(2, 1, 4));
        SunScarab s = helper.spawn(Reg.SUN_SCARAB.get(), new BlockPos(2, 1, 0));
        var eye = s.position().add(0, s.getBbHeight() * 0.7, 0);
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, eye);
        helper.assertTrue(s.looksAt(player, eye), "смотрит прямо, а взгляд не засчитан");
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, player.getEyePosition().add(0, 0, 5));
        helper.assertTrue(!s.looksAt(player, eye), "отвернулся, а взгляд засчитан");
        player.discard();
        var pig = dummy(helper, new BlockPos(4, 1, 2));
        s.moveTo(helper.absolutePos(new BlockPos(0, 1, 2)).getBottomCenter());
        s.setTarget(pig);
        s.startRam(pig, 4, 16);
        float hp = pig.getHealth();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.getHealth() < hp, "рывок не достал свинью"))
                .thenExecute(() -> {
                    s.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Инеевый олень: выдох — промерзание, урон и Замедление в конусе; вода под копытами схватывается льдом. */
    @GameTest(template = "empty", batch = "far_beasts", timeoutTicks = 40)
    public static void frostStagBreathesAndFreezesWater(GameTestHelper helper) {
        var pig = dummy(helper, new BlockPos(3, 1, 2));
        FrostStag st = helper.spawn(Reg.FROST_STAG.get(), new BlockPos(0, 1, 2));
        st.setNoAi(true);
        st.setTarget(pig);
        st.lookAt(pig, 360f, 30f);
        st.setYHeadRot(st.getYRot());
        int hit = st.breathPulse(true);
        helper.assertTrue(hit >= 1, "выдох никого не задел");
        helper.assertTrue(pig.getTicksFrozen() > 0 && pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && pig.getHealth() < pig.getMaxHealth(),
                "свинья не промёрзла: " + pig.getTicksFrozen());
        helper.setBlock(new BlockPos(1, 0, 2), Blocks.WATER);
        helper.setBlock(new BlockPos(0, 0, 1), Blocks.WATER);
        int frozen = st.freezeWaterAround();
        helper.assertTrue(frozen >= 2, "лёд схватился только на " + frozen + " блоках");
        helper.assertBlockPresent(Blocks.FROSTED_ICE, new BlockPos(1, 0, 2));
        st.discard();
        pig.discard();
        helper.succeed();
    }

    /** Туманная цапля: рыба — поклон и дар (Подводное дыхание, Грация дельфина); удар — взлетает. */
    @GameTest(template = "empty", batch = "far_beasts", timeoutTicks = 100)
    public static void mistHeronBlessesAndTakesOff(GameTestHelper helper) {
        ServerPlayer player = survivor(helper, new BlockPos(3, 1, 3));
        MistHeron h = helper.spawn(Reg.MIST_HERON.get(), new BlockPos(1, 1, 1));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COD));
        helper.assertTrue(h.mobInteract(player, net.minecraft.world.InteractionHand.MAIN_HAND).consumesAction(), "рыбу не взяла");
        helper.assertTrue(h.giftedRecently() && h.busy(), "не поклонилась");
        var pig = dummy(helper, new BlockPos(4, 1, 1));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(player.hasEffect(MobEffects.WATER_BREATHING) && player.hasEffect(MobEffects.DOLPHINS_GRACE), "нет дара"))
                .thenExecute(() -> {
                    double y = h.getY();
                    h.hurt(helper.getLevel().damageSources().mobAttack(pig), 1f);
                    helper.assertTrue(h.isFlying(), "удар не спугнул");
                })
                .thenWaitUntil(() -> helper.assertTrue(h.getY() > helper.absolutePos(new BlockPos(1, 1, 1)).getY() + 1.0, "не поднялась"))
                .thenExecute(() -> {
                    h.discard();
                    pig.discard();
                    player.discard();
                })
                .thenSucceed();
    }

    /** Лунная рысь: из-под пелены бьёт вдвое и сбрасывает её; на свету пелена спадает и рысь уходит в тень. */
    @GameTest(template = "empty", batch = "far_beasts", timeoutTicks = 60)
    public static void moonLynxAmbushesAndFleesLight(GameTestHelper helper) {
        var a = dummy(helper, new BlockPos(1, 1, 0));
        var b = dummy(helper, new BlockPos(1, 1, 4));
        MoonLynx l = helper.spawn(Reg.MOON_LYNX.get(), new BlockPos(1, 1, 2));
        l.setNoAi(true);
        l.doHurtTarget(a);
        float plain = a.getMaxHealth() - a.getHealth();
        l.veil();
        helper.assertTrue(l.isVeiled(), "пелена не легла");
        l.doHurtTarget(b);
        float ambush = b.getMaxHealth() - b.getHealth();
        helper.assertTrue(plain > 0 && ambush > plain * 1.7f, "засада не вдвое: " + plain + " → " + ambush);
        helper.assertTrue(!l.isVeiled(), "после удара пелена осталась");
        l.setNoAi(false);
        l.setTarget(b);
        l.veil();
        helper.setBlock(new BlockPos(1, 1, 2), Blocks.LIGHT.defaultBlockState());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!l.isVeiled() && l.isRetreating(), "на свету не сбросила пелену / не ушла"))
                .thenExecute(() -> {
                    l.discard();
                    a.discard();
                    b.discard();
                })
                .thenSucceed();
    }

    // ---------- п. 4.114: движения существ ----------

    /** Мотылёк летит к месту, садится и сидит; выбили блок из-под него — взлетает. */
    @GameTest(template = "empty", timeoutTicks = 240)
    public static void mothPerchesAndTakesOff(GameTestHelper helper) {
        BlockPos stone = new BlockPos(3, 1, 3);
        helper.setBlock(stone, Blocks.STONE);
        EtherMoth moth = helper.spawn(Reg.ETHER_MOTH.get(), new BlockPos(1, 3, 1));
        BlockPos spot = helper.absolutePos(stone.above());
        helper.assertTrue(EtherMoth.canPerch(helper.getLevel(), spot), "на камень сесть можно");
        helper.assertTrue(!EtherMoth.canPerch(helper.getLevel(), spot.above()), "в воздухе не сядет");
        moth.landAt(spot);
        boolean[] broken = {false};
        helper.succeedWhen(() -> {
            if (!broken[0]) {
                helper.assertTrue(moth.isPerched(), "ещё не сел: " + moth.position());
                helper.assertTrue(Math.abs(moth.getY() - spot.getY()) < 0.05 && "perch".equals(moth.pose()), "сидит на верху камня");
                helper.setBlock(stone, Blocks.AIR);
                broken[0] = true;
            }
            helper.assertTrue(!moth.isPerched(), "камня нет — должен взлететь");
        });
    }

    /** Идущий в рост игрок вспугивает сидящего мотылька. */
    @GameTest(template = "empty", timeoutTicks = 60, batch = "mothScare")
    public static void mothFliesFromPlayer(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        EtherMoth moth = helper.spawn(Reg.ETHER_MOTH.get(), new BlockPos(1, 2, 1));
        moth.settle(helper.absolutePos(new BlockPos(1, 2, 1)));
        helper.assertTrue(moth.isPerched(), "сел");
        survivor(helper, new BlockPos(3, 1, 3));
        helper.succeedWhen(() -> helper.assertTrue(!moth.isPerched(), "игрок рядом — должен взлететь"));
    }

    /** Опухоль прорастает: сразу после появления растёт, хлыст ждёт; через две секунды выросла. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void tumorGrowsFromGround(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        ArcanumGameTests.forceAround(helper, home, 6, true); // место случайно: в необновляемом чанке опухоль не растёт
        var tumor = helper.spawn(Reg.TUMOR.get(), new BlockPos(2, 1, 2));
        helper.assertTrue(!tumor.isGrowing(), "без появления (загрузка чанка) не растёт");
        tumor.finalizeSpawn(level, level.getCurrentDifficultyAt(tumor.blockPosition()), net.minecraft.world.entity.MobSpawnType.EVENT, null);
        helper.assertTrue(tumor.isGrowing() && "grow".equals(tumor.pose()), "растёт");
        helper.runAfterDelay(arcanum.mob.Tumor.GROW_TICKS + 5, () -> {
            ArcanumGameTests.forceAround(helper, home, 6, false);
            helper.assertTrue(!tumor.isGrowing() && tumor.pose() == null, "выросла: тактов " + tumor.tickCount + ", жива " + tumor.isAlive() + ", снята " + tumor.getRemovalReason()
                    + ", чанк обновляется " + level.isPositionEntityTicking(home) + ", здоровье " + tumor.getHealth() + ", место " + tumor.position().subtract(home.getX(), home.getY(), home.getZ()));
            helper.succeed();
        });
    }

    /** Взмах Хранителя сносит цель вбок, по ходу руки, а не подбрасывает. */
    @GameTest(template = "empty")
    public static void keeperSwipeShovesSideways(GameTestHelper helper) {
        GroveKeeper keeper = helper.spawn(Reg.GROVE_KEEPER.get(), new BlockPos(2, 1, 1));
        keeper.setNoAi(true);
        keeper.setYRot(0f); // смотрит на +Z
        var pig = helper.spawn(EntityType.PIG, new BlockPos(2, 1, 3));
        keeper.setTarget(pig);
        float hp = pig.getHealth();
        helper.assertTrue(keeper.swipe(), "удар прошёл");
        var v = pig.getDeltaMovement();
        helper.assertTrue(pig.getHealth() < hp && Math.abs(v.x) > 0.5 && Math.abs(v.x) > Math.abs(v.y), "снесло вбок: " + v);
        helper.succeed();
    }
}
