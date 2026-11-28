import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { checkInstance } from "../../../src/assets/discover/check.js";
import { consoleKeyConflicts, keyBindings, readConsoleKeyConflicts } from "../../../src/assets/discover/keys.js";
import { makeZip, tempDir, writeTree } from "../../helpers/fixtures.js";

// docs/design/21-console.md, *Keys*: the install check reports a console key shared with another binding.

const OPTIONS = [
  "version:3955",
  "key_key.attack:key.mouse.left",
  "key_key.autosketch.console_focus:key.keyboard.apostrophe",
  "key_key.autosketch.console_toggle:key.keyboard.apostrophe:SHIFT",
  "key_key.ftbultimine:key.keyboard.grave.accent",
  "",
].join("\n");

describe("console key conflicts in options.txt", () => {
  it("reads every key_ line with its NeoForge modifier", () => {
    const b = keyBindings(OPTIONS);
    expect(b.get("key.autosketch.console_toggle")).toBe("key.keyboard.apostrophe:SHIFT");
    expect(b.get("key.attack")).toBe("key.mouse.left");
    expect(b.size).toBe(4);
  });

  it("finds none when nothing else uses the keys, and the console pair (another modifier) is not one", () => {
    expect(consoleKeyConflicts(OPTIONS)).toEqual([]);
  });

  it("names a binding with the same key and modifier", () => {
    const text = `${OPTIONS}key_key.other.mod:key.keyboard.apostrophe\r\nkey_key.shifted:key.keyboard.apostrophe:SHIFT\nkey_key.alt:key.keyboard.apostrophe:ALT\n`;
    expect(consoleKeyConflicts(text)).toEqual([
      "console_focus (key.keyboard.apostrophe) shares its key with key.other.mod",
      "console_toggle (key.keyboard.apostrophe:SHIFT) shares its key with key.shifted",
    ]);
  });

  it("uses the defaults when the game never wrote the console's lines, and skips an unbound key", () => {
    expect(consoleKeyConflicts("key_key.chat:key.keyboard.apostrophe\n")).toEqual(["console_focus (key.keyboard.apostrophe) shares its key with key.chat"]);
    expect(consoleKeyConflicts("key_key.autosketch.console_focus:key.keyboard.unknown\nkey_key.x:key.keyboard.unknown\n")).toEqual([]);
  });

  it("reads the game folder's options.txt, and finds nothing without one", async () => {
    const dir = await tempDir();
    expect(await readConsoleKeyConflicts(dir)).toEqual([]);
    await writeTree(dir, { "options.txt": "key_key.chat:key.keyboard.apostrophe\n" });
    expect(await readConsoleKeyConflicts(dir)).toEqual(["console_focus (key.keyboard.apostrophe) shares its key with key.chat"]);
  });

  it("is a note on the instance check", async () => {
    const home = await tempDir();
    await writeTree(home, {
      "Install/versions/1.21.1/1.21.1.jar": makeZip({ "version.json": { id: "1.21.1" } }),
      "Instances/Pack/minecraftinstance.json": { name: "Pack", gameVersion: "1.21.1", baseModLoader: { name: "neoforge-21.1.262" } },
      "Instances/Pack/mods/a.jar": makeZip({}),
      "Instances/Pack/options.txt": "key_key.chat:key.keyboard.apostrophe\n",
    });
    const check = await checkInstance(join(home, "Instances/Pack"));
    expect(check.ok).toBe(true);
    expect(check.notes).toEqual(["key conflict: console_focus (key.keyboard.apostrophe) shares its key with key.chat"]);
  });
});
