package indi.etern.musichud.platform.plugin.paper.config;

import indi.etern.musichud.interfaces.ServerConfig;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public final class ServerConfigDefinition implements ServerConfig {
    private static final String KEY_PUSHER_VOTE_ADDITIONAL_RATE = "pusherVoteAdditionalRate";
    private static final double DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE = 0.5D;
    private static final ServerConfigDefinition INSTANCE = new ServerConfigDefinition();

    private JavaPlugin plugin;
    private double pusherVoteAdditionalRate = DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE;
    private boolean configured;

    private ServerConfigDefinition() {
    }

    public static ServerConfigDefinition getInstance() {
        return INSTANCE;
    }

    public void initialize(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.reloadConfig();
        FileConfiguration config = plugin.getConfig();
        boolean changed = applyDefaults(config);
        load(config);
        configured = true;
        if (changed) {
            plugin.saveConfig();
        }
    }

    private boolean applyDefaults(FileConfiguration config) {
        return ensureDefault(config, KEY_PUSHER_VOTE_ADDITIONAL_RATE, DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE);
    }

    private boolean ensureDefault(FileConfiguration config, String key, Object value) {
        if (!config.contains(key)) {
            config.set(key, value);
            return true;
        }
        return false;
    }

    private void load(FileConfiguration config) {
        pusherVoteAdditionalRate = clampRate(config.getDouble(KEY_PUSHER_VOTE_ADDITIONAL_RATE, DEFAULT_PUSHER_VOTE_ADDITIONAL_RATE));
    }

    private double clampRate(double rate) {
        return Math.clamp(rate, 0.0D, 1.0D);
    }

    private FileConfiguration requireConfig() {
        return Objects.requireNonNull(plugin, "Paper server config is not initialized").getConfig();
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
        FileConfiguration config = requireConfig();
        config.set(KEY_PUSHER_VOTE_ADDITIONAL_RATE, pusherVoteAdditionalRate);
        plugin.saveConfig();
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
