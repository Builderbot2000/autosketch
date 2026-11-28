package dev.autosketch.mod.client.ui.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * The console's state in the client half (21, Part B; the README's console-model contract): the three
 * states, the draft and its history, the transcript, and what the icon and footer show (mode, running
 * request, queue count, unseen entries, an open question, the peek). Focus and expansion are
 * independent: focusing shows the panel without changing {@link #expanded()}, so Esc returns to the
 * expansion the console had. Nothing here survives leaving the world ({@link #reset}).
 *
 * <p>The sources that feed it: the {@code mode} client action (M1, {@link ConsoleClient}); the
 * request state, queue count, question flag and entries come from C2. Client thread.
 */
public final class ConsoleModel {
    public enum State {
        COLLAPSED, EXPANDED, FOCUSED
    }

    /** Earlier prompts kept for ↑ (21, *Keys*). */
    public static final int HISTORY = 50;
    /** Transcript entries kept (21, *Transcript*). */
    public static final int TRANSCRIPT = 500;
    /** The peek's duration (21, *Size and place*: 5 seconds). */
    public static final long PEEK_MS = 5000;
    /** Shift+Tab's order (21, *Keys*: build → ask → plan → select → build). */
    public static final List<String> MODE_ORDER = List.of("build", "ask", "plan", "select");

    private boolean expanded, focused;
    private final ConsoleInput input = new ConsoleInput();
    private final List<String> history = new ArrayList<>();
    private int historyIndex = -1;
    private String historyDraft = "";
    private final List<ConsoleEntry> transcript = new ArrayList<>();
    private int scroll;
    private boolean unseen, question, working, detail;
    private int queued;
    private @Nullable String mode;
    private List<String> modes = MODE_ORDER;
    private @Nullable String peek;
    private long peekUntil;
    private int changes;

    // ── states ──────────────────────────────────────────────────────────────────────────────────

    public State state() {
        return focused ? State.FOCUSED : expanded ? State.EXPANDED : State.COLLAPSED;
    }

    /** The expansion the console returns to when focus leaves. */
    public boolean expanded() {
        return expanded;
    }

    public boolean focused() {
        return focused;
    }

    /** {@code console_focus}: takes input, showing the panel (expanded or not underneath). */
    public void focus() {
        focused = true;
        seen();
    }

    /** Esc, or Enter after sending: gives input back; expansion and draft stay. */
    public void unfocus() {
        focused = false;
    }

    /** {@code console_toggle}: expands or collapses without focusing. */
    public void toggle() {
        setExpanded(!expanded);
    }

    public void setExpanded(boolean e) {
        expanded = e;
        if (e) seen();
    }

    private void seen() {
        unseen = false;
        peek = null;
    }

    // ── input and history ───────────────────────────────────────────────────────────────────────

    public ConsoleInput input() {
        return input;
    }

    /** The prompts ↑ reaches, oldest first. */
    public List<String> history() {
        return List.copyOf(history);
    }

    /** Keeps a sent prompt for ↑ (the oldest goes past {@link #HISTORY}); a repeat of the last isn't kept twice. */
    public void remember(String prompt) {
        historyIndex = -1;
        if (prompt.isBlank()) return;
        if (!history.isEmpty() && history.get(history.size() - 1).equals(prompt)) return;
        history.add(prompt);
        while (history.size() > HISTORY) history.remove(0);
    }

    /** ↑ on the input's first row: the next earlier prompt (the draft is kept to come back to). False when there is none. */
    public boolean historyBack() {
        if (historyIndex + 1 >= history.size()) return false;
        if (historyIndex < 0) historyDraft = input.text();
        historyIndex++;
        input.set(history.get(history.size() - 1 - historyIndex));
        return true;
    }

    /** ↓ on the input's last row: the next later prompt, then the draft as it was. False when already at the draft. */
    public boolean historyForward() {
        if (historyIndex < 0) return false;
        historyIndex--;
        input.set(historyIndex < 0 ? historyDraft : history.get(history.size() - 1 - historyIndex));
        return true;
    }

    /** Where ↑/↓ are in the history: -1 at the draft, 0 the latest prompt. */
    public int historyIndex() {
        return historyIndex;
    }

    /** Takes the input's text as sent: kept in the history and cleared. Returns it. */
    public String take() {
        String t = input.text();
        remember(t);
        input.clear();
        return t;
    }

    // ── transcript ──────────────────────────────────────────────────────────────────────────────

    public List<ConsoleEntry> transcript() {
        return List.copyOf(transcript);
    }

    /** Adds an entry at the end (the oldest goes past {@link #TRANSCRIPT}); while collapsed it sets the unseen dot. */
    public void add(ConsoleEntry e) {
        transcript.add(e);
        while (transcript.size() > TRANSCRIPT) transcript.remove(0);
        if (state() == State.COLLAPSED) unseen = true;
        changes++;
    }

    /** Replaces the latest entry with {@code key} in place, or adds {@code e} when there is none. */
    public void update(String key, ConsoleEntry e) {
        for (int i = transcript.size() - 1; i >= 0; i--)
            if (key.equals(transcript.get(i).key())) {
                transcript.set(i, e);
                changes++;
                return;
            }
        add(e);
    }

    /** Removes the latest entry with {@code key}, if any, and adds {@code e} at the end (a row that is live again moves under what came since). */
    public void moveToEnd(String key, ConsoleEntry e) {
        for (int i = transcript.size() - 1; i >= 0; i--)
            if (key.equals(transcript.get(i).key())) {
                transcript.remove(i);
                break;
            }
        add(e);
    }

    /** Clears the transcript (leaving the world; C3's {@code /cls} clears the view). */
    public void clearTranscript() {
        transcript.clear();
        scroll = 0;
        changes++;
    }

    /** Marks the transcript changed without adding or replacing an entry (an entry changed how it draws). */
    public void touch() {
        changes++;
    }

    /** Ctrl+O: activity shown in full under each request's row, not folded to its latest line (21, *Transcript*). */
    public boolean detail() {
        return detail;
    }

    public void toggleDetail() {
        detail = !detail;
        changes++;
    }

    /** Counts every transcript change, so a renderer can cache its wrapped rows. */
    public int changes() {
        return changes;
    }

    /** Rows scrolled up from the newest (0 shows the newest). */
    public int scroll() {
        return scroll;
    }

    public void scrollBy(int rows) {
        scroll = Math.max(0, scroll + rows);
    }

    /** Keeps the scroll within the rows there are to scroll (the panel calls it with its own count). */
    public void clampScroll(int max) {
        scroll = Math.max(0, Math.min(scroll, max));
    }

    // ── what the icon and footer read ───────────────────────────────────────────────────────────

    public boolean unseen() {
        return unseen;
    }

    public boolean question() {
        return question;
    }

    public void setQuestion(boolean q) {
        question = q;
    }

    /** A request is {@code working} or {@code stopping} (the spinner, the footer's {@code ctrl+c to stop}). */
    public boolean working() {
        return working;
    }

    public void setWorking(boolean w) {
        working = w;
    }

    public int queued() {
        return queued;
    }

    public void setQueued(int n) {
        queued = Math.max(0, n);
    }

    /** The player's request mode as the server half last sent it ({@code mode} action), or null before any. */
    public @Nullable String knownMode() {
        return mode;
    }

    /** The mode shown: the one sent, else {@code build} (a missing setting is {@code build}, 21 *Model*). */
    public String mode() {
        return mode == null ? "build" : mode;
    }

    /** Sets the mode from the {@code mode} action; an unknown name is ignored (returns false). */
    public boolean setMode(String m) {
        String v = m.trim().toLowerCase(Locale.ROOT);
        if (!MODE_ORDER.contains(v)) return false;
        mode = v;
        return true;
    }

    /** The modes Shift+Tab cycles through, in {@link #MODE_ORDER}. */
    public List<String> modes() {
        return modes;
    }

    public void setModes(List<String> available) {
        List<String> m = MODE_ORDER.stream().filter(available::contains).toList();
        modes = m.isEmpty() ? MODE_ORDER : m;
    }

    /** The mode after the current one in the cycle (Shift+Tab). */
    public String nextMode() {
        int i = modes.indexOf(mode());
        return modes.get((i + 1) % modes.size());
    }

    /** Shows a reply's first line beside the collapsed icon for {@link #PEEK_MS} (21, *Size and place*). */
    public void peek(String line, long nowMs) {
        int nl = line.indexOf('\n');
        peek = nl < 0 ? line : line.substring(0, nl);
        peekUntil = nowMs + PEEK_MS;
    }

    /** The peek shown now, or null (expired, or the panel is showing). */
    public @Nullable String peekText(long nowMs) {
        if (peek == null || state() != State.COLLAPSED || nowMs >= peekUntil) return null;
        return peek;
    }

    /** Forgets everything (leaving the world: 21, the draft, history and transcript don't outlive it). */
    public void reset() {
        expanded = focused = false;
        input.clear();
        history.clear();
        historyIndex = -1;
        historyDraft = "";
        clearTranscript();
        unseen = question = working = detail = false;
        queued = 0;
        mode = null;
        modes = MODE_ORDER;
        peek = null;
    }
}
