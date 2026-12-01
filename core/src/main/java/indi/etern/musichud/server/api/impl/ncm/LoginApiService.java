package indi.etern.musichud.server.api.impl.ncm;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.annotations.SerializedName;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.Version;
import indi.etern.musichud.beans.login.LoginCookieInfo;
import indi.etern.musichud.beans.login.LoginType;
import indi.etern.musichud.beans.music.PusherInfo;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.beans.user.Profile;
import indi.etern.musichud.beans.user.VipType;
import indi.etern.musichud.interfaces.IntegerCodeEnum;
import indi.etern.musichud.network.IPlayerClient;
import indi.etern.musichud.network.IServerNetworkService;
import indi.etern.musichud.network.payloads.pushMessages.s2c.CommonNotificationMessage;
import indi.etern.musichud.network.payloads.pushMessages.s2c.LoginResultMessage;
import indi.etern.musichud.network.payloads.requestResponseCycle.ConnectResponse;
import indi.etern.musichud.server.api.ApiProvider;
import indi.etern.musichud.server.api.ILoginApiService;
import indi.etern.musichud.server.api.MusicPlayerServerService;
import indi.etern.musichud.server.api.ServerApiErrors;
import indi.etern.musichud.throwable.ApiException;
import indi.etern.musichud.utils.http.ApiClient;
import lombok.*;
import org.apache.logging.log4j.Logger;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import java.util.function.Supplier;

