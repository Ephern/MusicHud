package io.github.selemba1000.macos;

import com.sun.jna.CallbackReference;
import com.sun.jna.Function;
import io.github.selemba1000.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MacJMTCTest {
    @Test void publishesLocalArtworkOnlyWhenTrackChanges() {
        var bridge = new MacJMTC.Bridge() {
            final List<String> paths = new ArrayList<>();
            boolean cleared;
            public void jmtcControls(MacJMTC.Commands callback, int buttons, int seekable, int shuffle, int loop) {}
            public void jmtcTrack(String title, String artist, String album, String albumArtist,
                                  String artwork, int track, int count, String genre) {
                paths.add(artwork);
            }
            public void jmtcTime(String state, double elapsed, double duration, double rate) {}
            public void jmtcClear() { cleared = true; }
        };
        var player = new MacJMTC(bridge);
        var cover = Path.of("封面 #1.png").toAbsolutePath();
        player.setEnabled(true);
        player.setPlayingState(JMTCPlayingState.PLAYING);
        player.setMediaProperties(new JMTCMusicProperties("Song", "", "", "", null, 1, 1, cover.toUri()));
        player.updateDisplay();
        player.setPosition(1000L);
        player.updateDisplay();
        assertEquals(List.of(cover.toString()), bridge.paths);
        player.setMediaProperties(new JMTCMusicProperties("Next", "", "", "", null, 1, 1,
                URI.create("https://example.org/art.png")));
        player.updateDisplay();
        assertNull(bridge.paths.get(1));
        player.setPlayingState(JMTCPlayingState.CLOSED);
        assertTrue(bridge.cleared);
    }

    @EnabledOnOs(OS.MAC)
    @Test void nativeCallbacksAndTimeline() {
        MacJMTC player = assertInstanceOf(MacJMTC.class,
                JMTC.getInstance(new JMTCSettings("JMTC", "jmtc")));
        var events = new ArrayList<String>();
        var cb = new JMTCCallbacks();
        cb.onPlay = () -> events.add("play");
        cb.onPause = () -> events.add("pause");
        cb.onNext = () -> events.add("next");
        cb.onPrevious = () -> events.add("previous");
        cb.onStop = () -> events.add("stop");
        cb.onSeek = ms -> events.add("seek:" + ms);
        cb.onRate = rate -> events.add("rate:" + rate);
        cb.onShuffle = enabled -> events.add("shuffle:" + enabled);
        cb.onLoop = loop -> events.add("loop:" + loop);
        player.setCallbacks(cb);
        player.setTimelineProperties(new JMTCTimelineProperties(1000L, 61000L, 2000L, 60000L));
        // Exercise the JNA trampoline with the same ABI as the MediaPlayer command handlers.
        Function f = Function.getFunction(CallbackReference.getFunctionPointer(player.handler));
        try {
            for (String name : List.of("play", "pause", "next", "previous", "stop"))
                f.invokeVoid(new Object[]{name, 0.0});
            for (double seconds : new double[]{0, 12.345, 60})
                f.invokeVoid(new Object[]{"seek", seconds});
            f.invokeVoid(new Object[]{"rate", 1.5});
            f.invokeVoid(new Object[]{"shuffle", 1.0});
            f.invokeVoid(new Object[]{"loop", 2.0});
            assertEquals(List.of("play", "pause", "next", "previous", "stop",
                    "seek:2000", "seek:13345", "seek:60000", "rate:1.5",
                    "shuffle:true", "loop:Playlist"), events);
        } finally {
            player.setCallbacks(new JMTCCallbacks());
            player.setTimelineProperties(null);
        }
    }
}
