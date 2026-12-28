package io.github.duckasteroid.cthugha.quote;

import io.github.duckasteroid.cthugha.JCthugha;
import io.github.duckasteroid.cthugha.params.Node;
import io.github.duckasteroid.cthugha.params.action.Action;
import io.github.duckasteroid.cthugha.params.action.ActionContext;
import io.github.duckasteroid.cthugha.params.values.StringParameter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Quotes tab's Custom group: pushing a quote of your own with Text, Author and Show. */
class QuotesLibraryNodeTest {

    private static final ActionContext CTX = new ActionContext() {
        @Override public void notify(String message) { }
        @Override public Random rng() { return new Random(0); }
    };

    private JCthugha app;
    private QuotesLibraryNode quotes;

    @BeforeEach
    void setUp() {
        app = new JCthugha();
        quotes = new QuotesLibraryNode(List.of(new Quote("library quote", "someone")), app);
    }

    private Node node(String path) {
        return quotes.getChild(path.split("/")).orElseThrow(() -> new AssertionError("missing " + path));
    }

    private void set(String path, String value) {
        ((StringParameter) node(path)).setValue(value);
    }

    private void show() {
        ((Action) node("Custom/Show")).execute(CTX);
    }

    @Test
    void showDisplaysTextAndAuthor() {
        set("Custom/Text", "  Drop incoming ");
        set("Custom/Author", "the DJ");
        show();
        assertEquals(new Quote("Drop incoming", "the DJ"), app.getCurrentQuote());
    }

    @Test
    void blankAuthorIsKeptBlank() {
        set("Custom/Text", "No attribution");
        show();
        assertEquals(new Quote("No attribution", ""), app.getCurrentQuote());
    }

    @Test
    void blankTextShowsNothing() {
        set("Custom/Text", "   ");
        show();
        assertNull(app.getCurrentQuote());
    }

    @Test
    void showingTheSameTextAgainShowsANewQuote() {
        set("Custom/Text", "Again");
        show();
        Quote first = app.getCurrentQuote();
        show();
        assertNotSame(first, app.getCurrentQuote(), "a new Quote instance makes QuotePhase relayout and restarts Duration");
    }

    @Test
    void customGroupIsNotPersisted() {
        assertTrue(node("Custom").isPersistExcluded());
    }
}
