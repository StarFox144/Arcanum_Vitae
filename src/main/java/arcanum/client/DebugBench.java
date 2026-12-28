package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Сцена {@code -PdebugScreen=bench} (п. 4.153): сколько стоит отрисовать существо — время процессора на один кадр, без
 * видеокарты; сначала обычным путём GeckoLib, затем нашим ({@link GeoCubes}). Итог — в журнале.
 */
final class DebugBench {
    private DebugBench() {}

    static void run(Minecraft mc) {
        Map<String, EntityType<?>> who = new LinkedHashMap<>();
        who.put("mother", Reg.MOTHER_OF_SLIME.get());
        who.put("daughter", Reg.SLIME_DAUGHTER.get());
        who.put("weaver", Reg.WORLD_WEAVER.get());
        who.put("guardian", Reg.THRESHOLD_GUARDIAN.get());
        who.put("choir", Reg.CHOIR_SINGER.get());
        who.put("queen", Reg.HIVE_QUEEN.get());
        who.put("mage", Reg.MAD_MAGE.get());
        who.put("shardback", Reg.SHARDBACK.get());
        who.forEach((name, type) -> {
            Entity e = type.create(mc.level);
            if (e == null) return;
            e.setPos(mc.player.position());
            double[] ms = new double[3];
            long[] quads = new long[3];
            long begin = System.nanoTime();
            frame(mc, e);
            double first = (System.nanoTime() - begin) / 1e6; // первый кадр: сложить грани (нормали сглаживаются в стороне)
            for (int round = 0; round < 3; round++) for (int k = 0; k < 3; k++) { // первый круг — разогрев
                BossGeoRenderer.plain = k == 0;
                BossGeoRenderer.jelly = k;
                BossGeoRenderer.world(true);
                long t0 = System.nanoTime();
                int n = 120;
                long q = 0;
                for (int i = 0; i < n; i++) {
                    e.tickCount++;
                    q += frame(mc, e);
                }
                if (round > 0) ms[k] += (System.nanoTime() - t0) / 1e6 / n / 2;
                quads[k] = q / n;
            }
            BossGeoRenderer.plain = false;
            BossGeoRenderer.jelly = 2;
            BossGeoRenderer.world(false);
            ArcanumMod.LOG.info("Arcanum debug: bench {} — GeckoLib {} ms, {} quads; opaque culled {} ms, {} quads; all culled {} ms, {} quads; first frame {} ms", name,
                    String.format("%.2f", ms[0]), quads[0], String.format("%.2f", ms[1]), quads[1], String.format("%.2f", ms[2]), quads[2], String.format("%.0f", first));
        });
    }

    private static final Map<RenderType, ByteBufferBuilder> BYTES = new LinkedHashMap<>();

    private static long frame(Minecraft mc, Entity e) {
        Map<RenderType, BufferBuilder> open = new LinkedHashMap<>();
        PoseStack pose = new PoseStack();
        pose.translate(0, -2, -7);
        @SuppressWarnings("unchecked") var renderer = (net.minecraft.client.renderer.entity.EntityRenderer<Entity>) mc.getEntityRenderDispatcher().getRenderer(e);
        renderer.render(e, 0f, 0.5f, pose, type -> open.computeIfAbsent(type, t -> new BufferBuilder(BYTES.computeIfAbsent(t, x -> new ByteBufferBuilder(1 << 22)), t.mode(), t.format())), 0xF000F0);
        long quads = 0;
        for (var b : open.entrySet()) {
            MeshData mesh = b.getValue().build();
            if (mesh == null) continue;
            quads += mesh.drawState().vertexCount() / 4;
            if (b.getKey().sortOnUpload()) try (ByteBufferBuilder order = new ByteBufferBuilder(1 << 20)) {
                mesh.sortQuads(order, VertexSorting.DISTANCE_TO_ORIGIN);
            }
            mesh.close();
        }
        return quads;
    }
}
