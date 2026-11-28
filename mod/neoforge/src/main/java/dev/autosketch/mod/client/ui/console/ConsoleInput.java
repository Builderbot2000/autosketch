package dev.autosketch.mod.client.ui.console;

import java.util.ArrayList;
import java.util.List;

/**
 * The console's input line (21, *Input line and footer*): the draft text and its cursor, edited by
 * the focused console's keys. Multi-line: Shift+Enter inserts a line break, and the text wraps to the
 * panel's width ({@link #lines}), shown up to {@link #MAX_ROWS} rows. ↑/↓ move between wrapped rows;
 * on the first or last row they report that history should take over ({@link #up}, {@link #down}).
 * A selection runs from an anchor to the cursor ({@link #mark}, {@link #selectAll}): Ctrl+C copies it
 * (21, *Keys*), and typing, Backspace or Delete replace it.
 * Plain Java with no game classes, so the panel and tests share it. Client thread.
 */
public final class ConsoleInput {
    /** Rows the input grows to before it scrolls (21: "grows to at most 6 lines"). */
    public static final int MAX_ROWS = 6;
    /**
     * Longest draft. The protocol sets no prompt length (13, {@code prompt}), so the console takes the
     * same cap as a reply's {@code text} (21, Part C): far beyond chat's 256 characters.
     */
    public static final int MAX_LENGTH = 4000;

    /** Splits text into wrapped rows: each row's {@code [start, end)} offsets into the text. */
    @FunctionalInterface
    public interface Wrapper {
        List<int[]> rows(String text, int width);
    }

