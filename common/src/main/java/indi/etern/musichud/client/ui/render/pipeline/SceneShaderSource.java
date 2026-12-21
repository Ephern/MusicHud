package indi.etern.musichud.client.ui.render.pipeline;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class SceneShaderSource {
    private SceneShaderSource() {}

    private static final Pattern MOJ_IMPORT = Pattern.compile("#moj_import\\s+<([^>]+)>");

    public static String read(ResourceLocation location) {
        return read(location, 0);
    }

    private static String read(ResourceLocation location, int depth) {
        if (depth > 16) throw new IllegalStateException("Recursive shader include: " + location);
        String source = readRawResource(location);
        StringBuilder result = new StringBuilder();
        Matcher matcher = MOJ_IMPORT.matcher(source);
        while (matcher.find()) {
            String importRef = matcher.group(1);
            String importContent = resolveImport(importRef, depth);
            matcher.appendReplacement(result, Matcher.quoteReplacement(importContent));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String resolveImport(String importRef, int depth) {
        // importRef format: "namespace:path" e.g. "minecraft:dynamictransforms.glsl"
        // In 1.21.1, moj_import files may not be accessible via ResourceManager.
        // Use hardcoded definitions for known standard imports.
        if ("minecraft:dynamictransforms.glsl".equals(importRef)) {
            return "uniform mat4 ModelViewMat;";
        }
        if ("minecraft:projection.glsl".equals(importRef)) {
            return "uniform mat4 ProjMat;";
        }
        String[] parts = importRef.split(":", 2);
        String namespace = parts[0];
        String path = parts[1];
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(namespace, "shaders/include/" + path);
        return read(location, depth + 1);
    }

    private static String readRawResource(ResourceLocation location) {
        ResourceManager resourceManager = Minecraft.getInstance().getResourceManager();
        Optional<Resource> resource = resourceManager.getResource(location);
        if (resource.isEmpty()) {
            throw new IllegalStateException("Resource not found: " + location);
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n"));
        } catch (Exception e) {
            throw new RuntimeException("Failed to read resource: " + location, e);
        }
    }
}
