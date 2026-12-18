package indi.etern.musichud.client.ui.pages.routes;

import com.google.gson.Gson;
import indi.etern.musichud.beans.music.Album;
import indi.etern.musichud.beans.music.ArtistWorkPage;
import indi.etern.musichud.beans.music.MusicDetail;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ArtistDetailTest {
    @Test
    void distanceRespectsThreshold() {
        assertEquals(0, BoundedLevenshtein.limitedCompare("", "", 0));
        assertEquals(1, BoundedLevenshtein.limitedCompare("a", "", 1));
        assertEquals(-1, BoundedLevenshtein.limitedCompare("abc", "a", 1));
        assertEquals(3, BoundedLevenshtein.limitedCompare("kitten", "sitting", 3));
        assertEquals(-1, BoundedLevenshtein.limitedCompare("sitting", "kitten", 2));
        assertThrows(IllegalArgumentException.class, () -> BoundedLevenshtein.limitedCompare("a", "a", -1));
    }

    @Test
    void fieldsAndTypoTolerance() {
        MusicDetail track = new Gson().fromJson("""
                {"name":"ＮｉＧＨＴ Sky", "ar":[{"name":"夜空"}], "tns":["星空"],
                 "alia":["明月清风"], "al":{"name":"Universe","alias":["宇宙"],"artists":[{"name":"歌手"}]}}
                """, MusicDetail.class);
        DetailSearchIndex index = DetailSearchIndex.track(track);
        for (String query : List.of("", "  ", "night", "NIGHT　夜空", "nighr sky", "星空", "明月清風", "Universe 星")) {
            assertTrue(index.matches(DetailSearchIndex.terms(query)), query);
        }
        for (String query : List.of("夜雨", "ski", "night missing", "nixhr")) {
            assertFalse(index.matches(DetailSearchIndex.terms(query)), query);
        }
        assertTrue(DetailSearchIndex.album(track.getAlbum()).matches(DetailSearchIndex.terms("宇宙 歌手")));
    }

    @Test
    void tenThousandTracksStayInSourceOrder() {
        var documents = IntStream.range(0, 10_000)
                .mapToObj(i -> DetailSearchIndex.track(MusicDetail.of(i,
                        i % 100 == 0 ? "selected " + i : "other " + i, 1, List.of(), Album.NONE))).toList();
        String[] terms = DetailSearchIndex.terms("selectad");
        assertEquals(100, documents.stream().filter(doc -> doc.matches(terms)).count());
        assertEquals(10_000, documents.stream().filter(doc -> doc.matches(new String[0])).count());
        assertTrue(documents.get(500).matches(DetailSearchIndex.terms("selected 500")));
    }

    @Test
    void cursorIgnoresFilteredCountsAndStalePages() {
        ArtistPagination<Album> cursor = new ArtistPagination<>();
        assertEquals(0, cursor.delay(0));
        int request = cursor.start(0);
        assertEquals(-1, cursor.delay(1100));
        assertTrue(cursor.current(request));
        assertTrue(cursor.finish(new ArtistWorkPage<>(List.of(), 30, true)).isEmpty());
        assertEquals(30, cursor.offset());
        assertEquals(700, cursor.delay(300));
        assertEquals(0, cursor.delay(1000));
        cursor.start(1000);
        assertEquals(1, cursor.finish(new ArtistWorkPage<>(List.of(Album.empty(3), Album.empty(3)), 60, true)).size());
        assertEquals(60, cursor.offset());
        int stale = cursor.start(2000);
        cursor.reset();
        assertFalse(cursor.current(stale));
        assertEquals(0, cursor.offset());
        cursor.start(2100);
        cursor.fail();
        assertEquals(-1, cursor.delay(3500));
        cursor.start(3600);
        cursor.finish(new ArtistWorkPage<>(List.of(Album.empty(3)), 1, false));
        assertEquals(-1, cursor.delay(5000));
        assertFalse(cursor.more());
    }
}
