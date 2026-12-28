package io.github.duckasteroid.cthugha;


import io.github.duckasteroid.cthugha.binding.BindingSystem;
import io.github.duckasteroid.cthugha.config.Config;
import io.github.duckasteroid.cthugha.display.AudioSourceNode;
import io.github.duckasteroid.cthugha.display.MusicClock;
import io.github.duckasteroid.cthugha.display.BeatClock;
import io.github.duckasteroid.cthugha.display.phase.DebugBeatsPhase;
import io.github.duckasteroid.cthugha.eventlog.EventLog;
import com.asteroid.duck.opengl.util.audio.music.MusicEvent;
import io.github.duckasteroid.cthugha.display.phase.FlashPhase;
import io.github.duckasteroid.cthugha.display.phase.NotifPhase;
import io.github.duckasteroid.cthugha.display.phase.QuotePhase;
import io.github.duckasteroid.cthugha.display.phase.RenderPhase;
import io.github.duckasteroid.cthugha.display.phase.VideoPhase;
import io.github.duckasteroid.cthugha.display.phase.WavePhase;
import io.github.duckasteroid.cthugha.display.wave.OscilloscopeModel;
import io.github.duckasteroid.cthugha.display.wave.WaveSystem;
import io.github.duckasteroid.cthugha.map.MapFileReader;
import io.github.duckasteroid.cthugha.map.PaletteMap;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.values.BooleanParameter;
import io.github.duckasteroid.cthugha.params.values.DoubleParameter;
import com.asteroid.duck.opengl.util.stats.Stats;
import com.asteroid.duck.opengl.util.stats.StatsFactory;
import io.github.duckasteroid.cthugha.quote.Quote;
import io.github.duckasteroid.cthugha.quote.RandomQuoteSource;
import io.github.duckasteroid.cthugha.params.DynamicChildList;
import io.github.duckasteroid.cthugha.screenconfig.CurrentStatePersister;
import io.github.duckasteroid.cthugha.screenconfig.CurrentStateStore;
import io.github.duckasteroid.cthugha.screenconfig.ScreenConfigStore;
import io.github.duckasteroid.cthugha.tab.GeneratorRegistry;
import io.github.duckasteroid.cthugha.tab.PulseLayer;
import io.github.duckasteroid.cthugha.tab.TabBuffer;
import io.github.duckasteroid.cthugha.tab.TranslationTable;
import io.github.duckasteroid.cthugha.tab.TabStore;
import io.github.duckasteroid.cthugha.tab.TableMorph;
import java.awt.Dimension;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class JCthugha extends ParamNode implements Closeable {

	private static final Logger LOG = LoggerFactory.getLogger(JCthugha.class);

	/** How often the "current" state is flushed to disk; see {@link CurrentStatePersister}. */
	private static final Duration CURRENT_STATE_WRITE_INTERVAL = Config.singleton().getConfigAs(
		"session", "current_state_interval", "PT5S", Duration::parse);

	/** Morphs the translation table between two slots on every map change (the Tab tab's "Morph" group). */
	public final TableMorph tableMorph = new TableMorph();

	/**
	 * Flame simulation rate in steps per second (translate + in-buffer drawing + blur/fade per
	 * step), independent of the display's refresh rate. 60 matches one step per frame on a 60 Hz
	 * display.
	 */
	public final DoubleParameter simSpeed = new DoubleParameter("Speed", 10.0, 120.0, 60.0);

	/** Whether transient notifications are shown; auto-persisted across sessions in state.ini. */
	public final BooleanParameter notifications = new BooleanParameter("Notifications",
			Config.state().getConfigAs("display", "notifications", "true", Boolean::parseBoolean));

	/**
	 * Whether the Library Manager (rename/organize videos, images, and palettes from a separate
	 * browser tab) is reachable. Seeded from cthugha.ini's {@code [remote] library_manager}, then
	 * overridable live from the General settings toggle — once toggled, the override is what's
	 * remembered across restarts, in state.ini, taking precedence over the ini seed.
	 */
	public final BooleanParameter libraryManagerEnabled = new BooleanParameter("Library Manager",
			Config.state().getConfigAs("remote", "library_manager",
					Config.singleton().getConfig("remote", "library_manager", "true"), Boolean::parseBoolean));

	/** Dynamic list of wave visualisation instances (replaces the old fixed one-of-each-type fields). */
	public WaveSystem waveSystem = new WaveSystem();
	public BindingSystem bindings = new BindingSystem();

	/** What happened recently (music events, trigger firings, binding errors, remote changes), for the MCP {@code events} tool. */
	public final EventLog eventLog = new EventLog();
	public AudioSourceNode audioSource = new AudioSourceNode();
	public TabStore tabStore = new TabStore(java.nio.file.Paths.get("tabs"));
	public GeneratorRegistry translateSource = new GeneratorRegistry(tabStore);
	/** The main translation table, computed by {@link #translateSource}. */
	public final TranslationTable mainTable = new TranslationTable(translateSource);
	/** The pulse layer: a second table added on top of the main one, weighted by its Amount. */
	public final PulseLayer pulse = new PulseLayer(tabStore);
	public final ScreenConfigStore screenConfigStore;
	/** The single, unnamed "current" state, continuously persisted and restored on launch — see issue #3. */
	public final CurrentStateStore currentStateStore;
	private final CurrentStatePersister currentStatePersister;
	public FlashPhase flashPhase = new FlashPhase();
	public final QuotePhase quotePhase = new QuotePhase(this);
	public final WavePhase wavePhase = new WavePhase(this);
	/** Not final so tests can give it their own library, as with {@link #flashPhase}. */
	public VideoPhase videoPhase = new VideoPhase();
	public final DebugBeatsPhase debugBeatsPhase = new DebugBeatsPhase(this);

	public PaletteMap paletteMap;
	public int bufferWidth;
	public int bufferHeight;

	/** Set by {@link io.github.duckasteroid.cthugha.display.phase.WavePhase} once its audio
	 * pipeline is initialised: the live tempo, beat phase and kick drum, read by binding scripts
	 * via {@link io.github.duckasteroid.cthugha.binding.ScriptHelpers#setContext}. */
	public volatile BeatClock beatClock;

	/** Set by {@link io.github.duckasteroid.cthugha.display.phase.WavePhase} alongside {@link
	 * #beatClock}: the music analysis (intensity, key, sections, events) behind {@code music.} in
	 * binding scripts. Ticked each frame before the bindings. */
	public volatile MusicClock musicClock;

	public MapFileReader reader;

	public Random rng;

	Stats frameRate = StatsFactory.deltaStats("frameRate");



	private final RandomQuoteSource quoteSource = new RandomQuoteSource();
	/** The quote on screen and when it expires, published together so readers never see one without the other. */
	private record ShownQuote(Quote quote, Instant expiry) {}
	private volatile ShownQuote shownQuote = null;
	private volatile String pendingNotification = null;

	public JCthugha() {
		this(Paths.get("configs"));
	}

	/**
	 * Test/advanced-use constructor allowing the directory that holds both named {@link
	 * ScreenConfigStore} configs and the persisted {@link CurrentStateStore} "current" state to be
	 * overridden — e.g. to a JUnit {@code @TempDir} so tests don't touch the real working
	 * directory's {@code configs/}. Production code should use the no-arg constructor.
	 */
	public JCthugha(Path configsRoot) {
		super("JCthugha");
		bindings.setEventLog(eventLog);
		screenConfigStore = new ScreenConfigStore(configsRoot);
		currentStateStore = new CurrentStateStore(configsRoot);
		currentStatePersister = new CurrentStatePersister(currentStateStore, this, CURRENT_STATE_WRITE_INTERVAL);

		notifications.addChangeListener(() ->
				Config.state().setConfig("display", "notifications", String.valueOf(notifications.value)));
		libraryManagerEnabled.addChangeListener(() ->
				Config.state().setConfig("remote", "library_manager", String.valueOf(libraryManagerEnabled.value)));

		// Deliberately no default wave/binding seeding here (see #resetToDefaults): whether a
		// fresh session gets deterministic defaults or the persisted "current" state is decided
		// once, by the caller, after the full tree exists — see CthughaWindow#init.
	}

	public void init(Dimension dims, Random rng) throws IOException {
		this.rng = rng;
		bufferWidth = dims.width;
		bufferHeight = dims.height;
		// Deterministic default: each table starts from its generator's own (default) param
		// values rather than randomised ones, so a fresh session's starting distortion is
		// reproducible. CthughaWindow#init overrides this afterwards with either the persisted
		// "current" state or the user's own live choice.
		mainTable.init(dims, rng);
		pulse.table.init(dims, rng);
		Path currentWorkingDir = Paths.get("").toAbsolutePath();
		System.out.println(currentWorkingDir.normalize().toString());
		Path maps = Paths.get("maps");
		reader = new MapFileReader(maps);
		paletteMap = reader.first();
	}

	/**
	 * Resets Wave and Bindings to the app's fresh-session defaults: a single enabled Oscilloscope
	 * instance plus a gentle rotation animation on it (matching the minimal, single-wave startup
	 * intent -- a fresh session shouldn't default to several overlapping wave types at once). Must
	 * be called after the full param tree is wired (i.e. after {@link
	 * io.github.duckasteroid.cthugha.ActionTreeBuilder#build}), since binding targets are
	 * captured via {@link io.github.duckasteroid.cthugha.params.ParamNode#getFullPath()} —
	 * calling it any earlier, while targets are still parentless, would capture an empty path.
	 *
	 * <p>Used two ways (see issue #3): automatically, once, on a genuine first-ever launch (no
	 * persisted "current" state yet to restore instead — see {@link #currentStateStore}); and as
	 * an explicit, user-invoked "Reset to Defaults" action at any later time. It is <em>not</em>
	 * called on every launch — that was the source of the "random-looking", unwanted default
	 * animations issue #3 reported.</p>
	 */
	public void resetToDefaults() {
		bindings.recreate(List.of()); // drop bindings first: they may target the old wave instances
		waveSystem.recreate(List.of(waveSpec(WaveSystem.WaveType.OSCILLOSCOPE)));
		OscilloscopeModel osc = (OscilloscopeModel) waveSystem.instances().get(0);
		bindings.addContinuous("osc rotation", osc.transform.rotation, "sine(0.05)");
	}

	private static DynamicChildList.ChildSpec waveSpec(WaveSystem.WaveType type) {
		return new DynamicChildList.ChildSpec(type.label() + " 1", type.name(), Map.of());
	}

	/**
	 * Loads the persisted "current" state if one exists, otherwise falls back to {@link
	 * #resetToDefaults()} (a genuine first-ever launch). Must be called after the full param tree
	 * is wired — see {@link #resetToDefaults()}. Starts the periodic background writer either way,
	 * so the newly-established state (restored or default) starts getting persisted immediately.
	 */
	public void restoreCurrentStateOrDefaults() {
		boolean restored = false;
		try {
			restored = currentStateStore.loadIfPresent(this);
		} catch (IOException e) {
			LOG.error("Failed to load persisted current state; falling back to defaults", e);
		}
		if (!restored) {
			resetToDefaults();
		}
		currentStatePersister.start();
	}

	/**
	 * Best-effort immediate write of the "current" state snapshot. Safe to call from any thread
	 * (e.g. a JVM shutdown hook, as a backstop for termination paths that skip the normal {@link
	 * #close()}), any number of times, and even before {@link #restoreCurrentStateOrDefaults()}
	 * has run; never throws.
	 */
	public void flushCurrentStateNow() {
		currentStatePersister.flushNow();
	}

	public synchronized Duration doRenderCPU() {
		final Instant start = Instant.now();
		try {
			frameRate.ping();
			MusicClock music = musicClock;
			if (music != null) {
				music.tick();
				logMusicEvents(music);
			}
			bindings.tick();
		} catch (Throwable t) {
			LOG.error("Processing main loop", t);
		}
		return Duration.between(start, Instant.now());
	}

	/** Logs each music event whose one-tick flag rose this tick: the moment scripts see it. */
	private void logMusicEvents(MusicClock music) {
		for (MusicEvent.Type type : MusicEvent.Type.values()) {
			if (music.fired(type)) {
				eventLog.log("music", "type", type.name().toLowerCase());
			}
		}
	}

	public void notify(String message) {
		if (notifications.value) {
			LOG.info("notify: {}", message);
			pendingNotification = message;
		}
	}

	public String pollNotification() {
		String n = pendingNotification;
		pendingNotification = null;
		return n;
	}

	public Quote getCurrentQuote() {
		ShownQuote shown = shownQuote;
		return shown != null && Instant.now().isBefore(shown.expiry()) ? shown.quote() : null;
	}

	public ByteBuffer getTranslateBuffer() {
		return mainTable.buffer().getBuffer();
	}

	public TabBuffer getTabBuffer() {
		return mainTable.buffer();
	}

	/**
	 * Replaces the main translation buffer with one built elsewhere (e.g. a saved preset). A
	 * translation computed off-thread before this call is discarded when it arrives.
	 */
	public void loadTabBuffer(TabBuffer t) {
		mainTable.load(t);
	}

	/**
	 * Changes the buffer size and replaces the main and pulse tables with identity tables at
	 * that size (each pixel reads itself), until they are regenerated. GL thread only.
	 *
	 * @return the identity table now active as the main table
	 */
	public synchronized TabBuffer resizeBuffer(Dimension size) {
		bufferWidth = size.width;
		bufferHeight = size.height;
		pulse.table.resize(size);
		return mainTable.resize(size);
	}

	public void loadPalette(PaletteMap map) {
		paletteMap = map;
		notify(map.getName());
	}

	public void newPalette() {
		try {
			loadPalette(reader.random());
		} catch (IOException ioe) {
			LOG.error("Error loading palette", ioe);
		}
	}

	public List<RenderPhase> createPhases() {
		List<RenderPhase> list = new ArrayList<>();
		list.add(wavePhase);
		list.add(flashPhase);
		list.add(videoPhase);
		list.add(quotePhase);
		list.add(new NotifPhase(this));
		list.add(debugBeatsPhase);
		return list;
	}

	@Override
	public void close() throws IOException {
		// Stops the periodic writer and performs one final synchronous flush, so a clean exit
		// never loses live edits made since the last periodic write (see issue #3).
		currentStatePersister.stop();
	}

	public void showQuote() {
		showQuote(quoteSource.nextQuote());
	}

	/**
	 * Shows a specific quote for the Quotes tab's Duration — one picked from the library, or a
	 * custom one pushed through the Quotes tab's Custom group. Safe to call from any thread.
	 */
	public void showQuote(Quote quote) {
		Instant expiry = Instant.now().plus(Duration.ofMillis(Math.round(quotePhase.duration.value * 1000.0)));
		shownQuote = new ShownQuote(quote, expiry);
	}

	/** All quotes available for selection in the remote UI's Quotes tab. */
	public List<Quote> quotes() {
		return quoteSource.quotes();
	}

}
