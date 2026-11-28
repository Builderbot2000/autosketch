package dev.autosketch.mod.prompt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.autosketch.mod.prompt.ReplyText.Kind;
import dev.autosketch.mod.prompt.ReplyText.Paragraph;
import dev.autosketch.mod.prompt.ReplyText.Span;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A reply's paragraphs, the simple formatting, and the chat fallback's one message (21, *Part C*). */
class ReplyTextTest {
    private static Span p(String t) {
        return new Span(Kind.PLAIN, t);
    }

    private static Span b(String t) {
        return new Span(Kind.BOLD, t);
    }

    private static Span c(String t) {
        return new Span(Kind.CODE, t);
    }

    @Test
    void eachLineIsAParagraphOrMoreSplitOnBlankLines() {
        List<Paragraph> got = ReplyText.parse(List.of("One.", "Two\nstill two.\n \nThree.", "\n\n"));
        assertEquals(List.of(new Paragraph(false, List.of(p("One."))), new Paragraph(false, List.of(p("Two still two."))), new Paragraph(false, List.of(p("Three.")))), got);
    }

    @Test
    void bulletItemsStartWithADashAndSpace() {
        List<Paragraph> got = ReplyText.parse(List.of("Found:\n- a tower\n  continued\n- `oak_planks` roof\n-5 degrees is not a bullet"));
        assertEquals(List.of(
                new Paragraph(false, List.of(p("Found:"))),
                new Paragraph(true, List.of(p("a tower continued"))),
                new Paragraph(true, List.of(c("oak_planks"), p(" roof -5 degrees is not a bullet")))), got);
    }

    @Test
    void boldAndCodeNestAndUnclosedMarkersAreText() {
        assertEquals(List.of(p("a "), b("bold "), c("code **not bold**"), b(" still"), p(" end")), ReplyText.spans("a **bold `code **not bold**` still** end"));
        // An unclosed ** stays as text; the pairs before it still bold.
        assertEquals(List.of(b("x"), p(" and **y")), ReplyText.spans("**x** and **y"));
        assertEquals(List.of(p("a ** b")), ReplyText.spans("a ** b"));
        // A lone backtick is text, and ** around it pairs.
        assertEquals(List.of(p("it"), b("'`s")), ReplyText.spans("it**'`s**"));
        assertEquals(List.of(p("empty")), ReplyText.spans("****empty``"));
    }

    @Test
    void chatIsOneMessageWithAgentOnceAndNoMarkers() {
        String got = ReplyText.chat(List.of("Built **two** towers.", "- west `stone_bricks`\n- east", "Anything else?")).getString();
        assertEquals("Agent: Built two towers.\n• west stone_bricks\n• east\nAnything else?", got);
        assertEquals(1, got.split("Agent: ", -1).length - 1);
        assertFalse(got.contains("**") || got.contains("`"));
    }

    @Test
    void aLongReplyIsNotWrapped() {
        String text = "word ".repeat(800).strip(); // 3999 characters
        assertEquals("Agent: " + text, ReplyText.chat(List.of(text)).getString());
    }
}
