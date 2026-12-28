package io.github.duckasteroid.cthugha.eventlog;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventLogTest {

    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);

    @Test
    void stampsSequenceAndTimeSinceCreation() {
        EventLog log = new EventLog(10, nanos::get);
        nanos.addAndGet(2_500_000_000L);
        log.log("music", "type", "drop", "skipped", null);

        EventLog.Entry e = log.read(null, 10).events().getFirst();
        assertEquals(1, e.seq());
        assertEquals(2.5, e.t(), 1e-9);
        assertEquals("drop", e.fields().get("type"));
        assertFalse(e.fields().containsKey("skipped"), "null fields are left out");
        assertEquals("music", e.toMap().get("kind"));
    }

    @Test
    void readsOnFromACursor() {
        EventLog log = new EventLog(10, nanos::get);
        for (int i = 0; i < 3; i++) log.log("change", "i", i);

        EventLog.Page first = log.read(null, 2);
        assertEquals(2, first.events().size());
        assertEquals(2, first.events().getFirst().seq(), "with no cursor, the newest entries");
        assertEquals(3, first.next());

        log.log("change", "i", 3);
        EventLog.Page second = log.read(first.next(), 10);
        assertEquals(1, second.events().size());
        assertEquals(4, second.next());
        assertEquals(0, second.missed());

        EventLog.Page empty = log.read(second.next(), 10);
        assertTrue(empty.events().isEmpty());
        assertEquals(4, empty.next(), "an empty read keeps the cursor");
    }

    @Test
    void countsEntriesOverwrittenBeforeTheyWereRead() {
        EventLog log = new EventLog(5, nanos::get);
        for (int i = 0; i < 12; i++) log.log("change", "i", i);

        EventLog.Page page = log.read(2L, 100);
        assertEquals(5, page.missed(), "entries 3..7 were overwritten");
        assertEquals(8, page.events().getFirst().seq());
        assertEquals(5, page.events().size());
        assertEquals(12, page.next());
    }

    @Test
    void limitsAPage() {
        EventLog log = new EventLog(EventLog.CAPACITY, nanos::get);
        for (int i = 0; i < 50; i++) log.log("change");
        EventLog.Page page = log.read(0L, 20);
        assertEquals(20, page.events().size());
        assertEquals(20, page.next());
    }
}
