package dev.autosketch.mod.client.ui.console;

import com.google.gson.JsonObject;
import dev.autosketch.mod.prompt.InGamePrompts;
import dev.autosketch.mod.prompt.ReplyText;
import dev.autosketch.mod.prompt.StatusLines;
import dev.autosketch.mod.protocol.RequestMessages.Status;
import dev.autosketch.mod.protocol.RequestMessages.StatusAction;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/**
 * The transcript's entry kinds (21, *Transcript*), besides C1's {@link PlainEntry} (notices and
 * delivery results, dimmed): the player's prompt with its mode chip, a request's status row with its
 * activity folded in, the agent's reply, and a question with its choices. Each shows what its frames
 * said and nothing more (the README's *No opinions in code*); {@link ConsoleTranscript} builds them
 * and replaces them in place by {@link #key()}.
 */
public final class ConsoleEntries {
    private ConsoleEntries() {}

    static final int CODE = 0xFFE8C070, LINK = 0xFF55FFFF, SELECTED = 0xFFFFD060;

    /** Wraps a component to {@code width}, at least one row. */
    static List<FormattedCharSequence> wrap(Font font, Component c, int width) {
        List<FormattedCharSequence> out = new ArrayList<>(font.split(c, Math.max(1, width)));
        if (out.isEmpty()) out.add(FormattedCharSequence.EMPTY);
        return out;
    }

