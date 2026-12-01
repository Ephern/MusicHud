package indi.etern.musichud.server.api;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.RuntimeFlags;
import indi.etern.musichud.interfaces.*;
import indi.etern.musichud.platform.Environment;
import indi.etern.musichud.utils.IClientDistUtil;
import indi.etern.musichud.utils.http.ApiClient;
import lombok.Getter;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

@RegisterMark
public class ApiServerManager implements ServerRegister {
    private static final ServerConfig serverConfig = ServerConfig.getInstance();
    private static final Path LOG_DIR = Paths.get("music-hud", "logs");
    private static final DateTimeFormatter LOG_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Pattern ANSI_ESCAPE = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final int LOG_BUFFER_LIMIT = 600;
    private static final int LOG_LINE_LIMIT = 4000;
    @Getter
    private static ApiServerManager instance;

    private final Logger apiLogger = LogManager.getLogger(MusicHud.LOGGER_BASE_NAME + "/API");
    @Getter
    private final List<Consumer<BinaryApiServerStatus>> apiStatusListeners = new CopyOnWriteArrayList<>();
    private final Deque<LogEntry> logBuffer = new ArrayDeque<>();
    @Getter
    private final List<LogListener> logListeners = new CopyOnWriteArrayList<>();
    private volatile Process process;
    private volatile Path activeLogFile;
    @Getter
    private BinaryApiServerStatus binaryApiServerStatus = BinaryApiServerStatus.STOPPED;
    private int triedCount = 0;
    private boolean initialized = false;
    private Thread hook;
    private CompletableFuture<Integer> processFuture;
    private boolean continueRestart;
    private final Runnable stopApiServerHook = this::stopApiServer;

