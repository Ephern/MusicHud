package indi.etern.musichud.client.ui.screen;

/*
 * Modified from Modern UI
 */

/*
 * Modern UI.
 * Copyright (C) 2019-2023 BloCamLimb. All rights reserved.
 *
 * Modern UI is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * Modern UI is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with Modern UI. If not, see <https://www.gnu.org/licenses/>.
 */

import icyllis.modernui.fragment.Fragment;
import icyllis.modernui.mc.MuiScreen;
import icyllis.modernui.mc.ScreenCallback;
import icyllis.modernui.mc.UIManager;
import indi.etern.musichud.client.ui.hud.scene.HudScene;
import indi.etern.musichud.client.ui.render.HudEditorCapture;
import indi.etern.musichud.client.ui.render.RenderRuntime;
import indi.etern.musichud.client.ui.render.VanillaSceneGraphics;
import indi.etern.musichud.client.ui.render.gpu.HudEditorBackground;
import indi.etern.musichud.client.ui.render.gpu.SceneCapture;
import indi.etern.musichud.client.ui.render.gpu.SceneGpuContext;
import indi.etern.musichud.client.ui.render.gpu.SceneRetirement;
import lombok.Getter;
import lombok.NonNull;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Transparent screen for editing HUD
 */
@SuppressWarnings("UnstableApiUsage")
public class HudConfigScreen extends Screen implements MuiScreen {
    private final UIManager mHost;
    @Nullable
    private final Screen mPrevious;
    private final HudConfigFragment mFragment;
    @Nullable
    private final ScreenCallback mCallback;
    private SceneCapture capture;
    private SceneGpuContext captureOwner;
    private int captureWidth;
    private int captureHeight;
    @Getter
    private static volatile boolean visible = false;

    HudConfigScreen(UIManager host, HudConfigFragment fragment,
                    @Nullable ScreenCallback callback, @Nullable Screen previous,
                    @Nullable CharSequence title) {
        super(title == null || title.isEmpty()
                ? CommonComponents.EMPTY
                : Component.literal(title.toString()));
        mHost = host;
        mPrevious = previous;
        mFragment = Objects.requireNonNull(fragment);
        mCallback = callback != null ? callback : fragment;
    }

    public static HudConfigScreen createScreen(@NonNull HudConfigFragment fragment,
                                               @Nullable Screen previousScreen,
                                               @Nullable CharSequence title) {
        return new HudConfigScreen(UIManager.getInstance(),
                fragment, null, previousScreen, title);
    }

    @Override
    protected void init() {
        super.init();
        visible = true;
        mHost.initScreen(this);
    }

    @Override
    public void extractBackground(@NonNull GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float deltaTick) {
        if (mFragment.ownsHudPreview()) {
            renderEditorPreview(guiGraphics, deltaTick);
        } else if (minecraft != null && minecraft.level == null) {
            this.extractPanorama(guiGraphics, deltaTick);
            guiGraphics.nextStratum();
            RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(guiGraphics), HudScene.getInstance());
        }
    }

    public void capturePreview() {
        if (minecraft.screen != this) return;
        try {
            captureBackground(RenderRuntime.getInstance().gpu());
        } catch (RuntimeException | LinkageError failure) {
            mFragment.background.discard();
            indi.etern.musichud.MusicHud.getLogger(HudConfigScreen.class)
                    .debug("While capturing the HUD configuration background", failure);
        }
    }

    private void captureBackground(SceneGpuContext gpu) {
        var source = gpu.mainColorSource();
        if (source == null || source.width() <= 0 || source.height() <= 0) {
            mFragment.background.discard();
            return;
        }
        // A pending UI recording may still sample the old target after a resize.
        if (captureOwner != gpu || captureWidth != source.width() || captureHeight != source.height()) {
            releaseBackground();
            capture = new SceneCapture();
            captureOwner = gpu;
            captureWidth = source.width();
            captureHeight = source.height();
        }
        var region = new SceneCapture.Region(0, 0, captureWidth, captureHeight);
        var texture = capture.capture(gpu, source, region, 1);
        mFragment.background.publish(texture);
        mFragment.capturedRoot = texture == null || mFragment.ownsHudPreview()
                ? null : HudScene.getInstance().getRenderedRoot();
    }

    private void releaseBackground() {
        mFragment.background.discard();
        if (capture != null) {
            SceneRetirement.retire(capture::release);
            capture = null;
            captureOwner = null;
        }
    }

    /** Editor pass: dim, then the HUD itself so it stays crisp above the dim. */
    private void renderEditorPreview(GuiGraphicsExtractor guiGraphics, float deltaTick) {
        if (minecraft != null && minecraft.level == null) {
            this.extractPanorama(guiGraphics, deltaTick);
        }
        guiGraphics.fill(0, 0, width, height, Math.round(153 * mFragment.editorDim) << 24);
        guiGraphics.nextStratum();
        HudScene scene = HudScene.getInstance();
        // No canvas scissor here: a zoomed/panned HUD must stay fully visible. The rails are drawn
        // after this background pass, so they still cover whatever the HUD paints underneath them.
        RenderRuntime.getInstance().renderFrame(new VanillaSceneGraphics(guiGraphics), scene::renderOwned);
    }

    @Override
    public void extractRenderState(@NonNull GuiGraphicsExtractor gr, int mouseX, int mouseY, float deltaTick) {
        if (minecraft != null && minecraft.screen == this) {
            try {
                // Split preview and UI ranges so the capture hook sees world, HUD and preview only.
                gr.blurBeforeThisStratum();
                HudEditorCapture.request(this);
            } catch (IllegalStateException ignored) {
                HudEditorCapture.clear(this);
            }
        }
        mHost.render(gr, mouseX, mouseY, deltaTick);
    }

    @Override
    public void removed() {
        super.removed();
        visible = false;
        HudEditorCapture.clear(this);
        HudEditorBackground.detach(mFragment.background);
        releaseBackground();
        mHost.removed(this);
    }

    @Override
    public boolean isPauseScreen() {
        ScreenCallback callback = getCallback();
        return callback == null || callback.isPauseScreen();
    }

    @NonNull
    @Override
    public Screen self() {
        return this;
    }

    @NonNull
    @Override
    public Fragment getFragment() {
        return mFragment;
    }

    @Nullable
    @Override
    public ScreenCallback getCallback() {
        return mCallback;
    }

    @Nullable
    @Override
    public Screen getPreviousScreen() {
        return mPrevious;
    }

    @Override
    public boolean isMenuScreen() {
        return false;
    }

    @Override
    public void onBackPressed() {
        mHost.getOnBackPressedDispatcher().onBackPressed();
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        mHost.onHoverMove(true);
    }

    @Override
    public boolean mouseClicked(@NotNull MouseButtonEvent event, boolean bl) {
        return false;
    }

    @Override
    public boolean mouseReleased(@NotNull MouseButtonEvent event) {
        return false;
    }

    @Override
    public boolean mouseDragged(@NotNull MouseButtonEvent event, double deltaX, double deltaY) {
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        mHost.onScroll(deltaX, deltaY);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key(), scanCode = event.scancode(), modifiers = event.modifiers();
        if (mFragment.handleEditorKeyShortcut(keyCode, modifiers,
                () -> mHost.onKeyPress(keyCode, scanCode, modifiers))) {
            return true;
        }
        mHost.onKeyPress(keyCode, scanCode, modifiers);
        return false;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        mHost.onKeyRelease(event.key(), event.scancode(), event.modifiers());
        return false;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return mHost.onCharTyped((char) event.codepoint());
    }
}
