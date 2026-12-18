package indi.etern.musichud.client.services;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.UIManager;
import icyllis.modernui.widget.Toast;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.Version;
import indi.etern.musichud.beans.music.MusicDetail;
import indi.etern.musichud.beans.music.Traceable;
import indi.etern.musichud.client.audio.NowPlayingInfo;
import indi.etern.musichud.client.audio.StreamAudioPlayer;
import indi.etern.musichud.client.network.vanilla.VanillaPlayerProxy;
import indi.etern.musichud.client.services.music.MusicService;
import indi.etern.musichud.client.ui.ToastUtil;
import indi.etern.musichud.connection.ConnectAttemptResult;
import indi.etern.musichud.connection.ConnectOutcome;
import indi.etern.musichud.connection.ConnectionStateMachine;
import indi.etern.musichud.connection.ConnectionStateMachine.ConnectionState;
import indi.etern.musichud.interfaces.ClientConfig;
import indi.etern.musichud.interfaces.IClientLoginService;
import indi.etern.musichud.interfaces.IConnectionManager;
import indi.etern.musichud.network.IClientNetworkService;
import indi.etern.musichud.network.RequestResponseManager;
import indi.etern.musichud.network.payloads.pushMessages.c2s.ConfirmConnectMessage;
import indi.etern.musichud.network.payloads.pushMessages.c2s.LogoutMessage;
import indi.etern.musichud.network.payloads.requestResponseCycle.ConnectRequest;
import indi.etern.musichud.network.payloads.requestResponseCycle.ConnectResponse;
import indi.etern.musichud.network.payloads.requestResponseCycle.GetInitialStateRequest;
import indi.etern.musichud.network.payloads.requestResponseCycle.GetInitialStateResponse;
import indi.etern.musichud.server.api.ApiProvider;
import indi.etern.musichud.server.api.ILoginApiService;
import indi.etern.musichud.utils.IClientDistUtil;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.entity.player.Player;
import org.apache.logging.log4j.Logger;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

