# 22 — Modes and permissions

Today the request mode mixes two things. `ask` and `plan` say what kind of answer the player wants, while `build` and `select` say what the agent may change. A player who wants a read-only answer that also sets their volumes, or a build that doesn't touch their volumes, can't say so. A plan that leads to building has to switch modes. Standard agent interfaces (Claude Code, Cursor, Copilot) separate the two: a few **modes** (ask, plan, agent) and **permissions** that the player turns on, or grants when the agent asks at the moment it needs them. This spec makes Autosketch work that way. `build` becomes **agent mode**. `build` and `select` become **permissions**.

Status: designed with the user 2026-11-28 (*Decisions*). Not built. Builds on `13` (B6 request modes, `world_volumes`, read grants), `18` (select, choices, mode switch), `19` (requests, status lines, stop, canvas) and `21` (the mode setting, the console).

## Decisions

Settled with the user on 2026-11-28.

- **Three modes: `ask`, `plan`, `agent`.** Shift+Tab cycles them. `agent` replaces `build`. `select` is no longer a mode.
- **Two permissions: `build` and `select`.** `build` covers edits and drafts. `select` covers volume changes and wide world reads (*Model*).
- **`ask` and `plan` are read-only whatever the permissions.** In them, edits and drafts are refused, as now. Nobody is asked.
- **The `select` permission is independent of the mode.** It applies in all three modes, so the old select mode becomes "ask, with select".
- **A missing permission is asked for at the moment it is needed.** When the agent makes a call that needs a permission the request doesn't have, the MCP holds the call and asks the player: *Yes* (for this request), *Yes, keep it on*, or *No*. The call goes ahead or is refused on the answer. This mirrors Claude Code's permission prompt.
- **Defaults: agent mode, both permissions ask-first.** Like Claude Code's default mode, the first edit and the first volume change of a session ask. The settings live in memory, so a server restart resets them (`21`, *Part A*).

## Principles

1. **Mirror Claude Code** (mirror-claude-code-ux). Shift+Tab cycles the mode, a permission prompt holds the tool call, "Yes, don't ask again" turns the permission on, and "No" can carry a note to the agent.
2. **Modes and permissions are the player's** (`13`, B6; `21`, principle 2). The player sets them by command, Shift+Tab, a prompt answer, or a choice they pick. The agent can ask for them but can never grant them to itself. This is the one place the MCP enforces rules on the agent (advise-dont-constrain, exception).
3. **They apply to in-game requests only.** With no in-game request open (the user working at the terminal), nothing here applies. Claude Code's own permissions govern that path.
4. **The setting lives in the mod and the MCP enforces it** (`21`, Part A). The mod owns the per-player mode and permissions. The MCP reads them from the prompt, plus every change the mod reports, and refuses or holds calls.

## Model

### Modes

| Mode | The agent may | Edits and drafts |
|---|---|---|
| `ask` | read, look, answer in words | refused (`request_mode`) |
| `plan` | read, look, propose in words; usually ends with a "Go ahead" choice | refused (`request_mode`) |
| `agent` | everything its permissions allow | need `build` |

### Permissions

- **`build`**: edits on the linked document, meaning every journal entry that runs write guards (`13`, B6: `doc.edit`, `group`, undo, redo, restore, whatever tool or script makes it). It also covers drafts: `scope_fork`, `doc_new`, `doc_open`, and mutating calls on a sandbox (`DRAFT_TOOLS` and the scope rule in `src/world/modes.ts`).
- **`select`**: volume changes (`world_volumes`) and the **select read grant**, which is block reads within `selectChunks` of the player (`13`, *Read grants in select mode*). The grant serves `world_search`, `world_fill`, `world_expand` and the world view outside the volumes.
- **Not covered by either:** reads inside the volumes, and anything inside the canvas. A work volume inside the canvas (a brush move) and reads inside the canvas stay allowed with no permission and in every mode (`19`). Saved selections, cameras, checkpoints, exports and the library are not edits on the linked document, as before.

### States and scope

- **Each permission is `on` or `ask`** per player. `on` lets matching calls through. `ask` holds them and asks. There is no `deny` setting, because ask and plan mode already give a hard "no edits".
- **A request carries the permissions in force when it was sent**: the player's `on` permissions, plus `select` when sent with `/autosketch select` (*Commands*).
- **A *Yes* adds the permission to that request** until the request ends. Later calls on the same request don't ask again. Reason: a build is hundreds of ops, and asking on every call would make agent mode unusable. Claude Code's *Yes* is per call, but its calls are coarser.
- **The mode and permission settings are live.** A change the player makes while a request runs (Shift+Tab, `/autosketch permissions`) applies to that request's next call, and the MCP adds a `world:` note to the next result: *"The player switched to plan mode: edits are now refused."* A call already running finishes. This replaces `21`'s rule that the open request keeps the mode it was sent in. Reason: Claude Code's Shift+Tab takes effect mid-turn, and a player who sees the agent going wrong should be able to make it read-only at once. Stop (`19`) remains the way to interrupt.
- **Effective rule for a call:** mode = the player's live mode. `build` is allowed when `build` is on, or in the request's set. `select` is checked the same way.

