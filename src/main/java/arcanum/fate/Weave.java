package arcanum.fate;

import arcanum.fate.logic.FateMath;
import arcanum.fate.logic.FateMath.Pattern;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import org.jetbrains.annotations.Nullable;

/** Перевязанная судьба босса (п. 4.144): виток, узоры и кокон — сохраняются; полоса и таймеры — нет. */
public final class Weave {
    public static final Codec<Weave> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.intRange(0, FateMath.COILS).fieldOf("coil").forGetter(w -> w.coil),
            Codec.STRING.listOf().fieldOf("patterns").forGetter(w -> w.patterns.stream().map(Pattern::id).toList()),
            UUIDUtil.CODEC.fieldOf("group").forGetter(w -> w.group),
            Codec.BOOL.optionalFieldOf("knot", false).forGetter(w -> w.knot),
            Codec.FLOAT.optionalFieldOf("ward", 0f).forGetter(w -> w.ward),
            Codec.INT.optionalFieldOf("wards", 0).forGetter(w -> w.wards)
    ).apply(i, (coil, patterns, group, knot, ward, wards) -> {
        Set<Pattern> set = EnumSet.noneOf(Pattern.class);
        for (Pattern p : Pattern.values()) if (patterns.contains(p.id())) set.add(p);
        Weave w = new Weave(coil, set, group, knot);
        w.ward = ward;
        w.wards = wards;
        return w;
    }));

    public final int coil;
    public final Set<Pattern> patterns;
    /** Общий номер у голосов Хора; у остальных боссов — свой. */
    public final UUID group;
    /** Вплетён узлом игрока: если босс исчезнет непобеждённым, узел вернётся. */
    final boolean knot;
    float ward;
    int wards;

    @Nullable
    ServerBossEvent bar;
    int age, needles, tethers, tetherLeft;
    @Nullable
    UUID tethered;
    final Map<UUID, Long> echoed = new HashMap<>();

    Weave(int coil, Set<Pattern> patterns, UUID group, boolean knot) {
        this.coil = coil;
        this.patterns = patterns.isEmpty() ? EnumSet.noneOf(Pattern.class) : EnumSet.copyOf(patterns);
        this.group = group;
        this.knot = knot;
    }

    public boolean has(Pattern p) {
        return patterns.contains(p);
    }

    public float ward() {
        return ward;
    }

    /** «Виток III · Иглы, Шипы, Кокон». */
    public Component title() {
        MutableComponent list = Component.empty();
        List<Pattern> ps = patterns.stream().sorted().collect(Collectors.toList());
        for (int i = 0; i < ps.size(); i++) {
            if (i > 0) list.append(", ");
            list.append(Component.translatable("fate.arcanum.pattern." + ps.get(i).id()));
        }
        return Component.translatable("fate.arcanum.bar", FateMath.roman(coil), list);
    }

    ServerBossEvent bar() {
        if (bar == null) {
            bar = new ServerBossEvent(title(), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
            bar.setProgress(0f);
        }
        return bar;
    }
}
