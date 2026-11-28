package dev.autosketch.mod.prompt;

import org.jetbrains.annotations.Nullable;

/**
 * The request modes (13, B6; 18, piece 1; 21, *Part A*): what the agent may do on a request. The
 * wire names are {@code Messages.REQUEST_MODES}'. Each carries the short reading the mode's
 * confirmation shows ({@code Mode: plan (read and propose only)}).
 */
public enum RequestMode {
    ASK("ask", "answer only, no edits"),
    PLAN("plan", "read and propose only"),
    SELECT("select", "find what you mean, no edits"),
    BUILD("build", "the agent may edit");

    private final String id;
    private final String reading;

    RequestMode(String id, String reading) {
        this.id = id;
        this.reading = reading;
    }

    /** The wire name. */
    public String id() {
        return id;
    }

    /** What the mode lets the agent do, in a few words. */
    public String reading() {
        return reading;
    }

    /** The confirmation line: {@code Mode: plan (read and propose only)}. */
    public String line() {
        return "Mode: " + id + " (" + reading + ")";
    }

    /** The mode with wire name {@code id}, or null. */
    public static @Nullable RequestMode parse(@Nullable String id) {
        if (id != null) for (RequestMode m : values()) if (m.id.equals(id)) return m;
        return null;
    }
}
