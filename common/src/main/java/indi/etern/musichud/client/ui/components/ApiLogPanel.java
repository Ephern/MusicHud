package indi.etern.musichud.client.ui.components;

import icyllis.modernui.R;
import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.BuiltinIconDrawable;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.graphics.drawable.StateListDrawable;
import icyllis.modernui.graphics.text.FontFamily;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.Editable;
import icyllis.modernui.text.Layout;
import icyllis.modernui.text.Spannable;
import icyllis.modernui.text.SpannableStringBuilder;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.text.Typeface;
import icyllis.modernui.text.style.ForegroundColorSpan;
import icyllis.modernui.util.StateSet;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.Checkable;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageButton;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.TextView;
import icyllis.modernui.widget.ToggleButton;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.ToastUtil;
import indi.etern.musichud.client.ui.components.modals.Modal;
import indi.etern.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.etern.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.etern.musichud.client.utils.image.ImageUtils;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.LayoutTransitionReflow;
import indi.etern.musichud.server.api.ApiServerManager;
import net.minecraft.Util;
import net.minecraft.client.resources.language.I18n;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static indi.etern.musichud.MusicHud.MOD_ID;

@SuppressWarnings("UnstableApiUsage")
public class ApiLogPanel extends LinearLayout {
    private static final String ICON_TRASH = "/assets/music_hud/textures/gui/icons/trash_2.png";
    private static final int PREVIEW_MAX_BYTES = 64 * 1024;
    private static final int PREVIEW_MAX_LINES = 500;
    private static final int CONSOLE_HEIGHT_DP = 300;
    private static final int RAIL_WIDTH_DP = 190;
    private static final long RENDER_INTERVAL_MS = 500;
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private final Typeface monoTypeface;
    private final LinearLayout content;
    private final Map<String, Long> fileIds = new HashMap<>();
    private final FileAdapter fileAdapter = new FileAdapter();
    private final AtomicBoolean renderScheduled = new AtomicBoolean();
    private final AtomicLong previewGeneration = new AtomicLong();
    private final Consumer<ApiServerManager.BinaryApiServerStatus> statusListener = this::onApiStatusChanged;
    private final ApiServerManager.LogListener logListener = new ApiServerManager.LogListener() {
        @Override
        public void onLine(ApiServerManager.LogEntry entry) {
            scheduleRender();
        }

        @Override
        public void onCleared() {
            scheduleRender();
        }
    };
    private final ApiServerManager apiServerManager = ApiServerManager.getInstance();

    private ToggleButton summaryToggle;
    private TextView modeLabel;
    private Button clearButton;
    private LogTextView logText;
    private ScrollView railScroll;
    private VirtualizedListLayout<ApiServerManager.LogFileInfo, FileRow> fileList;

    private volatile boolean attached;
    private volatile boolean expanded;
    private volatile Mode mode = Mode.LIVE;
    private boolean logSubscribed;
    private boolean firstExpand = true;
    private boolean railInitialized;
    private String selectedFileName;
    private long lastRenderTime;
    private long nextFileId = 1;

    public ApiLogPanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LayoutTransition transition = new LayoutTransition();
        transition.enableTransitionType(LayoutTransition.CHANGING);
        setLayoutTransition(transition);

        monoTypeface = createMonospaceTypeface();

        LinearLayout header = buildHeader(context);
        LayoutParams headerParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        headerParams.setMargins(0, 0, dp(6), 0);
        addView(header, headerParams);

        content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        content.setVisibility(GONE);
        LayoutParams contentParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        contentParams.setMargins(dp(6), 0, dp(6), dp(6));
        addView(content, contentParams);

        LinearLayout columns = new LinearLayout(context);
        columns.setOrientation(HORIZONTAL);
        content.addView(columns, new LayoutParams(MATCH_PARENT, dp(CONSOLE_HEIGHT_DP)));

