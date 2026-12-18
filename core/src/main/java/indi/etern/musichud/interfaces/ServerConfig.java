package indi.etern.musichud.interfaces;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.platform.Environment;

import java.util.function.Supplier;

public interface ServerConfig {
    static ServerConfig getInstance() {
        Environment.Platform platform = MusicHud.getCurrentEnvironment().getPlatform();
        Supplier<ServerConfig> supplier = platform.getServerConfigSupplier();
        if (supplier != null) {
            ServerConfig serverConfig = supplier.get();
            if (serverConfig != null) {
                return serverConfig;
            }
        }
        throw new UnsupportedOperationException();
    }

    double getPusherVoteAdditionalRate();

    double getDefaultPusherVoteAdditionalRate();

    void setPusherVoteAdditionalRate(double pusherVoteAdditionalRate);

    void save();

    boolean isConfigured();

    void setConfigured(boolean configured);
}
