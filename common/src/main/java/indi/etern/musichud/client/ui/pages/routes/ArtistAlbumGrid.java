package indi.etern.musichud.client.ui.pages.routes;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import indi.etern.musichud.beans.music.Album;
import indi.etern.musichud.beans.music.PusherInfo;
import indi.etern.musichud.client.ui.components.cards.MusicCollectionCard;
import indi.etern.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.etern.musichud.client.utils.ui.StagedLayoutTransition;

import java.util.ArrayList;
import java.util.List;

/** Only card rows in the viewport and its buffer own views and image subscriptions. */
final class ArtistAlbumGrid extends VirtualizedListLayout<ArtistAlbumGrid.Row, ArtistAlbumGrid.Cards> {
    private List<Album> albums = List.of();
    private int columns;
    private int cover;

    ArtistAlbumGrid(Context context) {
        super(context, new RowAdapter());
        setStaggerNewViews(true);
        setDefaultItemHeight(dp(272));
        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) post(() -> reflow(false));
        });
    }

    void showAlbums(List<Album> albums, boolean filterChanged) {
        this.albums = albums;
        reflow(filterChanged);
    }

    private void reflow(boolean filterChanged) {
        int width = getWidth();
        if (width <= 0) return;
        int count = Math.max(1, width / dp(214));
        int size = Math.clamp(width / count - dp(14), 1, dp(200));
        boolean resized = count != columns || cover != size;
        columns = count;
        cover = size;
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < albums.size(); i += count) {
            rows.add(new Row(albums.subList(i, Math.min(i + count, albums.size())), size));
        }
        if (resized) {
            setDefaultItemHeight(size + dp(72));
            resetItems(rows);
        } else {
            syncItems(rows, filterChanged);
        }
    }

    record Row(List<Album> albums, int cover) {
        long id() { return albums.getFirst().getId(); }
    }

    static final class Cards extends LinearLayout {
        Row row;

        Cards(Context context) {
            super(context);
            setGravity(Gravity.START | Gravity.TOP);
            setBaselineAligned(false);
        }
    }

    private static final class RowAdapter implements Adapter<Row, Cards> {
        @Override public long idOf(Row item) { return item.id(); }
        @Override public long boundIdOf(Cards view) { return view.row == null ? -1 : view.row.id(); }
        @Override public Cards createItem(ViewGroup parent) { return new Cards(parent.getContext()); }

        @Override
        public void clearItem(Cards view) {
            view.setLayoutTransition(null);
            view.removeAllViews();
            view.row = null;
        }

        @Override
        public void bindItem(Cards view, Row item) {
            Row previous = view.row;
            view.row = item;
            if (previous != null && view.getLayoutTransition() == null) {
                view.setLayoutTransition(StagedLayoutTransition.standard());
            }
            int count = item.albums().size();
            while (view.getChildCount() > count) view.removeViewAt(view.getChildCount() - 1);
            for (int i = 0; i < count; i++) {
                Album album = item.albums().get(i);
                if (i < view.getChildCount()) {
                    if (previous != null && previous.albums().get(i) == album && previous.cover() == item.cover()) {
                        continue;
                    }
                    view.removeViewAt(i);
                }
                MusicCollectionCard card = new MusicCollectionCard(view.getContext(), album, PusherInfo.EMPTY, item.cover());
                view.addView(card, i);
            }
        }
    }
}
