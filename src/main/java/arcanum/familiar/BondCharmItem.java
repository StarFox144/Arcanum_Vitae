package arcanum.familiar;

import arcanum.aura.ChunkAura;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.familiar.logic.BondMath;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Кулон уз (п. 4.121): пустым — забирает своего фамильяра внутрь, полным — выпускает. Погибший возвращается в
 * потускневшем кулоне: его оживляет эфир чанка (клик в воздух).
 */
public class BondCharmItem extends Item {
    /** Сколько эфира чанка нужно, чтобы ожить. */
    public static final float REVIVE_ETHER = 40f;

    public BondCharmItem(Properties properties) {
        super(properties);
    }

    @Nullable
    private static CompoundTag data(ItemStack s) {
        return s.get(Reg.BOND_CHARM_DATA.get());
    }

    @Nullable
    public static FamiliarKind kind(ItemStack s) {
        CompoundTag t = data(s);
        return t == null ? null : FamiliarKind.byId(t.getString("kind"));
    }

    public static boolean faded(ItemStack s) {
        CompoundTag t = data(s);
        return t != null && t.getBoolean("faded");
    }

    /** Кулон с этим зверем; сам зверь остаётся в мире — его убирает вызвавший. */
    public static ItemStack capture(Familiar f, boolean faded) {
        Mob mob = f.beast();
        CompoundTag entity = new CompoundTag();
        mob.saveWithoutId(entity);
        for (String k : List.of("Pos", "Motion", "Rotation", "Passengers", "leash", "Fire", "FallDistance", "OnGround", "DeathTime", "HurtTime", "PortalCooldown"))
            entity.remove(k);
        CompoundTag t = new CompoundTag();
        t.putString("kind", f.familiarKind().id);
        t.putInt("level", f.bond().level());
        t.putBoolean("faded", faded);
        if (mob.getCustomName() != null) t.putString("name", mob.getCustomName().getString());
        t.put("entity", entity);
        ItemStack s = new ItemStack(Reg.BOND_CHARM.get());
        s.set(Reg.BOND_CHARM_DATA.get(), t);
        return s;
    }

