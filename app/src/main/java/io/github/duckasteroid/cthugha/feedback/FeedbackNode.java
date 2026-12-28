package io.github.duckasteroid.cthugha.feedback;

import io.github.duckasteroid.cthugha.eventlog.EventLog;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.values.StringParameter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The "Feedback" tab: how a person watching tells an agent what they think, from the phone.
 * Verdict actions (Love it, Not this, More, …) and a free-text {@code Message} with {@code Send}
 * each log a {@code feedback} event, with the audio state when it was given, for the agent to
 * pick up (MCP {@code wait_for(kinds: [feedback])}); the app does nothing else with them. Also
 * holds {@code Preferences}, the person's general taste in plain text, shared by every agent and
 * kept in {@code preferences.md} across restarts.
 *
 * <p>Mounted only when MCP is on, and excluded from screen configs.</p>
 */
public class FeedbackNode extends ParamNode {

    private static final Logger LOG = LoggerFactory.getLogger(FeedbackNode.class);

    /** A quick verdict: its button label, its {@code verdict} in the event, its icon and what it asks for. */
    public enum Verdict {
        LOVE_IT("Love it", "love_it", "heart", "👍", "The person likes what is showing now: keep it, and consider saving it."),
        NOT_THIS("Not this", "not_this", "thumbs-down", "👎", "The person doesn't like what is showing now: change direction."),
        MORE("More", "more", "plus", "➕", "More of whatever the last change did."),
        LESS("Less", "less", "minus", "➖", "Less of whatever the last change did."),
        CALMER("Calmer", "calmer", "feather", "🌊", "Make it calmer: slower, sparser, smoother."),
        BUSIER("Busier", "busier", "zap", "⚡", "Make it busier: faster, denser, more movement."),
        DARKER("Darker", "darker", "moon", "🌙", "Make it darker."),
        BRIGHTER("Brighter", "brighter", "sun", "☀️", "Make it brighter."),
        UNDO("Undo", "undo", "undo-2", "↩️", "Revert the agent's last change.");

        public final String label;
        public final String id;
        final String icon;
        final String emoji;
        final String meaning;

        Verdict(String label, String id, String icon, String emoji, String meaning) {
            this.label = label;
            this.id = id;
            this.icon = icon;
            this.emoji = emoji;
            this.meaning = meaning;
        }
    }

    private final EventLog eventLog;
    private final Supplier<Map<String, Object>> audioState;
    private final Path preferencesFile;
    public final StringParameter message;
    public final StringParameter preferences;

    /**
     * @param eventLog        where presses are logged
     * @param audioState      the audio state to attach to each press
     * @param preferencesFile where {@code Preferences} is kept, read now if it exists
     */
    public FeedbackNode(EventLog eventLog, Supplier<Map<String, Object>> audioState, Path preferencesFile) {
        super("Feedback");
        this.eventLog = eventLog;
        this.audioState = audioState;
        this.preferencesFile = preferencesFile;
        withUiHint(UiHint.ICON, "message-circle");
        withNoPersist();
        withDescription("Tell the agent controlling the visuals what you think while you watch. Each "
            + "button sends a verdict, and Send sends your message; the agent reads them and adjusts. "
            + "Nothing changes on screen by itself.");

        for (Verdict v : Verdict.values()) {
            AbstractAction a = new AbstractAction(v.label, ctx -> send(ctx, "verdict", v.id, v.emoji + " " + v.label));
            a.withUiHint(UiHint.ICON, v.icon);
            a.withDescription("Sends the verdict \"" + v.id + "\" to the agent. " + v.meaning);
            addChild(a);
        }

        message = new StringParameter("Message", "");
        message.withUiHint(UiHint.CONTROL_TYPE, UiHint.TEXT_AREA);
        message.withDescription("A message for the agent, e.g. \"keep the palette, lose the spiral\"; Send sends it.");
        addChild(message);
        AbstractAction send = new AbstractAction("Send", ctx -> {
            String text = message.getValue().strip();
            if (text.isEmpty()) return;
            send(ctx, "message", text, "💬 sent");
            message.setValue("");
        });
        send.withUiHint(UiHint.ICON, "send");
        send.withDescription("Sends Message to the agent, then clears it.");
        addChild(send);

        preferences = new StringParameter("Preferences", read(preferencesFile));
        preferences.withUiHint(UiHint.CONTROL_TYPE, UiHint.TEXT_AREA);
        preferences.withDescription("Your general taste in visuals, for every agent to read before "
            + "choosing anything: likes, dislikes, notes for moods or genres (e.g. \"no strobing\", "
            + "\"warm palettes for ambient\"). Agents add to it only once you agree. Kept across restarts.");
        preferences.addChangeListener(this::savePreferences);
        addChild(preferences);
    }

    private void send(ActionContext ctx, String field, String value, String confirmation) {
        String client = ctx.invoker() == null ? null : ctx.invoker().client();
        eventLog.log("feedback", field, value, "client", client, "audio", audioState.get());
        ctx.notify(confirmation.endsWith("sent") ? confirmation : confirmation + " sent");
    }

    private static String read(Path file) {
        try {
            return Files.exists(file) ? Files.readString(file) : "";
        } catch (IOException e) {
            LOG.warn("Cannot read preferences from {}", file, e);
            return "";
        }
    }

    private void savePreferences() {
        String text = preferences.getValue();
        try {
            if (text.equals(read(preferencesFile))) return;
            Files.writeString(preferencesFile, text);
        } catch (IOException e) {
            LOG.error("Cannot save preferences to {}", preferencesFile, e);
        }
    }
}
