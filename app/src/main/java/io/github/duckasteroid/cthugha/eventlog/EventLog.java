package io.github.duckasteroid.cthugha.eventlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * In-memory ring of the most recent things that happened — music events, trigger firings,
 * binding errors appearing or clearing, and parameter changes made through the remote API or MCP
 * — for an agent to read after the fact (MCP's {@code events} tool). Lost on restart.
 *
 * <p>Each entry has a monotonic sequence number and a time in seconds since this log was created
 * ({@link #now()}, the same clock the MCP {@code screenshot} tool stamps its captures with). Safe
 * to use from any thread.</p>
 */
public final class EventLog {

    /** How many entries the ring holds before overwriting the oldest. */
    public static final int CAPACITY = 1000;

    /** One logged entry: {@code kind} (e.g. {@code music}, {@code trigger}) plus kind-specific fields. */
    public record Entry(long seq, double t, String kind, Map<String, Object> fields) {
        /** The entry as one flat map: {@code seq}, {@code t}, {@code kind}, then its fields. */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("seq", seq);
            m.put("t", Math.round(t * 1000) / 1000.0);
            m.put("kind", kind);
            m.putAll(fields);
            return m;
        }
    }

    /**
     * The result of a {@link #read}: the entries, the cursor to pass as {@code since} next time,
     * and how many entries after the requested {@code since} were overwritten before being read.
     */
    public record Page(List<Entry> events, long next, long missed) {}

    private final Entry[] ring;
    private final LongSupplier nanoTime;
    private final long origin;
    /** Sequence number of the newest entry; 0 before any (sequence numbers start at 1). */
    private long lastSeq;

    public EventLog() {
        this(CAPACITY, System::nanoTime);
    }

    /** Test constructor: a smaller ring and an injectable clock. */
    public EventLog(int capacity, LongSupplier nanoTime) {
        this.ring = new Entry[capacity];
        this.nanoTime = nanoTime;
        this.origin = nanoTime.getAsLong();
    }

    /** Seconds since this log was created. */
    public double now() {
        return (nanoTime.getAsLong() - origin) / 1e9;
    }

    /**
     * Appends an entry. {@code fields} are alternating names and values, e.g.
     * {@code log("music", "type", "drop")}; a null value is left out.
     */
    public void log(String kind, Object... fields) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < fields.length; i += 2) {
            if (fields[i + 1] != null) map.put(String.valueOf(fields[i]), fields[i + 1]);
        }
        double t = now();
        synchronized (this) {
            long seq = ++lastSeq;
            ring[(int) ((seq - 1) % ring.length)] = new Entry(seq, t, kind, Collections.unmodifiableMap(map));
            notifyAll();
        }
    }

    /**
     * Reads entries. With {@code since} null, the newest {@code limit} entries; otherwise up to
     * {@code limit} entries after {@code since}, oldest first.
     */
    public synchronized Page read(Long since, int limit) {
        limit = Math.max(0, limit);
        long oldest = Math.max(1, lastSeq - ring.length + 1);
        long from;
        long missed = 0;
        if (since == null) {
            from = Math.max(oldest, lastSeq - limit + 1);
        } else {
            long after = Math.max(0, since);
            from = after + 1;
            if (from < oldest) {
                missed = oldest - from;
                from = oldest;
            }
        }
        List<Entry> out = new ArrayList<>();
        for (long seq = from; seq <= lastSeq && out.size() < limit; seq++) {
            out.add(ring[(int) ((seq - 1) % ring.length)]);
        }
        long next = out.isEmpty() ? Math.max(from - 1, since == null ? lastSeq : since) : out.getLast().seq();
        return new Page(out, next, missed);
    }

    /**
     * Waits for entries matching {@code match} logged after {@code since} (with {@code since}
     * null, after now), up to {@code timeoutMillis}, waking as soon as one is logged. Answers the
     * matching entries, oldest first, up to {@code limit}; {@code next} is the cursor to pass as
     * {@code since} next time (every entry up to it has been looked at), and {@code missed} counts
     * entries after {@code since} overwritten before they could be looked at. An empty page means
     * the timeout passed first.
     */
    public synchronized Page await(Long since, Predicate<Entry> match, int limit, long timeoutMillis)
            throws InterruptedException {
        limit = Math.max(1, limit);
        long after = since == null ? lastSeq : Math.max(0, since);
        long missed = 0;
        long deadline = System.nanoTime() + Math.max(0, timeoutMillis) * 1_000_000L;
        while (true) {
            long oldest = Math.max(1, lastSeq - ring.length + 1);
            long from = after + 1;
            if (from < oldest) {
                missed += oldest - from;
                from = oldest;
            }
            List<Entry> out = new ArrayList<>();
            long scanned = Math.max(after, from - 1);
            for (long seq = from; seq <= lastSeq && out.size() < limit; seq++) {
                Entry e = ring[(int) ((seq - 1) % ring.length)];
                if (match.test(e)) out.add(e);
                scanned = seq;
            }
            after = scanned;
            if (!out.isEmpty()) return new Page(out, after, missed);
            long remaining = (deadline - System.nanoTime()) / 1_000_000L;
            if (remaining <= 0) return new Page(List.of(), after, missed);
            wait(remaining);
        }
    }
}
