/**
 * A reply's text as `chat` lines (docs/design/21-console.md, *Part C*): `world_reply`'s `text` as
 * paragraphs, and paragraphs as the reply's lines. In `core/`, since `server/` imports nothing from
 * `world/` at runtime.
 */

/** Longest `world_reply` `text`, in characters (`21`, *Part C*). */
export const REPLY_TEXT_MAX = 4000;
/**
 * Longest `chat` line the MCP sends for a reply. The wire itself sets no per-line limit (only the
 * frame's), so this is the longest line `lines` ever allowed, which every mod version has shown.
 */
export const REPLY_LINE_MAX = 1000;

/** A reply's `text` as paragraphs: split on blank lines, each trimmed, empty ones dropped. */
export function paragraphsOf(text: string): string[] {
  return text
    .split(/\r?\n[ \t]*\r?\n/)
    .map((p) => p.trim())
    .filter((p) => p.length > 0);
}

/**
 * A reply's paragraphs as `chat` lines (`21`, *Part C*: "the MCP sends the reply's paragraphs as its
 * lines"): one line per paragraph, a paragraph longer than `max` split at the last sentence end, else
 * the last space, before the limit, into consecutive lines.
 */
export function replyLines(paragraphs: readonly string[], max = REPLY_LINE_MAX): string[] {
  return paragraphs.flatMap((p) => splitParagraph(p, max));
}

function splitParagraph(p: string, max: number): string[] {
  const out: string[] = [];
  let rest = p;
  while (rest.length > max) {
    const window = rest.slice(0, max + 1);
    let cut = -1;
    // A sentence end: . ! or ? (and a closing quote or bracket) followed by whitespace.
    for (const m of window.matchAll(/[.!?]["')\]]?(?=\s)/g)) cut = m.index + m[0].length;
    // Too early a sentence end would leave a stub line; prefer a word boundary then.
    if (cut < max / 2) cut = window.lastIndexOf(" ");
    if (cut <= 0) cut = max;
    out.push(rest.slice(0, cut).trimEnd());
    rest = rest.slice(cut).trimStart();
  }
  if (rest) out.push(rest);
  return out;
}