    public void clearLogs() {
        Path active = activeLogFile;
        try (var stream = Files.list(getLogDir())) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".log"))
                    .filter(p -> !p.toAbsolutePath().normalize().equals(active))
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
    }

    public void log(String s, boolean error) {
        boolean isError = error || s.contains("ERROR");
        if (isError) {
            apiLogger.error(s.replace("[ERROR]", ""));
        } else {
            apiLogger.debug(s.replace("[INFO]", ""));
        }
        appendLogEntry(stripAnsi(s), isError);
    }

    private void appendLogEntry(String text, boolean error) {
        if (text.length() > LOG_LINE_LIMIT) {
            text = text.substring(0, LOG_LINE_LIMIT) + "\u2026";
        }
        LogEntry entry = new LogEntry(LocalTime.now().format(LOG_TIME), text, error);
        synchronized (logBuffer) {
            logBuffer.addLast(entry);
            while (logBuffer.size() > LOG_BUFFER_LIMIT) {
                logBuffer.removeFirst();
            }
        }
        for (LogListener listener : logListeners) {
            try {
                listener.onLine(entry);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String stripAnsi(String s) {
        if (s.indexOf('\u001B') < 0) {
            return s;
        }
        return ANSI_ESCAPE.matcher(s).replaceAll("");
    }

    public List<LogEntry> getRecentLogs() {
        synchronized (logBuffer) {
            return List.copyOf(logBuffer);
        }
    }

    public void clearBufferedLogs() {
        synchronized (logBuffer) {
            logBuffer.clear();
        }
        for (LogListener listener : logListeners) {
            try {
                listener.onCleared();
            } catch (Throwable ignored) {
            }
        }
    }

    public List<LogFileInfo> listLogFiles() {
        Path active = activeLogFile;
        List<LogFileInfo> files = new ArrayList<>();
        try (var stream = Files.list(getLogDir())) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".log"))
                    .forEach(p -> {
                        Path absolute = p.toAbsolutePath().normalize();
                        try {
                            files.add(new LogFileInfo(p.getFileName().toString(),
                                    Files.size(absolute),
                                    Files.getLastModifiedTime(absolute).toMillis(),
                                    absolute.equals(active)));
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
        files.sort(Comparator.comparingLong(LogFileInfo::lastModified).reversed());
        return files;
    }

    public List<String> readLogTail(String name, int maxBytes, int maxLines) throws IOException {
        Path path = resolveLogFile(name);
        if (path == null) {
            throw new IOException("Log file not found: " + name);
        }
        long size = Files.size(path);
        long start = Math.max(0, size - Math.max(1, maxBytes));
        int length = (int) Math.min(size - start, Math.max(1, maxBytes));
        byte[] bytes = new byte[length];
        try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
            channel.position(start);
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining() && channel.read(buffer) > 0) {
            }
            length = buffer.position();
        }
        String text = new String(bytes, 0, length, StandardCharsets.UTF_8);
        if (start > 0) {
            int newline = text.indexOf('\n');
            text = newline >= 0 ? text.substring(newline + 1) : "";
        }
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            lines.add(stripAnsi(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line));
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        if (lines.size() > maxLines) {
            return new ArrayList<>(lines.subList(lines.size() - maxLines, lines.size()));
        }
        return lines;
    }

    public DeleteResult deleteLogFile(String name) {
        Path path = resolveLogFile(name);
        if (path == null) {
            return DeleteResult.NOT_FOUND;
        }
        if (path.equals(activeLogFile)) {
            return DeleteResult.ACTIVE;
        }
        try {
            Files.deleteIfExists(path);
            return DeleteResult.OK;
        } catch (IOException e) {
            return DeleteResult.IO_ERROR;
        }
    }

    private static Path resolveLogFile(String name) {
        if (name == null || name.isEmpty() || !name.endsWith(".log")
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.contains("..")) {
            return null;
        }
        Path dir = LOG_DIR.toAbsolutePath().normalize();
        Path path = dir.resolve(name).normalize();
        if (!dir.equals(path.getParent())) {
            return null;
        }
        return Files.isRegularFile(path) ? path : null;
    }

    @Override
    public void register() {
        instance = this;
        if (initialized) {
            return;
        }
        initialized = true;
        if (MusicHud.getCurrentEnvironment().getSide() == Environment.Side.CLIENT && !RuntimeFlags.isClientUiAvailable()) {
            return;
        }
        if (serverConfig.getStartupBinaryApiServerWhenLaunch()) {
            launchApiServerInternal();
        }
    }

    public synchronized void stopApiServer() {
        Process p = this.process;
        if (p == null) {
            return;
        }
        continueRestart = false;
        p.destroy();
        try {
            // Usually the process exits immediately; give it a short grace period, then force.
            if (!p.waitFor(500, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                p.waitFor(3, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
        }
        if (this.process == p) {
            this.process = null;
        }
        removeShutdownHook();
    }

    public void restartApiServer() {
        triedCount = 0;
        restartInternal();
    }

    private synchronized void restartInternal() {
        stopApiServer();
        if (processFuture != null) {
            processFuture.thenRun(this::launchApiServerInternal);
        } else {
            launchApiServerInternal();
        }
    }

    private void addShutdownHook() {
        if (hook == null) {
            hook = new Thread(stopApiServerHook);
            ICommonEventService.getInstance().registerCommonLifecycleStopping(stopApiServerHook);
            Runtime.getRuntime().addShutdownHook(hook);
        }
    }

    private void removeShutdownHook() {
        if (hook != null) {
            Runtime.getRuntime().removeShutdownHook(hook);
            hook = null;
        }
    }

    private void launchApiServerInternal() {
        MusicHud.EXECUTOR.execute(() -> {
            Thread.currentThread().setName("MHWorker-API-Launcher");
            boolean apiAvailable = ApiClient.checkAvailable();
            if (!apiAvailable) {
                startEmbeddedApiServer();
                Environment.Side side = MusicHud.getCurrentEnvironment().getSide();
                if (side == Environment.Side.CLIENT) {
                    addShutdownHook();
                } else if (side == Environment.Side.SERVER) {
                    addShutdownHook();
                }
            } else {
                apiLogger.info("API Server (version: {}) has been launched externally", ApiClient.getVersion());
                appendLogEntry("[MusicHud] API server already running externally (version: "
                        + ApiClient.getVersion() + ")", false);
            }
        });
    }

    private synchronized void startEmbeddedApiServer() {
        if (process != null) {
            return;
        }
        int maxTries = 5;
        if (triedCount >= maxTries) {
            apiLogger.error("Embedded API Server has been stopped due to maximum tries reached.");
            appendLogEntry("[MusicHud] Embedded API server stopped after " + maxTries + " attempts", true);
            if (MusicHud.getCurrentEnvironment().getSide() == Environment.Side.CLIENT) {
                IClientDistUtil.getInstance().showToast(IClientDistUtil.getInstance().getI18n(MusicHud.MOD_ID + ".error.launchApiServer"));
            }
            return;
        }
        String binaryExecutableApiServerPathString = serverConfig.getServerApiBinaryExecutablePath();
        Path binaryExecutableApiServerPath = Paths.get(binaryExecutableApiServerPathString);
        Path windowsExePath = Paths.get(binaryExecutableApiServerPathString + ".exe");
        boolean executable = Files.isExecutable(binaryExecutableApiServerPath) || Files.isExecutable(windowsExePath);
        boolean exists = Files.exists(binaryExecutableApiServerPath) || Files.exists(windowsExePath);
        if (!exists) {
            apiLogger.warn("API Server executable not found: {}", binaryExecutableApiServerPathString);
            appendLogEntry("[MusicHud] API server executable not found: " + binaryExecutableApiServerPathString, true);
            return;
        }
        if (exists) {
            if (executable) {
                if (triedCount == 0) {
                    // A fresh launch starts a new session; do not keep output from the previous run.
                    clearBufferedLogs();
                }
                triedCount++;
                try {
                    continueRestart = true;
                    setApiStatus(BinaryApiServerStatus.LAUNCHING);

                    Path executablePath;
                    if (Files.exists(windowsExePath) && Files.isExecutable(windowsExePath)) {
                        executablePath = windowsExePath;
                    } else {
                        executablePath = binaryExecutableApiServerPath;
                    }

                    appendLogEntry("[MusicHud] Starting API server: " + executablePath.getFileName(), false);
                    Process child = executeWithEnvs(executablePath);
                    process = child;

                    Path logFile = null;
                    PrintWriter logWriter = null;
                    try {
                        Files.createDirectories(LOG_DIR);
                        logFile = LOG_DIR.resolve("api-server-" + LocalDateTime.now().format(LOG_TIMESTAMP) + ".log");
                        logWriter = new PrintWriter(Files.newBufferedWriter(logFile,
                                StandardCharsets.UTF_8,
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                                StandardOpenOption.WRITE), true);
                        activeLogFile = logFile.toAbsolutePath().normalize();
                    } catch (IOException e) {
                        apiLogger.error("Failed to create log file", e);
                    }
                    final Path runLogFile = logFile == null ? null : logFile.toAbsolutePath().normalize();

                    final PrintWriter writer = logWriter;

                    CompletableFuture<Integer> future = new CompletableFuture<>();
                    processFuture = future;

                    final Process proc = child;
                    MusicHud.EXECUTOR.execute(() -> {
                        Thread.currentThread().setName("MHWorker-API-Console");
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (writer != null) writer.println(line);
                                if ((line.contains("Server started successfully") || line.contains("ncm_api_rs::server"))
                                        && binaryApiServerStatus == BinaryApiServerStatus.LAUNCHING) {
                                    boolean available = ApiClient.checkAvailable();
                                    setApiStatus(BinaryApiServerStatus.RUNNING);
                                    appendLogEntry("[MusicHud] API server is running (version: "
                                            + ApiClient.getVersion() + ")", false);
                                    if (available) {
                                        apiLogger.info("Api server started, version: {}", ApiClient.getVersion());
                                        try {
                                            Path execPath = Paths.get(serverConfig.getServerApiBinaryExecutablePath());
                                            Path parent = execPath.getParent();
                                            if (parent != null) {
                                                ApiBinaryUpdateService.getInstance().fixUnknownVersion(
                                                        parent, ApiClient.getVersion());
                                            }
                                        } catch (Exception ignored) {
                                        }
                                    } else {
                                        apiLogger.info("Api server started, but unavailable, restarting");
                                        restartInternal();
                                        return;
                                    }
                                }
                                log(line, false);
                            }
                        } catch (IOException e) {
                            apiLogger.error("Error reading stdout", e);
                        }
                    });

                    MusicHud.EXECUTOR.execute(() -> {
                        Thread.currentThread().setName("MHWorker-API-Console");
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(proc.getErrorStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (writer != null) writer.println(line);
                                log(line, true);
                            }
                        } catch (IOException e) {
                            apiLogger.error("Error reading stderr", e);
                        }
                    });

                    MusicHud.EXECUTOR.execute(() -> {
                        Thread.currentThread().setName("MHWorker-API-Daemon");
                        try {
                            int exitCode = proc.waitFor();
                            if (writer != null) writer.close();
                            if (runLogFile != null && runLogFile.equals(activeLogFile)) {
                                activeLogFile = null;
                            }
                            setApiStatus(BinaryApiServerStatus.STOPPED);
                            boolean current;
                            synchronized (ApiServerManager.this) {
                                current = process == proc;
                                if (current) {
                                    // Clear the active process so a restart can launch a new one.
                                    process = null;
                                }
                            }
                            if (continueRestart && current) {
                                apiLogger.warn("Api server unexpectedly stopped with code:{}, restarting...", exitCode);
                                appendLogEntry("[MusicHud] API server exited (" + exitCode + "), restarting", true);
                                future.complete(exitCode);
                                startEmbeddedApiServer();
                            } else {
                                apiLogger.info("Api server stopped with code:{}", exitCode);
                                appendLogEntry("[MusicHud] API server stopped (" + exitCode + ")", false);
                                future.complete(exitCode);
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            apiLogger.error("Process wait interrupted", e);
                            future.completeExceptionally(e);
                        }
                    });
                } catch (Exception e) {
                    activeLogFile = null;
                    setApiStatus(BinaryApiServerStatus.STOPPED);
                    MusicHud.LOGGER.error("Failed to call binary server at path: \"{}\"", binaryExecutableApiServerPathString, e);
                    appendLogEntry("[MusicHud] Failed to start API server: " + e.getMessage(), true);
                    if (processFuture != null) {
                        processFuture.completeExceptionally(e);
                    }
                }
            } else {
                apiLogger.warn("API Server is not executable: {}", binaryExecutableApiServerPathString);
                appendLogEntry("[MusicHud] API server is not executable: " + binaryExecutableApiServerPathString, true);
            }
        }
    }

    private static Process executeWithEnvs(Path executablePath) throws IOException {
        ProcessBuilder processBuilder = new ProcessBuilder(executablePath.toString());
        Map<String, String> env = processBuilder.environment();
        env.put("CORS_ALLOW_ORIGIN", serverConfig.getCorsAllowOrigin());
        env.put("ENABLE_PROXY", String.valueOf(serverConfig.getEnableProxy()));
        env.put("PROXY_URL", serverConfig.getProxyUrl());
        env.put("ENABLE_RANDOM_CN_IP", String.valueOf(serverConfig.getUseRandomCnIp()));
        env.put("ENABLE_GENERAL_UNBLOCK", String.valueOf(serverConfig.getEnableGeneralUnblock()));
        env.put("ENABLE_FLAC", String.valueOf(serverConfig.getEnableFlac()));
        env.put("SELECT_MAX_BR", String.valueOf(serverConfig.getSelectMaxBr()));
        env.put("FOLLOW_SOURCE_ORDER", String.valueOf(serverConfig.getFollowSourceOrder()));
        env.put("PORT", String.valueOf(serverConfig.getPort()));
        return processBuilder.start();
    }

    public Path getLogDir() {
        return LOG_DIR;
    }

    public long[] getLogStats() {
        List<LogFileInfo> files = listLogFiles();
        long size = 0;
        for (LogFileInfo file : files) {
            size += file.size();
        }
        return new long[]{files.size(), size};
    }

    public record LogEntry(String time, String text, boolean error) {
    }

    public record LogFileInfo(String name, long size, long lastModified, boolean active) {
    }

    public enum DeleteResult {
        OK, NOT_FOUND, ACTIVE, IO_ERROR
    }

    public interface LogListener {
        void onLine(LogEntry entry);

        default void onCleared() {
        }
    }

    private void setApiStatus(BinaryApiServerStatus status) {
        binaryApiServerStatus = status;
        apiStatusListeners.forEach(l -> l.accept(status));
    }

    public enum BinaryApiServerStatus {
        STOPPED, LAUNCHING, RUNNING;

        public String i18nKey() {
            return MusicHud.MOD_ID + ".text.binaryApiServerStatus." + name();
        }
    }
}