        buildViewer(context, columns);
        buildRail(context, columns);

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                attached = true;
                if (apiServerManager != null) {
                    apiServerManager.getApiStatusListeners().add(statusListener);
                }
                refreshFiles();
                syncSubscription();
                if (expanded && mode == Mode.LIVE) {
                    renderLiveNow(false);
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                attached = false;
                if (apiServerManager != null) {
                    apiServerManager.getApiStatusListeners().remove(statusListener);
                }
                syncSubscription();
                renderScheduled.set(false);
            }
        });

        summaryToggle.setChecked(false);
        modeLabel.setText(I18n.get(MOD_ID + ".text.apiLogLiveOutput"));
        clearButton.setVisibility(VISIBLE);
        logText.setHint(I18n.get(MOD_ID + ".text.apiLogEmpty"));
        refreshFiles();
    }

    private static Typeface createMonospaceTypeface() {
        for (String name : new String[]{"JetBrains Mono Medium", "Cascadia Mono", "Consolas",
                "DejaVu Sans Mono", "Noto Sans Mono", "Liberation Mono"}) {
            FontFamily family = FontFamily.getSystemFontWithAlias(name);
            if (family != null) {
                return Typeface.createTypeface(family);
            }
        }
        return Typeface.MONOSPACED;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kib = bytes / 1024.0;
        if (kib < 1024) {
            return String.format("%.1f KiB", kib);
        }
        double mib = kib / 1024.0;
        if (mib < 100) {
            return String.format("%.1f MiB", mib);
        }
        return String.format("%.0f MiB", mib);
    }

    private LinearLayout buildHeader(Context context) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.LEFT);
        header.setVerticalGravity(Gravity.CENTER);
        header.setMinimumHeight(dp(44));

        summaryToggle = new ToggleButton(context, null, R.attr.borderlessButtonStyle);
        summaryToggle.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        summaryToggle.setSingleLine(true);
        summaryToggle.setEllipsize(TextUtils.TruncateAt.END);
        {
            StateListDrawable icon = new StateListDrawable();
            icon.addState(new int[]{R.attr.state_checked}, new BuiltinIconDrawable(
                    context.getResources(), BuiltinIconDrawable.KEYBOARD_ARROW_UP
            ));
            icon.addState(StateSet.WILD_CARD, new BuiltinIconDrawable(
                    context.getResources(), BuiltinIconDrawable.KEYBOARD_ARROW_DOWN
            ));
            icon.setTintList(summaryToggle.getTextColors());
            summaryToggle.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null);
        }
        summaryToggle.setOnClickListener(v -> setExpanded(summaryToggle.isChecked()));
        header.addView(summaryToggle, new LayoutParams(0, WRAP_CONTENT, 1));

        InsetBackgroundFactory buttonBackground = InsetBackgroundFactory.builder()
                .inset(0).cornerRadius(dp(4))
                .padding(new InsetBackgroundFactory.Padding(dp(8), dp(4), dp(8), dp(4)))
                .build();

        Button refreshButton = createHeaderButton(context, I18n.get(MOD_ID + ".button.refreshApiLog"),
                Theme.PRIMARY_COLOR, buttonBackground);
        refreshButton.setOnClickListener(v -> {
            refreshFiles();
            if (mode == Mode.LIVE) {
                renderLiveNow(false);
            } else {
                reloadSelectedFile();
            }
        });
        header.addView(refreshButton);

        Button openDirButton = createHeaderButton(context, I18n.get(MOD_ID + ".button.openApiLogDir"),
                Theme.PRIMARY_COLOR, buttonBackground);
        openDirButton.setOnClickListener(v -> openLogDir());
        header.addView(openDirButton);

        Button clearFilesButton = createHeaderButton(context, I18n.get(MOD_ID + ".button.clearApiLogs"),
                Theme.ERROR_TEXT_COLOR, buttonBackground);
        clearFilesButton.setOnClickListener(v -> confirmClearLogFiles());
        header.addView(clearFilesButton);

        return header;
    }

    private void buildViewer(Context context, LinearLayout columns) {
        LinearLayout viewer = new LinearLayout(context);
        viewer.setOrientation(VERTICAL);
        LinearLayout.LayoutParams viewerParams = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
        viewerParams.setMargins(0, 0, dp(8), 0);
        columns.addView(viewer, viewerParams);

        LinearLayout modeBar = new LinearLayout(context);
        modeBar.setOrientation(HORIZONTAL);
        modeBar.setGravity(Gravity.LEFT);
        modeBar.setVerticalGravity(Gravity.CENTER);
        modeBar.setMinimumHeight(dp(32));
        LayoutTransition layoutTransition = new LayoutTransition();
        layoutTransition.enableTransitionType(LayoutTransition.CHANGING);
        modeBar.setLayoutTransition(layoutTransition);
        LayoutTransitionReflow.attach(layoutTransition);
        viewer.addView(modeBar, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        InsetBackgroundFactory ghostBackground = InsetBackgroundFactory.builder()
                .inset(0).cornerRadius(dp(4))
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .padding(new InsetBackgroundFactory.Padding(dp(8), dp(2), dp(8), dp(2)))
                .build();

        modeLabel = new TextView(context);
        modeLabel.setTextSize(12);
        modeLabel.setTextColor(Theme.NORMAL_TEXT_COLOR);
        modeLabel.setSingleLine(true);
        modeLabel.setEllipsize(TextUtils.TruncateAt.END);
        modeBar.addView(modeLabel, new LayoutParams(0, WRAP_CONTENT, 1));

        clearButton = new Button(context);
        clearButton.setText(I18n.get(MOD_ID + ".button.clearApiLogDisplay"));
        clearButton.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        clearButton.setTextSize(12);
        clearButton.setMinimumWidth(0);
        clearButton.setMinimumHeight(0);
        ghostBackground.applyBackgroundTo(clearButton);
        clearButton.setOnClickListener(v -> clearDisplay());
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        clearParams.setMargins(dp(8), 0, 0, 0);
        modeBar.addView(clearButton, clearParams);

        logText = new LogTextView(context);
        logText.setTypeface(monoTypeface);
        logText.setTextSize(12);
        logText.setTextColor(Theme.NORMAL_TEXT_COLOR);
        logText.setHintTextColor(Theme.SECONDARY_TEXT_COLOR);
        logText.setLineSpacing(0, 1.1f);
        logText.setPadding(dp(6), dp(4), dp(6), dp(4));
        logText.setVerticalScrollBarEnabled(true);
        logText.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        logText.setTextIsSelectable(true);
        logText.setSpannableFactory(Spannable.NO_COPY_FACTORY);
        logText.setEditableFactory(Editable.NO_COPY_FACTORY);
        logText.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                renderLiveIfIdle();
            }
        });
        viewer.addView(logText, new LayoutParams(MATCH_PARENT, 0, 1));
    }

    private void buildRail(Context context, LinearLayout columns) {
        View divider = new View(context);
        ShapeDrawable dividerBackground = new ShapeDrawable();
        dividerBackground.setShape(ShapeDrawable.VLINE);
        dividerBackground.setSize(dp(1), dp(1));
        dividerBackground.setColor(Theme.DIVIDER_COLOR);
        divider.setBackground(dividerBackground);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(dp(1), MATCH_PARENT);
        dividerParams.setMargins(0, dp(4), dp(8), dp(4));
        columns.addView(divider, dividerParams);

        LinearLayout rail = new LinearLayout(context);
        rail.setOrientation(VERTICAL);
        columns.addView(rail, new LinearLayout.LayoutParams(dp(RAIL_WIDTH_DP), MATCH_PARENT));

        railScroll = new ScrollView(context);
        railScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        rail.addView(railScroll, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        fileList = new VirtualizedListLayout<>(context, fileAdapter);
        fileList.setDefaultItemHeight(dp(40));
        railScroll.addView(fileList, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        railScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                updateRailWindow());
        railScroll.addOnLayoutChangeListener((v, left, top, right, bottom,
                                              oldLeft, oldTop, oldRight, oldBottom) ->
                updateRailWindow());
        railScroll.post(this::updateRailWindow);
    }

    private Button createHeaderButton(Context context, String text, int color,
                                      InsetBackgroundFactory background) {
        Button button = new Button(context);
        button.setText(text);
        button.setTextColor(color);
        button.setTextSize(14);
        button.setMinimumWidth(0);
        button.setMinimumHeight(0);
        background.applyBackgroundTo(button);
        return button;
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        syncSubscription();
        if (isVisible) {
            refreshFiles();
            updateRailWindow();
            if (expanded && mode == Mode.LIVE) {
                renderLiveNow(false);
            }
        }
    }

    private void setExpanded(boolean value) {
        expanded = value;
        if (summaryToggle.isChecked() != value) {
            summaryToggle.setChecked(value);
        }
        content.setVisibility(value ? VISIBLE : GONE);
        if (value) {
            refreshFiles();
            if (mode == Mode.LIVE) {
                renderLiveNow(firstExpand);
                firstExpand = false;
            }
        } else {
            renderScheduled.set(false);
        }
        syncSubscription();
    }

    private void selectLive() {
        if (selectedFileName == null && mode == Mode.LIVE) {
            return;
        }
        selectedFileName = null;
        updateRailSelection();
        showLive();
    }

    private void selectFile(ApiServerManager.LogFileInfo info) {
        selectedFileName = info.name();
        updateRailSelection();
        showFile(info);
    }

    private void showLive() {
        mode = Mode.LIVE;
        previewGeneration.incrementAndGet();
        modeLabel.setText(I18n.get(MOD_ID + ".text.apiLogLiveOutput"));
        clearButton.setVisibility(VISIBLE);
        clearButton.setAlpha(1f);
        renderLiveNow(true);
        syncSubscription();
    }

    private void showFile(ApiServerManager.LogFileInfo info) {
        mode = Mode.FILE;
        long generation = previewGeneration.incrementAndGet();
        logText.setFollowBottom(true);
        logText.setHint(I18n.get(MOD_ID + ".text.apiLogLoading"));
        logText.setText("");
        modeLabel.setText(I18n.get(MOD_ID + ".text.apiLogPreviewTitle")
                .replace("{lines}", String.valueOf(PREVIEW_MAX_LINES))
                .replace("{name}", info.name()));
        clearButton.setVisibility(GONE);
        syncSubscription();

        MusicHud.EXECUTOR.execute(() -> {
            List<String> lines;
            try {
                lines = apiServerManager.readLogTail(info.name(), PREVIEW_MAX_BYTES, PREVIEW_MAX_LINES);
            } catch (IOException e) {
                lines = List.of(e.getMessage() == null ? e.toString() : e.getMessage());
            }
            List<String> result = lines;
            MuiModApi.postToUiThread(() -> {
                if (generation != previewGeneration.get() || mode != Mode.FILE) {
                    return;
                }
                logText.setHint(I18n.get(MOD_ID + ".text.apiLogFileEmpty"));
                logText.setFollowBottom(true);
                logText.setText(buildPreviewText(result));
            });
        });
    }

    private void clearDisplay() {
        if (mode != Mode.LIVE) {
            return;
        }
        renderScheduled.set(false);
        apiServerManager.clearBufferedLogs();
        logText.setFollowBottom(true);
        logText.setHint(I18n.get(MOD_ID + ".text.apiLogEmpty"));
        logText.setText("");
    }

    private void renderLiveIfIdle() {
        if (mode == Mode.LIVE && attached && expanded) {
            renderLiveNow(false);
        }
    }

    private void scheduleRender() {
        if (mode != Mode.LIVE || !attached || !expanded) {
            return;
        }
        if (renderScheduled.compareAndSet(false, true)) {
            MuiModApi.postToUiThread(this::renderThrottled);
        }
    }

    private void renderThrottled() {
        if (!renderScheduled.get()) {
            return;
        }
        if (mode != Mode.LIVE || !attached || !expanded) {
            renderScheduled.set(false);
            return;
        }
        long wait = RENDER_INTERVAL_MS - (System.currentTimeMillis() - lastRenderTime);
        if (wait > 0) {
            logText.postDelayed(this::renderThrottled, wait);
            return;
        }
        renderScheduled.set(false);
        renderLive(false);
    }

    private void renderLiveNow(boolean forceBottom) {
        renderScheduled.set(false);
        renderLive(forceBottom);
    }

    private void renderLive(boolean forceBottom) {
        if (forceBottom) {
            logText.setFollowBottom(true);
        }
        if (mode != Mode.LIVE || !logText.isShown() || logText.hasSelection()) {
            return;
        }
        lastRenderTime = System.currentTimeMillis();
        logText.setHint(I18n.get(MOD_ID + ".text.apiLogEmpty"));
        logText.setText(buildLiveText(apiServerManager.getRecentLogs()));
    }

    private CharSequence buildLiveText(List<ApiServerManager.LogEntry> entries) {
        SpannableStringBuilder builder = new SpannableStringBuilder();
        for (ApiServerManager.LogEntry entry : entries) {
            int lineStart = builder.length();
            builder.append(entry.time()).append(' ').append(entry.text()).append('\n');
            if (entry.error()) {
                builder.setSpan(new ForegroundColorSpan(Theme.ERROR_TEXT_COLOR),
                        lineStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                builder.setSpan(new ForegroundColorSpan(Theme.SECONDARY_TEXT_COLOR),
                        lineStart, lineStart + entry.time().length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return builder;
    }

    private CharSequence buildPreviewText(List<String> lines) {
        SpannableStringBuilder builder = new SpannableStringBuilder();
        for (String line : lines) {
            int lineStart = builder.length();
            builder.append(line).append('\n');
            if (line.contains("ERROR")) {
                builder.setSpan(new ForegroundColorSpan(Theme.ERROR_TEXT_COLOR),
                        lineStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return builder;
    }

    private void updateRailSelection() {
        if (railInitialized) {
            fileList.updateItems(fileAdapter.files);
        }
    }

    private void refreshFiles() {
        List<ApiServerManager.LogFileInfo> files = apiServerManager.listLogFiles();
        fileAdapter.setFiles(files);
        updateSummary(files);
        if (!railInitialized) {
            fileList.resetItems(files);
            railInitialized = true;
        } else {
            fileList.syncItems(files);
            fileList.updateItems(files);
        }
        updateRailWindow();
        if (selectedFileName != null
                && files.stream().noneMatch(file -> file.name().equals(selectedFileName))) {
            selectedFileName = null;
            updateRailSelection();
            if (mode == Mode.FILE) {
                showLive();
            }
        }
    }

    private void updateRailWindow() {
        if (!railInitialized) {
            return;
        }
        int viewport = railScroll.getHeight();
        if (viewport <= 0) {
            return;
        }
        fileList.updateWindow(railScroll.getScrollY() - railScroll.getPaddingTop(), viewport);
    }

    private void reloadSelectedFile() {
        if (selectedFileName == null) {
            return;
        }
        for (ApiServerManager.LogFileInfo file : fileAdapter.files) {
            if (file.name().equals(selectedFileName)) {
                showFile(file);
                return;
            }
        }
    }

    private void updateSummary(List<ApiServerManager.LogFileInfo> files) {
        long size = 0;
        for (ApiServerManager.LogFileInfo file : files) {
            size += file.size();
        }
        summaryToggle.setText(I18n.get(MOD_ID + ".text.apiLogInfo")
                .replace("{count}", String.valueOf(files.size()))
                .replace("{size}", formatBytes(size)));
    }

    private void syncSubscription() {
        boolean should = attached && expanded && mode == Mode.LIVE && isShown();
        if (should) {
            if (!logSubscribed) {
                apiServerManager.getLogListeners().add(logListener);
                logSubscribed = true;
            }
        } else if (logSubscribed) {
            apiServerManager.getLogListeners().remove(logListener);
            logSubscribed = false;
        }
    }

    private void onApiStatusChanged(ApiServerManager.BinaryApiServerStatus status) {
        MuiModApi.postToUiThread(() -> {
            if (!attached) {
                return;
            }
            refreshFiles();
            if (mode == Mode.LIVE && expanded) {
                scheduleRender();
            }
        });
    }

    private void openLogDir() {
        Path dir = apiServerManager.getLogDir();
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        Util.getPlatform().openFile(dir.toFile());
        refreshFiles();
    }

    private void confirmClearLogFiles() {
        TextView title = new TextView(getContext());
        title.setText(I18n.get(MOD_ID + ".modal.clearApiLogs.warning"));
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.NORMAL_TEXT_COLOR);

        LinearLayout warnContent = new LinearLayout(getContext());
        warnContent.setOrientation(VERTICAL);

        TextView description = new TextView(getContext());
        description.setText(I18n.get(MOD_ID + ".text.apiLogActiveKept"));
        description.setTextSize(Theme.TEXT_SIZE_NORMAL);
        description.setTextColor(Theme.NORMAL_TEXT_COLOR);
        warnContent.addView(description);

        new Modal(getContext(), title, warnContent,
                new Modal.ActionButton(I18n.get(MOD_ID + ".modal.clearApiLogs.button1"), (btn, modal) -> {
                    apiServerManager.clearLogs();
                    refreshFiles();
                    modal.dismiss();
                }),
                new Modal.ActionButton(I18n.get(MOD_ID + ".modal.clearApiLogs.button2"),
                        (btn, modal) -> modal.dismiss())
        ).show();
    }

    private void confirmDelete(ApiServerManager.LogFileInfo info) {
        TextView title = new TextView(getContext());
        title.setText(I18n.get(MOD_ID + ".modal.deleteApiLog.warning")
                .replace("{name}", info.name()));
        title.setTextSize(Theme.TEXT_SIZE_LARGE);
        title.setTextColor(Theme.NORMAL_TEXT_COLOR);

        LinearLayout warnContent = new LinearLayout(getContext());
        warnContent.setOrientation(VERTICAL);

        TextView warning = new TextView(getContext());
        warning.setText(apiServerManager.getLogDir().resolve(info.name()).toAbsolutePath().toString());
        warning.setTextSize(Theme.TEXT_SIZE_NORMAL);
        warning.setTextColor(Theme.NORMAL_TEXT_COLOR);
        warnContent.addView(warning);

        new Modal(getContext(), title, warnContent,
                new Modal.ActionButton(I18n.get(MOD_ID + ".modal.deleteApiLog.button1"), (btn, modal) -> {
                    boolean removed = false;
                    switch (apiServerManager.deleteLogFile(info.name())) {
                        case OK -> {
                            ToastUtil.show(I18n.get(MOD_ID + ".text.apiLogDeleted"));
                            removed = true;
                        }
                        case NOT_FOUND -> removed = true;
                        case ACTIVE -> ToastUtil.show(I18n.get(MOD_ID + ".text.apiLogInUse"));
                        case IO_ERROR -> ToastUtil.show(I18n.get(MOD_ID + ".text.apiLogDeleteFailed"));
                    }
                    if (removed && info.name().equals(selectedFileName)) {
                        selectLive();
                    }
                    refreshFiles();
                    modal.dismiss();
                }),
                new Modal.ActionButton(I18n.get(MOD_ID + ".modal.deleteApiLog.button2"),
                        (btn, modal) -> modal.dismiss())
        ).show();
    }

    private FileRow createFileRow() {
        Context context = getContext();
        FileRow row = new FileRow(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.LEFT);
        row.setVerticalGravity(Gravity.CENTER);
        row.setMinimumHeight(dp(40));
        row.setPadding(dp(6), dp(2), dp(2), dp(2));
        row.setClickable(true);
        InsetBackgroundFactory.builder()
                .inset(dp(1)).cornerRadius(dp(4))
                .padding(new InsetBackgroundFactory.Padding(dp(8), 0, dp(4), 0))
                .backgroundColor(Theme.GHOST_CHECK_BUTTON_STATES)
                .build()
                .applyBackgroundTo(row);

        LinearLayout textColumn = new LinearLayout(context);
        textColumn.setOrientation(VERTICAL);
        row.addView(textColumn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        row.time = new TextView(context);
        row.time.setTextSize(11);
        row.time.setTextColor(Theme.NORMAL_TEXT_COLOR);
        row.time.setSingleLine(true);
        row.time.setEllipsize(TextUtils.TruncateAt.END);
        textColumn.addView(row.time);

        row.size = new TextView(context);
        row.size.setTextSize(10);
        row.size.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        row.size.setSingleLine(true);
        textColumn.addView(row.size);

        FrameLayout slot = new FrameLayout(context);
        row.addView(slot, new LinearLayout.LayoutParams(dp(28), dp(28)));

        row.dot = new TextView(context);
        row.dot.setText("●");
        row.dot.setTextSize(10);
        row.dot.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        row.dot.setGravity(Gravity.CENTER);
        slot.addView(row.dot, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER));

        row.delete = new ImageButton(context);
        row.delete.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        row.delete.setFocusable(false);
        Image icon = ImageUtils.getImageFromResource(ICON_TRASH);
        if (icon != null) {
            row.delete.setImageDrawable(new ScaledImageDrawable(
                    context.getResources(), icon, dp(14), dp(14)));
        }
        InsetBackgroundFactory.builder()
                .inset(0).cornerRadius(dp(4))
                .backgroundColor(Theme.GHOST_BUTTON_STATES)
                .build()
                .applyBackgroundTo(row.delete);
        slot.addView(row.delete, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        return row;
    }

    private enum Mode {
        LIVE, FILE
    }

    private static final class LogTextView extends TextView {
        private boolean followBottom = true;
        private boolean suppressTracking;
        private int trackedScrollY;

        LogTextView(Context context) {
            super(context);
        }

        void setFollowBottom(boolean followBottom) {
            this.followBottom = followBottom;
        }

        @Override
        protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            trackedScrollY = t;
            if (!suppressTracking) {
                followBottom = isAtBottomNow();
            }
        }

        @Override
        public boolean onPreDraw() {
            boolean follow = followBottom;
            int tracked = trackedScrollY;
            boolean selecting = hasSelection();
            boolean result = super.onPreDraw();
            if (!selecting) {
                int max = maxScrollY();
                int target = follow ? max : Math.min(tracked, max);
                suppressTracking = true;
                try {
                    scrollTo(0, Math.max(0, target));
                } finally {
                    suppressTracking = false;
                }
                trackedScrollY = getScrollY();
                followBottom = isAtBottomNow();
            }
            return result;
        }

        private boolean isAtBottomNow() {
            Layout layout = getLayout();
            if (layout == null) {
                return true;
            }
            int extent = getHeight() - getCompoundPaddingTop() - getCompoundPaddingBottom();
            return getScrollY() + extent >= layout.getHeight() - dp(4);
        }

        private int maxScrollY() {
            Layout layout = getLayout();
            if (layout == null) {
                return 0;
            }
            int extent = getHeight() - getCompoundPaddingTop() - getCompoundPaddingBottom();
            return Math.max(0, layout.getHeight() - extent);
        }
    }

    private static final class FileRow extends LinearLayout implements Checkable {
        private static final int[] CHECKED_STATE_SET = {R.attr.state_checked};

        TextView time;
        TextView size;
        TextView dot;
        ImageButton delete;
        long boundId = -1;
        private boolean checked;

        FileRow(Context context) {
            super(context);
        }

        @Override
        public boolean isChecked() {
            return checked;
        }

        @Override
        public void setChecked(boolean checked) {
            if (this.checked != checked) {
                this.checked = checked;
                refreshDrawableState();
            }
        }

        @Override
        public void toggle() {
            setChecked(!checked);
        }

        @Override
        protected int[] onCreateDrawableState(int extraSpace) {
            int[] state = super.onCreateDrawableState(extraSpace + 1);
            if (checked) {
                mergeDrawableStates(state, CHECKED_STATE_SET);
            }
            return state;
        }
    }

    private final class FileAdapter implements VirtualizedListLayout.Adapter<ApiServerManager.LogFileInfo, FileRow> {
        private List<ApiServerManager.LogFileInfo> files = List.of();

        void setFiles(List<ApiServerManager.LogFileInfo> files) {
            this.files = files;
        }

        @Override
        public long idOf(ApiServerManager.LogFileInfo item) {
            return fileIds.computeIfAbsent(item.name(), name -> nextFileId++);
        }

        @Override
        public FileRow createItem(ViewGroup parent) {
            return createFileRow();
        }

        @Override
        public void clearItem(FileRow view) {
            view.boundId = -1;
            view.setChecked(false);
            view.time.setText("");
            view.size.setText("");
            view.setOnClickListener(null);
            view.delete.setOnClickListener(null);
        }

        @Override
        public void bindItem(FileRow view, ApiServerManager.LogFileInfo item) {
            view.boundId = idOf(item);
            view.time.setText(FILE_TIME.format(LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(item.lastModified()), ZoneId.systemDefault())));
            view.size.setText(formatBytes(item.size()));

            boolean active = item.active();
            view.dot.setVisibility(active ? VISIBLE : GONE);
            view.delete.setVisibility(active ? GONE : VISIBLE);
            Tooltip.attach(view.dot, I18n.get(MOD_ID + ".text.apiLogLive"));
            Tooltip.attach(view.delete, I18n.get(MOD_ID + ".text.apiLogDelete"));
            view.delete.setOnClickListener(active ? null : v -> confirmDelete(item));

            boolean selected = item.name().equals(selectedFileName)
                    || (selectedFileName == null && active);
            view.setChecked(selected);
            view.setOnClickListener(v -> {
                if (item.active()) {
                    selectLive();
                } else {
                    selectFile(item);
                }
            });
        }

        @Override
        public long boundIdOf(FileRow view) {
            return view.boundId;
        }
    }
}
