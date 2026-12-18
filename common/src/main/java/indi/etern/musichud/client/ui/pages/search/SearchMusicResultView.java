package indi.etern.musichud.client.ui.pages.search;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.Toast;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Artist;
import indi.etern.musichud.beans.music.MusicDetail;
import indi.etern.musichud.beans.music.Traceable;
import indi.etern.musichud.beans.result.ActionResult;
import indi.etern.musichud.client.services.music.MusicService;
import indi.etern.musichud.client.ui.ToastUtil;
import indi.etern.musichud.client.ui.components.MusicTrackItem;
import indi.etern.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import lombok.Getter;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class SearchMusicResultView extends LinearLayout {
    @Getter
    private static SearchMusicResultView instance;
    private static List<MusicDetail> result;
    private final InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder()
            .cornerRadius(dp(7))
            .inset(dp(1))
            .padding(new InsetBackgroundFactory.Padding(dp(4), dp(4), dp(4), dp(4)))
            .build();
    private final TrackAdapter trackAdapter = new TrackAdapter();
    private final List<TrackEntry> entries = new ArrayList<>();
    private final VirtualizedListLayout<TrackEntry, MusicTrackItem> list;

    public SearchMusicResultView(Context context) {
        super(context);
        instance = this;
        setOrientation(LinearLayout.VERTICAL);
        setPadding(dp(64), 0, dp(64), 0);
        list = new VirtualizedListLayout<>(context, trackAdapter);
        list.setDefaultItemHeight(dp(MusicTrackItem.imageSize));
        list.setAutoUpdateWindow(true);
        list.setStaggerNewViews(true);
        addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        refresh();
    }

    public static void setResult(List<MusicDetail> result) {
        SearchMusicResultView.result = result;
        if (instance != null) {
            instance.refresh();
        }
    }

    public void refresh() {
        rebuildEntries();
        trackAdapter.clearBoundIds();
        list.resetItems(entries);
        list.updateWindowFromViewport();
    }

    public void append(List<MusicDetail> musicDetails) {
        if (musicDetails == null || musicDetails.isEmpty()) {
            return;
        }
        if (result == null) {
            result = new ArrayList<>();
        }
        result.addAll(musicDetails);
        rebuildEntries();
        list.syncItems(entries);
        list.updateWindowFromViewport();
    }

    private void rebuildEntries() {
        entries.clear();
        if (result != null) {
            for (int i = 0; i < result.size(); i++) {
                entries.add(new TrackEntry(i, result.get(i)));
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        trackAdapter.clearBoundIds();
    }

    private void pushMusic(MusicDetail musicDetail) {
        String artistsName = musicDetail.getArtists().stream()
                .map(Artist::getName).collect(Collectors.joining(" / "));
        MusicService.getInstance().sendPushMusicToQueue(Traceable.of(musicDetail.getId())).thenAccept(pushResult -> {
            if (pushResult.actionResult() != ActionResult.SUCCESS) {
                return;
            }
            ToastUtil.show(Toast.makeText(getContext(), I18n.get(MusicHud.MOD_ID + ".text.pushedMusicToPlayQueue")
                    + "\n" + musicDetail.getName() + " - " + artistsName, Toast.LENGTH_SHORT));
        });
    }

    private record TrackEntry(long id, MusicDetail detail) {
    }

    private final class TrackAdapter implements VirtualizedListLayout.Adapter<TrackEntry, MusicTrackItem> {
        private final Map<MusicTrackItem, Long> boundIds = new IdentityHashMap<>();

        void clearBoundIds() {
            boundIds.clear();
        }

        @Override
        public long idOf(TrackEntry item) {
            return item.id();
        }

        @Override
        public MusicTrackItem createItem(ViewGroup parent) {
            MusicTrackItem item = new MusicTrackItem(parent.getContext());
            backgroundFactory.applyBackgroundTo(item);
            item.setClickable(true);
            return item;
        }

        @Override
        public void clearItem(MusicTrackItem view) {
            boundIds.remove(view);
            view.setOnClickListener(null);
            view.clearData();
        }

        @Override
        public void bindItem(MusicTrackItem view, TrackEntry item) {
            boundIds.put(view, item.id());
            view.bindData(item.detail());
            view.setOnClickListener(v -> pushMusic(item.detail()));
        }

        @Override
        public long boundIdOf(MusicTrackItem view) {
            Long id = boundIds.get(view);
            return id == null ? -1 : id;
        }
    }
}
