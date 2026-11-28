# Console silos (`21`): completion record and follow-ups

Written for whoever picks up work after `21`. Every build step of this set (M1, R1, C1, S1, C2, C3, and the review fixes C3-fix and S1-fix) and the headless close-out Z1 were done on 2026-11-28, each merged into `main` by the lead. `21`'s *Implementation status* describes what was built, its *As built* and *Decisions of the build* sections the choices made on the way, and [PROGRESS.md](PROGRESS.md) is the step-by-step log. What is left is Z2, hands-on in game with the user, led by the lead; its checklist is `docs/briefs/world/test-setup.md`, *4. Console*.

## State at Z1 (branch `silo/cs-z-close-out`)

Z1 changed no code: one e2e test file and docs.

- `npm run typecheck` clean; `npm test` 1425 passed, 18 skipped (opt-in tiers).
- e2e world tier against the Craftoria server (`~/servers/craftoria`, Craftoria 1.37.0, NeoForge 21.1.249) with the jar built from this branch (it replaced the 2026-11-27 build in the server's `mods/`): 16 of 17. `console.test.ts` passes (2 of 2); `components.test.ts` failed, also alone, for a reason outside this set (*Deferred*, since fixed: 17 of 17). The server is left stopped.
- Gradle and clienttest: not run in Z1 (nothing under `mod/` changed). Last lead runs on `main`: gradle 86 GameTests, clienttest 1168 steps (on C3; C3-fix added console steps, its console suite 293).

## What was built

- **Persistent mode (M1, `21` Part A).** The request mode is the player's setting, in memory, `build` after a restart: `/autosketch mode [ask|plan|select|build]`, Shift+Tab and `/mode` in the console, and a picked choice that switches its request's mode (`choices.answered` gains optional `mode` and `player`). Every request carries it; while it is read-only each request is read-only. The wand's `mode` subcommand and `askAlias` are gone (`context add <x y z> <x y z>` names a context box without the wand).
- **Whole replies (R1, Part C).** `world_reply` `text` (≤4000, paragraphs, `- ` bullets, `**bold**`, `` `code` ``); the MCP sends paragraphs as `chat` lines; `ReplyText` on the mod side; chat's fallback prints a reply as one message.
- **The console (C1–C3, Part B).** A Claude Code–style panel in the client half: collapsed icon, expanded panel, focused input (`'` focuses, Shift+`'` toggles), multi-line draft and history, footer with the mode, every agent frame as a transcript entry (prompts, status rows with folded activity and Ctrl+O, replies, questions by keys, notices), Ctrl+C to copy or stop, slash commands with completion from the server's tree, clickable reply, choice and status-row lines, settings in a `Console` group.
- **Server half (S1).** `console.prompt`, `console.mode`, `console.command` answered in the mod; the console marker as relay op 5 `HELLO`; every agent frame relayed whole to a console client and nothing printed in its chat; `log all` viewers each get console or chat.
- **Close-out (Z1).** `test/e2e/world/console.test.ts` on the real server; `21`'s statuses, *Open* and Z1's decisions; `test-setup.md` step 4 corrected and section 4 added; this file.

## How the work ran

One fresh agent per step, never resumed or messaged (the hook blocks SendMessage to `cs-…`). M1, R1, C1 and Z1 were interrupted by usage limits and restarted as `-r` agents. Review fixes ran as their own steps: C3-fix (status-row buttons clickable in the console, decided by the lead on the user's instruction) and S1-fix (a GameTest budget counted in ticks that catch-up ticks used up; the lead extended the fix to two more bridge tests in `bcae363`). Waves: 1 M1, R1, C1; 2 S1; 3 C2; 4 C3, C3-fix, S1-fix; 5 Z1.

## Decisions taken during the work

All are recorded in `21` (*As built (M1)*, *(R1)*, *(S1)*, *Decisions of the build* for C1, C2, C3 and Z1) or in `13`, `16` and `19`.

- Console keys `'` and Shift+`'` (user, before the run: Craftoria binds grave to FTB Ultimine).
- `choices.answered` carries `mode` and `player` on a switching pick (M1): the one wire change besides `world_reply` `text`.
- The marker is relay op 5 `HELLO`, not the channel version, which NeoForge requires to match (S1).
- Focus is a non-pausing `Screen` that draws only the panel; the panel stays above the hotbar and status rows and short of the crosshair (C1).
- A prompt's answer is a dim line under it; Shift+Tab skips modes the MCP refuses; Ctrl+C copies a selection, else stops (C2).
- Focus stays after a slash command, against *Keys* (C3): to be confirmed in Z2.
- Status-row buttons clickable in the console (C3-fix).
- The headless close-out stands in for the player at the MCP's edge, since no player can join the headless Craftoria server (Z1).

## For Z2

Use the `ingame-setup` skill (rebuild the MCP and the jar, put the jar in the Craftoria client's `mods/`), then go through `docs/briefs/world/test-setup.md`, *4. Console*, checks 11–17:

- the panel over a live world while walking and building, and its size at the user's GUI scale (C1 found scale 4 cramped at 854×480);
- `'`, Shift+`'` and Ctrl+C with Craftoria's bindings and the user's layout; NeoForge's red mark on the pair in Controls (acceptable, or another default for the toggle);
- whether one folded activity line per request (Ctrl+O for the rest) is enough while moving;
- focus staying after a slash command (C3's departure from *Keys*);
- a long reply as one entry, a question answered by keys, the status-row buttons clicked;
- the mode back to `build` after a restart, seen from the client;
- whether the transcript should survive a reconnect within one server session (`21`, *Open*).

Record the results and any default changes in `21`, set its *Status* line, and close the set in PROGRESS.md.

## Deferred, not blocking

- Bridge GameTests time out in ticks while the fake MCP runs on wall clock; three known exposures are at 2400 ticks. If another flakes under load, raise its `timeoutTicks` and wait for frames before reading them.
- The Craftoria server pack sometimes fails to load in Integrated Dynamics' parallel registration (seen once in Z1); `console.test.ts` starts it once more, the other e2e files don't.
- **`components.test.ts` (e2e, `17`) failed since `19`'s queueing**, not from this set: after the candidates answer resumes the ask request, its turn counts as running, and the test's next `build` prompt is queued (`in-game request … queued at 1`) instead of delivered, because the test wires no `turnEnds` and so no turn ever ends. Canvas Z1 ran only `canvas.test.ts`, so nothing caught it. Fix in the test: wire `turnEnds` and end the turn before the `build` prompt, as `canvas.test.ts` does with its Stop hook. **Fixed by the lead after Z1** (2026-11-28): the test wires `turnEnds` to a local callback and ends the turn after `component_set`, before the `build` prompt; e2e world tier 17 of 17 on Craftoria.
- From the canvas set, still open: a stop can't interrupt a script mid-evaluation (QuickJS is synchronous); whether done status lines should also offer `[Undo request]`.
