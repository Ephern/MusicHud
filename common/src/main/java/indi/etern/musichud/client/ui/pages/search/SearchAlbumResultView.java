package indi.etern.musichud.client.ui.pages.search;

import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import indi.etern.musichud.beans.music.Album;
import indi.etern.musichud.beans.music.PusherInfo;
import indi.etern.musichud.client.ui.components.cards.MusicCollectionCard;
import indi.etern.musichud.client.ui.layouts.WaterfallLayout;
import indi.etern.musichud.client.utils.ui.StaggeredRevealQueue;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

public class SearchAlbumResultView extends WaterfallLayout {
    @Getter
    private static SearchAlbumResultView instance;
    private static List<Album> result;
    private final StaggeredRevealQueue revealQueue = new StaggeredRevealQueue();

    public SearchAlbumResultView(Context context) {
        super(context);
        setRowMinWidth(dp(200 + 14));
        instance = this;
        refresh();
    }

    public static void setResult(List<Album> result) {
        SearchAlbumResultView.result = result;
        if (instance != null) {
            instance.refresh();
        }
    }

    public void refresh() {
        removeAllViews();
        revealQueue.clear();
        if (result != null) {
            List<View> cards = new ArrayList<>();
            for (Album playlist : result) {
                cards.add(addItem(getContext(), playlist));
            }
            revealQueue.queue(cards);
            revealQueue.flushIfShown(this);
        }
    }

    public void append(List<Album> albums) {
        if (albums == null || albums.isEmpty()) {
            return;
        }
        result.addAll(albums);
        List<View> cards = new ArrayList<>();
        for (Album album : albums) {
            cards.add(addItem(getContext(), album));
        }
        revealQueue.queue(cards);
        revealQueue.flushIfShown(this);
    }

    private MusicCollectionCard addItem(Context context, Album album) {
        MusicCollectionCard child = new MusicCollectionCard(context, album, PusherInfo.EMPTY, dp(200));
        addView(child);
        return child;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        revealQueue.flushIfShown(this);
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            revealQueue.flushIfShown(this);
        }
    }
}