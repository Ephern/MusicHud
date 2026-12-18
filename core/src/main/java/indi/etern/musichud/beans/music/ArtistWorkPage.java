package indi.etern.musichud.beans.music;

import indi.etern.musichud.network.ByteBufCodec;
import indi.etern.musichud.network.Codecs;

import java.util.List;

/** The cursor counts raw upstream entries, including duplicates and unavailable tracks. */
public record ArtistWorkPage<T>(List<T> items, int nextOffset, boolean more) {
    public static <T> ArtistWorkPage<T> empty() {
        return new ArtistWorkPage<>(List.of(), 0, false);
    }

    public static <T> ByteBufCodec<ArtistWorkPage<T>> codec(ByteBufCodec<T> itemCodec) {
        return ByteBufCodec.composite(
                Codecs.ofList(() -> itemCodec), ArtistWorkPage<T>::items,
                Codecs.INT, ArtistWorkPage::nextOffset,
                Codecs.BOOL, ArtistWorkPage::more,
                ArtistWorkPage<T>::new);
    }
}