    /** Выпустить зверя в точке; null — кулон пуст, потускнел или места нет. */
    @Nullable
    public static Mob release(ServerLevel level, ItemStack s, Player p, Vec3 at) {
        FamiliarKind k = kind(s);
        CompoundTag t = data(s);
        if (k == null || t == null || faded(s)) return null;
        if (!(BuiltInRegistries.ENTITY_TYPE.get(k.entity()).create(level) instanceof Mob mob)) return null;
        mob.load(t.getCompound("entity").copy());
        if (level.getEntity(mob.getUUID()) != null) mob.setUUID(Mth.createInsecureUUID(level.random)); // копия кулона в творческом режиме
        mob.moveTo(at.x, at.y, at.z, p.getYRot() + 180f, 0f);
        mob.yBodyRot = mob.yHeadRot = mob.getYRot();
        if (mob.getHealth() <= 0) mob.setHealth(mob.getMaxHealth() * 0.5f);
        if (!level.noCollision(mob)) return null;
        if (!level.addFreshEntity(mob)) return null;
        if (mob instanceof Familiar f) f.bond().order(Bond.Order.FOLLOW);
        level.playSound(null, mob.blockPosition(), Reg.sfx("familiar.release"), SoundSource.NEUTRAL, 1f, 1f);
        Fx.send(level, Fx.Kind.BLOOM, mob.position().add(0, 0.1, 0), k.color, 1f);
        return mob;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player p, LivingEntity target, InteractionHand hand) {
        if (kind(stack) != null || !(target instanceof Familiar f) || !target.isAlive()) return InteractionResult.PASS;
        if (!f.bond().ownedBy(p)) {
            if (!p.level().isClientSide) p.displayClientMessage(Component.translatable("message.arcanum.familiar.not_yours"), true);
            return InteractionResult.sidedSuccess(p.level().isClientSide);
        }
        if (p.level() instanceof ServerLevel level) {
            target.ejectPassengers();
            p.setItemInHand(hand, capture(f, false));
            Fx.send(level, Fx.Kind.UNLOCK, target.position().add(0, target.getBbHeight() * 0.5, 0), f.familiarKind().color, 0.6f);
            level.playSound(null, target.blockPosition(), Reg.sfx("familiar.store"), SoundSource.NEUTRAL, 1f, 1f);
            target.discard();
        }
        return InteractionResult.sidedSuccess(p.level().isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext c) {
        Player p = c.getPlayer();
        if (p == null || kind(c.getItemInHand()) == null || faded(c.getItemInHand())) return InteractionResult.PASS;
        BlockPos at = c.getLevel().getBlockState(c.getClickedPos()).getCollisionShape(c.getLevel(), c.getClickedPos()).isEmpty()
                ? c.getClickedPos() : c.getClickedPos().relative(c.getClickedFace());
        if (c.getLevel() instanceof ServerLevel level) empty(level, p, c.getHand(), Vec3.atBottomCenterOf(at));
        return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
    }

    private static void empty(ServerLevel level, Player p, InteractionHand hand, Vec3 at) {
        if (release(level, p.getItemInHand(hand), p, at) != null) p.setItemInHand(hand, new ItemStack(Reg.BOND_CHARM.get()));
        else p.displayClientMessage(Component.translatable("message.arcanum.familiar.no_room"), true);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack s = p.getItemInHand(hand);
        if (kind(s) == null) return InteractionResultHolder.pass(s);
        if (level instanceof ServerLevel server) {
            if (faded(s)) {
                revive(server, p, s);
            } else {
                HitResult hit = p.pick(3, 1f, false);
                empty(server, p, hand, hit.getLocation().subtract(p.getLookAngle().scale(hit.getType() == HitResult.Type.MISS ? 0 : 0.6)));
            }
        }
        return InteractionResultHolder.sidedSuccess(p.getItemInHand(hand), level.isClientSide);
    }

    /** Оживить: эфир чанка возвращает блеск. */
    public static boolean revive(ServerLevel level, Player p, ItemStack s) {
        CompoundTag t = data(s);
        FamiliarKind k = kind(s);
        if (t == null || k == null || !faded(s)) return false;
        if (ChunkAura.get(level, p.blockPosition()).ether() < REVIVE_ETHER) {
            p.displayClientMessage(Component.translatable("message.arcanum.familiar.need_ether", (int) REVIVE_ETHER), true);
            return false;
        }
        ChunkAura.drain(level, p.blockPosition(), REVIVE_ETHER);
        t = t.copy();
        t.putBoolean("faded", false);
        s.set(Reg.BOND_CHARM_DATA.get(), t);
        level.playSound(null, p.blockPosition(), Reg.sfx("familiar.bond"), SoundSource.PLAYERS, 1f, 0.9f);
        Fx.send(level, Fx.Kind.UNLOCK, p.position().add(0, 1, 0), k.color, 0.8f);
        return true;
    }

    @Override
    public Component getName(ItemStack s) {
        FamiliarKind k = kind(s);
        if (k == null) return super.getName(s);
        CompoundTag t = data(s);
        Component who = t != null && t.contains("name") ? Component.literal(t.getString("name")) : Component.translatable("entity.arcanum." + k.id);
        return Component.translatable(faded(s) ? "item.arcanum.bond_charm.faded" : "item.arcanum.bond_charm.filled", who);
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext context, List<Component> out, TooltipFlag flag) {
        FamiliarKind k = kind(s);
        CompoundTag t = data(s);
        if (k == null || t == null) {
            out.add(Component.translatable("item.arcanum.bond_charm.tip").withStyle(ChatFormatting.GRAY));
            return;
        }
        out.add(Component.translatable("item.arcanum.bond_charm.level", t.getInt("level"), BondMath.MAX_LEVEL).withColor(k.color));
        out.add((faded(s) ? Component.translatable("item.arcanum.bond_charm.tip_faded", (int) REVIVE_ETHER)
                : Component.translatable("item.arcanum.bond_charm.tip_filled")).withStyle(ChatFormatting.GRAY));
    }
}
