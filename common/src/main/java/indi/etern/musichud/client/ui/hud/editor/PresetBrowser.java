package indi.etern.musichud.client.ui.hud.editor;

import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.view.*;
import icyllis.modernui.widget.*;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.AnchoredMenu;
import indi.etern.musichud.client.ui.components.SegmentedBar;
import indi.etern.musichud.client.ui.components.Tooltip;
import indi.etern.musichud.client.ui.components.modals.Modal;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository.Creation;
import indi.etern.musichud.client.ui.hud.layout.doc.HudPresetRepository.Info;
import indi.etern.musichud.client.ui.hud.layout.doc.PresetDraft;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.interfaces.ClientConfig;
import net.minecraft.util.Util;
import net.minecraft.client.resources.language.I18n;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class PresetBrowser {
    private static final long SAVE_DEBOUNCE_MS = 300;
    private final ClientConfig config = ClientConfig.getInstance();
    private final HudScene scene = HudScene.getInstance();
    private final LinearLayout content;
    private final LinearLayout browser;
    private final Runnable openEditor, changed;
    private final HudEditorWidgets widgets;
    private HudPresetRepository repo;
    private boolean fallback;
    private HorizontalScrollView strip;
    private View indicator;
    private final Map<String, View> cards = new HashMap<>();
    private int generation;

    private ObjectAnimator indicatorMotion;
    private final LinearLayout details;

    private void positionSelection(boolean animate) {
        View card = cards.get(active);
        if (card == null || card.getWidth() == 0 || indicator.getWidth() == 0) return;
        float x = card.getLeft() + (card.getWidth() - indicator.getWidth()) / 2f;
        float y = card.getBottom() - indicator.getHeight() - card.dp(2);
        indicatorMotion = SegmentedBar.positionIndicator(indicator, x, y, animate, false, indicatorMotion);
        indicator.setAlpha(1f);
        captions.forEach((id, label) -> label.setTextColor(id.equals(active)
                ? Theme.EMPHASIZE_TEXT_COLOR : Theme.NORMAL_TEXT_COLOR));
        int center = Math.max(0, card.getLeft() - (strip.getWidth() - card.getWidth()) / 2);
        if (!animate) strip.scrollTo(center, 0);
        else if (card.getLeft() < strip.getScrollX() || card.getRight() > strip.getScrollX() + strip.getWidth())
            strip.smoothScrollTo(center);
    }

    private static void wheel(HorizontalScrollView strip) {
        strip.setSmoothScrollingEnabled(true);
        strip.setOnGenericMotionListener((v, event) -> {
            if (event.getAction() != MotionEvent.ACTION_SCROLL || event.isShiftPressed()
                    || event.getAxisValue(MotionEvent.AXIS_HSCROLL) != 0) return false;
            float delta = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (delta == 0 || !strip.canScrollHorizontally(delta > 0 ? -1 : 1)) return false;
            // Delegate both wheel flings and fractional trackpad scrolling to ModernUI.
            MotionEvent horizontal = event.copy();
            try {
                horizontal.setAxisValue(MotionEvent.AXIS_HSCROLL, delta);
                return strip.onGenericMotionEvent(horizontal);
            } finally {
                horizontal.recycle();
            }
        });
    }

    private String active;
    private QuickControls controls;
    private PresetDraft pendingSave;
    private HudPresetRepository pendingSaveOwner;
    private final Runnable saveTask = this::flushPendingSave;
    private final java.util.Map<String, TextView> captions = new java.util.HashMap<>();
    private final java.util.Map<String, PresetPreview> previews = new java.util.HashMap<>();

    public boolean canEdit() {
        return !fallback && repo.writable(active) && active.equals(config.getActiveLayout());
    }

    public void resize(float scale) {
        if (controls != null) controls.resize(scale);
    }

    static String tr(String key, Object... args) {
        return I18n.get("music_hud.config.preset." + key, args);
    }

    public PresetBrowser(LinearLayout content, Runnable openEditor, Runnable changed) {
        this.content = content;
        this.openEditor = openEditor;
        this.changed = changed;
        widgets = new HudEditorWidgets(content);
        browser = new LinearLayout(content.getContext());
        browser.setOrientation(LinearLayout.VERTICAL);
        content.addView(browser, MATCH_PARENT, WRAP_CONTENT);
        details = new LinearLayout(content.getContext());
        details.setOrientation(LinearLayout.VERTICAL);
        content.addView(details, MATCH_PARENT, WRAP_CONTENT);
        refresh(new HudPresetRepository());
    }

    public void refresh(HudPresetRepository repository) {
        flushPendingSave();
        repo = repository;
        String requested = config.getActiveLayout();
        var info = repo.info(requested);
        active = repo.effective(requested).uuid();
        fallback = info == null || !active.equals(info.uuid());
        if (!fallback && !active.equals(requested)) {
            config.setActiveLayout(active);
            config.save();
        }
        build();
    }

    private boolean refreshPending;
    private final Runnable refreshChildren = () -> {
        refreshPending = false;
        for (Info child : repo.descendants(active)) {
            PresetPreview preview = previews.get(child.uuid());
            if (preview == null) continue;
            try {
                preview.update(repo.resolve(child.uuid()).document());
                preview.setVisibility(View.VISIBLE);
            } catch (RuntimeException invalid) {
                preview.setVisibility(View.INVISIBLE);
            }
        }
    };

    private void build() {
        browser.removeCallbacks(refreshChildren);
        refreshPending = false;
        int current = ++generation;
        if (indicatorMotion != null) indicatorMotion.cancel();
        indicatorMotion = null;
        cards.clear();
        indicator = null;
        strip = null;
        controls = null;
        previews.clear();
        captions.clear();
        browser.removeAllViews();
        var header = widgets.toolbarRow(browser);
        var title = widgets.category(tr("presets"));
        title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        var folder = widgets.iconButton("folder_open", tr("openFolder"), v -> {
            try {
                Util.getPlatform().openFile(repo.ensureDirectory().toFile());
            } catch (IOException | SecurityException ex) {
                error(tr("folderError"));
            }
        });
        header.addView(folder);
        var add = widgets.iconButton("plus", tr("EMPTY"), v -> create(repo, active, Creation.EMPTY));
        header.addView(add);

        LinearLayout row = new LinearLayout(content.getContext());
        strip = new HorizontalScrollView(content.getContext());
        row.setClipChildren(false);
        FrameLayout track = new FrameLayout(content.getContext());
        strip.addView(track, WRAP_CONTENT, WRAP_CONTENT);
        track.addView(row, WRAP_CONTENT, WRAP_CONTENT);
        indicator = new View(content.getContext());
        ShapeDrawable pill = new ShapeDrawable();
        pill.setCornerRadius(indicator.dp(2));
        pill.setColor(Theme.EMPHASIZE_TEXT_COLOR);
        indicator.setBackground(pill);
        indicator.setAlpha(0f);
        track.addView(indicator, indicator.dp(32), indicator.dp(3));
        strip.setHorizontalScrollBarEnabled(false);
        wheel(strip);
        browser.addView(strip, MATCH_PARENT, WRAP_CONTENT);
        for (Info info : repo.list()) {
            PresetDraft draft;
            try {
                draft = repo.resolve(info.uuid());
            } catch (RuntimeException invalid) {
                browser.addView(widgets.labelView(info.name() + " — " + tr("error")));
                if (info.uuid().equals(active)) add.setEnabled(false);
                continue;
            }
            var card = new LinearLayout(content.getContext());
            card.setOrientation(LinearLayout.VERTICAL);
            int pad = card.dp(6);
            boolean selected = info.uuid().equals(active);
            cards.put(info.uuid(), card);
            card.setClipChildren(false);
            InsetBackgroundFactory.builder().backgroundColor(Theme.GHOST_BUTTON_STATES)
                    .cornerRadius(card.dp(6)).inset(card.dp(1)).build().applyBackgroundTo(card);
            PresetPreview preview = new PresetPreview(card.getContext(), draft.document());
            previews.put(info.uuid(), preview);
            card.addView(preview, MATCH_PARENT, card.dp(54));
            TextView label = widgets.labelView(info.name());
            captions.put(info.uuid(), label);
            label.setSingleLine(true);
            label.setTextColor(selected ? Theme.EMPHASIZE_TEXT_COLOR : Theme.NORMAL_TEXT_COLOR);
            card.addView(label, MATCH_PARENT, WRAP_CONTENT);
            card.setPadding(pad, pad, pad, card.dp(9));
            Tooltip.attach(card, cardTooltip(info));
            card.setOnClickListener(v -> {
                if (preview.getVisibility() == View.VISIBLE) activate(info.uuid(), false);
                else error();
            });
            card.setOnContextClickListener(v -> {
                menu(v, info.uuid());
                return true;
            });
            var params = new LinearLayout.LayoutParams(card.dp(120), WRAP_CONTENT);
            params.setMargins(0, 0, pad, pad);
            row.addView(card, params);
        }
        OneShotPreDrawListener.add(browser, () -> {
            if (generation == current) positionSelection(false);
        });
        buildDetails();
    }

    private void buildDetails() {
        controls = null;
        details.removeAllViews();
        PresetDraft draft;
        try {
            draft = repo.resolve(active);
        } catch (RuntimeException invalid) {
            details.addView(widgets.labelView(tr("error")));
            return;
        }
        if (fallback) {
            details.addView(widgets.labelView(tr("missing")));
            return;
        }
        nameRow(details, repo, active, this);
        if (!repo.writable(active)) {
            details.addView(widgets.labelView(tr("invalidOverride")));
            return;
        }
        HudPresetRepository owner = repo;
        if (!draft.quick().isEmpty()) {
            var params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            if (draft.child()) params.topMargin = widgets.dp(8);
            details.addView(widgets.category(tr("quick")), params);
        }
        controls = new QuickControls(details, draft, next -> {
            if (owner != repo || !active.equals(next.uuid()) || !owner.canSave(next)) {
                error();
                return false;
            }
            schedulePendingSave(next, owner);
            scene.applyDocument(owner, next.document());
            PresetPreview preview = previews.get(active);
            if (preview != null) preview.update(next.document());
            browser.removeCallbacks(refreshChildren);
            refreshPending = true;
            browser.postDelayed(refreshChildren, 150);
            changed.run();
            return true;
        });
        TextView edit = widgets.textButton(content.getContext(), "", widgets.ghostBackground);
        edit.setMinimumHeight(edit.dp(36));
        edit.setTextColor(Theme.NORMAL_TEXT_COLOR);
        edit.setText(I18n.get("music_hud.config.layout.editor.open"));
        edit.setOnClickListener(v -> {
            View focus = details.findFocus();
            if (focus != null) focus.clearFocus();
            content.post(() -> {
                flushPendingSave();
                openEditor.run();
            });
        });
        details.addView(edit, MATCH_PARENT, WRAP_CONTENT);
    }

    private void schedulePendingSave(PresetDraft draft, HudPresetRepository owner) {
        pendingSave = draft;
        pendingSaveOwner = owner;
        browser.removeCallbacks(saveTask);
        browser.postDelayed(saveTask, SAVE_DEBOUNCE_MS);
    }

    public void flushPendingSave() {
        if (browser != null) {
            browser.removeCallbacks(saveTask);
        }
        PresetDraft draft = pendingSave;
        HudPresetRepository owner = pendingSaveOwner;
        pendingSave = null;
        pendingSaveOwner = null;
        if (draft == null) {
            return;
        }
        if (owner != repo || !active.equals(draft.uuid()) || !owner.save(draft)) {
            if (content.isAttachedToWindow()) {
                error();
            }
        }
    }

    private String cardTooltip(Info info) {
        if (info.parent() == null) {
            return info.name();
        } else {
            Info infoed = repo.info(info.parent());
            if (infoed != null) {
                return info.name() + "\n" + tr("parent", infoed.name());
            } else {
                return "";
            }
        }
    }

    private void refreshName(String id) {
        TextView caption = captions.get(id);
        if (caption != null) caption.setText(repo.info(id).name());
        cards.forEach((uuid, card) -> {
            Info info = repo.info(uuid);
            if (info != null && (id.equals(uuid) || id.equals(info.parent()))) {
                Tooltip.attach(card, cardTooltip(info));
            }
        });
    }

    static TextView nameRow(LinearLayout parent, HudPresetRepository repo, String id,
                            PresetBrowser browser) {
        var w = new HudEditorWidgets(parent);
        var info = repo.info(id);
        if (info == null) return null;
        var row = w.toolbarRow(parent);
        var params = new LinearLayout.LayoutParams(0, w.dp(30), 1);
        if (info.builtin() || !repo.writable(id)) {
            TextView label = w.labelView(info.builtin() ? info.name() + "  " + tr("builtin") : info.name());
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(label, params);
        } else {
            var input = new EditText(parent.getContext());
            HudEditorWidgets.styleInput(input);
            input.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            input.setHint(tr("rename"));
            input.setText(info.name());
            QuickControls.onSubmit(input, text -> {
                Info current = repo.info(id);
                if (current == null) return;
                String name = text.strip();
                if (name.isEmpty() || name.equals(current.name())) {
                    input.setText(current.name());
                } else if (repo.rename(id, name)) {
                    input.setText(name);
                    if (browser != null && browser.repo == repo) browser.refreshName(id);
                } else {
                    input.setText(current.name());
                    showError(parent.getContext(), tr("error"));
                }
            });
            row.addView(input, params);
        }
        if (browser != null) {
            row.addView(w.iconButton("ellipsis", null, v -> browser.menu(v, id)));
        }
        if (info.parent() == null) return null;
        Info infoed = repo.info(info.parent());
        TextView inherited = null;
        if (infoed != null) {
            inherited = w.labelView(tr("parent", infoed.name()));
            parent.addView(inherited);
        }
        return inherited;
    }

    private void activate(String id, boolean rebuildCards) {
        View focus = details.findFocus();
        if (focus != null) focus.clearFocus();
        flushPendingSave();
        try {
            repo.resolve(id);
        } catch (RuntimeException invalid) {
            error();
            return;
        }
        if (!rebuildCards && refreshPending) {
            browser.removeCallbacks(refreshChildren);
            refreshChildren.run();
        }
        config.setActiveLayout(id);
        config.save();
        active = id;
        fallback = false;
        scene.refreshStyle(repo);
        if (rebuildCards) {
            build();
        } else {
            positionSelection(true);
            buildDetails();
        }
        changed.run();
    }

    private void create(HudPresetRepository owner, String id, Creation mode) {
        flushPendingSave();
        Info source = owner.info(id);
        if (owner != repo || source == null) { error(); return; }
        String uuid = owner.create(id, mode, tr(mode.name() + "Name", source.name()));
        if (uuid == null) { error(); return; }
        boolean blank = mode == Creation.EMPTY;
        activate(uuid, true);
        if (blank) content.post(openEditor);
    }

    private void menu(View anchor, String id) {
        View focus = details.findFocus();
        if (focus != null) focus.clearFocus();
        HudPresetRepository owner = repo;
        Info info = owner.info(id);
        if (info == null) return;
        var menu = new AnchoredMenu(anchor);
        menu.item(tr("CHILD"), () -> create(owner, info.uuid(), Creation.CHILD));
        menu.item(tr("COPY"), () -> create(owner, info.uuid(), Creation.COPY));
        if (info.builtin() ? info.shadow() : info.parent() != null) {
            menu.item(tr("reset"), () -> confirm(info, "reset"));
            if (!info.builtin()) menu.item(tr("detach"), () -> confirm(info, "detach"));
        }
        if (!info.builtin()) menu.item(tr("delete"), () -> confirm(info, "delete"));
        menu.show();
    }

    private void confirm(Info info, String action) {
        flushPendingSave();
        HudPresetRepository owner = repo;
        var buttons = new ArrayList<Modal.ActionButton>();
        buttons.add(new Modal.ActionButton(tr("cancel"), (b, m) -> m.dismiss()));
        var children = repo.descendants(info.uuid());
        boolean dependencies = action.equals("delete") && !children.isEmpty();
        StringBuilder message = new StringBuilder(tr(action + "Confirm", info.name()));
        if (dependencies) {
            message.append("\n").append(tr("affected", children.size()));
            for (Info i : children.stream().limit(6).toList()) message.append("\n").append(i.name());
            buttons.add(new Modal.ActionButton(tr(info.parent() == null ? "independent" : "relink"), (b, m) -> {
                m.dismiss();
                finish(info, owner == repo && repo.delete(info.uuid(), false));
            }));
        }
        buttons.add(new Modal.ActionButton(tr(dependencies ? "cascade" : action), (b, m) -> {
            m.dismiss();
            finish(info, owner == repo && (action.equals("delete") ? repo.delete(info.uuid(), true)
                    : repo.reset(info.uuid(), action.equals("detach"))));
        }));
        irreversible(content.getContext(), tr(action), message.toString(), buttons.toArray(Modal.ActionButton[]::new)).show();
    }

    static Modal irreversible(Context context, String title, String message, Modal.ActionButton... buttons) {
        var body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(Modal.scrollable(Modal.text(context, message, Theme.NORMAL_TEXT_COLOR)), MATCH_PARENT, WRAP_CONTENT);
        var warning = Modal.text(context, tr("irreversible"), Theme.WARN_TEXT_COLOR);
        warning.setPadding(0, warning.dp(4), 0, 0);
        body.addView(warning, MATCH_PARENT, WRAP_CONTENT);
        return Modal.titled(context, title, body, buttons);
    }

    private void finish(Info info, boolean success) {
        if (!success) { error(); return; }
        if (fallback) {
            refresh(repo);
            scene.refreshStyle(repo);
            return;
        }
        activate(repo.info(active) != null ? active : info.parent() != null ? info.parent() :
                Objects.requireNonNull(repo.info(HudPresetRepository.DEFAULT_ID)).uuid(), true);
    }

    private void error() {
        error(tr("error"));
    }

    private void error(String message) {
        showError(content.getContext(), message);
    }

    private static void showError(Context context, String message) {
        var body = Modal.text(context, message, Theme.ERROR_TEXT_COLOR);
        Modal.titled(context, tr("errorTitle"), Modal.scrollable(body),
                new Modal.ActionButton(tr("back"), (b, m) -> m.dismiss())).show();
    }
}
