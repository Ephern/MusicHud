package indi.etern.musichud.client.ui.pages.routes;

import indi.etern.musichud.beans.music.Album;
import indi.etern.musichud.beans.music.Artist;
import indi.etern.musichud.beans.music.MusicDetail;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** One immutable, normalized document per loaded item. */
record DetailSearchIndex(List<String> fields) {
    private static final Pattern SPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    static DetailSearchIndex track(MusicDetail track) {
        List<String> fields = new ArrayList<>();
        add(fields, track.getName());
        add(fields, track.getAlbum().getName());
        track.getAlias().forEach(alias -> add(fields, alias));
        track.getTranslations().forEach(name -> add(fields, name));
        track.getArtists().forEach(artist -> add(fields, artist.getName()));
        return new DetailSearchIndex(List.copyOf(fields));
    }

    static DetailSearchIndex album(Album album) {
        List<String> fields = new ArrayList<>();
        add(fields, album.getName());
        album.getAlias().forEach(alias -> add(fields, alias));
        for (Artist artist : album.getArtists()) {
            if (artist != null) add(fields, artist.getName());
        }
        return new DetailSearchIndex(List.copyOf(fields));
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    private static void add(List<String> fields, String value) {
        if (value == null || value.isBlank()) return;
        String field = normalize(value);
        fields.add(field);
        String[] words = SPACE.split(field);
        if (words.length > 1) {
            Collections.addAll(fields, words);
        }
    }

    static String[] terms(String query) {
        String normalized = normalize(query);
        return normalized.isEmpty() ? new String[0] : SPACE.split(normalized);
    }

    boolean matches(String[] terms) {
        for (String term : terms) {
            if (!matchesTerm(term)) return false;
        }
        return true;
    }

    private boolean matchesTerm(String term) {
        for (String field : fields) {
            if (field.contains(term)) return true;
        }
        if (term.codePointCount(0, term.length()) < 4) return false;
        for (String field : fields) {
            if (BoundedLevenshtein.limitedCompare(term, field, 1) >= 0) return true;
        }
        return false;
    }
}
