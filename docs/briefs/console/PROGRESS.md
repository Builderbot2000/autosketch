# Progress: the console, persistent mode, whole replies (`21`)

The lead's log, one line per step (*How to run this set* in the README). Read this, not old transcripts, to pick the run back up.

| Step | Agent | State | Merge | Notes |
|---|---|---|---|---|
| M1 | cs-m1-r | running | | wave 1, `.claude/worktrees/cs-m`; first agent hit the usage limit, WIP committed, restarted fresh |
| R1 | cs-r1-r | merged | 7088bea | restarted after the usage limit; `world_reply` `text` (≤4000) or `lines`, exactly one; MCP caps reply lines at 1000 (wire has no per-line limit) and splits longer paragraphs at a sentence end/word; `src/core/reply-text.ts`; `ReplyText` (mod common): chat bullets become `• `, bold/code plain; an action line stays its own message, the lines around it one message each. Lead to do after M1: select-mode event text in `src/world/prompt.ts` says `world_reply({choices})` without `text`. Lead tiers green: typecheck, npm 1418, gradle 79 GameTests (one pairing timeout under parallel load, passed on rerun); agent's clienttest 886 |
| C1 | cs-c1-r | running | | wave 1, `.claude/worktrees/cs-c`; first agent hit the usage limit, WIP committed, restarted fresh |

**Settled before the run** (2026-11-28, with the user): the console keys default to `'` and Shift+`'`, because Craftoria binds grave to FTB Ultimine (`21`, *Decisions*).
