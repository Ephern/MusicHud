package indi.etern.musichud.platform.plugin.velocity.config;

import indi.etern.musichud.interfaces.ServerConfig;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

public final class VelocityServerConfigDefinition implements ServerConfig {
    private static final String KEY_PUSHER_VOTE_ADDITIONAL_RATE = "pusherVoteAdditionalRate";
    private static final double DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE = 0.5D;
    private static final VelocityServerConfigDefinition INSTANCE = new VelocityServerConfigDefinition();

    private final Yaml yaml = new Yaml(new DumperOptions() {{
        setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
    }});
    private Path configPath;
    private Map<String, Object> config = new LinkedHashMap<>();
    private double pusherVoteAdditionalRate = DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE;
    private boolean configured;

    private VelocityServerConfigDefinition() {
    }

    public static VelocityServerConfigDefinition getInstance() {
        return INSTANCE;
    }

    public void initialize(Path dataDirectory) {
        try {
            Files.createDirectories(dataDirectory);
            configPath = dataDirectory.resolve("config.yml");
            if (!Files.exists(configPath)) {
                copyDefaultConfig();
            }
            load();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to initialize MusicHud velocity config", e);
        }
    }

    private void copyDefaultConfig() throws IOException {
        try (InputStream inputStream = VelocityServerConfigDefinition.class.getResourceAsStream("/config.yml")) {
            if (inputStream == null) {
                Files.createFile(configPath);
                return;
            }
            Files.copy(inputStream, configPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void load() {
        Map<String, Object> loaded;
        try (InputStream inputStream = Files.newInputStream(configPath)) {
            Object parsed = yaml.load(inputStream);
            loaded = parsed instanceof Map<?, ?> map ? toStringKeyMap(map) : new LinkedHashMap<>();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read MusicHud velocity config", e);
        }
        config = loaded;
        boolean changed = applyDefaults();
        readValues();
        configured = true;
        if (changed) {
            save();
        }
    }

    private static Map<String, Object> toStringKeyMap(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof String key) {
                result.put(key, entry.getValue());
            }
        }
        return result;
    }

    private boolean applyDefaults() {
        return ensureDefault(KEY_PUSHER_VOTE_ADDITIONAL_RATE, DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE);
    }

    private boolean ensureDefault(String key, Object value) {
        if (!config.containsKey(key)) {
            config.put(key, value);
            return true;
        }
        return false;
    }

    private void readValues() {
        pusherVoteAdditionalRate = clampRate(getDouble(KEY_PUSHER_VOTE_ADDITIONAL_RATE, DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE));
    }

    private double getDouble(String key, double defaultValue) {
        Object value = config.get(key);
        return value instanceof Number number ? number.doubleValue() : defaultValue;
    }

    private double clampRate(double rate) {
        return Math.clamp(rate, 0.0D, 1.0D);
    }

    @Override
    public void setPusherVoteAdditionalRate(double pusherVoteAdditionalRate) {
        this.pusherVoteAdditionalRate = clampRate(pusherVoteAdditionalRate);
    }

    @Override
    public double getPusherVoteAdditionalRate() {
        return pusherVoteAdditionalRate;
    }

    @Override
    public double getDefaultPusherVoteAdditionalRate() {
        return DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE;
    }

    @Override
    public void save() {
        config.put(KEY_PUSHER_VOTE_ADDITIONAL_RATE, pusherVoteAdditionalRate);
        try (Writer writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
            yaml.dump(config, writer);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to save MusicHud velocity config", e);
        }
    }

    @Override
    public void setConfigured(boolean configured) {
        this.configured = configured;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }
}
