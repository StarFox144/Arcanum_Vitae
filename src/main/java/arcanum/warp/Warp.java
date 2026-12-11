package arcanum.warp;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Config;
import arcanum.core.Net;
import arcanum.research.PlayerKnowledge;
import arcanum.warp.logic.WarpMath;
import arcanum.warp.logic.WarpMath.Event;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Помутнение на сервере (раздел 14): изменение слоёв, тик раз в секунду (убывание временного, проверка события) и
 * сами события. Визуальные события (тень, ярость, шёпот) приходят только этому игроку (14.4).
 */
public final class Warp {
    private Warp() {}

    public enum Layer { TEMPORARY, STICKY, PERMANENT }

    /** Предметы, крафт которых даёт липкое Помутнение (14.1). Кристалл эссенции Скверны — тоже, хотя он не в теге. */
    public static final TagKey<Item> FORBIDDEN = TagKey.create(Registries.ITEM, ArcanumMod.rl("forbidden"));
    /** Категория очков Запретного знания («Озарение безумца»). */
    public static final ResourceLocation FORBIDDEN_CATEGORY = ArcanumMod.rl("forbidden");
    private static final int WHISPERS = 6;

    public static WarpState of(ServerPlayer player) {
        return PlayerKnowledge.of(player).warp;
    }

    /** Изменить слой (отрицательное — убрать, не ниже 0); возвращает фактическое изменение. */
    public static int add(ServerPlayer player, Layer layer, int amount) {
        WarpState w = of(player);
        int before = w.layer(layer.name().toLowerCase());
        int after = Math.max(0, before + amount);
        switch (layer) {
            case TEMPORARY -> w.temporary = after;
            case STICKY -> w.sticky = after;
            case PERMANENT -> w.permanent = after;
        }
        int delta = after - before;
        if (delta != 0) {
            if (delta > 0) {
                player.displayClientMessage(Component.translatable("message.arcanum.warp_gained", delta,
                        Component.translatable("warp.arcanum.layer." + layer.name().toLowerCase())).withStyle(ChatFormatting.DARK_PURPLE), true);
            }
            Net.syncKnowledge(player);
        }
        return delta;
    }

    /**
     * Временное Помутнение от события (удар Шепчущего, откат печати, сбой ритуала, искажённая клетка, Вестник Хора):
     * под Безмолвным амулетом — вполовину (15, 20.3).
     */
    public static int addEvent(ServerPlayer player, int amount) {
        if (amount > 0 && hasAmulet(player)) {
            WarpState w = of(player);
            int[] d = WarpMath.dampen(amount, w.half);
            w.half = d[1];
            if (d[0] <= 0) {
                player.displayClientMessage(Component.translatable("message.arcanum.amulet_dampened").withStyle(ChatFormatting.GRAY), true);
                return 0;
            }
            amount = d[0];
        }
        return add(player, Layer.TEMPORARY, amount);
    }

    /** Корона Безмолвия на голове — в слоте шлема или в гнезде головы (п. 4.63). */
    public static boolean hasCrown(net.minecraft.world.entity.player.Player player) {
        return player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(arcanum.core.Reg.CROWN_OF_SILENCE.get())
                || arcanum.accessory.Accessories.wears(player, arcanum.core.Reg.CROWN_OF_SILENCE.get());
    }

    /** Безмолвный амулет: надет на шею (п. 4.63) или просто лежит в инвентаре. */
    public static boolean hasAmulet(net.minecraft.world.entity.player.Player player) {
        return arcanum.gear.Utilities.carries(player, arcanum.core.Reg.SILENT_AMULET.get());
    }

    /** Крафт предмета: запретный (тег {@code arcanum:forbidden} или кристалл Скверны) — +1 липкого Помутнения. */
    public static void crafted(ServerPlayer player, ItemStack result) {
        if (forbidden(result)) add(player, Layer.STICKY, WarpMath.FORBIDDEN_CRAFT);
    }