@NoArgsConstructor(access = AccessLevel.PUBLIC)
public class LoginApiService implements ILoginApiService {
    private static final Logger logger = MusicHud.getLogger(LoginApiService.class);
    private static final IServerNetworkService serverNetworkService = IServerNetworkService.getInstance();
    private static final int MAX_QR_POLL_FAILURES = 12;
    private static volatile LoginApiService loginApiService;
    final Map<IPlayerClient, Runnable> pollingMap = new ConcurrentHashMap<>();
    final Cache<IPlayerClient, ZonedDateTime> lastSentTimes = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(30))
            .maximumSize(Long.MAX_VALUE)
            .softValues()
            .build();
    @Getter
    Map<UUID, PlayerLoginInfo> playerInfoMap = new ConcurrentHashMap<>();
    @Getter
    Set<Consumer<Collection<PlayerLoginInfo>>> loginStateChangeListeners = new CopyOnWriteArraySet<>();
    volatile String anonymousCookie;

    public static LoginApiService getInstance() {
        if (LoginApiService.loginApiService == null) {
            synchronized (LoginApiService.class) {
                if (LoginApiService.loginApiService == null) {
                    LoginApiService.loginApiService = new LoginApiService();
                }
            }
        }
        return LoginApiService.loginApiService;
    }

    private static void sendSuccessLoginResultTo(IPlayerClient player, LoginCookieInfo loginCookieInfo, Profile profile) {
        serverNetworkService.sendToPlayer(player, new LoginResultMessage(true, "", loginCookieInfo, profile));
    }

    void sendLoginFailResult(IPlayerClient player, String message) {
        serverNetworkService.sendToPlayer(player,
                new LoginResultMessage(
                        false,
                        message,
                        LoginCookieInfo.UNLOGGED,
                        Profile.ANONYMOUS)
        );
    }

    @Override
    public String getAnonymousCookie() {
        if (anonymousCookie == null) {
            synchronized (LoginApiService.class) {
                if (anonymousCookie == null) {
                    AnonymousLoginData response = ApiClient.post(
                            ApiServerEndpointsMeta.Login.ANONYMOUS,
                            null,
                            null, true);
                    if (response.code == 200) {
                        anonymousCookie = response.cookie;
                    } else {
                        logger.warn("Failed to get an anonymous cookie");
                    }
                }
            }
        }
        return anonymousCookie;
    }

    @Override
    public String randomVipCookieOrElse(Supplier<String> defaultCookieSupplier) {
        // Prefer the highest membership tier available: SVIP first, then VIP.
        // Within a tier, pick a random eligible player's cookie.
        String cookie = pickVipCookie(VipType.SVIP);
        if (cookie == null) {
            cookie = pickVipCookie(VipType.VIP);
        }
        if (cookie != null) {
            return cookie;
        }
        return defaultCookieSupplier == null ? null : defaultCookieSupplier.get();
    }

    private String pickVipCookie(VipType target) {
        List<String> cookies = playerInfoMap.values().stream()
                .filter(info -> info.getVipType() == target)
                .map(info -> info.getLoginCookieInfo().rawCookie())
                .filter(cookie -> cookie != null && !cookie.isEmpty())
                .toList();
        if (cookies.isEmpty()) {
            return null;
        }
        return cookies.get(MusicHud.RANDOM.nextInt(cookies.size()));
    }

    @Override
    public void joinUnlogged(IPlayerClient player) {
        playerInfoMap.put(player.getUUID(), ILoginApiService.PlayerLoginInfo.of(player, LoginCookieInfo.UNLOGGED));
        loginStateChangeListeners.forEach(mapConsumer -> mapConsumer.accept(playerInfoMap.values()));
        // No immediate idle-source snapshot: it cannot contain the just-connected client's
        // own sources yet and would be reconciled as a stale snapshot. The client fetches
        // the current view via GetInitialStateRequest instead.
    }

    @Override
    public void logout(IPlayerClient player) {
        Runnable remove = pollingMap.remove(player);
        MusicPlayerServerService playerServerService = MusicPlayerServerService.getInstance();
        playerServerService.removeAllIdlePlaySource(getPusherInfo(player));
        playerInfoMap.remove(player.getUUID());
        loginStateChangeListeners.forEach(mapConsumer -> mapConsumer.accept(playerInfoMap.values()));
        if (remove != null) {
            logger.warn("Polling v-thread stopped as player {} quit", player.getName());
        }
    }

    @SneakyThrows
    @Override
    public void loginAsAnonymous(IPlayerClient player, boolean sendFail) {
        try {
            String anonymousCookie = getAnonymousCookie();
            if (anonymousCookie == null) {
                sendLoginFailResult(player, MusicHud.MOD_ID + ".error.loginAnonymous");
            } else {
                LoginCookieInfo loginCookieInfo = new LoginCookieInfo(LoginType.ANONYMOUS, anonymousCookie, ZonedDateTime.now());
                Profile profile = loadUserProfile(player, loginCookieInfo);
                sendSuccessLoginResultTo(player, loginCookieInfo, profile);
            }
        } catch (Exception e) {
            logger.error(e);
            if (sendFail) {
                handleLoginExceptions(player, e);
            }
        }
    }

    private void handleLoginExceptions(IPlayerClient player, Exception e) {
        if (ApiException.isTransportFailure(e)) {
            sendLoginFailResult(player, ServerApiErrors.apiServerMessageKey(player));
        } else {
            sendLoginFailResult(player, MusicHud.MOD_ID + ".text.unknownError");
        }
    }

    @SneakyThrows
    @Override
    public void refreshAndSend(IPlayerClient player, LoginCookieInfo loginCookieInfo) {
        RefreshCookieResponse cookieResponse = ApiClient.post(ApiServerEndpointsMeta.Login.REFRESH, null, loginCookieInfo.rawCookie(), true);
        LoginCookieInfo refreshedLoginCookieInfo;
        if (cookieResponse.code == 200) {
            refreshedLoginCookieInfo = new LoginCookieInfo(loginCookieInfo.type(), cookieResponse.cookie != null ? cookieResponse.cookie : loginCookieInfo.rawCookie(), ZonedDateTime.now());
            Profile profile = loadUserProfile(player, refreshedLoginCookieInfo);
            serverNetworkService.sendToPlayer(player, new LoginResultMessage(true, "", refreshedLoginCookieInfo, profile));
        } else {
            Profile profile = loadUserProfile(player, loginCookieInfo);
            serverNetworkService.sendToPlayer(player, new LoginResultMessage(true, "", loginCookieInfo, profile));
            serverNetworkService.sendToPlayer(player, new CommonNotificationMessage(
                    MessagedResult.fail(MusicHud.MOD_ID + ".text.cookieRefreshFailed", null)));
            logger.warn("refresh for player \"{}\" failed, response code: {}", player.getName(), cookieResponse.code);
        }
    }

    @Override
    public PusherInfo getPusherInfo(IPlayerClient player) {
        return new PusherInfo(
                player.getUUID(),
                player.getName()
        );
    }

    @SneakyThrows
    @Override
    public QRLoginData startQRLoginByPlayer(IPlayerClient player) {
        try {
            logger.debug("Start QR login by player: {}", player.getName());
            QRLoginResponseInfo response1 = ApiClient.get(
                    ApiServerEndpointsMeta.Login.QrCode.KEY,
                    null,
                    true);
            var requestBody = new QRLoginGenerateRequestInfo(response1.data.unikey, true);
            logger.debug("Got QR login key for player: {}", player.getName());
            QRLoginData response2 = ApiClient.post(
                    ApiServerEndpointsMeta.Login.QrCode.GENERATE,
                    requestBody,
                    null,
                    true);
            logger.debug("Got QR login code bitmap for player: {}", player.getName());

            startQRPollingVThread(player, response1.data.unikey);
            return response2;
        } catch (Exception e) {
            logger.error("Failed to start QR login for player: {}", player.getName(), e);
            throw e;
        }
    }

    private void startQRPollingVThread(IPlayerClient player, String key) {
        var params2 = new QRLoginCheckRequestInfo(key);
        var ref = new Object() {
            Runnable runnable = null;
        };
        ref.runnable = () -> {
            Thread.currentThread().setName("MHWorker-Polling-V" + Thread.currentThread().hashCode());
            try {
                logger.info("Start QR login polling v-thread for player: {}", player.getName());
                QRLoginStatus qrLoginStatus = null;
                int consecutiveFailures = 0;
                do {
                    Thread.sleep(Duration.of(5, ChronoUnit.SECONDS));

                    if (pollingMap.get(player) != ref.runnable) {
                        logger.warn("Polling v-thread stopped for player {}", player.getName());
                        return;
                    }

                    try {
                        qrLoginStatus = ApiClient.post(
                                ApiServerEndpointsMeta.Login.QrCode.CHECK,
                                params2,
                                null,
                                true);
                        logger.debug("QR login polling v-thread for {} got result: {}", player.getName(), qrLoginStatus.code);
                        consecutiveFailures = 0;
                        if (qrLoginStatus.code == QRLoginStatus.Code.SUCCEED) {
                            logger.info("QR login polling v-thread pushing successful result to player: {}", player.getName());
                            LoginCookieInfo loginCookieInfo = new LoginCookieInfo(LoginType.QR_CODE, qrLoginStatus.cookie, ZonedDateTime.now());
                            Profile profile = loadUserProfile(player, loginCookieInfo);
                            sendSuccessLoginResultTo(player, loginCookieInfo, profile);
                        } else if (qrLoginStatus.code == QRLoginStatus.Code.EXPIRED) {
                            serverNetworkService.sendToPlayer(player,
                                    new LoginResultMessage(
                                            false,
                                            MusicHud.MOD_ID + ".text.login.qrExpired",
                                            LoginCookieInfo.UNLOGGED,
                                            Profile.ANONYMOUS));
                            logger.warn("QR code expired for player: {}", player.getName());
                        }
                    } catch (Exception e) {
                        consecutiveFailures++;
                        logger.warn("Failed to check QR Status for player: {} ({}/{})",
                                player.getName(), consecutiveFailures, MAX_QR_POLL_FAILURES, e);
                        if (consecutiveFailures >= MAX_QR_POLL_FAILURES) {
                            handleLoginExceptions(player, e);
                            return;
                        }
                    }
                } while (qrLoginStatus == null || (qrLoginStatus.code != QRLoginStatus.Code.EXPIRED && qrLoginStatus.code != QRLoginStatus.Code.SUCCEED));
            } catch (InterruptedException e) {
                logger.warn("Thread ({}) interrupted while polling for QR login status", Thread.currentThread().getName(), e);
            } catch (Exception e) {
                logger.error(e);
                handleLoginExceptions(player, e);
            }
            logger.info("Polling v-thread finished for player {}", player.getName());
        };
        pollingMap.put(player, ref.runnable);
        MusicHud.EXECUTOR.execute(ref.runnable);
    }

    @Override
    public Profile loadUserProfile(IPlayerClient player, LoginCookieInfo loginCookieInfo) {
        if (loginCookieInfo.type() == LoginType.ANONYMOUS) {
            PlayerLoginInfo playerLoginInfo = PlayerLoginInfo.of(player, loginCookieInfo);
            playerLoginInfo.appendProfile(Profile.ANONYMOUS);
            playerInfoMap.put(player.getUUID(), playerLoginInfo);
            loginStateChangeListeners.forEach(mapConsumer -> mapConsumer.accept(playerInfoMap.values()));
            return Profile.ANONYMOUS;
        }
        AccountDetail accountDetail = ApiClient.get(ApiServerEndpointsMeta.User.ACCOUNT, loginCookieInfo.rawCookie(), true);
        Profile profile = accountDetail.profile();
        return postProcessProfile(player, loginCookieInfo, profile, accountDetail.account);
    }

    private Profile postProcessProfile(IPlayerClient player, LoginCookieInfo loginCookieInfo, Profile profile, Account account) {
        if (profile == null) {
            if (account.anonymous) {
                return Profile.ANONYMOUS;
            } else {
                throw new IllegalStateException("Profile is null but the account is not anonymous");
            }
        }
        try {
            VipDetail vipDetail = ApiClient.get(ApiServerEndpointsMeta.User.VIP_DETAIL, loginCookieInfo.rawCookie(), true);
            profile.setVipType(vipDetail.data.userLevel.vipType);
        } catch (Throwable t) {
            logger.warn("Failed to get vip detail of user: {}", profile.getUserId(), t);
            profile.setVipType(VipType.NONE);
        }
        PlayerLoginInfo playerLoginInfo = ILoginApiService.PlayerLoginInfo.of(player, loginCookieInfo);
        playerLoginInfo.appendProfile(profile);
        playerInfoMap.put(player.getUUID(), playerLoginInfo);
        loginStateChangeListeners.forEach(mapConsumer -> mapConsumer.accept(playerInfoMap.values()));
        return profile;
    }

    @Override
    public void cancelQRLoginByPlayer(IPlayerClient player) {
        pollingMap.remove(player);
    }

    @Override
    public PlayerLoginInfo getLoginInfoByPlayerUUID(UUID playerUUID) {
        if (playerUUID == null) {
            return null;
        }
        return playerInfoMap.get(playerUUID);
    }

    @Override
    public String getRawCookieOrElse(UUID playerUUID, Supplier<String> supplier) {
        String rawCookie;
        if (playerUUID != null) {
            PlayerLoginInfo loginInfo = this.getPlayerInfoMap().get(playerUUID);
            if (loginInfo != null) {
                rawCookie = loginInfo.getLoginCookieInfo().rawCookie();
            } else {
                rawCookie = supplier != null ? supplier.get() : null;
            }
        } else {
            rawCookie = supplier != null ? supplier.get() : null;
        }
        return rawCookie;
    }

    @Override
    public MessagedResult<Integer> requestValidationCodeFor(int regionCode, long phone, IPlayerClient player) {
        try {
            SendValidationCodeResponse response = ApiClient.post(ApiServerEndpointsMeta.Login.DeviceCode.SENT, new ValidationCodeRequest(regionCode, phone), null, true);
            ZonedDateTime lastSentTime = lastSentTimes.getIfPresent(player);
            ZonedDateTime now = ZonedDateTime.now();

            Duration duration = null;
            if (lastSentTime != null) {
                duration = Duration.between(lastSentTime, now);
            }
            if (lastSentTime == null || duration.compareTo(Duration.ofSeconds(30)) > 0) {
                lastSentTimes.put(player, now);
                if (response != null && response.done) {
                    logger.info("Successfully send code to player: {}", player.getName());
                    return MessagedResult.success(30);
                } else {
                    logger.error("Failed to send code to player: {}", player.getName());
                    return MessagedResult.fail(MusicHud.MOD_ID + ".text.failedToSendCode", 30);
                }
            } else {
                logger.warn("Refuse to send code to player: {}, as frequency limit", player.getName());
                return MessagedResult.fail(MusicHud.MOD_ID + ".text.sendCodeTooFrequent", 30 - (int) duration.getSeconds());
            }
        } catch (Exception e) {
            logger.error("Failed to send validation code to player: {}", player.getName(), e);
            return ServerApiErrors.fail(player, e, -1);
        }
    }

    @Override
    public void loginWithPhoneAndCode(int regionCode, long phone, int code, IPlayerClient player) {
        try {
            PhoneCodeLoginRequest requestBody = new PhoneCodeLoginRequest(regionCode, phone, code);
            PhoneLoginResponse loginResponse = ApiClient.post(ApiServerEndpointsMeta.Login.PHONE, requestBody, null, true);
            if (loginResponse.code == 200) {
                LoginCookieInfo loginCookieInfo = new LoginCookieInfo(LoginType.DEVICE_CODE, loginResponse.cookie, ZonedDateTime.now());
                Profile profile = postProcessProfile(player, loginCookieInfo, loginResponse.profile, loginResponse.account);
                sendSuccessLoginResultTo(player, loginCookieInfo, profile);
            } else {
                String i18nMessage = loginResponse.message;
                if (Objects.equals(i18nMessage, "验证码错误")) {
                    i18nMessage = MusicHud.MOD_ID + ".text.validationCodeError";
                } else if (i18nMessage == null) {
                    i18nMessage = MusicHud.MOD_ID + ".text.unknownError";
                }
                serverNetworkService.sendToPlayer(player,
                        new LoginResultMessage(
                                false,
                                i18nMessage,
                                LoginCookieInfo.UNLOGGED,
                                Profile.ANONYMOUS)
                );
            }
        } catch (Exception e) {
            logger.error("Failed to login with phone and code for player: {}", player.getName(), e);
            handleLoginExceptions(player, e);
        }
    }

    @Override
    public void loginWithPhoneAndPassword(long phone, String md5password, IPlayerClient player) {
        throw new UnsupportedOperationException("Not supported yet due to api.");
    }

    @Override
    public void loginWithEmailAndPassword(String email, String md5password, IPlayerClient player) {
        throw new UnsupportedOperationException("Not supported yet due to api.");
    }

    @Override
    public void disconnectToAll() {
        serverNetworkService.sendToPlayerInfos(playerInfoMap.values(), new ConnectResponse(false, Version.current, List.of(ApiProvider.NCM)));
    }

    @Override
    public void reconnectAll() {
        serverNetworkService.sendToPlayerInfos(playerInfoMap.values(), new ConnectResponse(true, Version.current, List.of(ApiProvider.NCM)));
    }

    @Override
    public void loginWithCookie(LoginCookieInfo loginCookieInfo, boolean tryToRefresh, IPlayerClient player) {
        IServerNetworkService serverNetworkService = IServerNetworkService.getInstance();
        if (tryToRefresh) {
            try {
                refreshAndSend(player, loginCookieInfo);
            } catch (Exception e) {
                logger.error("Failed to refresh cookie for player: {}", player.getName(), e);
                handleLoginExceptions(player, e);
            }
        } else {
            try {
                Profile profile = loadUserProfile(player, loginCookieInfo);
                serverNetworkService.sendToPlayer(player,
                        new LoginResultMessage(true,
                                "",
                                loginCookieInfo,
                                profile
                        )
                );
            } catch (Exception e) {
                logger.error(e);
                handleLoginExceptions(player, e);
            }
        }
    }

    record ValidationCodeRequest(int ctcode, long phone) {
    }

    public record AnonymousLoginData(int code, long userId, long createTime, String cookie) {
    }

    public record RefreshCookieResponse(
            String bizCode,
            int code,
            String cookie
    ) {
    }

    public record QRLoginResponseInfo(int code, Data data) {
        private record Data(int code, String unikey) {
        }
    }

    private record QRLoginGenerateRequestInfo(String key, boolean qrimg) {
    }

    private record QRLoginCheckRequestInfo(String key) {
    }

    public record QRLoginStatus(Code code, String message, String cookie) {
        public enum Code implements IntegerCodeEnum {
            EXPIRED(800), PENDING(801), CONFIRMING(802), SUCCEED(803);
            @Getter
            public final int code;

            Code(int code) {
                this.code = code;
            }
        }
    }

    public record AccountDetail(Account account, Profile profile) {
    }

    public record ProfileResponse(Profile profile) {
    }

    public record SendValidationCodeResponse(@SerializedName("data") boolean done) {
    }

    @SuppressWarnings("SpellCheckingInspection")
    record PhoneCodeLoginRequest(int countrycode, long phone, @SerializedName("captcha") int code) {
    }

    public record PhoneLoginResponse(
            int code,
            Account account,
            Profile profile,
            String cookie,
            String message
    ) {
    }

    @AllArgsConstructor(access = AccessLevel.PUBLIC)
    @NoArgsConstructor(access = AccessLevel.PUBLIC)
    public static class Account {
        @SuppressWarnings("SpellCheckingInspection")
        @SerializedName("anonimousUser")
        boolean anonymous;
    }

    public record VipDetail(Data data) {
        public record Data(UserLevel userLevel) {
            public record UserLevel(
                    long userId,
                    int level,
                    int growthPoint,
                    String levelName,
                    VipType vipType
            ) {

            }
        }
    }
}