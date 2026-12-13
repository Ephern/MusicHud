package indi.etern.musichud.client.ui.pages;

import icyllis.modernui.R;
import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.BuiltinIconDrawable;
import icyllis.modernui.graphics.drawable.StateListDrawable;
import icyllis.modernui.mc.ConfigItem;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.PreferencesFragment;
import icyllis.modernui.util.StateSet;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.api.AutoConnectServerFilterType;
import indi.etern.musichud.beans.login.ClientUserDataStore;
import indi.etern.musichud.beans.option.MultichannelMode;
import indi.etern.musichud.beans.option.ScrobbleOption;
import indi.etern.musichud.client.services.ConnectionManager;
import indi.etern.musichud.client.ui.Theme;
import indi.etern.musichud.client.ui.components.modals.Modal;
import indi.etern.musichud.client.ui.components.options.AdaptiveFloatOption;
import indi.etern.musichud.client.ui.components.options.AdaptiveIntegerOption;
import indi.etern.musichud.client.ui.components.options.QualityPriorityOption;
import indi.etern.musichud.client.ui.screen.HudConfigFragment;
import indi.etern.musichud.client.ui.screen.HudConfigScreen;
import indi.etern.musichud.client.ui.screen.MainFragment;
import indi.etern.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.etern.musichud.client.utils.ui.PanelStyle;
import indi.etern.musichud.connection.ConnectionStateMachine;
import indi.etern.musichud.interfaces.ClientConfig;
import indi.etern.musichud.interfaces.IClientLoginService;
import indi.etern.musichud.interfaces.ServerConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.apache.commons.lang3.Range;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

@SuppressWarnings("UnstableApiUsage")
public class ConfigView extends LinearLayout {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private static final ServerConfig serverConfig = ServerConfig.getInstance();
    private final ConnectionManager connectionManager = ConnectionManager.getInstance();