### The permission prompt

- **When:** in any mode, a call needs `select` and doesn't have it. In agent mode, a call needs `build` and doesn't have it. The MCP's call hook (`RequestModeRule.before`, which can be async) holds the call and puts a **permission question** to the request's player.
- **It is a question in the existing choices machinery** (`18` piece 7, `core/choices.ts`): clickable lines in the console or chat, keys `1`–`3` in the console, a typed number on a vanilla client, folded once answered. Its lines:

  ```
  Agent wants to edit the build (fill, 1 240 blocks)        ← build
  Agent wants to set your volumes (work 32×18×40)            ← select (world_volumes)
  Agent wants to search the world around you (world_search)  ← select (read grant)
   [1] Yes
   [2] Yes, keep build on
   [3] No
   or type what the agent should do instead
  ```

  The first line names the permission and the call, with a short summary when the hook knows one (the tool and, for an op, its size). It is a measurement, not a judgement.
- **Answers:**
  - *Yes*: the permission is added to the request, and the held call runs.
  - *Yes, keep … on*: the same, and the player's setting turns `on`. `choices.answered` carries `permission` and `player` so the mod sets it, the same path as a mode switch (`21`, *As built (M1)*).
  - *No*: the call is refused with `permission_denied`. Nothing ran. The agent is told plainly: *"The player declined build for request 12 (fill). Nothing was written. Continue without it or answer with world_reply."*
  - *Typed text* (not a digit): *No*, with the text added for the agent: *"…declined build. The player said: 'use the spruce instead'."* This mirrors Claude Code's "No, and tell Claude what to do differently".
