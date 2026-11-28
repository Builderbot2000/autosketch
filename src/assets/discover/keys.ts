import { readFile } from "node:fs/promises";
import { join } from "node:path";

/**
 * The console's key bindings as the instance's `options.txt` holds them (docs/design/21-console.md,
 * *Keys*: `console_focus` on apostrophe, `console_toggle` on Shift+apostrophe). Minecraft writes one
 * `key_<binding>:<key>` line per binding, and NeoForge appends `:<MODIFIER>` when one is set. A
 * binding missing from the file (the game never ran with the mod) has its default.
 */
export const CONSOLE_KEYS: Readonly<Record<string, string>> = {
  "key.autosketch.console_focus": "key.keyboard.apostrophe",
  "key.autosketch.console_toggle": "key.keyboard.apostrophe:SHIFT",
};

const UNBOUND = "key.keyboard.unknown";

/** Every `key_` line of an options.txt, binding name → key (with its modifier, when NeoForge wrote one). */
export function keyBindings(optionsTxt: string): Map<string, string> {
  const out = new Map<string, string>();
  for (const line of optionsTxt.split(/\r?\n/)) {
    if (!line.startsWith("key_")) continue;
    const colon = line.indexOf(":");
    if (colon < 0) continue;
    out.set(line.slice(4, colon), line.slice(colon + 1).trim());
  }
  return out;
}

/**
 * One line per other binding that shares a console key: the same key with the same modifier, so a
 * press fires both (the mod's client half reports the same, 21 *Keys*). Key-binding contexts aren't in
 * options.txt, so a binding that is active only in a screen still counts.
 */
export function consoleKeyConflicts(optionsTxt: string): string[] {
  const bindings = keyBindings(optionsTxt);
  const out: string[] = [];
  for (const [name, def] of Object.entries(CONSOLE_KEYS)) {
    const key = bindings.get(name) ?? def;
    if (key === UNBOUND || key.startsWith(`${UNBOUND}:`)) continue;
    for (const [other, k] of bindings) {
      if (other === name || k !== key) continue;
      out.push(`${name.replace("key.autosketch.", "")} (${key}) shares its key with ${other}`);
    }
  }
  return out;
}

/** The conflicts in `<gameDir>/options.txt`; none when the file can't be read. */
export async function readConsoleKeyConflicts(gameDir: string): Promise<string[]> {
  try {
    return consoleKeyConflicts(await readFile(join(gameDir, "options.txt"), "utf8"));
  } catch {
    return [];
  }
}
