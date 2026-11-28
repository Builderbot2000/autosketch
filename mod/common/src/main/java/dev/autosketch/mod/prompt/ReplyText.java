package dev.autosketch.mod.prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * A reply's text (21, *Part C*): the {@code chat} reply's lines as paragraphs with the simple
 * formatting ({@code - } bullets, {@code **bold**}, {@code `code`}, nothing else), and the vanilla
 * chat's one message for it. Each line is one paragraph or more, split again on blank lines; inside a
 * paragraph a line starting with {@code - } starts a bullet item and any other line continues the
 * paragraph (joined with a space). Markers that don't close ({@code **} without a partner, a lone
 * backtick) are text. Clickable lines and choices are not part of it: they keep their own message.
 */
public final class ReplyText {
    private ReplyText() {}

    /** How a span is shown: the console styles it, chat shows only its text. */
    public enum Kind {
        PLAIN,
        BOLD,
        CODE
    }

    /** A run of text in one kind. */
    public record Span(Kind kind, String text) {}

    /** A bullet item or plain text, made of spans. */
    public record Paragraph(boolean bullet, List<Span> spans) {
        public Paragraph {
            spans = List.copyOf(spans);
        }

        /** The text with the markers stripped; a bullet starts with {@code • }. */
        public String plain() {
            StringBuilder b = new StringBuilder(bullet ? BULLET : "");
            for (Span s : spans) b.append(s.text());
            return b.toString();
        }
    }

    /** What a bullet item starts with in chat. */
    public static final String BULLET = "• ";

    private static final Pattern BLANK_LINE = Pattern.compile("\\r?\\n[ \\t]*\\r?\\n");

    /** The paragraphs of a reply's lines. */
    public static List<Paragraph> parse(List<String> lines) {
        List<Paragraph> out = new ArrayList<>();
        for (String line : lines)
            for (String block : BLANK_LINE.split(line, -1)) {
                boolean bullet = false;
                StringBuilder raw = null;
                for (String l : block.split("\\r?\\n", -1)) {
                    String t = l.strip();
                    if (t.isEmpty()) continue;
                    boolean item = t.startsWith("- ") || t.equals("-");
                    if (item || raw == null) {
                        if (raw != null) out.add(paragraph(bullet, raw.toString()));
                        bullet = item;
                        raw = new StringBuilder(item ? t.substring(1).strip() : t);
                    } else raw.append(' ').append(t);
                }
                if (raw != null) out.add(paragraph(bullet, raw.toString()));
            }
        return out;
    }

    private static Paragraph paragraph(boolean bullet, String raw) {
        return new Paragraph(bullet, spans(raw));
    }

    /** The spans of one paragraph's text: code first (its content is literal), then bold toggled by paired {@code **}. */
    static List<Span> spans(String raw) {
        // Code segments: a backtick with a partner; a lone one is text.
        List<String> texts = new ArrayList<>();
        List<String> codes = new ArrayList<>(); // codes.get(i) follows texts.get(i); null after the last text
        int i = 0;
        StringBuilder text = new StringBuilder();
        while (i < raw.length()) {
            int open = raw.indexOf('`', i);
            int close = open < 0 ? -1 : raw.indexOf('`', open + 1);
            if (close < 0) {
                text.append(raw, i, raw.length());
                break;
            }
            text.append(raw, i, open);
            texts.add(text.toString());
            codes.add(raw.substring(open + 1, close));
            text = new StringBuilder();
            i = close + 1;
        }
        texts.add(text.toString());
        // Bold markers outside code; an odd one out (the last) is text.
        int markers = 0;
        for (String t : texts) markers += count(t);
        int usable = markers - markers % 2;
        List<Span> out = new ArrayList<>();
        boolean bold = false;
        int seen = 0;
        for (int k = 0; k < texts.size(); k++) {
            String t = texts.get(k);
            int from = 0;
            for (int at = t.indexOf("**"); at >= 0 && seen < usable; at = t.indexOf("**", from)) {
                add(out, bold ? Kind.BOLD : Kind.PLAIN, t.substring(from, at));
                bold = !bold;
                seen++;
                from = at + 2;
            }
            add(out, bold ? Kind.BOLD : Kind.PLAIN, t.substring(from));
            if (k < codes.size()) add(out, Kind.CODE, codes.get(k));
        }
        return out;
    }

    private static int count(String t) {
        int n = 0;
        for (int at = t.indexOf("**"); at >= 0; at = t.indexOf("**", at + 2)) n++;
        return n;
    }

    /** Adds a span, merged into the last one of the same kind; empty text adds nothing. */
    private static void add(List<Span> out, Kind kind, String text) {
        if (text.isEmpty()) return;
        if (!out.isEmpty() && out.get(out.size() - 1).kind() == kind) {
            Span last = out.remove(out.size() - 1);
            out.add(new Span(kind, last.text() + text));
        } else out.add(new Span(kind, text));
    }

    /** The reply's text for chat: the paragraphs with the markers stripped, joined with line breaks. */
    public static String plain(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (Paragraph p : parse(lines)) out.add(p.plain());
        return String.join("\n", out);
    }

    /**
     * The vanilla chat's one message for a reply (21, *Part C*): {@code Agent: } once, then the
     * paragraphs joined with line breaks, markers stripped. One {@code Component}, so Minecraft wraps it
     * to the chat's width by pixels and keeps it as one history entry.
     */
    public static MutableComponent chat(List<String> lines) {
        return agent().append(Component.literal(plain(lines)).withStyle(ChatFormatting.WHITE));
    }

    /** The {@code Agent: } a reply message starts with. */
    public static MutableComponent agent() {
        return Component.literal("Agent: ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD);
    }
}
