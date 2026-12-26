package arcanum.abyss;

import arcanum.core.Fx;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Что рисует клиент в Бездне (client/AbyssArt): номер едет в цвете пакета, остальное — у каждого своё. */
public final class AbyssFx {
    private AbyssFx() {}

    /** колодец затягивает: dir.x — тики до падения */
    public static final int PULL = 0;
    /** падение на этаж: столб от точки на dir */
    public static final int FALL = 1;
    /** из пола лезет враг: dir.x — тики, strength — размер */
    public static final int RISE = 2;
    /** клетка проёма закрылась / открылась */
    public static final int GATE_SHUT = 3, GATE_OPEN = 4;
    public static final int SEAL_BREAK = 5;
    /** люк открыт: strength — половина стороны */
    public static final int HATCH = 6;
    /** дар лёг на игрока: dir = (номер существа, дар, —) */
    public static final int BOON = 7;
    /** метка грозы: dir.x — тики, strength — радиус */
    public static final int STORM = 8;
    /** нить уносит домой */
    public static final int HOME = 9;

    public static void send(ServerLevel level, int kind, Vec3 at, Vec3 dir, float s) {
        Fx.send(level, Fx.Kind.ABYSS, at, dir, kind, s);
    }
}
