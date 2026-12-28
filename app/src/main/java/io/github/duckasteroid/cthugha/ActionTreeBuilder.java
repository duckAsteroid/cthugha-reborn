package io.github.duckasteroid.cthugha;

import com.asteroid.duck.opengl.util.renderaction.RenderActionQueue;
import io.github.duckasteroid.cthugha.display.phase.RenderPhase;
import io.github.duckasteroid.cthugha.img.ImagesLibraryNode;
import io.github.duckasteroid.cthugha.map.PaletteActionContext;
import io.github.duckasteroid.cthugha.map.PaletteLibraryNode;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import io.github.duckasteroid.cthugha.params.values.IntegerParameter;
import io.github.duckasteroid.cthugha.quote.QuotesLibraryNode;
import io.github.duckasteroid.cthugha.screenconfig.ScreenConfigLibraryNode;
import io.github.duckasteroid.cthugha.video.VideosLibraryNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * Assembles the full parameter tree onto a {@link JCthugha} root node.
 *
 * <p>Extracted from {@code CthughaWindow.registerDisplayActions()} so that tree wiring
 * can be tested independently of the GL context. The caller supplies a {@link Callbacks}
 * implementation that delegates GL-thread and window-level operations back to the window.</p>
 */
public class ActionTreeBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(ActionTreeBuilder.class);

    /**
     * GL-thread and window-level operations provided by the caller (typically
     * {@code CthughaWindow}).  Methods marked "GL thread" are invoked inside a
     * {@code renderActions.enqueue()} lambda and run on the render thread.
     */
    public interface Callbacks {
        void rebuildTranslateMap();  // GL thread
        void markPaletteDirty();
        void screenshot();           // GL thread
        void startRecording();       // GL thread
        void stopRecording();        // GL thread
        void exitApplication();
    }

    private final JCthugha cthugha;
    private final PaletteActionContext actionContext;
    private final RenderActionQueue renderActions;
    private final BooleanParameter blurEnabled;
    private final IntegerParameter blurKernelSize;
    private final DoubleParameter blurFade;
    private final BooleanParameter fullscreenEnabled;
    private final Callbacks callbacks;
    private final boolean screenCaptureToolbarEnabled;

    private ContainerNode generalGroup;
    private ScreenConfigLibraryNode configsGroup;

    public ActionTreeBuilder(JCthugha cthugha,
                             PaletteActionContext actionContext,
                             RenderActionQueue renderActions,
                             BooleanParameter blurEnabled,
                             IntegerParameter blurKernelSize,
                             DoubleParameter blurFade,
                             BooleanParameter fullscreenEnabled,
                             Callbacks callbacks) {
        this(cthugha, actionContext, renderActions, blurEnabled, blurKernelSize, blurFade, fullscreenEnabled, callbacks, true);
    }

    public ActionTreeBuilder(JCthugha cthugha,
                             PaletteActionContext actionContext,
                             RenderActionQueue renderActions,
                             BooleanParameter blurEnabled,
                             IntegerParameter blurKernelSize,
                             DoubleParameter blurFade,
                             BooleanParameter fullscreenEnabled,
                             Callbacks callbacks,
                             boolean screenCaptureToolbarEnabled) {
        this.cthugha = cthugha;
        this.actionContext = actionContext;
        this.renderActions = renderActions;
        this.blurEnabled = blurEnabled;
        this.blurKernelSize = blurKernelSize;
        this.blurFade = blurFade;
        this.fullscreenEnabled = fullscreenEnabled;
        this.callbacks = callbacks;
        this.screenCaptureToolbarEnabled = screenCaptureToolbarEnabled;
    }

    /**
     * Builds the Wave / Tab / Render / General tab groups and mounts them on the
     * {@link JCthugha} root node.  Must be called exactly once after
     * {@link JCthugha#init} and before the render loop starts.
     *
     * @param phases the ordered list of render phases; each phase registers its own actions
     */
    public void build(List<RenderPhase> phases) {
        // ---- Wave tab: audio-reactive renderers ----
        // A dynamic, ordered list of wave instances (see WaveSystem) — mounted directly, since it
        // is itself the "Wave" tab's root node. Continuous bindings (formerly nested here as
        // "Animation") now live entirely under the top-level "Bindings" node — see
        // cthugha.addChild(cthugha.bindings) below — since they're hidden from the generic remote
        // tree either way (rendered inline on their target leaf instead) and no longer need a
        // Wave-specific home.

        // ---- Tab tab: translation-table generator ----
        ContainerNode tabGroup = new ContainerNode("Tab");
        tabGroup.withUiHint(UiHint.ICON, "layers");
        tabGroup.withUiHint(UiHint.CONTROL_TYPE, UiHint.GENERATOR_TAB);
        tabGroup.addChild(cthugha.translateSource);

        cthugha.translateSource.addChild(action("Randomise", "shuffle", ctx ->
                cthugha.translateSource.requestRandomise())
                .withDescription("Randomises the current generator's parameters and regenerates the table."));
        cthugha.translateSource.addChild(cthugha.tableMorph);
        cthugha.translateSource.addChild(cthugha.pulse);
        AbstractAction randomSource = action("Random Source", "dice-5", ctx ->
                cthugha.translateSource.selectRandom(ctx.rng()));
        randomSource.withDescription("Pick a random tab generator effect.");
        cthugha.translateSource.addChild(randomSource);
        // Next/Previous are hidden from remote UI but remain in the tree for INI key bindings.
        AbstractAction nextGen = action("Next", "skip-forward", ctx ->
                cthugha.translateSource.stepSelection(+1));
        nextGen.withUiHint(UiHint.HIDDEN, "true");
        nextGen.withDescription("Selects the next tab generator in the Generator list.");
        cthugha.translateSource.addChild(nextGen);
        AbstractAction prevGen = action("Previous", "skip-back", ctx ->
                cthugha.translateSource.stepSelection(-1));
        prevGen.withUiHint(UiHint.HIDDEN, "true");
        prevGen.withDescription("Selects the previous tab generator in the Generator list.");
        cthugha.translateSource.addChild(prevGen);

        // ---- Render tab: palette and blur ----
        ContainerNode renderGroup = new ContainerNode("Render");
        renderGroup.withUiHint(UiHint.ICON, "monitor");
        try {
            renderGroup.addChild(new PaletteLibraryNode(cthugha.reader, actionContext,
                    callbacks::markPaletteDirty));
        } catch (IOException e) {
            LOG.error("Failed to build palette library node", e);
            renderGroup.addChild(action("New Palette", "circle-plus", ctx -> {
                cthugha.newPalette();
                callbacks.markPaletteDirty();
            }));
        }

        ContainerNode blurNode = new ContainerNode("Blur");
        blurNode.withUiHint(UiHint.ICON, "wind");
        blurEnabled.withDescription("Turns the flame-spread blur pass on or off.");
        blurKernelSize.withDescription("Size of the Gaussian blur kernel, in pixels. Larger spreads the flame further per step.");
        blurFade.withDescription("What each palette index is multiplied by every step, after blurring, "
            + "so the image fades towards index 0 (the background). Higher keeps more, so trails last longer: "
            + "at 0.99 a trail halves in about 70 steps, at 0.95 in about 14; 1 never fades.");
        blurNode.addChild(blurEnabled);
        blurNode.addChild(blurKernelSize);
        blurNode.addChild(blurFade);
        renderGroup.addChild(blurNode);

        cthugha.simSpeed.withUiHint(UiHint.ICON, "gauge");
        cthugha.simSpeed.withDescription("How fast the flames move, in simulation steps per second "
            + "(each step distorts, draws in-buffer waves and text, then blurs and fades). The same "
            + "on any display: 60 is one step per frame at 60 Hz, lower is slow motion, higher is faster.");
        renderGroup.addChild(cthugha.simSpeed);

        // ---- Configs tab: named whole-tree snapshots ("screen configs") ----
        configsGroup = new ScreenConfigLibraryNode(cthugha.screenConfigStore, cthugha);

        // ---- Images tab: flash-image picker ----
        ParamNode imagesGroup;
        try {
            imagesGroup = new ImagesLibraryNode(cthugha.flashPhase);
        } catch (IOException e) {
            LOG.error("Failed to build images library node", e);
            ContainerNode fallback = new ContainerNode("Images");
            fallback.withUiHint(UiHint.ICON, "image");
            imagesGroup = fallback;
        }

        // ---- Videos tab: video-overlay picker ----
        VideosLibraryNode videosGroup = new VideosLibraryNode(cthugha.videoPhase);

        // ---- Quotes tab: quote picker ----
        QuotesLibraryNode quotesGroup = new QuotesLibraryNode(cthugha.quotes(), cthugha);

        // ---- General group: persistent expander below the tabs ----
        generalGroup = new ContainerNode("General");
        generalGroup.withUiHint(UiHint.ICON, "settings");
        generalGroup.withUiHint(UiHint.CONTROL_TYPE, UiHint.EXPANDER);
        generalGroup.addChild(action("Quit", "circle-x", ctx -> {
            try { cthugha.close(); } catch (IOException e) { LOG.error("Error closing", e); }
            callbacks.exitApplication();
        }).withNoRemote());
        AbstractAction screenshotAction = action("Screenshot", "camera", ctx -> {
            renderActions.enqueue("screenshot", rc -> callbacks.screenshot());
            cthugha.notify("screenshot saved");
        });
        AbstractAction startRecordingAction = action("Record 5s", "video", ctx -> {
            renderActions.enqueue("startRecording", rc -> callbacks.startRecording());
            cthugha.notify("recording 5s…");
        });
        AbstractAction stopRecordingAction = action("Stop Recording", "square", ctx -> {
            renderActions.enqueue("stopRecording", rc -> callbacks.stopRecording());
            cthugha.notify("recording stopped");
        });
        screenshotAction.withDescription("Saves the next displayed frame as a PNG screenshot.");
        startRecordingAction.withDescription("Records the next 5 seconds of the display to a video file.");
        stopRecordingAction.withDescription("Stops a recording in progress.");
        // Local keyboard shortcuts (PRINT_SCREEN etc.) resolve these by tree path regardless of
        // remote visibility, so disabling the toolbar only hides them from the remote UI.
        if (!screenCaptureToolbarEnabled) {
            screenshotAction.withNoRemote();
            startRecordingAction.withNoRemote();
            stopRecordingAction.withNoRemote();
        }
        generalGroup.addChild(screenshotAction);
        generalGroup.addChild(startRecordingAction);
        generalGroup.addChild(stopRecordingAction);
        fullscreenEnabled.withUiHint(UiHint.ICON, "maximize-2");
        fullscreenEnabled.withDescription("Starts the app in fullscreen and remembers this across restarts.");
        fullscreenEnabled.withNoAnimate();
        cthugha.notifications.withUiHint(UiHint.ICON, "bell");
        cthugha.notifications.withDescription("Shows on-screen notifications for actions like preset or palette changes.");
        cthugha.notifications.withNoAnimate();
        cthugha.bindings.enabled.withUiHint(UiHint.ICON, "zap");
        cthugha.bindings.enabled.withNoAnimate();
        cthugha.libraryManagerEnabled.withUiHint(UiHint.ICON, "library-big");
        cthugha.libraryManagerEnabled.withDescription("Enables the Library Manager: rename/organize "
            + "videos, images, and palettes from a separate browser tab (opened via the header icon "
            + "in the remote UI). Turning this off hides that icon and disables its write endpoints "
            + "on the embedded web server — handy on an untrusted network.");
        cthugha.libraryManagerEnabled.withNoAnimate();
        // App/machine preferences, not part of a visualisation: each is remembered in state.ini on
        // its own, so keep them out of screen configs (and the persisted "current" config) —
        // loading a config must not flip the window to fullscreen or toggle the Library Manager.
        fullscreenEnabled.withNoPersist();
        cthugha.notifications.withNoPersist();
        cthugha.libraryManagerEnabled.withNoPersist();
        generalGroup.addChild(fullscreenEnabled);
        generalGroup.addChild(cthugha.notifications);
        generalGroup.addChild(cthugha.bindings.enabled);
        generalGroup.addChild(cthugha.libraryManagerEnabled);
        AbstractAction resetToDefaults = action("Reset to Defaults", "rotate-ccw", ctx -> {
            cthugha.resetToDefaults();
            ctx.notify("Reset to defaults");
        });
        resetToDefaults.withDescription("Replaces the current Wave instances and Bindings with "
            + "the app's fresh-session defaults (one Oscilloscope + gentle rotation animations). "
            + "Does not touch palette, tab generator, blur, or named configs. See issue #3: this "
            + "used to run silently on every launch; it's now an explicit, opt-in action instead.");
        generalGroup.addChild(resetToDefaults);

        // Each phase registers its own actions (Flash White, Toggle Quote Mode, etc.); the
        // Flash/Quote/Video phases register into their own tabs instead of General.
        for (RenderPhase phase : phases) {
            if (phase == cthugha.flashPhase || phase == cthugha.quotePhase || phase == cthugha.videoPhase) continue;
            phase.registerActions(generalGroup, renderActions);
        }
        cthugha.flashPhase.registerActions(imagesGroup, renderActions);
        cthugha.quotePhase.registerActions(quotesGroup, renderActions);
        cthugha.videoPhase.registerActions(videosGroup, renderActions);

        // ---- Root layout ----
        cthugha.withUiHint(UiHint.CONTROL_TYPE, UiHint.TABS);
        cthugha.addChild(cthugha.waveSystem);
        cthugha.addChild(cthugha.audioSource);
        cthugha.addChild(tabGroup);
        cthugha.addChild(renderGroup);
        cthugha.addChild(imagesGroup);
        cthugha.addChild(videosGroup);
        cthugha.addChild(quotesGroup);
        cthugha.addChild(configsGroup);
        cthugha.addChild(cthugha.bindings);
        cthugha.addChild(generalGroup);
    }

    /** The General group node; available after {@link #build()} for adding the Remote sub-node. */
    public ContainerNode getGeneralGroup() {
        return generalGroup;
    }

    /** The Configs group node; available after {@link #build()} for wiring {@code setOnTreeChanged}. */
    public ScreenConfigLibraryNode getConfigsGroup() {
        return configsGroup;
    }

    private static AbstractAction action(String name, String icon, Consumer<ActionContext> body) {
        AbstractAction a = new AbstractAction(name, body);
        a.withUiHint(UiHint.ICON, icon);
        return a;
    }
}
