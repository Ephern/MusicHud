package indi.etern.musichud.client.services.music;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import indi.etern.musichud.beans.music.ArtistWorkOrder;
import indi.etern.musichud.beans.music.ArtistWorkPage;
import indi.etern.musichud.beans.music.MusicDetail;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Client session cache. Sharing the future also coalesces requests while a page is in flight. */
final class ArtistTrackCache {
    private record Key(long userId, long artistId, ArtistWorkOrder order, int offset) {}

    private final Cache<Key, CompletableFuture<ArtistWorkPage<MusicDetail>>> pages = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(5))
            .maximumSize(100)
            .build();

    CompletableFuture<ArtistWorkPage<MusicDetail>> load(long userId, long artistId, ArtistWorkOrder order, int offset,
                                                       Supplier<CompletableFuture<ArtistWorkPage<MusicDetail>>> fetch) {
        Key key = new Key(userId, artistId, order, offset);
        var page = pages.asMap().computeIfAbsent(key, ignored -> fetch.get());
        page.whenComplete((value, error) -> {
            // A late failure must not evict a newer request made after a refresh.
            if (error != null || value == null) pages.asMap().remove(key, page);
        });
        return page;
    }

    void invalidate(long userId, long artistId, ArtistWorkOrder order) {
        pages.asMap().keySet().removeIf(key ->
                key.userId == userId && key.artistId == artistId && key.order == order);
    }

    void clear() {
        pages.invalidateAll();
    }
}
