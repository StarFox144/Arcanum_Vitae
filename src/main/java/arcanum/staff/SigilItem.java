package arcanum.staff;

import arcanum.core.Reg;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Печать (раздел 8.3): вставляется в посох на Столе печатей (п. 4.68) или Shift + ПКМ посохом, когда печать во второй
 * руке. В подсказке — ступень, как тратит эфир, цена, перезарядка и модификаторы.
 */
public class SigilItem extends Item {
    private final Sigil sigil;

    public SigilItem(Sigil sigil, Properties properties) {
        super(properties);
        this.sigil = sigil;
    }

    public Sigil sigil() {
        return sigil;
    }

    /** Модификаторы печати из Фокус-кузни (компонент arcanum:sigil_mods). */
    public static java.util.List<SigilMod> mods(ItemStack stack) {
        java.util.List<SigilMod> out = new java.util.ArrayList<>();
        for (String id : stack.getOrDefault(Reg.SIGIL_MODS.get(), java.util.List.<String>of())) {
            SigilMod m = SigilMod.byId(id);
            if (m != null) out.add(m);
        }
        return out;
    }

    public static void setMods(ItemStack stack, java.util.List<SigilMod> mods) {
        if (mods.isEmpty()) stack.remove(Reg.SIGIL_MODS.get());
        else stack.set(Reg.SIGIL_MODS.get(), mods.stream().map(m -> m.id).toList());
    }

    /** Предмет печати с модификаторами (так печать возвращается из посоха). */
    public static ItemStack stack(Sigil sigil, java.util.List<SigilMod> mods) {
        ItemStack s = new ItemStack(itemFor(sigil));
        setMods(s, mods);
        return s;
    }

    /** «Модификаторы: Сила, Сила, Расширение»; не помещающиеся в слоты посоха — серым в скобках. */
    public static net.minecraft.network.chat.MutableComponent modsLine(java.util.List<SigilMod> mods, int slots) {
        net.minecraft.network.chat.MutableComponent list = Component.empty();
        for (int i = 0; i < mods.size(); i++) {
            if (i > 0) list.append(", ");
            Component name = Component.translatable("sigil_mod.arcanum." + mods.get(i).id);
            list.append(i < slots ? name : Component.literal("(").append(name).append(")").withStyle(ChatFormatting.DARK_GRAY));
        }
        return Component.translatable("tooltip.arcanum.sigil.mods", list);
    }

    public static Item itemFor(Sigil sigil) {
        return switch (sigil) {
            case SPARK -> Reg.SIGIL_SPARK.get();
            case RIFT -> Reg.SIGIL_RIFT.get();
            case GUST -> Reg.SIGIL_GUST.get();
            case LANTERN -> Reg.SIGIL_LANTERN.get();
            default -> Reg.ADV_SIGILS.get(sigil).get();
        };
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("sigil.arcanum." + sigil.id + ".desc").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.sigil.tier." + sigil.tier).append(" · ")
                .append(Component.translatable("tooltip.arcanum.sigil.mode." + sigil.mode.name().toLowerCase())).withStyle(ChatFormatting.DARK_PURPLE));
        tooltip.add(Component.translatable("tooltip.arcanum.sigil.cost", String.format("%.0f", sigil.cost),
                arcanum.essence.Essences.name(sigil.affinity)).withStyle(ChatFormatting.DARK_AQUA));
        if (sigil.cooldown > 0) {
            tooltip.add(Component.translatable("tooltip.arcanum.sigil.cooldown", String.format("%.1f", sigil.cooldown / 20f)).withStyle(ChatFormatting.DARK_AQUA));
        }
        var mods = mods(stack);
        if (!mods.isEmpty()) {
            tooltip.add(modsLine(mods, arcanum.staff.logic.SigilMath.MAX_MODS).withStyle(ChatFormatting.DARK_AQUA));
            tooltip.add(Component.translatable("tooltip.arcanum.sigil.mods_hint").withStyle(ChatFormatting.DARK_GRAY));
        }
        tooltip.add(Component.translatable("tooltip.arcanum.sigil.insert").withStyle(ChatFormatting.DARK_GRAY));
    }
}