    public ConfigView(Context context) {
        super(context);
        var baseParams = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        setLayoutParams(baseParams);

        var scrollView = new ScrollView(context);
        scrollView.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        scrollView.setFillViewport(true);
        addView(scrollView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        var baseTransition = new LayoutTransition();
        baseTransition.enableTransitionType(LayoutTransition.CHANGING);
        view.setLayoutTransition(baseTransition);
        scrollView.addView(view, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        view.addView(new View(context), new LayoutParams(MATCH_PARENT, dp(20)));

        var commonCategory = createPanelCategory(view, I18n.get(MusicHud.MOD_ID + ".config.category.common"));
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enable"),
                clientConfig::getEnable,
                clientConfig::setEnable)
                .setDefaultValue(clientConfig.getDefaultEnable())
                .setOnChanged(() -> {
                    if (clientConfig.getEnable()) {
                        connectionManager.connectAsPrevious();
                    } else {
                        connectionManager.disconnect();
                    }
                    MuiModApi.postToUiThread(MainFragment::refresh);
                })
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.showTranslatedCnLyrics"),
                clientConfig::getShowTranslatedCnLyrics,
                clientConfig::setShowTranslatedCnLyrics)
                .setDefaultValue(clientConfig.getDefaultShowTranslatedCnLyrics())
                .setOnChanged(MainFragment::refreshLyricViews)
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.enableLyricBlur"),
                clientConfig::getEnableLyricBlur,
                clientConfig::setEnableLyricBlur)
                .setDefaultValue(clientConfig.getDefaultEnableLyricBlur())
                .setOnChanged(MainFragment::refreshLyricViews)
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.disableVanillaMusicWhilePlaying"),
                clientConfig::getDisableVanillaMusic,
                clientConfig::setDisableVanillaMusic)
                .setDefaultValue(clientConfig.getDefaultDisableVanillaMusic())
                .create(commonCategory);
        new PreferencesFragment.BooleanOption(context,
                I18n.get(MusicHud.MOD_ID + ".config.common.mixWithVanillaSoundVolume"),
                clientConfig::getMixWithVanillaSoundVolume,
                clientConfig::setMixWithVanillaSoundVolume)
                .setDefaultValue(clientConfig.getDefaultMixWithVanillaSoundVolume())
                .setOnChanged(MainFragment::refreshCoverScale)
                .create(commonCategory);
        new AdaptiveIntegerOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.soundVolumeInterval"),
                clientConfig::getSoundVolumeInterval,
                clientConfig::setSoundVolumeInterval)
                .setRange(1, 100)
                .setDefaultValue(clientConfig.getDefaultSoundVolumeInterval())
                .create(commonCategory);
        new QualityPriorityOption(
                context,
                clientConfig::getQualityPriority,
                priority -> {
                    clientConfig.setQualityPriority(priority);
                    clientConfig.save();
                },
                () -> {
                })
                .create(commonCategory);
        MultichannelMode[] multichannelModes = {MultichannelMode.PREFER_DISCRETE, MultichannelMode.FORCE_DOWNMIX};
        List<MultichannelMode> multichannelModesList = Arrays.stream(multichannelModes).toList();
        new PreferencesFragment.DropDownOption<>(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.multichannelMode"),
                multichannelModes,
                multichannelModesList::indexOf,
                clientConfig::getMultichannelMode,
                clientConfig::setMultichannelMode)
                .setDefaultValue(clientConfig.getDefaultMultichannelMode())
                .create(commonCategory);
        ScrobbleOption[] scrobbleOptions = {ScrobbleOption.NONE, ScrobbleOption.ONLY_SELF, ScrobbleOption.ALL};
        List<ScrobbleOption> scrobbleOptionsList = Arrays.stream(scrobbleOptions).toList();
        new PreferencesFragment.DropDownOption<>(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.scrobbleOption"),
                scrobbleOptions,
                scrobbleOptionsList::indexOf,
                clientConfig::getScrobbleOption,
                clientConfig::setScrobbleOption)
                .setDefaultValue(clientConfig.getDefaultScrobbleOption())
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.guiBackgroundFluidOpacity"),
                clientConfig::getGuiBackgroundFluidOpacity,
                clientConfig::setGuiBackgroundFluidOpacity)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultGuiBackgroundFluidOpacity())
                .create(commonCategory);
        new AdaptiveIntegerOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.guiBackgroundBlurRadius"),
                clientConfig::getGuiBackgroundBlurRadius,
                clientConfig::setGuiBackgroundBlurRadius)
                .setRange(0, 1024)
                .setDefaultValue(clientConfig.getDefaultGuiBackgroundBlurRadius())
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.guiBackgroundSamplingBlackOverlay"),
                clientConfig::getGuiBackgroundSamplingBlackOverlay,
                clientConfig::setGuiBackgroundSamplingBlackOverlay)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultGuiBackgroundSamplingBlackOverlay())
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.panelOpacity"),
                clientConfig::getPanelOpacity,
                clientConfig::setPanelOpacity)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultPanelOpacity())
                .setOnChanged(this::refreshPanelStyles)
                .create(commonCategory);
        new AdaptiveFloatOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.common.panelBrightness"),
                clientConfig::getPanelBrightness,
                clientConfig::setPanelBrightness)
                .setRange(0, 1, 100)
                .setDefaultValue(clientConfig.getDefaultPanelBrightness())
                .setOnChanged(this::refreshPanelStyles)
                .create(commonCategory);
        var transition1 = new LayoutTransition();
        transition1.enableTransitionType(LayoutTransition.CHANGING);
        commonCategory.setLayoutTransition(transition1);

        Button openHudConfigButton = new Button(context);
        openHudConfigButton.setText(I18n.get(MusicHud.MOD_ID + ".config.openHudConfig"));
        openHudConfigButton.setTextColor(Theme.PRIMARY_COLOR);
        openHudConfigButton.setTextSize(14);
        InsetBackgroundFactory openHudBgFactory = InsetBackgroundFactory.builder().inset(0).cornerRadius(dp(8)).build();
        openHudBgFactory.applyBackgroundTo(openHudConfigButton);
        openHudConfigButton.setOnClickListener((v) -> {
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.execute(() -> minecraft.setScreen(HudConfigScreen.createScreen(
                    new HudConfigFragment(),
                    minecraft.screen,
                    I18n.get(MusicHud.MOD_ID + ".config.hudScreenTitle"))));
        });
        commonCategory.addView(openHudConfigButton, new LayoutParams(MATCH_PARENT, dp(40)));
        view.addView(commonCategory);

        var credentialsCategory = createPanelCategory(view, I18n.get(MusicHud.MOD_ID + ".config.category.credentials"));
        {
            TextView credentialsPath = new TextView(context);
            credentialsPath.setTextSize(Theme.TEXT_SIZE_NORMAL);
            credentialsPath.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            Runnable refreshCredentialsPath = () -> credentialsPath.setText(
                    I18n.get(MusicHud.MOD_ID + ".config.credentials.path")
                            .replace("{path}", ClientUserDataStore.activeDirectory().toString()));
            refreshCredentialsPath.run();

            final Switch[] toggleSwitch = {null};
            final boolean[] suppressToggle = {false};
            final Consumer<Boolean> setToggleSilently = checked -> {
                Switch switchView = toggleSwitch[0];
                if (switchView == null) {
                    return;
                }
                suppressToggle[0] = true;
                try {
                    switchView.setChecked(checked);
                } finally {
                    suppressToggle[0] = false;
                }
            };

            var globalCredentialsOption = new PreferencesFragment.BooleanOption(
                    context,
                    I18n.get(MusicHud.MOD_ID + ".config.credentials.useGlobal"),
                    clientConfig::getUseGlobalCredentials,
                    enabled -> {
                        if (suppressToggle[0]) {
                            return;
                        }
                        if (enabled) {
                            if (!ClientUserDataStore.setGlobalStorageEnabled(true, false)) {
                                setToggleSilently.accept(false);
                                return;
                            }
                            refreshCredentialsPath.run();
                            if (ConnectionStateMachine.getState()
                                    == ConnectionStateMachine.ConnectionState.CONNECTED) {
                                IClientLoginService.getInstance().loginToServer();
                            }
                        } else if (!ClientUserDataStore.globalCredentialsExist()) {
                            if (ClientUserDataStore.setGlobalStorageEnabled(false, false)) {
                                refreshCredentialsPath.run();
                            } else {
                                setToggleSilently.accept(true);
                            }
                        } else {
                            showClearGlobalCredentialsModal(context,
                                    () -> {
                                        if (ClientUserDataStore.setGlobalStorageEnabled(false, true)) {
                                            refreshCredentialsPath.run();
                                        } else {
                                            setToggleSilently.accept(true);
                                        }
                                    },
                                    () -> {
                                        if (ClientUserDataStore.setGlobalStorageEnabled(false, false)) {
                                            refreshCredentialsPath.run();
                                        } else {
                                            setToggleSilently.accept(true);
                                        }
                                    },
                                    () -> setToggleSilently.accept(true));
                        }
                    });
            globalCredentialsOption.setDefaultValue(clientConfig.getDefaultUseGlobalCredentials());
            LinearLayout toggleRow = globalCredentialsOption.create(credentialsCategory);
            toggleSwitch[0] = toggleRow.findViewById(R.id.button1);

            LinearLayout credentialsInfoRow = new LinearLayout(context);
            credentialsInfoRow.setOrientation(LinearLayout.HORIZONTAL);
            credentialsInfoRow.setGravity(Gravity.LEFT);
            credentialsInfoRow.setVerticalGravity(Gravity.CENTER);
            credentialsInfoRow.setMinimumHeight(dp(40));
            LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(dp(6), 0, dp(6), 0);
            credentialsCategory.addView(credentialsInfoRow, params);

            Button openCredentialsDirButton = new Button(context);
            openCredentialsDirButton.setText(I18n.get(MusicHud.MOD_ID + ".button.openCredentialsDir"));
            openCredentialsDirButton.setTextColor(Theme.PRIMARY_COLOR);
            openCredentialsDirButton.setTextSize(14);
            InsetBackgroundFactory credentialsDirBackground = InsetBackgroundFactory.builder()
                    .inset(0).cornerRadius(dp(4))
                    .padding(new InsetBackgroundFactory.Padding(dp(8), dp(4), dp(8), dp(4))).build();
            credentialsDirBackground.applyBackgroundTo(openCredentialsDirButton);
            openCredentialsDirButton.setOnClickListener(v -> {
                Path dir = ClientUserDataStore.activeDirectory();
                try {
                    Files.createDirectories(dir);
                } catch (IOException ignored) {
                }
                Util.getPlatform().openFile(dir.toFile());
            });

            credentialsInfoRow.addView(credentialsPath, new LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
            LayoutParams openButtonParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            openButtonParams.setMargins(dp(8), 0, 0, 0);
            credentialsInfoRow.addView(openCredentialsDirButton, openButtonParams);
        }
        view.addView(credentialsCategory);

        var multiplayerCategory = createPanelCategory(view, I18n.get(MusicHud.MOD_ID + ".config.category.externalServer"));
        new PreferencesFragment.BooleanOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.autoConnect"),
                clientConfig::getEnableAutoConnect,
                clientConfig::setEnableAutoConnect)
                .setDefaultValue(clientConfig.getDefaultEnableAutoConnect())
                .create(multiplayerCategory);

        AutoConnectServerFilterType[] filterTypes = {AutoConnectServerFilterType.BLACK_LIST, AutoConnectServerFilterType.WHITE_LIST};
        List<AutoConnectServerFilterType> filterTypeList = Arrays.stream(filterTypes).toList();
        new PreferencesFragment.DropDownOption<>(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.externalServer.serverFilterType"),
                filterTypes,
                filterTypeList::indexOf,
                clientConfig::getConnectServerFilterType,
                clientConfig::setConnectServerFilterType)
                .setDefaultValue(clientConfig.getDefaultConnectServerFilterType())
                .create(multiplayerCategory);

        LinearLayout blackList = PreferencesFragment.createStringListOption(
                context,
                MusicHud.MOD_ID + ".config.externalServer.blackList",
                new ConfigItem<>() {
                    @Override
                    public List<String> getPath() {
                        return List.of(MusicHud.MOD_ID, "config", "externalServer", "blackList");
                    }

                    @Override
                    public void set(List<? extends String> value) {
                        //noinspection unchecked
                        clientConfig.setBlackList((List<String>) value);
                    }

                    @Override
                    public List<? extends String> getDefault() {
                        return List.of();
                    }

                    @Override
                    public @Nullable Range<List<? extends String>> getRange() {
                        return null;
                    }

                    @Override
                    public List<? extends String> get() {
                        return clientConfig.getBlackList();
                    }
                }, clientConfig::save);
        LinearLayout whiteList = PreferencesFragment.createStringListOption(
                context,
                MusicHud.MOD_ID + ".config.externalServer.whiteList",
                new ConfigItem<>() {
                    @Override
                    public List<String> getPath() {
                        return List.of(MusicHud.MOD_ID, "config", "externalServer", "whiteList");
                    }

                    @Override
                    public void set(List<? extends String> value) {
                        //noinspection unchecked
                        clientConfig.setWhiteList((List<String>) value);
                    }

                    @Override
                    public List<? extends String> getDefault() {
                        return List.of();
                    }

                    @Override
                    public @Nullable Range<List<? extends String>> getRange() {
                        return null;
                    }

                    @Override
                    public List<? extends String> get() {
                        return clientConfig.getWhiteList();
                    }
                }, clientConfig::save);
        multiplayerCategory.addView(blackList);
        multiplayerCategory.addView(whiteList);
        view.addView(multiplayerCategory);

        var integratedServerCategory = createPanelCategory(view, I18n.get(MusicHud.MOD_ID + ".config.category.integratedServer"));
        view.addView(integratedServerCategory, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        new AdaptiveFloatOption(
                context,
                I18n.get(MusicHud.MOD_ID + ".config.integratedServer.pusherVoteAdditionalRate"),
                serverConfig::getPusherVoteAdditionalRate,
                serverConfig::setPusherVoteAdditionalRate)
                .setRange(0, 1)
                .setDefaultValue(serverConfig.getDefaultPusherVoteAdditionalRate())
                .create(integratedServerCategory);

        var debugCategory = createPanelCategory(view, null);
        {
            var transition = new LayoutTransition();
            transition.enableTransitionType(LayoutTransition.CHANGING);
            debugCategory.setLayoutTransition(transition);

            final Button title = new ToggleButton(context, null, R.attr.borderlessButtonStyle);
            title.setText(I18n.get(MusicHud.MOD_ID + ".config.category.debug"));
            title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            {
                var icon = new StateListDrawable();
                icon.addState(new int[]{R.attr.state_checked}, new BuiltinIconDrawable(
                        context.getResources(), BuiltinIconDrawable.KEYBOARD_ARROW_UP
                ));
                icon.addState(StateSet.WILD_CARD, new BuiltinIconDrawable(
                        context.getResources(), BuiltinIconDrawable.KEYBOARD_ARROW_DOWN
                ));
                icon.setTintList(title.getTextColors());
                title.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null);
            }
            title.setOnClickListener(new DebugAccordion(debugCategory));
            debugCategory.addView(title, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        LayoutParams debugParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        debugParams.setMargins(0, dp(6), 0, dp(128));
        view.addView(debugCategory, debugParams);

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                Util.ioPool().execute(() -> {
                    clientConfig.save();
                    serverConfig.save();
                });
            }
        });
    }

    private LinearLayout createPanelCategory(LinearLayout parent, String name) {
        LinearLayout category = PreferencesFragment.createCategoryList(parent, name);
        PanelStyle.applyDynamically(category, category.dp(12), null,
                InsetBackgroundFactory.BackdropBlur.NONE);
        return category;
    }

    private static void showClearGlobalCredentialsModal(Context context, Runnable onDelete, Runnable onKeep, Runnable onCancel) {
        TextView title = new TextView(context);
        title.setTextSize(Theme.TEXT_SIZE_LARGER);
        title.setText(I18n.get(MusicHud.MOD_ID + ".modal.clearGlobalCredentials.title"));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        TextView message = new TextView(context);
        message.setTextSize(Theme.TEXT_SIZE_NORMAL);
        message.setTextColor(Theme.NORMAL_TEXT_COLOR);
        message.setText(I18n.get(MusicHud.MOD_ID + ".modal.clearGlobalCredentials.warning")
                .replace("{path}", ClientUserDataStore.globalPath().toAbsolutePath().toString()));
        content.addView(message);

        final boolean[] decided = {false};
        Modal modal = new Modal(context, title, content,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.clearGlobalCredentials.button1"),
                        (button, m) -> {
                            decided[0] = true;
                            onDelete.run();
                            m.dismiss();
                        }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.clearGlobalCredentials.button2"),
                        (button, m) -> {
                            decided[0] = true;
                            onKeep.run();
                            m.dismiss();
                        }),
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".modal.clearGlobalCredentials.button3"),
                        (button, m) -> {
                            decided[0] = true;
                            onCancel.run();
                            m.dismiss();
                        }));
        modal.setOnDismissListener(() -> {
            if (!decided[0]) {
                onCancel.run();
            }
        });
        modal.show();
    }

    private void refreshPanelStyles() {
        PanelStyle.updateDynamicStyles();
    }

    private static final class DebugAccordion implements View.OnClickListener {
        final ViewGroup mParent;
        LinearLayout mContent;

        DebugAccordion(ViewGroup parent) {
            mParent = parent;
        }

        @Override
        public void onClick(View v) {
            if (mContent != null) {
                mContent.setVisibility(mContent.getVisibility() == View.GONE
                        ? View.VISIBLE
                        : View.GONE);
                return;
            }
            addContent();
        }

        private void addContent() {
            var context = mParent.getContext();
            mContent = new LinearLayout(context);
            mContent.setOrientation(LinearLayout.VERTICAL);

            new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.debug.forceGL32Path"),
                    clientConfig::getForceGL32Path,
                    clientConfig::setForceGL32Path)
                    .setDefaultValue(clientConfig.getDefaultForceGL32Path())
                    .create(mContent);

            new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.debug.forceRgba8Fallback"),
                    clientConfig::getForceRgba8Fallback,
                    clientConfig::setForceRgba8Fallback)
                    .setDefaultValue(clientConfig.getDefaultForceRgba8Fallback())
                    .create(mContent);

            new PreferencesFragment.BooleanOption(context,
                    I18n.get(MusicHud.MOD_ID + ".config.debug.logRenderStats"),
                    clientConfig::getDebugLogRenderStats,
                    clientConfig::setDebugLogRenderStats)
                    .setDefaultValue(clientConfig.getDefaultDebugLogRenderStats())
                    .create(mContent);

            var params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(0, mContent.dp(6), 0, 0);
            mParent.addView(mContent, params);
        }
    }
}
