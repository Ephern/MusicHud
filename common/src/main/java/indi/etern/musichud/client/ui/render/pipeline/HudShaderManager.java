package indi.etern.musichud.client.ui.render.pipeline;

import indi.etern.musichud.MusicHud;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL31.*;

public class HudShaderManager {
    /** Attribute locations bound for every Music HUD shader program. */
    public static final int ATTRIB_POSITION = 0;
    public static final int ATTRIB_COLOR = 1;
    public static final int ATTRIB_UV = 2;

    private static final Map<String, HudShaderProgram> programs = new HashMap<>();

    private static String cacheKey(ResourceLocation vs, ResourceLocation fs) {
        return vs + "|" + fs;
    }
    private static int bindingPoint;
    private static final Map<String, Integer> boundPoints = new HashMap<>();

    public static synchronized int getOrCreateBindingPoint(String name) {
        return boundPoints.computeIfAbsent(name, k -> bindingPoint++);
    }

    public static Integer getBindingPoint(String name) {
        return boundPoints.get(name);
    }

    public static HudShaderProgram getOrCreate(HudPipelineSpec spec) {
        return getOrCreate(spec.name(), spec.vertexShader(), spec.fragmentShader(),
                spec.uniformBlocks());
    }

    public static HudShaderProgram getOrCreate(
            String name,
            ResourceLocation vertexShaderLocation,
            ResourceLocation fragmentShaderLocation,
            List<String> UBONames) {
        String key = cacheKey(vertexShaderLocation, fragmentShaderLocation);
        return programs.computeIfAbsent(key, k -> {
            try {
                HudShaderProgram program = createProgram(name, vertexShaderLocation, fragmentShaderLocation);

                for (String uboName : UBONames) {
                    int index = glGetUniformBlockIndex(program.getProgramId(), uboName);
                    if (index != GL_INVALID_INDEX) {
                        int bindingPoint = getOrCreateBindingPoint(uboName);
                        glUniformBlockBinding(program.getProgramId(), index, bindingPoint);
                    }
                }
                // Pre-cache uniform locations for built-in matrices (plain uniforms)
                int modelViewMatLoc = program.getUniformOrSamplerLocation("ModelViewMat");
                int projMatLoc = program.getUniformOrSamplerLocation("ProjMat");
                if (MusicHud.LOGGER.isDebugEnabled()) {
                    MusicHud.LOGGER.debug("Program {}: ModelViewMat={} ProjMat={}",
                            program.getProgramId(),
                            modelViewMatLoc,
                            projMatLoc);
                }
                return program;
            } catch (Exception e) {
                // Never fail silently: a broken program used to fall back to id 0 and only
                // surfaced as an unrelated GL_INVALID_VALUE later on.
                MusicHud.LOGGER.error("Failed to create HUD shader program '{}' ({} + {})",
                        name, vertexShaderLocation, fragmentShaderLocation, e);
                return new HudShaderProgram(0, name); // invalid program, fallback rendering will be used
            }
        });
    }

    private static HudShaderProgram createProgram(String name, ResourceLocation vertexLocation, ResourceLocation fragmentLocation) {
        int programId = glCreateProgram();
        if (programId <= 0) {
            throw new IllegalStateException("Failed to create program");
        }

        //noinspection StatementWithEmptyBody
        while (glGetError() != GL_NO_ERROR);

        String vertexSource = SceneShaderSource.read(vertexLocation);
        String fragmentSource = SceneShaderSource.read(fragmentLocation);

        int vs = compileShader(GL_VERTEX_SHADER, vertexSource);
        int fs = compileShader(GL_FRAGMENT_SHADER, fragmentSource);

        glAttachShader(programId, vs);
        glAttachShader(programId, fs);

        // Attribute locations shared with LegacySceneMesh and the GUI quad draw.
        // Every shader that declares one of these names gets a deterministic slot;
        // names that are absent from the shader are ignored by the linker.
        glBindAttribLocation(programId, ATTRIB_POSITION, "Position");
        glBindAttribLocation(programId, ATTRIB_COLOR, "Color");
        glBindAttribLocation(programId, ATTRIB_UV, "UV0");

        glLinkProgram(programId);

        if (glGetProgrami(programId, GL_LINK_STATUS) == GL_FALSE) {
            String log = glGetProgramInfoLog(programId);
            glDeleteProgram(programId);
            throw new IllegalStateException("Shader link error: " + log);
        }

        glDetachShader(programId, vs);
        glDetachShader(programId, fs);
        glDeleteShader(vs);
        glDeleteShader(fs);

        // Drain any GL errors from shader compilation/linking
        // so they don't pollute subsequent rendering error checks
        int err;
        while ((err = glGetError()) != GL_NO_ERROR) {
            MusicHud.LOGGER.error("Drained stale GL error 0x{} after creating program {}",
                    Integer.toHexString(err), programId);
        }

        return new HudShaderProgram(programId, name);
    }

    private static int compileShader(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            String log = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IllegalStateException("Shader compile error: " + log + "\nSource: " + source);
        }
        return shader;
    }
}
