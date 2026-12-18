package indi.etern.musichud.client.audio;

import icyllis.modernui.mc.MuiModApi;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Artist;
import indi.etern.musichud.beans.music.LyricInfo;
import indi.etern.musichud.beans.music.MusicDetail;
import indi.etern.musichud.beans.music.QueueItem;
import indi.etern.musichud.beans.music.Traceable;
import indi.etern.musichud.client.services.music.MusicService;
import indi.etern.musichud.client.dto.LyricLine;
import indi.etern.musichud.client.ui.components.volume.VolumeUiController;
import indi.etern.musichud.client.ui.hud.presentation.HudPresenter;
import indi.etern.musichud.client.ui.screen.MainFragment;
import indi.etern.musichud.client.utils.PlayerInfoUtil;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.client.utils.lyrics.FullLineLyricParser;
import indi.etern.musichud.client.utils.lyrics.WordByWordLyricParser;
import indi.etern.musichud.interfaces.ClientConfig;
import indi.etern.musichud.utils.TempService;
import io.github.selemba1000.*;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class NowPlayingInfo {
    private static volatile NowPlayingInfo instance = null;
    private final Logger logger = MusicHud.getLogger(NowPlayingInfo.class);
    @Getter
    private final Set<Consumer<LyricLine>> lyricLineUpdateListener = new CopyOnWriteArraySet<>();
    @Getter
    private final Set<BiConsumer<MusicDetail, MusicDetail>> musicSwitchListener = new CopyOnWriteArraySet<>();
    private final AtomicReference<ArrayDeque<LyricLine>> atomicLyricLines = new AtomicReference<>();
    private final ClientConfig clientConfig = ClientConfig.getInstance();
    private final ExecutorService jmtcExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MH-JMTC");
        t.setDaemon(true);
        return t;
    });
    private final AtomicLong lyricUpdaterGeneration = new AtomicLong(0);
    private volatile JMTC jmtc;
    @Setter
    @Getter
    private Duration updateInAdvanceDuration = Duration.of(500, ChronoUnit.MILLIS);
    private volatile Traceable<MusicDetail> currentlyPlaying = Traceable.of(MusicDetail.NONE);
    private volatile Traceable<MusicDetail> nextToPlayIdleMusic = Traceable.of(MusicDetail.NONE);
    @Getter
    private volatile Duration musicDuration = null;
    @Getter
    private volatile ZonedDateTime musicStartTime = null;
    @Getter
    private volatile ArrayDeque<LyricLine> lyricLines;
    @Getter
    private volatile LyricLine currentLyricLine;
    private volatile Thread lyricUpdaterVThread;
    private TempService.Session tempSession;
    private Path lastTempFile;

    private final Runnable lyricUpdater = () -> {
        Thread thread = Thread.currentThread();
        lyricUpdaterVThread = thread;
        thread.setName("MHWorker-Lyrics-Updater");
        long generation = lyricUpdaterGeneration.get();
        while (generation == lyricUpdaterGeneration.get()) {
            ArrayDeque<LyricLine> allLines = this.lyricLines;
            if (this.musicStartTime == null || allLines == null || !hasTimedLyricLines(allLines)) {
                break;
            }
            ArrayDeque<LyricLine> lyricLines1 = this.atomicLyricLines.get();
            if (lyricLines1 == null || lyricLines1.isEmpty()) break;
            LyricLine line = lyricLines1.peek();
            if (line != null) {
                if (line.getType() == LyricLine.Type.UNSYNCED) {
                    // Static lyrics have no timeline: keep them out of the highlight/HUD pipeline.
                    lyricLines1.poll();
                } else if (line.getStartTime() != null) {
                    if (ZonedDateTime.now().isAfter(this.musicStartTime.plus(getCallTime(line)))) {
                        lyricLines1.poll();
                        currentLyricLine = line;
                        LyricLine next = lyricLines1.peek();
                        if (next == null) {
                            callLyricsUpdateListeners(line);
                            logger.debug("lyricsUpdater stopped due to no more lyrics");
                            break;
                        } else if (ZonedDateTime.now().isBefore(this.musicStartTime.plus(getCallTime(next)))) {
                            callLyricsUpdateListeners(line);
                            if (sleepUntil(this.musicStartTime, getCallTime(next))) {
                                logger.debug("lyricsUpdater interruption");
                            }
                        }
                    } else if (sleepUntil(this.musicStartTime, getCallTime(line))) {
                        logger.debug("lyricsUpdater interruption");
                    }
                } else {
                    lyricLines1.poll();
                }
            }
        }
        if (lyricUpdaterVThread == thread) {
            lyricUpdaterVThread = null;
        }
    };

    private NowPlayingInfo() {
        jmtcExecutor.execute(this::initJmtc);
    }

    public static NowPlayingInfo getInstance() {
        if (instance == null) {
            synchronized (NowPlayingInfo.class) {
                if (instance == null) {
                    instance = new NowPlayingInfo();
                }
            }
        }
        return instance;
    }

    private void initJmtc() {
        try {
            jmtc = JMTC.getInstance(new JMTCSettings("Minecraft-MusicHUD", "Minecraft-MusicHUD"));
        } catch (RuntimeException | LinkageError e) {
            logger.warn("System media controls unavailable", e);
            return;
        }
        if (jmtc == null) return;
        JMTCCallbacks jmtcCallbacks = new JMTCCallbacks();
        jmtcCallbacks.onPlay = () -> {
            MusicHud.EXECUTOR.execute(() -> {
                clientConfig.setMuted(false);
                clientConfig.save();
                MainFragment.refreshCoverScale();
                VolumeUiController.getInstance().refresh();
            });
            postJmtc(() -> {
                jmtc.setPlayingState(JMTCPlayingState.PLAYING);
                jmtc.updateDisplay();
            });
        };
        jmtcCallbacks.onPause = () -> {
            MusicHud.EXECUTOR.execute(() -> {
                clientConfig.setMuted(true);
                clientConfig.save();
                MainFragment.refreshCoverScale();
                VolumeUiController.getInstance().refresh();
            });
            postJmtc(() -> {
                jmtc.setPlayingState(JMTCPlayingState.PAUSED);
                jmtc.updateDisplay();
            });
        };
        jmtcCallbacks.onNext = () -> MusicHud.EXECUTOR.execute(() -> MusicService.getInstance().voteForSkipCurrent());
        jmtcCallbacks.onVolume = (volume) -> {
            clientConfig.forceSetSoundVolume(Math.clamp(volume.intValue() * 100L, 0, 100));
            clientConfig.save();
            VolumeUiController.getInstance().refresh();
        };

        jmtc.setEnabled(true);
        jmtc.setEnabledButtons(new JMTCEnabledButtons(true, true, false, true, false));
        jmtc.setCallbacks(jmtcCallbacks);
        jmtc.setPlayingState(JMTCPlayingState.STOPPED);
        jmtc.setMediaType(JMTCMediaType.Music);
        jmtc.setParameters(new JMTCParameters(JMTCParameters.LoopStatus.Track, clientConfig.getMuted() ? 0 : clientConfig.getSoundVolume() / 100.0, 1.0, false));
        jmtc.updateDisplay();
    }

    private void postJmtc(Runnable task) {
        // Queue behind initJmtc so the first track survives native library loading.
        jmtcExecutor.execute(() -> {
            if (jmtc != null) {
                try {
                    task.run();
                } catch (Exception e) {
                    logger.warn("JMTC task failed", e);
                }
            }
        });
    }

    /**
     * Called by the play worker thread (throttled ~1s) to push position/state.
     */
    public void onPlaybackTick() {
        MusicDetail current = getCurrentlyPlayingMusicDetail();
        if (current == null || current.equals(MusicDetail.NONE)) {
            return;
        }
        Duration played = getPlayedDuration();
        Duration duration = musicDuration;
        boolean muted = clientConfig.getMuted();
        long position = played.toMillis();
        postJmtc(() -> {
            jmtc.setPosition(position);
            JMTCPlayingState state = played.equals(duration)
                    ? JMTCPlayingState.STOPPED
                    : muted ? JMTCPlayingState.PAUSED : JMTCPlayingState.PLAYING;
            jmtc.setPlayingState(state);
            jmtc.updateDisplay();
        });
    }

    private void postMediaInfo(MusicDetail musicDetail) {
        String artists = musicDetail.getArtists().stream()
                .map(Artist::getName)
                .reduce((a, b) -> a + " / " + b)
                .orElse("");
        String album = musicDetail.getAlbum().getName();
        ArrayList<MusicDetail> albumTracks = new ArrayList<>(musicDetail.getAlbum().getMusicDetails());
        long durationMillis = musicDetail.getDurationMillis();
        int tracks = albumTracks.size();
        int track = albumTracks.indexOf(musicDetail);
        postJmtc(() -> {
            jmtc.setTimelineProperties(new JMTCTimelineProperties(0L, durationMillis, 0L, durationMillis));
            jmtc.setMediaProperties(new JMTCMusicProperties(musicDetail.getName(), artists, album, artists, new String[]{""}, tracks, track, null));
            jmtc.setPlayingState(JMTCPlayingState.PLAYING);
            jmtc.updateDisplay();
        });
        loadAlbumArtAsync(musicDetail, artUri -> postJmtc(() ->
                jmtc.setMediaProperties(new JMTCMusicProperties(musicDetail.getName(), artists, album, artists, new String[]{""}, tracks, track, artUri))));
    }

    private void loadAlbumArtAsync(MusicDetail musicDetail, Consumer<URI> onReady) {
        String picUrl = musicDetail.getAlbum().getPicUrl();
        MusicHud.EXECUTOR.submit(() -> {
            URI artUri = null;
            if (lastTempFile != null) {
                try {
                    Files.deleteIfExists(lastTempFile);
                } catch (Exception e) {
                    logger.warn("Failed to delete last JMTC album image", e);
                }
                lastTempFile = null;
            }
            Path albumImagesTempDirectory = albumImagesTempDirectory();
            if (picUrl.startsWith("http") && albumImagesTempDirectory != null) {
                try {
                    String suffix = "png";
                    String[] splits = picUrl.split("\\.");
                    if (splits.length > 1) {
                        suffix = splits[splits.length - 1];
                    }
                    lastTempFile = Files.createTempFile(albumImagesTempDirectory, "", "." + suffix);
                    URI target = lastTempFile.toUri();
                    artUri = ImageUtils.downloadAsync(picUrl, (url, inputStream) -> {
                        try {
                            Files.copy(inputStream, lastTempFile, StandardCopyOption.REPLACE_EXISTING);
                            return target;
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    }).join();
                } catch (Exception e) {
                    logger.warn("Failed to download album art for SMTC", e);
                }
            } else {
                try {
                    if (albumImagesTempDirectory == null) {
                        throw new IOException("Temporary storage unavailable");
                    }
                    Path iconPath = albumImagesTempDirectory.resolve("MusicHUD_Icon.png");
                    if (!Files.exists(iconPath)) {
                        Files.createFile(iconPath);
                        try (InputStream iconStream = MusicHud.getResourceAsStream("/assets/music_hud/icon.png")) {
                            if (iconStream != null) {
                                Files.copy(iconStream, iconPath, StandardCopyOption.REPLACE_EXISTING);
                            }
                        }
                    }
                    artUri = iconPath.toUri();
                } catch (Exception e) {
                    logger.warn("Failed to set default SMTC icon", e);
                }
            }
            if (artUri != null) {
                onReady.accept(artUri);
            }
        });
    }

    private Path albumImagesTempDirectory() {
        TempService.Session session = tempSession;
        if (session == null || session.isClosed()) {
            session = TempService.shared();
            tempSession = session;
        }
        if (session == null) return null;
        try {
            return session.albumDirectory();
        } catch (Exception e) {
            logger.warn("Failed to create album temp directory", e);
            return null;
        }
    }

    private Duration getCallTime(LyricLine line) {
        return line.getStartTime().minus(updateInAdvanceDuration);
    }

    public float getProgressRate() {
        if (musicDuration == null || musicStartTime == null || musicDuration.equals(Duration.ZERO)) {
            return 0.0f;
        }
        return (float) Duration.between(musicStartTime, ZonedDateTime.now()).toMillis() / musicDuration.toMillis();
    }

    public void switchMusicInfo(Traceable<MusicDetail> musicTrace, Traceable<MusicDetail> idleNextToPlayTrace) {
        MusicDetail previous = getCurrentlyPlayingMusicDetail();
        currentlyPlaying = Objects.requireNonNullElse(musicTrace, Traceable.of(MusicDetail.NONE));
        MusicDetail musicDetail = musicTrace.value();
        nextToPlayIdleMusic = idleNextToPlayTrace == null ? Traceable.of(MusicDetail.NONE) : idleNextToPlayTrace;
        currentLyricLine = null;
        if (!musicDetail.equals(MusicDetail.NONE)) {
            musicDuration = Duration.ofMillis(musicDetail.getDurationMillis());
            postMediaInfo(musicDetail);
        } else {
            musicDuration = null;
            postJmtc(() -> {
                jmtc.setPlayingState(JMTCPlayingState.CLOSED);
                jmtc.updateDisplay();
            });
        }
        musicStartTime = null;
        LyricInfo lyricInfo = musicDetail.getLyricInfo();
        ArrayDeque<LyricLine> lyricLines;
        if (!lyricInfo.equals(LyricInfo.NONE)) {
            try {
                if (lyricInfo.withWordByWordLyric()) {
                    lyricLines = WordByWordLyricParser.parse(musicDetail);
                } else {
                    lyricLines = FullLineLyricParser.parse(musicDetail);
                }
                this.lyricLines = lyricLines;
                this.atomicLyricLines.set(new ArrayDeque<>(lyricLines));
            } catch (Exception e) {
                logger.warn("Failed to load lyrics of music: {} (id:{}), exception: {}: {}", musicDetail.getName(), musicDetail.getId(), e.getClass().getName(), e.getMessage());
            }
        } else {
            this.lyricLines = null;
            this.atomicLyricLines.set(null);
        }
        try {
            MuiModApi.postToUiThread(() -> MainFragment.switchMusic(musicTrace, idleNextToPlayTrace, this.lyricLines));
        } catch (IllegalStateException ignored) {
        }
        MusicHud.EXECUTOR.submit(() -> {
            // Delay the HUD switch so it lands with the audio transition.
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {
            }
            HudPresenter.getInstance().switchMusic(musicDetail);
        });
        List.copyOf(musicSwitchListener).forEach(consumer -> consumer.accept(previous, musicDetail));
        // Reset HUD lyrics synchronously, before startAt() (triggered by play()) can dispatch the
        // first line. The delayed 500ms HUD update only refreshes title/artists/cover now.
        HudPresenter.getInstance().invalidateLyrics();
        callLyricsUpdateListeners(null);
    }

    /**
     * Replaces only the idle "next to play" (e.g. after a reroll) without touching playback/lyrics.
     */
    public void updateNextToPlayIdle(Traceable<MusicDetail> idleNextToPlayTrace) {
        nextToPlayIdleMusic = idleNextToPlayTrace == null ? Traceable.of(MusicDetail.NONE) : idleNextToPlayTrace;
        try {
            MuiModApi.postToUiThread(() -> MainFragment.updateNextToPlay(nextToPlayIdleMusic));
        } catch (IllegalStateException ignored) {
        }
    }

    public void startAt(ZonedDateTime zonedDateTime) {
        musicStartTime = Objects.requireNonNullElseGet(zonedDateTime, ZonedDateTime::now);
        if (lyricLines != null && !lyricLines.isEmpty() && hasTimedLyricLines(lyricLines)) {
            lyricUpdaterGeneration.incrementAndGet();
            Thread old = lyricUpdaterVThread;
            if (old != null) {
                old.interrupt();
            }
            // Bump the generation, then always submit a fresh updater; the previous one exits on
            // its own, so lyrics are never consumed concurrently.
            MusicHud.EXECUTOR.execute(lyricUpdater);
        }
    }

    private static boolean hasTimedLyricLines(Collection<LyricLine> lines) {
        for (LyricLine line : lines) {
            if (line.getType() == LyricLine.Type.NORMAL || line.getType() == LyricLine.Type.RHYTHM) {
                return true;
            }
        }
        return false;
    }

    /** True while the current track has HUD-displayable timed lyrics. */
    public boolean hasTimedLyrics() {
        return LyricLine.hasTimedBodyLines(this.lyricLines);
    }

    private void callLyricsUpdateListeners(LyricLine line) {
        Set.copyOf(lyricLineUpdateListener).forEach(c -> {
            try {
                c.accept(line);
            } catch (Exception e) {
                logger.warn(e);
            }
        });
    }

    private boolean sleepUntil(ZonedDateTime musicStartTime, Duration startTime) {
        Duration between = Duration.between(ZonedDateTime.now(), musicStartTime.plus(startTime));
        if (between.isPositive()) {
            try {
                Thread.sleep(between);
            } catch (InterruptedException ignored) {
                return true;
            }
        }
        return false;
    }

    public Duration getPlayedDuration() {
        if (musicStartTime == null) {
            return Duration.ZERO;
        }
        Duration startedPlayingDuration = Duration.between(musicStartTime, ZonedDateTime.now());
        if (musicDuration != null && startedPlayingDuration.compareTo(musicDuration) > 0) {
            return musicDuration;
        } else {
            return startedPlayingDuration;
        }
    }

    public PlayerInfo getPusherPlayerInfo() {
        MusicDetail currentlyPlayingMusicDetail = getCurrentlyPlayingMusicDetail();
        if (currentlyPlayingMusicDetail != null) {
            return PlayerInfoUtil.getPlayerInfoByUUID(currentlyPlayingMusicDetail.getPusherInfo().playerUUID());//Mainly just a Map.get call, no need to cache
        } else {
            return null;
        }
    }

    /**
     * Traceable view of the currently playing track; never null (NONE when idle).
     */
    public Traceable<MusicDetail> getCurrentlyPlayingMusic() {
        return Objects.requireNonNullElse(currentlyPlaying, Traceable.of(MusicDetail.NONE));
    }

    /**
     * Derived accessor for consumers that only need the track itself.
     */
    public MusicDetail getCurrentlyPlayingMusicDetail() {
        Traceable<MusicDetail> traceable = currentlyPlaying;
        return traceable == null ? null : traceable.value();
    }

    /**
     * Traceable view of the next idle track (queue peek preferred); never null.
     */
    public Traceable<MusicDetail> getNextToPlayMusic() {
        // Single synchronized peek: the client queue is a plain ArrayDeque mutated on
        // network threads, so an isEmpty+peek pair here would race its clear()
        QueueItem peek = MusicService.getInstance().peekQueueItem();
        if (peek != null) {
            return peek.musicDetail();
        }
        return Objects.requireNonNullElse(nextToPlayIdleMusic, Traceable.of(MusicDetail.NONE));
    }

    public void stop(boolean resetPresentation) {
        lyricUpdaterGeneration.incrementAndGet();
        if (lyricUpdaterVThread != null) {
            lyricUpdaterVThread.interrupt();
        }
        lyricUpdaterVThread = null;
        currentlyPlaying = Traceable.of(MusicDetail.NONE);
        nextToPlayIdleMusic = Traceable.of(MusicDetail.NONE);
        musicDuration = null;
        musicStartTime = null;
        lyricLines = null;
        atomicLyricLines.set(null);
        currentLyricLine = null;
        postJmtc(() -> {
            jmtc.setPlayingState(JMTCPlayingState.CLOSED);
            jmtc.updateDisplay();
        });
        if (resetPresentation) {
            HudPresenter presenter = HudPresenter.getActiveInstance();
            if (presenter != null) {
                presenter.switchMusic(MusicDetail.NONE);
            }
        }
    }
}