    /** A fixed-width wrapper (one unit per character) for tests and for a missing font. */
    public static final Wrapper CHARS = (text, width) -> {
        List<int[]> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                int s = start;
                while (i - s > width && width > 0) {
                    out.add(new int[] {s, s + width});
                    s += width;
                }
                out.add(new int[] {s, i});
                start = i + 1;
            }
        }
        return out;
    };

    private String text = "";
    private int cursor;
    /** The selection's other end, or -1 for none. */
    private int anchor = -1;

    public String text() {
        return text;
    }

    public int cursor() {
        return cursor;
    }

    public boolean isEmpty() {
        return text.isEmpty();
    }

    /** Replaces the text (history, a sent prompt cleared) and puts the cursor at its end. */
    public void set(String value) {
        text = value.length() > MAX_LENGTH ? value.substring(0, MAX_LENGTH) : value;
        cursor = text.length();
        anchor = -1;
    }

    // ── selection ───────────────────────────────────────────────────────────────────────────────

    /** Before a cursor move: {@code extend} (Shift held) starts or keeps the selection, otherwise it goes. */
    public void mark(boolean extend) {
        if (!extend) anchor = -1;
        else if (anchor < 0) anchor = cursor;
    }

    /** Ctrl+A: the whole text. */
    public void selectAll() {
        anchor = 0;
        cursor = text.length();
    }

    public boolean hasSelection() {
        return anchor >= 0 && anchor != cursor;
    }

    /** The selection's {@code [start, end)}, or the cursor twice when there is none. */
    public int[] selection() {
        return hasSelection() ? new int[] {Math.min(anchor, cursor), Math.max(anchor, cursor)} : new int[] {cursor, cursor};
    }

    /** The selected text, empty when there is none. */
    public String selected() {
        int[] s = selection();
        return text.substring(s[0], s[1]);
    }

    /** Removes the selected text; false when nothing was selected. */
    private boolean deleteSelection() {
        if (!hasSelection()) {
            anchor = -1;
            return false;
        }
        int[] s = selection();
        text = text.substring(0, s[0]) + text.substring(s[1]);
        cursor = s[0];
        anchor = -1;
        return true;
    }

    public void clear() {
        set("");
    }

    /** Inserts typed or pasted text at the cursor, cut at {@link #MAX_LENGTH}. Control characters but line breaks are dropped. */
    public void insert(String s) {
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r') continue;
            if (c == '\n' || c == '\t' || c >= ' ') clean.append(c == '\t' ? ' ' : c);
        }
        deleteSelection();
        int room = MAX_LENGTH - text.length();
        if (room <= 0) return;
        String add = clean.length() > room ? clean.substring(0, room) : clean.toString();
        text = text.substring(0, cursor) + add + text.substring(cursor);
        cursor += add.length();
    }

    /** Replaces {@code [start, end)} with {@code s} and puts the cursor after it (Tab accepting a completion). */
    public void replace(int start, int end, String s) {
        int a = Math.max(0, Math.min(start, text.length())), b = Math.max(a, Math.min(end, text.length()));
        anchor = -1;
        text = text.substring(0, a) + text.substring(b);
        cursor = a;
        insert(s);
    }

    public void newline() {
        insert("\n");
    }

    public void backspace() {
        if (deleteSelection() || cursor == 0) return;
        text = text.substring(0, cursor - 1) + text.substring(cursor);
        cursor--;
    }

    public void delete() {
        if (deleteSelection() || cursor >= text.length()) return;
        text = text.substring(0, cursor) + text.substring(cursor + 1);
    }

    public void left() {
        if (cursor > 0) cursor--;
    }

    public void right() {
        if (cursor < text.length()) cursor++;
    }

    /** Home: the start of the cursor's row. */
    public void home(Wrapper w, int width) {
        cursor = rowsOf(w, width).get(row(w, width))[0];
    }

    /** End: the end of the cursor's row. */
    public void end(Wrapper w, int width) {
        cursor = rowsOf(w, width).get(row(w, width))[1];
    }

    /** The wrapped rows of the text (at least one, an empty last row after a trailing line break). */
    public List<String> lines(Wrapper w, int width) {
        List<String> out = new ArrayList<>();
        for (int[] r : rowsOf(w, width)) out.add(text.substring(r[0], r[1]));
        return out;
    }

    /** Each wrapped row's {@code [start, end)} offsets into the text (as {@link #lines}). */
    public List<int[]> rowRanges(Wrapper w, int width) {
        return rowsOf(w, width);
    }

    /** The row the cursor is on. */
    public int row(Wrapper w, int width) {
        List<int[]> rows = rowsOf(w, width);
        for (int i = 0; i < rows.size(); i++) {
            int[] r = rows.get(i);
            boolean last = i == rows.size() - 1;
            if (cursor >= r[0] && (cursor < r[1] || cursor == r[1] && (last || rows.get(i + 1)[0] > cursor))) return i;
        }
        return rows.size() - 1;
    }

    /** The cursor's column in its row (characters from the row's start). */
    public int column(Wrapper w, int width) {
        return cursor - rowsOf(w, width).get(row(w, width))[0];
    }

    /** ↑: moves to the row above and returns true; on the first row returns false (history takes it). */
    public boolean up(Wrapper w, int width) {
        return moveRow(w, width, -1);
    }

    /** ↓: moves to the row below and returns true; on the last row returns false (history takes it). */
    public boolean down(Wrapper w, int width) {
        return moveRow(w, width, 1);
    }

    private boolean moveRow(Wrapper w, int width, int by) {
        List<int[]> rows = rowsOf(w, width);
        int r = row(w, width);
        int to = r + by;
        if (to < 0 || to >= rows.size()) return false;
        int col = cursor - rows.get(r)[0];
        int[] t = rows.get(to);
        cursor = Math.min(t[0] + col, t[1]);
        return true;
    }

    private List<int[]> rowsOf(Wrapper w, int width) {
        List<int[]> rows = text.isEmpty() ? new ArrayList<>() : new ArrayList<>(w.rows(text, Math.max(1, width)));
        if (rows.isEmpty()) rows.add(new int[] {0, 0});
        else if (text.charAt(text.length() - 1) == '\n' && rows.get(rows.size() - 1)[1] < text.length() + 1 && rows.get(rows.size() - 1)[0] != text.length())
            rows.add(new int[] {text.length(), text.length()});
        return rows;
    }
}