    /** Wraps {@code body} after {@code lead}, later rows indented by the lead's width (a bullet's or a choice's hanging indent). */
    static List<FormattedCharSequence> hang(Font font, Component lead, Component body, int width) {
        int lw = font.width(lead);
        List<FormattedCharSequence> rows = wrap(font, body, Math.max(1, width - lw));
        String pad = " ".repeat(Math.max(0, Math.round(lw / (float) Math.max(1, font.width(" ")))));
        FormattedCharSequence padSeq = Component.literal(pad).getVisualOrderText();
        List<FormattedCharSequence> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) out.add(FormattedCharSequence.composite(i == 0 ? lead.getVisualOrderText() : padSeq, rows.get(i)));
        return out;
    }

    static Style colour(int argb) {
        return Style.EMPTY.withColor(TextColor.fromRgb(argb & 0xFFFFFF));
    }

    /** The mode chip, {@code [plan]}, in the icon's colour for the mode. */
    static MutableComponent chip(String mode) {
        return Component.literal("[" + mode + "]").withStyle(colour(ConsoleHud.COLOURS.getOrDefault(mode, ConsoleHud.TEXT)));
    }

    // ── the player's prompt ───────────────────────────────────────────────────────────────────

    /** The player's prompt with its mode chip, and {@code queued #n} while it waits (21, *Transcript*). */
    public record Prompt(String key, String text, String mode, @Nullable String note) implements ConsoleEntry {
        public Prompt withNote(@Nullable String n) {
            return new Prompt(key, text, mode, n);
        }

        @Override
        public List<FormattedCharSequence> rows(Font font, int width) {
            MutableComponent body = Component.literal(text).withStyle(ChatFormatting.WHITE);
            if (note != null) body.append(Component.literal("  " + note).withStyle(ChatFormatting.GRAY));
            List<FormattedCharSequence> out = new ArrayList<>();
            String[] parts = text.split("\n", -1);
            if (parts.length == 1) return hang(font, chip(mode).append(" "), body, width);
            // A multi-line prompt: the chip once, each of its lines hanging under it.
            for (int i = 0; i < parts.length; i++) {
                MutableComponent line = Component.literal(parts[i]).withStyle(ChatFormatting.WHITE);
                if (i == parts.length - 1 && note != null) line.append(Component.literal("  " + note).withStyle(ChatFormatting.GRAY));
                Component lead = i == 0 ? chip(mode).append(" ") : Component.literal(" ".repeat(mode.length() + 3));
                out.addAll(hang(font, lead, line, width));
            }
            return out;
        }

        @Override
        public String plain() {
            return "[" + mode + "] " + text + (note == null ? "" : "  " + note);
        }
    }

    // ── a request's status row ────────────────────────────────────────────────────────────────

    /**
     * A request's status row (19, *Status line*), replaced in place as its status changes, with the
     * request's activity folded in: its latest line dimmed under the row, or, with Ctrl+O
     * ({@code detail}), every line dimmed and italic. A row may have activity before its first status.
     * The status's buttons ({@code [Stop]}, {@code [Undo request]}, {@code [Send now]},
     * {@code [Cancel]}: whichever its state's {@code actions} offer) are clickable while focused, each
     * running {@code /autosketch action <n>} with the number the server half kept for it
     * ({@code actionIds}), as the button in chat does; a button without a number is drawn dark grey and
     * does nothing, as in chat. Only the button's own span is clickable.
     */
    public record Request(long request, @Nullable Status status, List<Long> actionIds, List<String> activity, boolean detail) implements ConsoleEntry {
        public Request {
            actionIds = List.copyOf(actionIds);
            activity = List.copyOf(activity);
        }

        @Override
        public @Nullable String key() {
            return key(request);
        }

        static String key(long request) {
            return "request:" + request;
        }

        /** The status line with its buttons, as chat shows it; a clickable button's style carries its command. */
        Component line() {
            if (status == null) return Component.empty();
            MutableComponent c = Component.literal(status.line()).withStyle(StatusLines.colour(status.state()));
            List<StatusAction> actions = status.actions();
            for (int i = 0; i < actions.size(); i++) {
                Component label = Component.literal("[" + actions.get(i).label() + "]");
                c.append(Component.literal("  "));
                if (i < actionIds.size()) {
                    String command = InGamePrompts.actionCommand(actionIds.get(i));
                    c.append(label.copy().withStyle(st -> st.withColor(TextColor.fromRgb(LINK & 0xFFFFFF)).withUnderlined(true)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))));
                } else c.append(label.copy().withStyle(ChatFormatting.DARK_GRAY));
            }
            return c;
        }

        /** The action number of the button at {@code x} pixels into row {@code row} of the status line wrapped to {@code width}, or 0. */
        long buttonAt(Font font, int width, int row, int x) {
            if (status == null || x < 0) return 0;
            List<FormattedCharSequence> rows = wrap(font, line(), width);
            if (row < 0 || row >= rows.size() || x >= font.width(rows.get(row))) return 0;
            Style st = font.getSplitter().componentStyleAtWidth(rows.get(row), x);
            ClickEvent ev = st == null ? null : st.getClickEvent();
            if (ev == null) return 0;
            for (long id : actionIds) if (InGamePrompts.actionCommand(id).equals(ev.getValue())) return id;
            return 0;
        }

        @Override
        public @Nullable Runnable click(Font font, int width, int row, int x) {
            long id = buttonAt(font, width, row, x);
            return id > 0 ? () -> ConsoleCommands.action(id) : null;
        }

        /**
         * Where the button labelled {@code label} sits in the rows wrapped to {@code width}: its row and
         * the x of its middle, or null when the row offers no such clickable button (tests click it).
         */
        public int @Nullable [] button(Font font, int width, String label) {
            if (status == null) return null;
            long id = 0;
            for (int i = 0; i < status.actions().size() && i < actionIds.size(); i++)
                if (status.actions().get(i).label().equals(label)) id = actionIds.get(i);
            if (id == 0) return null;
            List<FormattedCharSequence> rows = wrap(font, line(), width);
            for (int r = 0; r < rows.size(); r++) {
                int first = -1, last = -1;
                for (int x = 0; x < font.width(rows.get(r)); x++)
                    if (buttonAt(font, width, r, x) == id) {
                        if (first < 0) first = x;
                        last = x;
                    }
                if (first >= 0) return new int[] {r, (first + last) / 2};
            }
            return null;
        }

        /** The activity lines shown: all of them with detail, else the latest. */
        List<String> shownActivity() {
            if (detail || activity.isEmpty()) return activity;
            return activity.subList(activity.size() - 1, activity.size());
        }

        @Override
        public List<FormattedCharSequence> rows(Font font, int width) {
            List<FormattedCharSequence> out = new ArrayList<>();
            if (status != null) out.addAll(wrap(font, line(), width));
            Style dim = detail ? Style.EMPTY.withColor(ChatFormatting.DARK_GRAY).withItalic(true) : Style.EMPTY.withColor(ChatFormatting.GRAY);
            for (String a : shownActivity()) out.addAll(hang(font, Component.literal("· ").withStyle(dim), Component.literal(a).withStyle(dim), width));
            if (out.isEmpty()) out.add(FormattedCharSequence.EMPTY);
            return out;
        }

        @Override
        public String plain() {
            List<String> parts = new ArrayList<>();
            if (status != null) parts.add(line().getString());
            for (String a : shownActivity()) parts.add("· " + a);
            return String.join("\n", parts);
        }
    }

    // ── the agent's reply ─────────────────────────────────────────────────────────────────────

    /**
     * The agent's reply (21, *Part C*): {@code Agent: } once at the top, then its paragraphs
     * ({@link ReplyText}) wrapped to the panel, bullets hanging, bold and code drawn. The line at
     * {@code actionLine} (a reply's action, 17 piece 3) is underlined, and clicking it while focused
     * runs {@code /autosketch action <actionId>} as chat's click does ({@link ConsoleCommands#action}).
     */
    public record Reply(List<String> lines, int actionLine, long actionId) implements ConsoleEntry {
        public Reply {
            lines = List.copyOf(lines);
        }

        public Reply(List<String> lines, int actionLine) {
            this(lines, actionLine, 0);
        }

        /** The paragraphs with whether each is the action's line. */
        private List<Object[]> paragraphs() {
            List<Object[]> out = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++)
                for (ReplyText.Paragraph p : ReplyText.parse(List.of(lines.get(i)))) out.add(new Object[] {p, i == actionLine});
            return out;
        }

        static MutableComponent spans(ReplyText.Paragraph p, boolean link) {
            MutableComponent c = Component.empty();
            for (ReplyText.Span s : p.spans()) {
                Style st = switch (s.kind()) {
                    case BOLD -> Style.EMPTY.withColor(ChatFormatting.WHITE).withBold(true);
                    case CODE -> colour(CODE);
                    case PLAIN -> Style.EMPTY.withColor(ChatFormatting.WHITE);
                };
                if (link) st = st.withColor(TextColor.fromRgb(LINK & 0xFFFFFF)).withUnderlined(true);
                c.append(Component.literal(s.text()).withStyle(st));
            }
            return c;
        }

        @Override
        public List<FormattedCharSequence> rows(Font font, int width) {
            return layout(font, width, null);
        }

        /** The rows, and in {@code action} (when given) whether each row belongs to the action's line. */
        private List<FormattedCharSequence> layout(Font font, int width, @Nullable List<Boolean> action) {
            List<FormattedCharSequence> out = new ArrayList<>();
            boolean first = true;
            for (Object[] pl : paragraphs()) {
                ReplyText.Paragraph p = (ReplyText.Paragraph) pl[0];
                MutableComponent body = spans(p, (Boolean) pl[1]);
                int before = out.size();
                if (first && !p.bullet()) out.addAll(wrap(font, Component.empty().append(ReplyText.agent()).append(body), width)); // siblings, so the body isn't bold
                else if (p.bullet()) {
                    if (first) out.add(ReplyText.agent().getVisualOrderText()); // "Agent:" alone above a list
                    out.addAll(hang(font, Component.literal(ReplyText.BULLET).withStyle(ChatFormatting.WHITE), body, width));
                } else out.addAll(wrap(font, body, width));
                if (action != null) for (int i = before; i < out.size(); i++) action.add((Boolean) pl[1]);
                first = false;
            }
            if (out.isEmpty()) out.add(ReplyText.agent().getVisualOrderText());
            return out;
        }

        @Override
        public @Nullable Runnable click(Font font, int width, int row) {
            if (actionLine < 0 || actionId <= 0) return null;
            List<Boolean> action = new ArrayList<>();
            layout(font, width, action);
            return row >= 0 && row < action.size() && action.get(row) ? () -> ConsoleCommands.action(actionId) : null;
        }

        @Override
        public String plain() {
            return "Agent: " + ReplyText.plain(lines);
        }

        /** The reply's first paragraph as plain text (the peek). */
        public String firstLine() {
            List<ReplyText.Paragraph> ps = ReplyText.parse(lines);
            return ps.isEmpty() ? "" : ps.get(0).plain();
        }
    }

    // ── a question ────────────────────────────────────────────────────────────────────────────

    /** One choice of a question: its index, its text, and the {@code ui.request} that picks it. */
    public record Choice(int index, String text, String kind, JsonObject args) {}

    /**
     * A question's choices (18, piece 7) as a list, the one selected with ↑/↓ or its digit marked
     * {@code ›}, then its closing line; once answered ({@code choices.answered}), folded to the chosen
     * line, {@code ✔ [2] …}, as chat folds it. The question's own text is the reply before it.
     */
    public record Question(String id, List<Choice> choices, @Nullable String closing, int selected, int answered) implements ConsoleEntry {
        public Question {
            choices = List.copyOf(choices);
        }

        @Override
        public @Nullable String key() {
            return key(id);
        }

        static String key(String id) {
            return "question:" + id;
        }

        public boolean open() {
            return answered < 0;
        }

        Question with(List<Choice> c, @Nullable String close, int sel, int ans) {
            return new Question(id, c, close, sel, ans);
        }

        /** The choice at {@code index} (its wire index), or null. */
        public @Nullable Choice choice(int index) {
            for (Choice c : choices) if (c.index() == index) return c;
            return null;
        }

        @Override
        public List<FormattedCharSequence> rows(Font font, int width) {
            List<FormattedCharSequence> out = new ArrayList<>();
            if (!open()) {
                Choice c = choice(answered);
                String text = c == null ? "[" + (answered + 1) + "]" : c.text();
                out.addAll(hang(font, Component.literal("✔ ").withStyle(ChatFormatting.GREEN), Component.literal(text).withStyle(ChatFormatting.GRAY), width));
                return out;
            }
            for (Choice c : choices) out.addAll(choiceRows(font, c, width));
            if (closing != null) out.addAll(hang(font, Component.literal("  "), Component.literal(closing).withStyle(ChatFormatting.GRAY), width));
            if (out.isEmpty()) out.add(FormattedCharSequence.EMPTY);
            return out;
        }

        private List<FormattedCharSequence> choiceRows(Font font, Choice c, int width) {
            boolean sel = c.index() == selected;
            Style st = sel ? colour(SELECTED) : colour(LINK);
            return hang(font, Component.literal(sel ? "› " : "  ").withStyle(st), Component.literal(c.text()).withStyle(st), width);
        }

        /** A click on an open question's choice answers with it, as the choice's line does in chat. */
        @Override
        public @Nullable Runnable click(Font font, int width, int row) {
            if (!open()) return null;
            int at = 0;
            for (Choice c : choices) {
                int n = choiceRows(font, c, width).size();
                if (row >= at && row < at + n) return () -> ConsoleTranscript.pick(this, c);
                at += n;
            }
            return null;
        }

        @Override
        public String plain() {
            if (!open()) {
                Choice c = choice(answered);
                return "✔ " + (c == null ? "[" + (answered + 1) + "]" : c.text());
            }
            List<String> out = new ArrayList<>();
            for (Choice c : choices) out.add((c.index() == selected ? "› " : "  ") + c.text());
            if (closing != null) out.add("  " + closing);
            return String.join("\n", out);
        }
    }
}
