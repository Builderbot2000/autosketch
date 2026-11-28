package dev.autosketch.mod.client.ui.console;

import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.replay.ReplayClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Draws the console (21, *Size and place*, *Input line and footer*): the collapsed icon with its
 * peek, the expanded panel (a GUI layer) and the focused panel ({@link ConsoleScreen} calls
 * {@link #drawPanel}). Bottom-right (or left, {@code console.side}) above the hotbar's height, and
 * above the status bars where the panel's column meets the hotbar's; at most {@code console.width}
 * percent of the screen's width (40 at most, so it never reaches the crosshair), {@code console.lines}
 * transcript rows expanded and up to half the screen's height focused, on a background of
 * {@code console.opacity} (darker focused). Everything shown is the model's: the mode, the queue
 * count, the running request, the unseen dot, the question flag, the peek.
 *
 * <p>Hidden under F1, while any other screen is open, in replay, and unless the link is connected
 * ({@link #shown}). 1.21.1: {@code RegisterGuiLayersEvent}, {@code LayeredDraw.Layer} and
 * {@code StringSplitter.splitLines} are where a port looks first.
 */
public final class ConsoleHud {
    private ConsoleHud() {}

    public static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(Autosketch.MOD_ID, "console");
    static final int MARGIN = 4, PAD = 3, ICON = 12, PROMPT = 8;
    /** Rows the footer may take before it is cut with an ellipsis. */
    static final int FOOTER_ROWS = 2;
    static final int TEXT = 0xFFFFFFFF, DIM = 0xFFA0A0A0, CURSOR = 0xFFE0E0E0, SELECTION = 0xFF3050A0;

    /** What the console shows right now. */
    public enum Shown {
        NONE, ICON, PANEL, FOCUSED
    }

    /** The mode letters and colours of the icon (21: A ask, P plan, S select, B build). */
    static final Map<String, Integer> COLOURS = Map.of("build", 0xFFFFAA00, "ask", 0xFF55FFFF, "plan", 0xFF55FF55, "select", 0xFFFF55FF);
    /** The footer's mode and meaning, as Claude Code's status row shows its mode. */
    static final Map<String, String> MEANINGS = Map.of(
            "build", "⏵⏵ build mode — edits the world",
            "ask", "⏸ ask mode — read and look only",
            "plan", "⏸ plan mode — look and propose only",
            "select", "⏸ select mode — find and set the volumes only");
    static final String SPINNER = "|/-\\";

    /** A rectangle in GUI pixels, half-open. */
    public record Rect(int x0, int y0, int x1, int y1) {
        public boolean contains(int x, int y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }

        public boolean intersects(Rect o) {
            return x0 < o.x1 && o.x0 < x1 && y0 < o.y1 && o.y0 < y1;
        }
    }

    /** The icon's parts, as drawn (for tests). */
    public record Icon(char letter, int colour, boolean spinner, int queued, boolean dot, boolean question, @Nullable String peek) {}

    private static volatile @Nullable Rect lastBounds;
    private static volatile Shown lastDrawn = Shown.NONE;
    private static volatile long drawnFrames;
    private static int lastVisible = 1;
    private static List<FormattedCharSequence> rowsCache = List.of();
    /** For each cached row: its entry and the row's index within the entry. */
    private static List<ConsoleEntry> rowEntries = List.of();
    private static int[] rowIndex = new int[0];
    private static int rowsCacheChanges = -1, rowsCacheWidth = -1;
    /** Where the focused panel drew its transcript rows last: x0, the first row's y, the row height, the first row's index, how many, the text width. */
    private static int[] lastRows = null;
    static final int COMPLETION_BG = 0xE0101010, COMPLETION_SELECTED = 0xFFFFD060;

    static void register(RegisterGuiLayersEvent e) {
        e.registerAboveAll(LAYER, ConsoleHud::render);
    }

    // ── for tests ───────────────────────────────────────────────────────────────────────────────

    /** The bounds last drawn (panel or icon with its extras), in GUI pixels. */
    public static @Nullable Rect lastBounds() {
        return lastBounds;
    }

    /** Transcript rows the panel showed last (a page for PgUp/PgDn). */
    static int lastVisible() {
        return lastVisible;
    }

    public static Shown lastDrawn() {
        return lastDrawn;
    }

    /** Frames the console has drawn something in. */
    public static long drawnFrames() {
        return drawnFrames;
    }

    // ── what shows ──────────────────────────────────────────────────────────────────────────────

    /** What the console shows now: unfocused, nothing in the locked states, under F1, behind another screen or in replay. */
    public static Shown shown() {
        Minecraft mc = Minecraft.getInstance();
        ConsoleModel m = ConsoleClient.model();
        if (mc.player == null) return Shown.NONE;
        // Focused, the console shows in the locked states too, its footer saying why (21, *Slash commands*).
        if (mc.screen instanceof ConsoleScreen) return Shown.FOCUSED;
        if (!LinkState.connected()) return Shown.NONE;
        if (mc.screen != null || mc.options.hideGui || ReplayClient.isOpen()) return Shown.NONE;
        return m.expanded() ? Shown.PANEL : Shown.ICON;
    }

    public static Icon icon(ConsoleModel m, long now) {
        String mode = m.mode();
        return new Icon(Character.toUpperCase(mode.charAt(0)), COLOURS.getOrDefault(mode, TEXT), m.working(), m.queued(), m.unseen(), m.question(),
                ConsoleSettings.bool(ConsoleSettings.PEEK) ? m.peekText(now) : null);
    }

    /** The footer (21, *Input line and footer*): the mode and its meaning, the queue count, the stop hint. */
    public static String footer(ConsoleModel m) {
        String lock = ConsoleClient.lockReason();
        if (lock != null) return "⏹ locked — " + lock + " · /status, /help and /cls work";
        StringBuilder b = new StringBuilder(MEANINGS.getOrDefault(m.mode(), m.mode() + " mode"));
        b.append(" · shift+tab to cycle");
        if (m.queued() > 0) b.append(" · ").append(m.queued()).append(" queued");
        if (m.working()) b.append(" · ctrl+c to stop");
        return b.toString();
    }

    // ── geometry ────────────────────────────────────────────────────────────────────────────────

    /** The panel's width for a screen width (GUI pixels). */
    public static int panelWidth(int screenW) {
        return Math.max(40, screenW * ConsoleSettings.number(ConsoleSettings.WIDTH) / 100);
    }

    static int left(int screenW, int w) {
        return ConsoleSettings.left() ? MARGIN : screenW - MARGIN - w;
    }

    /** The bottom edge: above the hotbar's height, and above the status bars where the column meets the hotbar's. */
    static int bottom(int screenW, int screenH, int x0, int x1) {
        int hotbar0 = screenW / 2 - 91, hotbar1 = screenW / 2 + 91;
        boolean over = x0 < hotbar1 && hotbar0 < x1;
        return screenH - (over ? 52 : 26);
    }

    static ConsoleInput.Wrapper wrapper(Font font) {
        return (text, width) -> {
            List<int[]> rows = new ArrayList<>();
            font.getSplitter().splitLines(text, width, Style.EMPTY, false, (st, s, e) -> rows.add(new int[] {s, e}));
            return rows;
        };
    }

    /** The input's text width in the panel. */
    static int inputWidth(int panelW) {
        return panelW - 2 * PAD - PROMPT;
    }

    // ── drawing ─────────────────────────────────────────────────────────────────────────────────

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Shown s = shown();
        if (s == Shown.NONE || s == Shown.FOCUSED) {
            if (s == Shown.NONE) lastDrawn = Shown.NONE;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (s == Shown.ICON) drawIcon(g, mc.font, ConsoleClient.model(), g.guiWidth(), g.guiHeight(), Util.getMillis());
        else drawPanel(g, mc.font, ConsoleClient.model(), false, g.guiWidth(), g.guiHeight(), Util.getMillis());
    }

    static void drawIcon(GuiGraphics g, Font font, ConsoleModel m, int sw, int sh, long now) {
        Icon icon = icon(m, now);
        int w = panelWidth(sw);
        int px0 = left(sw, w);
        boolean leftSide = ConsoleSettings.left();
        int x0 = leftSide ? px0 : px0 + w - ICON;
        int y1 = bottom(sw, sh, px0, px0 + w), y0 = y1 - ICON;
        int bg = background(ConsoleSettings.number(ConsoleSettings.OPACITY) + 20);
        g.fill(x0, y0, x0 + ICON, y1, bg);
        g.renderOutline(x0, y0, ICON, ICON, icon.colour());
        String letter = String.valueOf(icon.letter());
        g.drawString(font, letter, x0 + (ICON - font.width(letter) + 1) / 2, y0 + 2, icon.colour(), false);
        if (icon.spinner()) {
            // A dot going round the icon's inside border, four positions a second.
            int f = (int) (now / 250 % 4);
            int dx = f == 1 || f == 2 ? ICON - 3 : 1, dy = f >= 2 ? ICON - 3 : 1;
            g.fill(x0 + dx, y0 + dy, x0 + dx + 2, y0 + dy + 2, TEXT);
        }
        // The extras beside the icon, toward the screen's middle: the question, the queue, the dot, then the peek.
        List<String> extras = new ArrayList<>();
        if (icon.question()) extras.add("?");
        if (icon.queued() > 0) extras.add(Integer.toString(icon.queued()));
        if (icon.dot()) extras.add("•");
        int ex = leftSide ? x0 + ICON + 2 : x0 - 2;
        int minX = x0, maxX = x0 + ICON;
        for (String e : extras) {
            int ew = font.width(e) + 4;
            int bx = leftSide ? ex : ex - ew;
            g.fill(bx, y0, bx + ew, y1, bg);
            g.drawString(font, e, bx + 2, y0 + 2, "?".equals(e) ? 0xFFFFD060 : TEXT, false);
            ex = leftSide ? ex + ew + 1 : ex - ew - 1;
            minX = Math.min(minX, bx);
            maxX = Math.max(maxX, bx + ew);
        }
        if (icon.peek() != null) {
            int room = w - (maxX - minX) - 2;
            String p = fit(font, icon.peek(), room - 2 * PAD);
            int pw = font.width(p) + 2 * PAD;
            int bx = leftSide ? maxX + 2 : minX - 2 - pw;
            g.fill(bx, y0, bx + pw, y1, bg);
            g.drawString(font, p, bx + PAD, y0 + 2, TEXT, false);
            minX = Math.min(minX, bx);
            maxX = Math.max(maxX, bx + pw);
        }
        drawn(Shown.ICON, new Rect(minX, y0, maxX, y1));
    }

    /** The expanded or focused panel: transcript rows, the input, the footer. */
    static void drawPanel(GuiGraphics g, Font font, ConsoleModel m, boolean focused, int sw, int sh, long now) {
        int w = panelWidth(sw);
        int x0 = left(sw, w), x1 = x0 + w;
        int y1 = bottom(sw, sh, x0, x1);
        int lh = font.lineHeight + 1;
        int textW = w - 2 * PAD;
        ConsoleInput.Wrapper wrap = wrapper(font);
        int iw = inputWidth(w);
        List<String> input = m.input().lines(wrap, iw);
        int cursorRow = m.input().row(wrap, iw);
        int inputRows = Math.min(input.size(), ConsoleInput.MAX_ROWS);
        int firstInput = Math.max(0, Math.min(cursorRow - inputRows + 1, input.size() - inputRows));
        List<FormattedCharSequence> footer = footerRows(font, footer(m), textW);
        List<FormattedCharSequence> rows = transcriptRows(font, m, textW);
        int fixed = 2 * PAD + inputRows * lh + footer.size() * lh + 3;
        int visible;
        if (focused) visible = Math.max(0, (sh / 2 - fixed - 2) / lh);
        else visible = ConsoleSettings.number(ConsoleSettings.LINES);
        visible = Math.min(visible, rows.size());
        m.clampScroll(rows.size() - visible);
        lastVisible = Math.max(1, visible);
        int h = fixed + visible * lh + (visible > 0 ? 2 : 0);
        int y0 = Math.max(MARGIN, y1 - h);
        int opacity = ConsoleSettings.number(ConsoleSettings.OPACITY);
        g.fill(x0, y0, x1, y1, background(focused ? Math.min(100, opacity + 25) : opacity));
        int y = y0 + PAD;
        int start = rows.size() - visible - m.scroll();
        if (focused) lastRows = new int[] {x0 + PAD, y, lh, start, visible, textW};
        for (int i = 0; i < visible; i++, y += lh) g.drawString(font, rows.get(start + i), x0 + PAD, y, TEXT, false);
        if (visible > 0) {
            y += 1;
            g.fill(x0 + PAD, y, x1 - PAD, y + 1, 0x60FFFFFF);
            y += 2;
        }
        int ix = x0 + PAD + PROMPT;
        int top = focused ? drawCompletions(g, font, x0 + PAD, y - 1, textW, lh) : y0;
        g.drawString(font, ">", x0 + PAD, y, focused ? TEXT : DIM, false);
        int colour = focused ? TEXT : DIM;
        List<int[]> ranges = m.input().rowRanges(wrap, iw);
        int[] sel = m.input().selection();
        for (int r = firstInput; r < firstInput + inputRows; r++, y += lh) {
            if (focused && m.input().hasSelection() && r < ranges.size()) {
                // The selection's part of this row, behind the text.
                int[] rr = ranges.get(r);
                int a = Math.max(sel[0], rr[0]) - rr[0], b = Math.min(sel[1], rr[1]) - rr[0];
                String row = input.get(r);
                if (a < b && b <= row.length()) g.fill(ix + font.width(row.substring(0, a)), y - 1, ix + font.width(row.substring(0, b)), y + font.lineHeight, SELECTION);
            }
            g.drawString(font, input.get(r), ix, y, colour, false);
            if (focused && r == cursorRow && now / 500 % 2 == 0) {
                String row = input.get(r);
                int col = Math.min(m.input().column(wrap, iw), row.length());
                int cx = ix + font.width(row.substring(0, col));
                g.fill(cx, y - 1, cx + 1, y + font.lineHeight, CURSOR);
            }
        }
        y += 1;
        for (FormattedCharSequence f : footer) {
            g.drawString(font, f, x0 + PAD, y, DIM, false);
            y += lh;
        }
        drawn(focused ? Shown.FOCUSED : Shown.PANEL, new Rect(x0, Math.min(y0, top), x1, y1));
    }

    /**
     * The completions (21, *Slash commands*) listed above the input, bottom edge at {@code bottom}:
     * the window of {@link ConsoleCommands#SHOWN} around the selected one, which is marked. Returns the
     * list's top edge (the bottom when nothing shows).
     */
    static int drawCompletions(GuiGraphics g, Font font, int x, int bottom, int width, int lh) {
        List<ConsoleCommands.Item> items = ConsoleCommands.items();
        if (items.isEmpty()) return bottom;
        int first = ConsoleCommands.first(), n = Math.min(ConsoleCommands.SHOWN, items.size() - first);
        int w = 0;
        for (int i = first; i < first + n; i++) w = Math.max(w, font.width(items.get(i).text()));
        w = Math.min(width, w + 2 * PAD + PROMPT);
        int top = bottom - n * lh - 2;
        g.fill(x, top, x + w, bottom, COMPLETION_BG);
        for (int i = 0; i < n; i++) {
            ConsoleCommands.Item it = items.get(first + i);
            boolean sel = first + i == ConsoleCommands.selected();
            int ry = top + 1 + i * lh;
            g.drawString(font, fit(font, (sel ? "› " : "  ") + it.text(), w - PAD), x + PAD, ry, sel ? COMPLETION_SELECTED : DIM, false);
        }
        return top;
    }

    /**
     * What a click at a GUI position on the focused panel's transcript does, or null: the row there
     * asks its entry ({@link ConsoleEntry#click(Font, int, int, int)}, with the x within the row).
     */
    public static @Nullable Runnable clickAt(Font font, int mx, int my) {
        int[] r = lastRows;
        if (r == null || mx < r[0] || mx >= r[0] + r[5] || my < r[1]) return null;
        int i = (my - r[1]) / r[2];
        if (i >= r[4]) return null;
        int at = r[3] + i;
        if (at < 0 || at >= rowEntries.size()) return null;
        return rowEntries.get(at).click(font, r[5], rowIndex[at], mx - r[0]);
    }

    /** The GUI position {@code x} pixels into transcript row {@code row} of entry {@code e} as last drawn focused, or null when not in view (tests click a button). */
    public static int @Nullable [] rowPosition(ConsoleEntry e, int row, int x) {
        int[] p = rowPosition(e, row);
        return p == null ? null : new int[] {lastRows[0] + x, p[1]};
    }

    /** The text width the focused panel wrapped its transcript to last, or 0 before it drew. */
    public static int rowWidth() {
        int[] r = lastRows;
        return r == null ? 0 : r[5];
    }

    /** The GUI position of transcript row {@code row} (an index into the rows of entry {@code e}) as last drawn focused, or null when not in view (tests click it). */
    public static int @Nullable [] rowPosition(ConsoleEntry e, int row) {
        int[] r = lastRows;
        if (r == null) return null;
        for (int i = 0; i < r[4]; i++) {
            int at = r[3] + i;
            if (at >= 0 && at < rowEntries.size() && rowEntries.get(at) == e && rowIndex[at] == row) return new int[] {r[0] + 2, r[1] + i * r[2] + r[2] / 2};
        }
        return null;
    }

    private static void drawn(Shown s, Rect r) {
        lastDrawn = s;
        lastBounds = r;
        drawnFrames++;
    }

    /** Every transcript entry's rows at a width, oldest first; cached until the transcript changes. */
    static List<FormattedCharSequence> transcriptRows(Font font, ConsoleModel m, int width) {
        if (m.changes() != rowsCacheChanges || width != rowsCacheWidth) {
            List<FormattedCharSequence> out = new ArrayList<>();
            List<ConsoleEntry> entries = new ArrayList<>();
            List<Integer> index = new ArrayList<>();
            for (ConsoleEntry e : m.transcript()) {
                List<FormattedCharSequence> rows = e.rows(font, width);
                for (int i = 0; i < rows.size(); i++) {
                    entries.add(e);
                    index.add(i);
                }
                out.addAll(rows);
            }
            rowEntries = entries;
            rowIndex = index.stream().mapToInt(Integer::intValue).toArray();
            rowsCache = out;
            rowsCacheChanges = m.changes();
            rowsCacheWidth = width;
        }
        return rowsCache;
    }

    static List<FormattedCharSequence> footerRows(Font font, String text, int width) {
        List<FormattedCharSequence> out = new ArrayList<>(font.split(net.minecraft.network.chat.Component.literal(text), width));
        if (out.size() <= FOOTER_ROWS) return out;
        // Cut the last kept row with an ellipsis.
        List<net.minecraft.network.chat.FormattedText> lines = font.getSplitter().splitLines(text, width, Style.EMPTY);
        List<FormattedCharSequence> cut = new ArrayList<>(out.subList(0, FOOTER_ROWS - 1));
        String last = lines.get(FOOTER_ROWS - 1).getString() + "…";
        cut.add(net.minecraft.network.chat.Component.literal(fit(font, last, width)).getVisualOrderText());
        return cut;
    }

    static String fit(Font font, String s, int width) {
        if (width <= 0) return "";
        if (font.width(s) <= width) return s;
        return font.plainSubstrByWidth(s, Math.max(0, width - font.width("…"))) + "…";
    }

    /** A black background at a percentage of opacity. */
    static int background(int percent) {
        int a = Math.max(0, Math.min(100, percent)) * 255 / 100;
        return a << 24;
    }
}