- **While a question is waiting:** the request's status line shows `waiting for permission`, and the console's question flag lights (`21`). Stop (Ctrl+C, `/autosketch stop`) answers *No* and stops the request. A disconnect, or the request ending, answers *No*. The question has no timeout, as in Claude Code. Prompts the player sends meanwhile queue as usual (`19`). Only one permission question is open per request. A second call needing the same permission waits on the same answer.
- **Selecting needs the mod.** When `select` comes into force on a request (sent with it, or a *Yes* to it), the mod opens the select read grant centred on that request's `context.position`. The grant is replaced by the next request that has `select`, and closed when `select` is turned off or the connection closes. The mod learns about a *Yes* from `choices.answered`, as it learns about *keep on*.
- **Backstop:** the write guard stays. Any write that reaches the linked document without `build` (a path the hook didn't see as mutating) is refused with `request_mode`, as now. It does not prompt, because guards are synchronous.

### Plan → agent

A plan's *"Go ahead"* choice is `{text, mode: "agent"}` (`18` piece 7, *Mode switch*, with `build` renamed). Picking it switches the player's mode to agent **and grants `build` for that request**, because picking "Go ahead" on a plan is already consent to build it. The line reads `[1] Go ahead (switches to agent, allows build)`. No second prompt follows. `select` is not granted this way. It still asks if the plan needs it.

## Commands and keys

- **`/autosketch mode <ask|plan|agent>`**, or Shift+Tab in the console, which cycles agent → plan → ask → agent (Claude Code's order: default, then the more restrictive modes).
- **`/autosketch permissions`** shows both. **`/autosketch permissions <build|select> <on|ask>`** sets one. The console has `/permissions` (`21`, *Slash commands*). Confirmed as `Permissions: build on · select ask`.
- **Sending from chat:** `/autosketch ask|plan|agent <text>` sends in that mode for that request only (`21`, *Sending*). `/autosketch build <text>` is removed, with no alias (`21` removed aliases).
- **`/autosketch select [text]` stays as a shortcut.** It sends a prompt in the player's current mode with `select` granted for that request, framed as a select request (`18` piece 1: the player's words, or the block under the crosshair as the starting point). Reason: "select this", with no text and a crosshair, is the most common way to start selecting, and typing the command is itself the grant.
- **`/autosketch done`** keeps its job: it ends the open request (`prompt.close`). After that no in-game rule applies.

## Console and HUD

- **The footer** (`21`, *Footer*): `⏵ agent mode · build ask · select ask · shift+tab to cycle`. Mode words as Claude Code shows them: agent mode shows plain, plan shows `⏸ plan mode`, ask shows `? ask mode`. A permission that is `on` shows in the accent colour.
- **The mode chip** on a sent prompt: `A` ask, `P` plan. Agent gets no chip, as Claude Code marks only non-default modes. A permission granted for the request adds a small `+b` or `+s` after the prompt.
- **A permission question** in the console is a question entry like any other. Keys `1`–`3` answer it while the console is focused. The panel expands when the question arrives (as it already does for questions, `21`), so the player sees it even while building with the console collapsed.
- **The HUD request line** (`16`) shows `waiting for permission` while a question is open.

## Wire

Protocol 5. The mode values change, so this is a version bump rather than a feature (`13`, *Versions and features*). Single-player focus: the mod and MCP ship together, and a protocol-4 side gets `version_mismatch` with the usual upgrade notice.

| Direction | Message | Change |
|---|---|---|
| both | `hello` | `modes` lists `ask`, `plan`, `agent`. The MCP's hello gains `permissions: ["build", "select"]`, the ones it enforces. |
| mod → MCP | `prompt` | `mode` ∈ `ask \| plan \| agent` (absent means `agent`). New `permissions: ("build" \| "select")[]`: those in force for this request (`on` settings, plus `select` from `/autosketch select`). The `select` flag that framed a select request becomes `select: true`, set only by the shortcut. |
| mod → MCP | `settings` *(new)* | `{player, mode, permissions}`: the player's live mode and their `on` permissions, sent on every change and on connect. This is how the MCP applies live changes. |
| MCP → mod | `chat` (question) | A permission question is a choices question with `kind: "permission"`, `permission` and `call` (tool name and summary), so the console can render it as a permission entry. |
| MCP → mod | `choices.answered` | Gains `permission` (the one granted) and `keep` (bool), with `player`. The mod opens the select grant on a `select` grant and sets the setting on `keep`. A mode-switch answer to `agent` carries `mode: "agent"` and `permission: "build"`. |
| MCP → agent | refusals | New `permission_denied`. `request_mode` stays for edits in ask and plan mode, and its text offers a `{mode: "agent"}` choice instead of `build`. |
| MCP → mod | `ui.state` `request` | Gains `waiting: "permission"` while a question holds a call. |

Retired: modes `build` and `select`, and the select grant's tie to `mode: "select"` (it now follows the `select` permission).

## Changes to other specs

- **`13`**: B6 becomes this spec's *Modes* and *Permissions*. The `world_volumes` rule ("allowed in select and build") becomes "needs `select`, or a work volume inside the canvas". *Read grants in select mode* opens on the `select` permission, centred on the request's position. `prompt.close` stays.
- **`18`**: piece 1's mode `select` becomes the `/autosketch select` shortcut plus the `select` permission. Piece 7's *Mode switch* takes `ask`, `plan`, `agent`, and a switch to agent grants `build`. The note "not `select`" is dropped.
- **`19`**: status line state `waiting for permission`. Stop answers an open permission question *No*. The brush-move rule is unchanged.
- **`21`**: Part A's store holds the mode and the two permissions. Shift+Tab cycles three modes. *Changes to the read-only hold* is replaced by live settings. Chips and footer as in *Console and HUD*. `/permissions` is added to the slash commands.
- **`src/world/modes.ts`**: `READ_ONLY_MODES` = `ask`, `plan`. `VOLUME_MODES` is removed in favour of the permission check. `MODE_ALLOWS` and the refusal texts are rewritten for three modes and two permissions.

## Steps

| Step | Side | Content |
|---|---|---|
| W1 | both | Protocol 5: modes renamed, `prompt.permissions`, `settings`, the question `kind: "permission"`, `choices.answered` `permission`/`keep`, `ui.state` `waiting`, `permission_denied`. Codecs on both sides, golden vectors (the changed `prompt-*` and `hello-*`, new `settings-*`, `chat-question-permission`, `choices-answered-permission`), fake host. |
| M1 | mod | `PlayerModes` becomes `PlayerSettings` (mode and permissions; defaults agent, ask, ask). `/autosketch mode`, `/autosketch permissions`, the `/autosketch select` shortcut, and `/autosketch build` removed. `settings` sent on change and on connect. The select grant follows the permission. `choices.answered` sets the setting on `keep`. GameTests. |
| P1 | MCP | `RequestModeRule` on live settings plus the request's set. The async hold and the permission question. *Yes* / *keep* / *No* / typed text. `permission_denied`. `world:` notes on a live change. Plan → agent grants `build`. Event text (the mode line names the mode and both permissions). To confirm here: every tool that can write the linked document reports `mutating` to the hook, so the guard backstop never fires on an ordinary path. Unit tests. |
| C1 | client | Footer, chips, the permission entry with keys 1–3, expanding on a question, Shift+Tab over three modes, `/permissions`. Client tests. |
| Z1 | both | e2e world tier on the headless Craftoria server: the first edit of a session asks and *Yes* lets it through. *Keep on* means the second request doesn't ask. *No* with a note reaches the agent. Select in ask mode asks and opens the grant. Shift+Tab to plan mid-request refuses the next edit with the note. Settings reset after a restart. |

## Open questions

- Whether `ask` mode should be able to *offer* a switch to agent the way plan does, or whether that is plan's job only. Today any `world_reply` choice may switch modes, so this spec leaves it open.
- Whether a third permission is needed later, for example `world` for patches beyond the work volume, or one for exports. Nothing needs one now.
