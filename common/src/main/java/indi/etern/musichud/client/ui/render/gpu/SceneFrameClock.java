package indi.etern.musichud.client.ui.render.gpu;

import java.util.concurrent.atomic.AtomicLong;

/** UI frame counter that gates VulkanMod texture exports by frame age. */
public final class SceneFrameClock {
    private static final AtomicLong CLOCK = new AtomicLong();

    private SceneFrameClock() {
    }

    public static void tick() {
        CLOCK.incrementAndGet();
    }

    public static long current() {
        return CLOCK.get();
    }
}
