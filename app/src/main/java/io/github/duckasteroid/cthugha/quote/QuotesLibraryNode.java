package io.github.duckasteroid.cthugha.quote;

import io.github.duckasteroid.cthugha.JCthugha;
import io.github.duckasteroid.cthugha.params.ContainerNode;
import io.github.duckasteroid.cthugha.params.ParamNode;
import io.github.duckasteroid.cthugha.params.UiHint;
import io.github.duckasteroid.cthugha.params.action.AbstractAction;
import io.github.duckasteroid.cthugha.params.values.EnumParameter;
import io.github.duckasteroid.cthugha.params.values.StringParameter;

import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * Root node for the "Quotes" tab: a searchable list of every loaded quote, a Random action, and
 * a {@code Custom} group for pushing a quote of your own (text, author, Show) — e.g. from an
 * agent or script over the REST API, or from a trigger.
 */
public class QuotesLibraryNode extends ParamNode {

    public QuotesLibraryNode(List<Quote> quotes, JCthugha cthugha) {
        super("Quotes");
        withUiHint(UiHint.ICON, "quote");

        List<String> labels = quotes.stream().map(QuotesLibraryNode::label).collect(Collectors.toList());
        Random rng = new Random();

        EnumParameter<String> selector = new EnumParameter<>("Quote", labels);
        selector.withUiHint(UiHint.CONTROL_TYPE, UiHint.LIST);
        selector.withNoPersist();
        selector.withDescription("Picks which quote is currently shown. Selecting one displays it immediately.");
        selector.withNoAnimate();
        selector.addChangeListener(() -> cthugha.showQuote(quotes.get(selector.getValue().intValue())));

        AbstractAction random = new AbstractAction("Random", ctx -> selector.setValue(rng.nextInt(quotes.size())));
        random.withUiHint(UiHint.ICON, "shuffle");
        random.withDescription("Shows a random quote from the library.");

        addChild(random);
        addChild(selector);
        addChild(customGroup(cthugha));
    }

    /**
     * The {@code Custom} group: {@code Text} and {@code Author} fields and a {@code Show} action
     * that displays them like a library quote. Pushed quotes are never added to the library or
     * saved, so the group is not persisted (strings are never animatable).
     */
    private static ContainerNode customGroup(JCthugha cthugha) {
        ContainerNode custom = new ContainerNode("Custom");
        custom.withNoPersist();
        custom.withDescription("Shows a quote of your own instead of one from the library.");

        StringParameter text = new StringParameter("Text", "");
        text.withDescription("The text of the custom quote. Run Show to display it.");

        StringParameter author = new StringParameter("Author", "");
        author.withDescription("Who the custom quote is attributed to. Leave blank for no attribution line.");

        AbstractAction show = new AbstractAction("Show", ctx -> {
            String quoteText = text.getValue().trim();
            if (quoteText.isEmpty()) {
                cthugha.notify("quote: no custom text to show");
                return;
            }
            cthugha.showQuote(new Quote(quoteText, author.getValue().trim()));
        });
        show.withUiHint(UiHint.ICON, "play");
        show.withDescription("Shows the custom Text and Author now, for the Quotes tab's Duration.");

        custom.addChild(text);
        custom.addChild(author);
        custom.addChild(show);
        return custom;
    }

    private static String label(Quote quote) {
        String text = quote.quote().replace('\n', ' ').trim();
        if (text.length() > 60) {
            text = text.substring(0, 60) + "…";
        }
        return text + " — " + quote.author();
    }
}
