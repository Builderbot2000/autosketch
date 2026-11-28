import { readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import type { ChatMessage, PlayerRef, PromptMessage } from "../../../src/world/protocol/messages.js";
import { InGameRequests } from "../../../src/world/prompt.js";
import { ENABLED, instanceContext, rcon, restartServer, SERVER_DIR, setVolumes, startMcp, startServer, until, type Mcp, type Vec3 } from "./harness.js";
import type { Rcon } from "./rcon.js";

/**
 * Step Z1 of the console set (docs/design/21-console.md, *Steps*, Z; docs/briefs/console/Z-close-out.md)
 * against the running Craftoria server with the mod: a long `world_reply` `text` and a server restart.
 *
 * No player can be on the headless server: the pack's other mods are required on the client, the
 * server runs in online mode, and no mod in the pack makes fake players. So, as in
 * `requests.test.ts`, the player is stood in for at the MCP's edge (the `prompt` their command
 * would send), and these scenarios check what the real server shows: the reply leaves the MCP as one
 * `chat` with its paragraphs as lines and the mod takes it without an error, and the mod comes back
 * from a restart and relinks. What a player then sees (one chat message without the console marker;
 * the mode back to `build`) is the mod's GameTests with mock players (`ConsoleGameTests`,
 * `PromptGameTests`) and the in-client checks in docs/briefs/world/test-setup.md (*Console*).
 */

const X0 = 15008; // chunk-aligned, away from the other files' areas (x 1000–1600, 3000–3256, 5000, 7008–7160, 9008–9400, 13008)
const Z0 = 1008;
const P: PlayerRef = { name: "E2E", uuid: "e2e00000-0000-4000-8000-000000000021" };
const OW = "minecraft:overworld";
const LOG = () => join(SERVER_DIR, "logs", "e2e-console.log");

/** Three paragraphs, about 2000 characters, each under the MCP's 1000-character reply line. */
const PARAGRAPHS = [
  "I looked at the tower from where you stand and from the courtyard. The base is twelve blocks across in stone bricks, the shaft rises thirty-one blocks in a mix of andesite and tuff, and the crown overhangs by one block on every side. The overhang throws a shadow line that reads well from below, but the shaft between the base and the crown is one flat surface with nothing to catch the eye, so from the courtyard the tower looks taller and thinner than it is. The windows are single blocks of glass every six blocks, all on the same column, which makes the face read as a grid rather than as a tower. Seen from the bridge to the east the same thing happens on the other face, and the doorway at the foot is narrower than the windows above it, so the entrance is the least visible part of the whole building.",
  "- **Base:** keep it; the plinth course of polished andesite already separates it from the ground.\n- **Shaft:** add two string courses of `stone_brick_slab` at a third and two thirds of the height, and step the windows so each storey's window sits half a bay over from the one below.\n- **Crown:** the overhang wants corbels under it, one every second block, so that it looks carried rather than floating; deepslate brick stairs upside down would match the base.",
  "None of this changes the footprint or the height, and nothing here touches the courtyard wall. If you want, I can draw the two options as a render from the courtyard first, or go straight to building the string courses and the corbels on the side facing you and leave the other three sides for you to judge in place. Tell me which, or switch the request to build mode with the choice when I ask, and I will start with the side you can see. The whole change is about four hundred blocks and one undo step per side, so any of it can be taken back. I have not looked inside the tower yet; if the floors inside should line up with the new string courses, say so and I will check their heights before I place anything on the outside.",
];

describe.skipIf(!ENABLED)("e2e world: whole replies and the mode after a restart (21, Z1)", () => {
  let r: Rcon;
  let mcp: Mcp;
  let inGame: InGameRequests;
  const sent: ChatMessage[] = [];
  const events: string[] = [];

  const logFrom = () => statSync(LOG()).size;
  /** The server log's lines since `from` that report a problem in the mod. */
  const modProblems = (from: number) =>
    readFileSync(LOG()).subarray(from).toString("utf8").split("\n").filter((l) => /autosketch/i.test(l) && /ERROR|Exception|WARN/.test(l));

  const connect = async () => {
    const ctx = await instanceContext();
    mcp = await startMcp();
    const send = mcp.link.bridge.send.bind(mcp.link.bridge);
    mcp.link.bridge.send = (m) => {
      if (m.type === "chat") sent.push(m);
      send(m);
    };
    inGame = new InGameRequests(mcp.link, {
      promptPlayers: [P.name],
      idleMs: 600_000,
      activityMs: 0,
      subscribe: (fn) => mcp.session.subscribe(fn),
      notify: async (content) => void events.push(content),
      listening: () => true,
      host: mcp.session,
      palettes: () => ctx.book,
      log: () => {},
    });
    mcp.session.inGame = inGame;
    mcp.link.autoLink({ instanceDir: ctx.info.root, plugins: ctx.plugins, palettes: ctx.book });
    await until(() => mcp.link.bridge.connected, 30_000, "the bridge");
  };

  beforeAll(async () => {
    r = await rcon();
    await r.command(`forceload add ${X0} ${Z0} ${X0 + 15} ${Z0 + 15}`);
    await connect();
  }, 300_000);

  afterAll(async () => {
    inGame?.close();
    await r?.command("autosketch clear").catch(() => {});
    await mcp?.close();
    r?.close();
  }, 60_000);

  it("a ~2000-character, three-paragraph world_reply text leaves the MCP as one reply chat, paragraphs as lines, and the mod takes it", async () => {
    // A request is delivered only with a linked work volume (the request's context names it).
    const w = { min: [X0, -61, Z0] as Vec3, max: [X0 + 15, -50, Z0 + 15] as Vec3 };
    await setVolumes(r, w, undefined, mcp.link);
    await until(() => mcp.link.state === "linked", 20_000, "the automatic link");
    const text = PARAGRAPHS.join("\n\n");
    expect(text.length).toBeGreaterThan(1900);
    expect(text.length).toBeLessThan(2200);
    const m: PromptMessage = {
      type: "prompt",
      id: 21001,
      player: P,
      text: "how would you make the tower read better from the courtyard?",
      context: { dimension: OW, position: [X0 + 8.5, -60, Z0 + 8.5], eye: [X0 + 8.5, -58.38, Z0 + 8.5], yaw: 0, pitch: 0, facing: "south" },
      mode: "plan",
    };
    await inGame.onPrompt(m);
    expect(events.at(-1)).toContain("In-game plan request from E2E");
    const from = logFrom();
    sent.length = 0;
    const out = await mcp.call("world_reply", { text, done: true });
    expect(out).toMatch(/^ok · world_reply/);
    const replies = sent.filter((c) => c.kind === "reply");
    expect(replies).toHaveLength(1);
    expect(replies[0]).toMatchObject({ request: m.id, player: P.uuid, lines: PARAGRAPHS });
    // The mod answers a bad frame with an error or drops the link; it does neither.
    expect(await r.command("autosketch status")).toMatch(/MCP connected/i);
    expect(mcp.link.bridge.connected).toBe(true);
    expect(modProblems(from)).toEqual([]);
  }, 120_000);

  it("the mode command needs a player, and after a restart the mod comes back and the MCP relinks with every mode", async () => {
    // RCON is not a player: the mode is a player's setting (21, Part A), so the server refuses.
    const mode = await r.command("autosketch mode plan");
    expect(mode).toMatch(/player/i);
    inGame.close();
    await mcp.close();
    r.close();
    try {
      restartServer();
    } catch {
      // The pack itself sometimes fails to load (seen once in Z1: Integrated Dynamics' parallel
      // registration, "Trying to access unbound value" for one of its blocks); start it once more.
      startServer();
    }
    const from = 0; // the start script starts the log afresh
    r = await rcon();
    await connect();
    expect(mcp.link.bridge.hello?.protocol).toBe(4);
    expect(mcp.link.bridge.hello?.features).toEqual(expect.arrayContaining(["modes", "select"]));
    expect(await r.command("autosketch status")).toMatch(/MCP connected/i);
    expect(modProblems(from)).toEqual([]);
  }, 1_200_000);
});
