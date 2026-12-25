package arcanum.boss;

import arcanum.boss.logic.MageMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Украденные печати (п. 4.140): Безумный маг вытягивает активную печать из посоха, и она молчит, пока он её держит, но не
 * дольше {@link MageMath#LOCK_TICKS}. Сама печать остаётся в посохе — пропасть насовсем она не может. Замок лежит в данных
 * игрока, поэтому переживает перезаход, а другой посох с той же печатью его не обходит.
 */
public final class SigilTheft {
    private SigilTheft() {}

    private static final String STOLEN = "arcanum:stolen_sigils";

    /** Печать, которую можно украсть: активная на посохе в руке и ещё не украденная. */
    @Nullable
    public static Sigil target(LivingEntity e) {
        if (!(e instanceof Player player)) return null;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof StaffItem)) continue;
            Sigil sigil = StaffItem.data(stack).activeSigil();
            if (sigil != null && !locked(player, sigil)) return sigil;
        }
        return null;
    }

    public static void lock(Player player, Sigil sigil) {
        CompoundTag all = player.getPersistentData().getCompound(STOLEN);
        all.putLong(sigil.id, player.level().getGameTime() + MageMath.LOCK_TICKS);
        player.getPersistentData().put(STOLEN, all);
        if (!(player instanceof ServerPlayer sp)) return;
        if (sp.isUsingItem() && sp.getUseItem().getItem() instanceof StaffItem) sp.stopUsingItem(); // держал Оберег — он гаснет
        sp.displayClientMessage(Component.translatable("message.arcanum.sigil_stolen", name(sigil)), true);
    }

    /** Маг оглушён или повержен: печать снова у хозяина. */
    public static void giveBack(Player player, Sigil sigil) {
        CompoundTag all = player.getPersistentData().getCompound(STOLEN);
        if (!all.contains(sigil.id)) return;
        all.remove(sigil.id);
        player.getPersistentData().put(STOLEN, all);
        if (!(player instanceof ServerPlayer sp)) return;
        sp.displayClientMessage(Component.translatable("message.arcanum.sigil_returned", name(sigil)), true);
        sp.serverLevel().playSound(null, sp.blockPosition(), Reg.sfx("entity.mad_mage.returned"), SoundSource.PLAYERS, 1f, 1f);
        Fx.send(sp.serverLevel(), Fx.Kind.BLOCK, sp.position().add(0, 1.2, 0), new net.minecraft.world.phys.Vec3(0, 1, 0), MadMage.VIOLET, 0.8f);
    }

    /** Молчит ли печать; просроченный замок не считается. */
    public static boolean locked(Player player, Sigil sigil) {
        return player.getPersistentData().getCompound(STOLEN).getLong(sigil.id) > player.level().getGameTime();
    }

    public static Component name(Sigil sigil) {
        return Component.translatable("sigil.arcanum." + sigil.id);
    }
}