@SuppressWarnings("unused")
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class ConnectionManager implements IConnectionManager {
    private static final Logger logger = MusicHud.getLogger(ConnectionManager.class);
    private static final IClientNetworkService clientNetworkService = IClientNetworkService.getInstance();
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final long TOGGLE_DEBOUNCE_DELAY_MILLIS = 300;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final int AUTO_CONNECT_MAX_ATTEMPTS = 3;
    /** The first retry follows a timed-out attempt immediately; later retries wait this long. */
    private static final long AUTO_CONNECT_RETRY_DELAY_MILLIS = 3000;
    private static volatile ConnectionManager instance;
    private final AtomicInteger toggleVersion = new AtomicInteger(0);
    private final AtomicInteger connectGeneration = new AtomicInteger(0);
    private final IClientDistUtil clientDistUtil = IClientDistUtil.getInstance();
    private double lastPressTime;
    private volatile LastMode lastMode = LastMode.NONE;
    @Getter
    private Version serverVersion;

    private enum LastMode {
        NONE, EXTERNAL, ISOLATED
    }

    public static ConnectionManager getInstance() {
        if (instance == null) {
            synchronized (ConnectionManager.class) {
                if (instance == null) {
                    instance = new ConnectionManager();
                }
            }
        }
        return instance;
    }

    @Override
    public synchronized void connectToExternalServer() {
        startConnectSequence(1);
    }

    @Override
    public synchronized void autoConnectToExternalServer() {
        startConnectSequence(AUTO_CONNECT_MAX_ATTEMPTS);
    }

    private void startConnectSequence(int maxAttempts) {
        if (clientConfig.getEnable() && ConnectionStateMachine.enterConnecting()) {
            lastMode = LastMode.EXTERNAL;
            sendConnectRequest(1, maxAttempts);
        }
    }

    /**
     * Sends one ConnectRequest and arms its timeout. A timeout starts the next attempt
     * (immediately for the first retry, after a delay for later ones); once the attempts are
     * spent the client falls back to isolated mode.
     */
    private void sendConnectRequest(int attempt, int maxAttempts) {
        int generation = connectGeneration.incrementAndGet();
        clientNetworkService.sendToServer(new ConnectRequest(Version.current));
        MusicHud.EXECUTOR.execute(() -> {
            if (!sleepMillis(CONNECT_TIMEOUT.toMillis())) {
                return;
            }
            synchronized (ConnectionManager.this) {
                if (generation != connectGeneration.get()
                        || ConnectionStateMachine.getState() != ConnectionState.CONNECTING) {
                    return;
                }
                if (attempt >= maxAttempts) {
                    logger.warn("No ConnectResponse within {} in {} attempt(s), falling back to isolated mode",
                            CONNECT_TIMEOUT, maxAttempts);
                    launchIsolated();
                    ConnectionStateMachine.recordResult(new ConnectAttemptResult(ConnectOutcome.TIMEOUT, null));
                    return;
                }
                int nextAttempt = attempt + 1;
                long delayMillis = attempt == 1 ? 0 : AUTO_CONNECT_RETRY_DELAY_MILLIS;
                logger.info("No ConnectResponse within {} (attempt {}/{}), retrying",
                        CONNECT_TIMEOUT, attempt, maxAttempts);
                if (delayMillis == 0) {
                    sendConnectRequest(nextAttempt, maxAttempts);
                    return;
                }
                MusicHud.EXECUTOR.execute(() -> {
                    if (!sleepMillis(delayMillis)) {
                        return;
                    }
                    synchronized (ConnectionManager.this) {
                        if (generation == connectGeneration.get()
                                && ConnectionStateMachine.getState() == ConnectionState.CONNECTING) {
                            sendConnectRequest(nextAttempt, maxAttempts);
                        }
                    }
                });
            }
        });
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private static boolean sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public synchronized void launchIsolated() {
        if (!clientConfig.getEnable() || !ConnectionStateMachine.enterIsolated()) {
            return;
        }
        lastMode = LastMode.ISOLATED;
        // A failed connection preserves the local session.
        if (!isLocalSessionInitialized()) {
            // Keep reconciliation suspended until login settles.
            MusicService.getInstance().getIdlePlaySourceState().local().reset();
            IClientLoginService.getInstance().loginToServer();
            requestInitialState();
        }
    }

    private static boolean isLocalSessionInitialized() {
        LocalPlayer localPlayer = Minecraft.getInstance().player;
        return localPlayer != null
                && ILoginApiService.getInstance(ApiProvider.NCM).getLoginInfoByPlayerUUID(localPlayer.getUUID()) != null;
    }

    @Override
    public synchronized void switchToIsolate() {
        // Remote logout requires the connected channel.
        if (ConnectionStateMachine.getState() == ConnectionState.CONNECTED
                && !IClientDistUtil.getInstance().inIntegratedServer()) {
            clientNetworkService.sendToServer(LogoutMessage.MESSAGE);
        }
        ConnectionStateMachine.enterDisconnected();
        MusicService.getInstance().getIdlePlaySourceState().external().reset();
        launchIsolated();
    }

    @Override
    public synchronized void disconnect() {
        // Switching state reroutes payloads locally.
        clientNetworkService.sendToServer(LogoutMessage.MESSAGE);
        ConnectionStateMachine.enterDisconnected();
        MusicService.resetCurrentMusicStatus(false);
        NowPlayingInfo.getInstance().stop(true);
        StreamAudioPlayer.getInstance().stop();
        MusicService.getInstance().getIdlePlaySourceState().external().reset();
        connectGeneration.incrementAndGet();
    }

    @Override
    public Boolean toggleConnection() {
        ConnectionState state = ConnectionStateMachine.getState();
        if (state == ConnectionState.CONNECTED) {
            final int version = toggleVersion.incrementAndGet();
            MusicHud.EXECUTOR.execute(() -> {
                try {
                    Thread.sleep(TOGGLE_DEBOUNCE_DELAY_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (toggleVersion.get() != version) return;
                switchToIsolate();
            });
            return true;
        } else {
            final int version = toggleVersion.incrementAndGet();
            MusicHud.EXECUTOR.execute(() -> {
                try {
                    Thread.sleep(TOGGLE_DEBOUNCE_DELAY_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (toggleVersion.get() != version) return;
                connectToExternalServer();
            });
            return false;
        }
    }

    @Override
    public void onPlayerQuit() {
        toggleVersion.incrementAndGet();
        connectGeneration.incrementAndGet();
    }

    @Override
    public void keyBindsToggleConnection() {
        boolean integratedServer = Minecraft.getInstance().getCurrentServer() == null;
        if (!integratedServer) {
            long currentTimeMillis = System.currentTimeMillis();
            if (currentTimeMillis - lastPressTime <= 3000) {
                lastPressTime = 0;
                Boolean connected = toggleConnection();
                if (connected != null) {
                    MuiModApi.postToUiThread(() -> {
                        //noinspection UnstableApiUsage
                        Context context = UIManager.getInstance().getDecorView().getContext();
                        if (connected) {
                            ToastUtil.show(Toast.makeText(context, I18n.get(MusicHud.MOD_ID + ".text.disconnecting"), Toast.LENGTH_SHORT));
                        } else {
                            ToastUtil.show(Toast.makeText(context, I18n.get(MusicHud.MOD_ID + ".text.connecting"), Toast.LENGTH_SHORT));
                        }
                    });
                }
            } else {
                lastPressTime = currentTimeMillis;
                MuiModApi.postToUiThread(() -> {
                    //noinspection UnstableApiUsage
                    Context context = UIManager.getInstance().getDecorView().getContext();
                    ToastUtil.show(Toast.makeText(context, I18n.get(MusicHud.MOD_ID + ".text.confirmSwitchConnection"), Toast.LENGTH_SHORT));
                });
            }
        } else {
            MuiModApi.postToUiThread(() -> {
                //noinspection UnstableApiUsage
                Context context = UIManager.getInstance().getDecorView().getContext();
                ToastUtil.show(Toast.makeText(context, I18n.get(MusicHud.MOD_ID + ".text.switchConnectionUnavailableInIntegratedServer"), Toast.LENGTH_SHORT));
            });
        }
    }

    @Override
    public void connectAsPrevious() {
        if (lastMode == LastMode.EXTERNAL || clientDistUtil.inIntegratedServer()) {
            IConnectionManager.getInstance().connectToExternalServer();
        } else {
            IConnectionManager.getInstance().launchIsolated();
        }
    }

    @Override
    public synchronized void onConnectResponse(ConnectResponse payload) {
        this.serverVersion = payload.serverVersion();
        IClientLoginService clientLoginService = IClientLoginService.getInstance();
        if (ConnectionStateMachine.getState() == ConnectionState.CONNECTING
                && payload.accepted() && Version.compatibleWith(payload.serverVersion())) {
            logger.info("Connecting accepted, server version: {}", payload.serverVersion());
            if (!clientDistUtil.inIntegratedServer()) {
                // Leaving the local session stops its pushes.
                Player localPlayer = Minecraft.getInstance().player;
                if (localPlayer != null) {
                    ILoginApiService.getInstance(ApiProvider.NCM).logout(VanillaPlayerProxy.ofPlayer(localPlayer));
                }
            }
            if (!clientDistUtil.inIntegratedServer()) {
                MusicService.resetCurrentMusicStatus(false);
                NowPlayingInfo.getInstance().stop(false);
                StreamAudioPlayer.getInstance().stop();
            }
            // Handshake pushes can arrive before local sources finish syncing.
            MusicService.getInstance().getIdlePlaySourceState().local().reset();
            connectGeneration.incrementAndGet();
            clientNetworkService.sendToServer(ConfirmConnectMessage.MESSAGE);
            ConnectionStateMachine.enterConnected();
            clientLoginService.loginToServer();
            requestInitialState();
        } else if (ConnectionStateMachine.getState() == ConnectionState.CONNECTING) {
            // Only a pending connection can be rejected.
            logger.info("Connecting denied, client version ({}) is compatible with server version ({})", Version.current, payload.serverVersion());
            switchToIsolate();
            ConnectionStateMachine.recordResult(new ConnectAttemptResult(ConnectOutcome.INCOMPATIBLE, payload.serverVersion()));
        } else if (ConnectionStateMachine.getState() == ConnectionState.CONNECTED && !payload.accepted()) {
            logger.info("Disconnected by server, falling back to isolated mode");
            switchToIsolate();
        }
    }

    private void requestInitialState() {
        ConnectionState requestedState = ConnectionStateMachine.getState();
        int generation = connectGeneration.get();
        MusicHud.EXECUTOR.execute(() -> sendInitialStateRequest(requestedState, generation, 3));
    }

    /**
     * Sends the initial-state request, retrying on timeout/transport failure only. Each
     * attempt re-validates the connection state and the session generation so a stale
     * response can never be applied to a newer session (a quick toggle-away-and-back
     * issues a fresh request from the new session's generation instead).
     */
    private void sendInitialStateRequest(ConnectionState requestedState, int generation, int attemptsLeft) {
        try {
            RequestResponseManager.send(
                            new GetInitialStateRequest(),
                            GetInitialStateResponse.class,
                            Duration.ofSeconds(10))
                    .thenAccept(response -> {
                        synchronized (ConnectionManager.this) {
                            if (ConnectionStateMachine.getState() != requestedState
                                    || connectGeneration.get() != generation) {
                                logger.debug("Initial state response ignored, state/generation changed ({} -> {})",
                                        requestedState, ConnectionStateMachine.getState());
                                return;
                            }
                        }
                        applyInitialState(response);
                    })
                    .exceptionally(e -> {
                        if (attemptsLeft > 1) {
                            MusicHud.EXECUTOR.execute(() -> {
                                try {
                                    Thread.sleep(1000);
                                } catch (InterruptedException interruptedException) {
                                    Thread.currentThread().interrupt();
                                    logger.warn("Failed to get initial state", e);
                                    return;
                                }
                                if (ConnectionStateMachine.getState() == requestedState
                                        && connectGeneration.get() == generation) {
                                    sendInitialStateRequest(requestedState, generation, attemptsLeft - 1);
                                } else {
                                    logger.debug("Initial state retry skipped, session changed");
                                }
                            });
                        } else {
                            logger.warn("Failed to get initial state", e);
                        }
                        return null;
                    });
        } catch (Exception e) {
            logger.warn("Failed to send initial state request", e);
        }
    }

    private void applyInitialState(GetInitialStateResponse response) {
        MusicService.getInstance().refreshQueue(response.getQueue());
        MusicService.getInstance().getIdlePlaySourceState().external().updateAll(
                response.getPlaylistSources());
        if (!MusicDetail.NONE.equals(response.getCurrentPlaying().value())) {
            MusicService.getInstance().switchMusic(
                    response.getCurrentPlaying(), response.getNextIdle(), response.getStartTime(), "");
        } else {
            MusicService.getInstance().switchMusic(
                    Traceable.of(MusicDetail.NONE), response.getNextIdle(), response.getStartTime(), "");
        }
    }
}
