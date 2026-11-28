import { describe, expect, it } from "vitest";
import { paragraphsOf, replyLines } from "../../../src/core/reply-text.js";

/** A reply's text as paragraphs and as `chat` lines (21, *Part C*). */

describe("paragraphsOf", () => {
  it("splits on blank lines (spaces, tabs and CRLF included), trims, drops empties, keeps single newlines", () => {
    expect(paragraphsOf("a\nb\n\n c \r\n\t\r\nd\n\n\n\n")).toEqual(["a\nb", "c", "d"]);
    expect(paragraphsOf("  \n\n ")).toEqual([]);
  });
});

describe("replyLines", () => {
  it("keeps paragraphs within the limit as one line each", () => {
    expect(replyLines(["one", "two words"], 10)).toEqual(["one", "two words"]);
  });

  it("splits a long paragraph at the last sentence end, else the last space, else hard", () => {
    expect(replyLines(["Aa bb. Cc dd? Ee ff gg hh"], 16)).toEqual(["Aa bb. Cc dd?", "Ee ff gg hh"]);
    // A sentence end in the first half of the window would leave a stub: a word boundary wins.
    expect(replyLines(["Hi. aaaa bbbb cccc dddd"], 16)).toEqual(["Hi. aaaa bbbb", "cccc dddd"]);
    expect(replyLines(["He said \"go.\" Then left at once"], 20)).toEqual(['He said "go."', "Then left at once"]);
    expect(replyLines(["abcdefghij"], 4)).toEqual(["abcd", "efgh", "ij"]);
  });
});
