package indi.etern.musichud.client.ui.pages.search;

import icyllis.modernui.annotation.NonNull;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import indi.etern.musichud.beans.music.Artist;
import indi.etern.musichud.client.ui.components.cards.ArtistCard;
import indi.etern.musichud.client.ui.layouts.FlexWrapLayout;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

public class SearchArtistResultView extends FlexWrapLayout {
    @Getter
    private static SearchArtistResultView instance;
    private static List<Artist> result;
    private final List<View> pendingRevealCards = new ArrayList<>();

    public SearchArtistResultView(Context context) {
        super(context);
        instance = this;
        refresh();
    }

    public static void setResult(List<Artist> result) {
        SearchArtistResultView.result = result;
        if (instance != null) {
            instance.refresh();
        }
    }

    public void refresh() {
        removeAllViews();
        pendingRevealCards.clear();
        if (result != null) {
            List<View> cards = new ArrayList<>();
            for (Artist artist : result) {
                cards.add(addItem(getContext(), artist));
            }
            pendingRevealCards.addAll(cards);
            revealCardsIfShown();
        }
    }

    public void append(List<Artist> artists) {
        if (artists == null || artists.isEmpty()) {
            return;
        }
        result.addAll(artists);
        List<View> cards = new ArrayList<>();
        for (Artist artist : artists) {
            cards.add(addItem(getContext(), artist));
        }
        pendingRevealCards.addAll(cards);
        revealCardsIfShown();
    }

    private ArtistCard addItem(Context context, Artist artist) {
        var artistListItem = new ArtistCard(context);
        artistListItem.bindData(artist);
        addView(artistListItem);
        return artistListItem;
    }

    private void revealCardsIfShown() {
        if (pendingRevealCards.isEmpty() || !isShown()) {
            return;
        }
        staggerReveal(pendingRevealCards);
        pendingRevealCards.clear();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        revealCardsIfShown();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            revealCardsIfShown();
        }
    }
}
