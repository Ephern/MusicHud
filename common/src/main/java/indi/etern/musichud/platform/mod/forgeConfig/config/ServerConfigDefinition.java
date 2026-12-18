package indi.etern.musichud.platform.mod.forgeConfig.config;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.interfaces.ServerConfig;
import lombok.Getter;
import lombok.Setter;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

public class ServerConfigDefinition implements ServerConfig {
    public static final Pair<ServerConfigDefinition, ModConfigSpec> configure;
    @Getter
    private static ServerConfigDefinition instance;
    private final ModConfigSpec.ConfigValue<Double> pusherVoteAdditionalRate;
    @Setter
    @Getter
    private boolean configured;

    public ServerConfigDefinition(ModConfigSpec.Builder builder) {
        pusherVoteAdditionalRate = builder
                .comment("Music Pusher's vote additional rate when voting for skip music configuration (0.0 ~ 1.0, total rate larger than or equals to 0.5 means to skip)")
                .translation(MusicHud.MOD_ID + ".pusherVoteAdditionalRate")
                .defineInRange("pusherVoteAdditionalRate", 0.5, 0, 1);
        instance = this;
    }

    static {
        configure = new ModConfigSpec.Builder().configure(ServerConfigDefinition::new);
    }

    @Override
    public void setPusherVoteAdditionalRate(double pusherVoteAdditionalRate) {
        this.pusherVoteAdditionalRate.set(pusherVoteAdditionalRate);
    }

    @Override
    public double getPusherVoteAdditionalRate() {
        return pusherVoteAdditionalRate.get();
    }

    @Override
    public double getDefaultPusherVoteAdditionalRate() {
        return pusherVoteAdditionalRate.getDefault();
    }

    @Override
    public void save() {
        configure.getRight().save();
    }
}
