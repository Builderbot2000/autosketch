# Progress: the console, persistent mode, whole replies (`21`)

The lead's log, one line per step (*How to run this set* in the README). Read this, not old transcripts, to pick the run back up.

| Step | Agent | State | Merge | Notes |
|---|---|---|---|---|
| M1 | cs-m1-r | merged | 3e5c1a8 | restarted after the usage limit; `PlayerModes` + `RequestMode` (mod prompt/); `choices.answered` gains optional `mode` + `player` (uuid) on a switching pick, new vector `choices-answered-mode`, within protocol 4 / `choices.fold` (no frame the server half saw carried it); hold rule needed no MCP change; action-bar confirmation plain line, `ActionBarHold` keeps it; console/RCON `pos1/pos2` always set work, `context add <x y z> <x y z>` replaces `mode context` (e2e harness updated); `askAlias` retired key, logged once, dropped on next write; `UiRelayGameTests` counts frame parts only (every channel client now gets the mode action on connect). Lead after merge: select-mode event text says `world_reply({text, choices})`. For Z1: `docs/briefs/world/test-setup.md` step 4 still says `/autosketch mode context`. Lead tiers green: typecheck, npm 1419, gradle 83 GameTests; agent's clienttest 886 |
| R1 | cs-r1-r | merged | 7088bea | restarted after the usage limit; `world_reply` `text` (≤4000) or `lines`, exactly one; MCP caps reply lines at 1000 (wire has no per-line limit) and splits longer paragraphs at a sentence end/word; `src/core/reply-text.ts`; `ReplyText` (mod common): chat bullets become `• `, bold/code plain; an action line stays its own message, the lines around it one message each. Lead to do after M1: select-mode event text in `src/world/prompt.ts` says `world_reply({choices})` without `text`. Lead tiers green: typecheck, npm 1418, gradle 79 GameTests (one pairing timeout under parallel load, passed on rerun); agent's clienttest 886 |
| C1 | cs-c1-r | running | | wave 1, `.claude/worktrees/cs-c`; first agent hit the usage limit, WIP committed, restarted fresh |

**Settled before the run** (2026-11-28, with the user): the console keys default to `'` and Shift+`'`, because Craftoria binds grave to FTB Ultimine (`21`, *Decisions*).
