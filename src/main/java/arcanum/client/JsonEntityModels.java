package arcanum.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Геометрия мобов мода (веха «Арт», п. 4.37) — из {@code assets/arcanum/models/entity/<имя>.json}, которые пишет
 * {@code tools/GenArt.py} вместе с текстурой: развёртки кубов он раскладывает и раскрашивает сам, поэтому модель
 * и текстура не расходятся. Формат: {@code texture: [w, h]}, {@code parts: [{name, pivot, rotation (градусы),
 * cubes: [{uv, origin, size, inflate, mirror}], children}]}. Анимации — в Java, по именам частей.
 */
public final class JsonEntityModels {
    private JsonEntityModels() {}

    public static LayerDefinition load(String name) {
        String path = "/assets/arcanum/models/entity/" + name + ".json";
        try (InputStream in = JsonEntityModels.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("нет модели " + path);
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            MeshDefinition mesh = new MeshDefinition();
            for (JsonElement p : json.getAsJsonArray("parts")) add(mesh.getRoot(), p.getAsJsonObject());
            JsonArray tex = json.getAsJsonArray("texture");
            return LayerDefinition.create(mesh, tex.get(0).getAsInt(), tex.get(1).getAsInt());
        } catch (IOException e) {
            throw new IllegalStateException("не прочитать " + path, e);
        }
    }

    private static void add(PartDefinition parent, JsonObject p) {
        CubeListBuilder cubes = CubeListBuilder.create();
        for (JsonElement c : p.getAsJsonArray("cubes")) {
            JsonObject cube = c.getAsJsonObject();
            JsonArray uv = cube.getAsJsonArray("uv"), o = cube.getAsJsonArray("origin"), s = cube.getAsJsonArray("size");
            cubes.texOffs(uv.get(0).getAsInt(), uv.get(1).getAsInt()).mirror(cube.has("mirror") && cube.get("mirror").getAsBoolean())
                    .addBox(o.get(0).getAsFloat(), o.get(1).getAsFloat(), o.get(2).getAsFloat(),
                            s.get(0).getAsFloat(), s.get(1).getAsFloat(), s.get(2).getAsFloat(),
                            new CubeDeformation(cube.has("inflate") ? cube.get("inflate").getAsFloat() : 0f));
        }
        JsonArray pv = p.getAsJsonArray("pivot"), rot = p.getAsJsonArray("rotation");
        PartPose pose = PartPose.offsetAndRotation(pv.get(0).getAsFloat(), pv.get(1).getAsFloat(), pv.get(2).getAsFloat(),
                rot.get(0).getAsFloat() * Mth.DEG_TO_RAD, rot.get(1).getAsFloat() * Mth.DEG_TO_RAD, rot.get(2).getAsFloat() * Mth.DEG_TO_RAD);
        PartDefinition part = parent.addOrReplaceChild(p.get("name").getAsString(), cubes, pose);
        if (p.has("children")) for (JsonElement ch : p.getAsJsonArray("children")) add(part, ch.getAsJsonObject());
    }
}
