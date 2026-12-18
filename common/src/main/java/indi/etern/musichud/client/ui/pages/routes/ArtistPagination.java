package indi.etern.musichud.client.ui.pages.routes;

import indi.etern.musichud.beans.music.ArtistWorkPage;
import indi.etern.musichud.beans.music.IdentifiedBeans;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** UI-thread cursor for one tab. A reset invalidates any outstanding completion. */
final class ArtistPagination<T extends IdentifiedBeans> {
    private final Set<Long> ids = new HashSet<>();
    private int generation;
    private int offset;
    private boolean loading;
    private boolean failed;
    private boolean more = true;
    private long nextStart;

    int offset() { return offset; }
    boolean loading() { return loading; }
    boolean failed() { return failed; }
    boolean more() { return more; }

    void reset() {
        generation++;
        ids.clear();
        offset = 0;
        nextStart = 0;
        loading = failed = false;
        more = true;
    }

    long delay(long now) {
        return loading || failed || !more ? -1 : Math.max(0, nextStart - now);
    }

    int start(long now) {
        loading = true;
        failed = false;
        nextStart = now + 1000;
        return ++generation;
    }

    boolean current(int request) {
        return loading && generation == request;
    }

    void fail() {
        loading = false;
        failed = true;
    }

    List<T> finish(ArtistWorkPage<T> page) {
        loading = false;
        more = page.more() && page.nextOffset() > offset;
        offset = page.nextOffset();
        return page.items().stream().filter(item -> ids.add(item.getId())).toList();
    }
}