    public static boolean forbidden(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(FORBIDDEN)) return true;
        return stack.getItem() instanceof EssenceCrystalItem && ArcanumMod.rl("corruptio").equals(EssenceCrystalItem.essenceOf(stack));
    }

    // ---------- Тик ----------

    /** Раз в секунду для каждого игрока. Публичный — для игровых тестов; возвращает случившееся событие (или null). */
    @Nullable
    public static Event tickSecond(ServerPlayer player) {
        WarpState w = of(player);
        boolean changed = false;
        Event happened = null;
        if (w.temporary > 0) {
            if (++w.decay >= WarpMath.TEMPORARY_DECAY_SECONDS) {
                w.temporary--;
                w.decay = 0;
                changed = true;
            }
        } else {
            w.decay = 0;
        }
        int total = w.total();
        if (total > 0 && Config.WARP_EVENTS.get()) {
            if (++w.timer >= WarpMath.interval(total)) {
                w.timer = 0;
                if (player.getRandom().nextDouble() < WarpMath.chance(total)) {
                    Event e = Event.pick(player.getRandom().nextDouble(), total);
                    // Корона Безмолвия (20.3): иммунитет к событиям Помутнения.
                    if (e != null && !hasCrown(player)) {
                        apply(player, e);
                        happened = e;
                    }
                }
            }
        } else {
            w.timer = 0;
        }
        if (changed) Net.syncKnowledge(player);
        return happened;
    }

    // ---------- События (14.2) ----------

    /** Применить событие; публичный — для игровых тестов и команды. */
    public static void apply(ServerPlayer player, Event event) {
        switch (event) {
            case WHISPER -> whisper(player);
            case FALSE_SHADOW -> shadow(player);
            case VISION -> vision(player);
            case MIND_HUNGER -> {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 30 * 20));
                player.addEffect(new MobEffectInstance(MobEffects.HUNGER, 30 * 20));
                player.displayClientMessage(Component.translatable("warp.arcanum.event.mind_hunger").withStyle(ChatFormatting.DARK_PURPLE), true);
            }
            case INSIGHT -> {
                int n = 1 + player.getRandom().nextInt(3);
                PlayerKnowledge.of(player).addPoints(FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN, n);
                Net.syncKnowledge(player);
                player.displayClientMessage(Component.translatable("warp.arcanum.event.insight", n).withStyle(ChatFormatting.DARK_PURPLE), false);
            }
            case BLIND_RAGE -> {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 10 * 20));
                player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 10 * 20, 1));
                Net.send(player, new Net.WarpVisual(Net.WarpVisual.RAGE, 0, 0, 0, 10 * 20));
                player.displayClientMessage(Component.translatable("warp.arcanum.event.blind_rage").withStyle(ChatFormatting.DARK_RED), true);
            }
            case APPARITION -> {
                // 14.2: настоящий Шепчущий рядом; уважает doMobSpawning и мирную сложность (14.4).
                if (arcanum.mob.CorruptedMobs.apparition(player) != null) {
                    player.displayClientMessage(Component.translatable("warp.arcanum.event.apparition").withStyle(ChatFormatting.DARK_PURPLE), true);
                }
            }
            case LAPSE -> {
                // Провал: сон в кармане Изнанки; без Изнанки (тест-сервер) — только шёпот.
                if (!Lapse.begin(player, player.server.getLevel(arcanum.underside.Underside.LEVEL))) whisper(player);
            }
            case CALL -> call(player);
            default -> {}
        }
    }

    /** «Убийство боссов» (14.1, 4.3): постоянное Помутнение и очки Запретного знания. */
    public static void bossReward(ServerPlayer player, int permanent, int forbidden) {
        if (permanent > 0) add(player, Layer.PERMANENT, permanent);
        if (forbidden > 0) {
            PlayerKnowledge.of(player).addPoints(FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN, forbidden);
            Net.syncKnowledge(player);
            player.displayClientMessage(Component.translatable("message.arcanum.forbidden_gained", forbidden).withStyle(ChatFormatting.DARK_PURPLE), false);
        }
    }

    /** Зов (14.2, W ≥ 80): открывается скрытая запись, и с этого дня на страницах журнала появляются чужие пометки. */
    public static final ResourceLocation CALL_RESEARCH = ArcanumMod.rl("forbidden/call");

    public static void call(ServerPlayer player) {
        player.connection.send(new ClientboundSoundPacket(net.minecraft.core.Holder.direct(SoundEvents.WARDEN_HEARTBEAT), SoundSource.AMBIENT,
                player.getX(), player.getY(), player.getZ(), 1f, 0.5f, player.getRandom().nextLong()));
        player.sendSystemMessage(Component.translatable("warp.arcanum.event.call", player.getName()).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
        arcanum.research.ResearchLogic.grant(player, CALL_RESEARCH);
    }

    /** Шёпот: звук за спиной (только этому игроку) и фраза в чате. */
    private static void whisper(ServerPlayer player) {
        Vec3 behind = player.position().subtract(player.getLookAngle().multiply(1, 0, 1).normalize().scale(3)).add(0, 1.5, 0);
        player.connection.send(new ClientboundSoundPacket(arcanum.core.Reg.SFX.get("warp.whisper"), SoundSource.AMBIENT,
                behind.x, behind.y, behind.z, 0.8f, 0.6f + player.getRandom().nextFloat() * 0.3f, player.getRandom().nextLong()));
        int n = 1 + player.getRandom().nextInt(WHISPERS);
        player.sendSystemMessage(Component.translatable("warp.arcanum.whisper." + n).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
    }

    /** Ложная тень: 8–14 блоков от игрока, на земле; исчезает, если подойти (клиент). */
    private static void shadow(ServerPlayer player) {
        double a = player.getRandom().nextDouble() * Math.PI * 2, r = 8 + player.getRandom().nextDouble() * 6;
        int x = (int) Math.floor(player.getX() + Math.cos(a) * r), z = (int) Math.floor(player.getZ() + Math.sin(a) * r);
        int y = player.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (Math.abs(y - player.getY()) > 6) y = (int) Math.floor(player.getY());
        Net.send(player, new Net.WarpVisual(Net.WarpVisual.SHADOW, x + 0.5, y, z + 0.5, 20 * 20));
    }

    /** Видение: экран плывёт, а в видении — направление к ближайшему узлу силы (структур мода пока нет — 14.2). */
    private static void vision(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 8 * 20));
        // 14.2: «направление к ближайшей структуре мода»; нет её поблизости — к ближайшему узлу силы.
        BlockPos structure = arcanum.gear.Utilities.nearestStructure(player.serverLevel(), player.blockPosition(), 128);
        if (structure != null) {
            double sx = structure.getX() - player.getX(), sz = structure.getZ() - player.getZ();
            player.displayClientMessage(Component.translatable("warp.arcanum.event.vision_structure",
                    Component.translatable("warp.arcanum.compass." + WarpMath.compass(sx, sz)), (int) Math.round(Math.sqrt(sx * sx + sz * sz)))
                    .withStyle(ChatFormatting.DARK_PURPLE), false);
            return;
        }
        AuraNode node = nearestNode(player, 256);
        if (node == null) {
            player.displayClientMessage(Component.translatable("warp.arcanum.event.vision_blank").withStyle(ChatFormatting.DARK_PURPLE), false);
            return;
        }
        double dx = node.getX() - player.getX(), dz = node.getZ() - player.getZ();
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        player.displayClientMessage(Component.translatable("warp.arcanum.event.vision",
                Component.translatable("warp.arcanum.compass." + WarpMath.compass(dx, dz)), dist).withStyle(ChatFormatting.DARK_PURPLE), false);
    }

    @Nullable
    public static AuraNode nearestNode(ServerPlayer player, double radius) {
        AuraNode best = null;
        double bestD = Double.MAX_VALUE;
        for (AuraNode n : player.level().getEntitiesOfClass(AuraNode.class, new AABB(player.blockPosition()).inflate(radius, 128, radius))) {
            double d = n.distanceToSqr(player);
            if (d < bestD) {
                bestD = d;
                best = n;
            }
        }
        return best;
    }

    /** Откат печати (8.4): небольшой урон и 1 временное Помутнение. */
    public static void backlash(ServerPlayer player) {
        player.hurt(player.damageSources().magic(), WarpMath.BACKLASH_DAMAGE);
        player.level().playSound(null, BlockPos.containing(player.position()), SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.PLAYERS, 0.7f, 0.6f);
        addEvent(player, WarpMath.BACKLASH);
    }
}
