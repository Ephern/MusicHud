package io.github.selemba1000.macos;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import io.github.selemba1000.*;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/** Publishes the player's state. Audio playback belongs to the caller. */
public final class MacJMTC extends JMTC {
    public interface Commands extends Callback {
        void invoke(String command, double value);
    }

    interface Bridge extends Library {
        void jmtcControls(Commands callback, int buttons, int seekable, int shuffle, int loop);
        void jmtcTrack(String title, String artist, String album, String albumArtist,
                       String artwork, int track, int count, String genre);
        void jmtcTime(String state, double elapsed, double duration, double rate);
        void jmtcClear();
    }

    private final Bridge bridge;
    // Keep a strong reference for the lifetime of the native registration.
    final Commands handler = this::handle;
    private volatile JMTCCallbacks callbacks = new JMTCCallbacks();
    private volatile JMTCPlayingState state = JMTCPlayingState.STOPPED;
    private boolean enabled;
    private boolean published;
    private boolean trackChanged;
    private JMTCEnabledButtons buttons = new JMTCEnabledButtons(false, false, false, false, false);
    private JMTCParameters parameters = new JMTCParameters(JMTCParameters.LoopStatus.None, 1., 1., false);
    private JMTCMusicProperties music;
    private volatile JMTCTimelineProperties timeline;
    private long position;
    private long anchor;
    private double rate = 1;

    public MacJMTC() {
        this(loadBridge());
    }

    MacJMTC(Bridge bridge) {
        this.bridge = bridge;
    }

    private static Bridge loadBridge() {
        try {
            var file = Native.extractFromResourcePath("/darwin/libjmtc.dylib", MacJMTC.class.getClassLoader());
            return Native.load(file.getAbsolutePath(), Bridge.class,
                    Map.of(Library.OPTION_STRING_ENCODING, "UTF-8"));
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot extract /darwin/libjmtc.dylib", ex);
        }
    }

    private static String artworkPath(URI art) {
        if (art == null || !"file".equalsIgnoreCase(art.getScheme())) return null;
        try {
            return Path.of(art).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void handle(String command, double value) {
        JMTCCallbacks cb = callbacks;
        switch (command) {
            case "play" -> cb.onPlay.callback();
            case "pause" -> cb.onPause.callback();
            case "stop" -> cb.onStop.callback();
            case "next" -> cb.onNext.callback();
            case "previous" -> cb.onPrevious.callback();
            case "shuffle" -> cb.onShuffle.callback(value != 0);
            case "rate" -> cb.onRate.callback(value);
            case "loop" -> cb.onLoop.callback(value == 1 ? JMTCParameters.LoopStatus.Track :
                    value == 2 ? JMTCParameters.LoopStatus.Playlist : JMTCParameters.LoopStatus.None);
            case "seek" -> {
                var t = timeline;
                if (t != null) cb.onSeek.callback(Math.clamp(t.start + Math.round(value * 1000), t.seekStart, t.seekEnd));
            }
        }
    }

    private void controls() {
        int mask = (buttons.isPlayEnabled ? 1 : 0) | (buttons.isPauseEnabled ? 2 : 0)
                | (buttons.isStopEnabled ? 4 : 0) | (buttons.isNextEnabled ? 8 : 0)
                | (buttons.isPreviousEnabled ? 16 : 0);
        int loop = parameters.loopStatus == JMTCParameters.LoopStatus.Track ? 1 :
                parameters.loopStatus == JMTCParameters.LoopStatus.Playlist ? 2 : 0;
        bridge.jmtcControls(handler, mask, timeline != null && timeline.seekEnd > timeline.seekStart ? 1 : 0,
                Boolean.TRUE.equals(parameters.shuffle) ? 1 : 0, loop);
    }

    private long current() {
        return position + (state == JMTCPlayingState.PLAYING
                ? Math.round((System.nanoTime() - anchor) * rate / 1_000_000.) : 0);
    }

    private void publishTime() {
        if (!published) return;
        long start = timeline == null ? 0 : timeline.start;
        long duration = timeline == null ? 0 : Math.max(0, timeline.end - start);
        long elapsed = Math.max(0, current() - start);
        bridge.jmtcTime(state.name(), (duration > 0 ? Math.min(duration, elapsed) : elapsed) / 1000.,
                duration / 1000., rate);
    }

    @Override public synchronized void setPlayingState(JMTCPlayingState value) {
        position = current();
        anchor = System.nanoTime();
        state = Objects.requireNonNull(value);
        if (value == JMTCPlayingState.CLOSED) resetDisplay();
        else publishTime();
    }

    @Override public JMTCPlayingState getPlayingState() { return state; }
    @Override public synchronized boolean getEnabled() { return enabled; }
    @Override public synchronized void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (!enabled) resetDisplay();
        else if (music != null) updateDisplay();
    }

    @Override public synchronized JMTCEnabledButtons getEnabledButtons() { return buttons; }
    @Override public synchronized void setEnabledButtons(JMTCEnabledButtons value) {
        buttons = Objects.requireNonNull(value);
        if (published) controls();
    }
    @Override public void setCallbacks(JMTCCallbacks value) { callbacks = Objects.requireNonNull(value); }
    @Override public synchronized JMTCParameters getParameters() { return parameters; }
    @Override public synchronized void setParameters(JMTCParameters value) {
        position = current();
        anchor = System.nanoTime();
        parameters = Objects.requireNonNull(value);
        rate = value.rate == null ? 1 : value.rate;
        if (published) controls();
        publishTime();
    }
    @Override public synchronized void setTimelineProperties(JMTCTimelineProperties value) {
        timeline = value;
        if (published) controls();
        publishTime();
    }
    @Override public synchronized void setPosition(Long value) {
        position = value;
        anchor = System.nanoTime();
        publishTime();
    }
    @Override public synchronized void updateDisplay() {
        if (!enabled || music == null || state == JMTCPlayingState.CLOSED) {
            resetDisplay();
            return;
        }
        // Music HUD also calls updateDisplay on every playback tick. jmtcTrack reloads the image.
        if (published && !trackChanged) return;
        if (!published) controls();
        bridge.jmtcTrack(music.title, music.artist, music.albumTitle, music.albumArtist,
                artworkPath(music.art), music.track, music.albumTracks,
                music.genres == null || music.genres.length == 0 ? null : music.genres[0]);
        published = true;
        trackChanged = false;
        publishTime();
    }
    @Override public synchronized void resetDisplay() {
        if (published) bridge.jmtcClear();
        published = false;
    }
    @Override public JMTCMediaType getMediaType() { return JMTCMediaType.Music; }
    @Override public void setMediaType(JMTCMediaType type) { Objects.requireNonNull(type); }
    @Override public synchronized JMTCMediaProperties getMediaProperties() { return music; }
    @Override public synchronized void setMediaProperties(JMTCMediaProperties value) {
        music = (JMTCMusicProperties) value;
        trackChanged = true;
    }
}
