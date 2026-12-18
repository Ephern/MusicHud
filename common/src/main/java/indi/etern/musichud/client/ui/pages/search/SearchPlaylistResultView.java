package indi.etern.musichud.client.ui.pages.search;

import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import indi.etern.musichud.beans.music.Playlist;
import indi.etern.musichud.beans.music.PusherInfo;
import indi.etern.musichud.client.ui.components.cards.MusicCollectionCard;
import indi.etern.musichud.client.ui.layouts.WaterfallLayout;
import indi.etern.musichud.client.utils.ui.StaggeredRevealQueue;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

public class SearchPlaylistResultView extends WaterfallLayout {
    @Getter
    private static SearchPlaylistResultView instance;
    private static List<Playlist> result;
    private final StaggeredRevealQueue revealQueue = new StaggeredRevealQueue();

    public SearchPlaylistResultView(Context context) {
        super(context);
        instance = this;
        setRowMinWidth(dp(200 + 14));
        refresh();
    }

    public static void setResult(List<Playlist> result) {
        SearchPlaylistResultView.result = result;
        if (instance != null) {
            instance.refresh();
        }
    }

    public void refresh() {
        removeAllViews();
        revealQueue.clear();
        if (result != null) {
            List<View> cards = new ArrayList<>();
            for (Playlist playlist : result) {
                cards.add(addItem(getContext(), playlist));
            }
            revealQueue.queue(cards);
            revealQueue.flushIfShown(this);
        }
    }

    public void append(List<Playlist> playlists) {
        if (playlists == null || playlists.isEmpty()) {
            return;
        }
        result.addAll(playlists);
        List<View> cards = new ArrayList<>();
        for (Playlist playlist : playlists) {
            cards.add(addItem(getContext(), playlist));
        }
        revealQueue.queue(cards);
        revealQueue.flushIfShown(this);
    }

    private MusicCollectionCard addItem(Context context, Playlist playlist) {
        MusicCollectionCard child = new MusicCollectionCard(context, playlist, PusherInfo.EMPTY, dp(200));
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