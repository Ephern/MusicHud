package indi.etern.musichud.client.services.music;

import indi.etern.musichud.beans.music.ArtistWorkPage;
import indi.etern.musichud.beans.music.MusicDetail;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static indi.etern.musichud.beans.music.ArtistWorkOrder.*;
import static org.junit.jupiter.api.Assertions.*;

class ArtistTrackCacheTest {
    private final ArtistTrackCache cache = new ArtistTrackCache();
    private final Supplier<CompletableFuture<ArtistWorkPage<MusicDetail>>> fetch =
            () -> CompletableFuture.completedFuture(ArtistWorkPage.empty());

    @Test
    void cachesBothOrdersAndRefreshesOnlyTheSelectedList() {
        var time = cache.load(1, 2, TIME, 0, fetch);
        var hot = cache.load(1, 2, HOT, 0, fetch);
        var next = cache.load(1, 2, HOT, 50, fetch);
        assertNotSame(time, hot);
        assertNotSame(hot, next);
        assertSame(time, cache.load(1, 2, TIME, 0, fetch));
        assertSame(hot, cache.load(1, 2, HOT, 0, fetch));
        assertSame(next, cache.load(1, 2, HOT, 50, fetch));
        assertNotSame(hot, cache.load(2, 2, HOT, 0, fetch));
        assertNotSame(hot, cache.load(1, 3, HOT, 0, fetch));
        cache.invalidate(1, 2, HOT);
        assertNotSame(hot, cache.load(1, 2, HOT, 0, fetch));
        assertNotSame(next, cache.load(1, 2, HOT, 50, fetch));
        assertSame(time, cache.load(1, 2, TIME, 0, fetch));
        cache.clear();
        assertNotSame(time, cache.load(1, 2, TIME, 0, fetch));
    }

    @Test
    void coalescesRequestsAndDropsOnlyTheFailedGeneration() {
        var old = cache.load(1, 2, HOT, 0, CompletableFuture::new);
        assertSame(old, cache.load(1, 2, HOT, 0, fetch));
        cache.invalidate(1, 2, HOT);
        var retry = cache.load(1, 2, HOT, 0, CompletableFuture::new);
        old.completeExceptionally(new IllegalStateException());
        assertSame(retry, cache.load(1, 2, HOT, 0, fetch));
        retry.completeExceptionally(new IllegalStateException());
        assertNotSame(retry, cache.load(1, 2, HOT, 0, fetch));
    }
}
