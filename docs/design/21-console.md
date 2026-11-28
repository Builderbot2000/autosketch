# 21 — The console: in-game prompt session, persistent mode, whole replies

Prompting from the game takes too much typing. Every request repeats its mode (`/autosketch plan <text>`), chat's input line is narrow and forgets the draft when it closes, and the agent's output fills the player's chat with activity lines, status lines and answers chopped into many `Agent:` messages. This spec adds **the console**, a Claude Code–style session in the client half: a transcript panel and an input line that the player expands, collapses and types into independently. All of the agent's output goes there instead of chat. The request mode becomes a setting the player switches.

Status: designed with the user 2026-11-28 (*Decisions*). Not built. Builds on `13` (in-game requests, modes B6, the wand), `16` (client half, HUD, key bindings, settings), `18` piece 7 (choices, mode switch) and `19` (status lines, stop, queue).

## Decisions

Settled with the user on 2026-11-28.

- **A dedicated console in the client half**, not chat capture and not shorter commands. A sticky "chat goes to the agent" mode was set aside: it is a hidden state, it sends talk meant for chat to the agent (or the reverse), and it competes with other mods that read chat.
- **The console works like a Claude Code session.** A transcript, an input line with the mode shown under it, Shift+Tab to cycle the mode, Enter to send (queued mid-turn), Ctrl+C to stop, ↑ for earlier prompts, and slash commands.
- **Showing it and typing into it are separate.** The panel can stay expanded while the player moves around and builds, so they can watch the agent work. The hotkey moves input onto the console as `T` does for chat, and Esc gives input back without hiding the panel. A second key expands or collapses it. Collapsed, only an icon shows.
- **The panel stays small.** It must not dominate the player's view (*Size*).
- **All agent output goes to the console** for a player whose client has the client half: replies, activity, status lines, choices and the MCP's notices. Their chat gets none of it. Chat stays the fallback for vanilla clients.
- **The hotkey defaults to `'` (apostrophe).** The spec first chose `` ` `` (grave), but in the Craftoria instance grave is FTB Ultimine's hold-to-veinmine key; apostrophe and semicolon are unbound there. Changed with the user on 2026-11-28.
- **Ctrl+C stops the running request.**
- **The mode is a per-player setting that lasts the session.** The server half keeps it in memory, so it resets to `build` when the server restarts.
- **`/autosketch mode` sets the request mode.** The wand mode is switched only by its key (swap-hands while holding the wand, as now). The `/autosketch mode work|context|focus|canvas` form is removed.
- **No command alias.** The `askAlias` config and its short root are removed.
- **A reply is one message** with paragraphs, not one message per 100-character piece (*Part C*).
- **The vanilla-client fallback is frozen.** A client without the client half keeps today's paths (chat commands, chat output, particle outlines, numbered choices), but new features aren't built for it. It changes only where shared code changes it anyway, such as *Part C*'s one-message replies, which the server half prints. Reason: the mod is one jar, so single-player and the user's own client always have the client half. A vanilla client only occurs when someone joins a dedicated server without the mod, which is outside the single-player focus. Making the client half required (and deleting the fallback) is the next step if keeping it working starts to cost real time.

## Principles

1. **Mirror Claude Code** (mirror-claude-code-ux). Where Claude Code has a convention for something the console does, the console follows it, unless Minecraft needs the key for something else (Esc, *Keys*).
2. **The mode is the player's permission** (`13`, B6). Only the player sets it: with `/autosketch mode`, Shift+Tab, `/mode`, or a choice they pick (`18` piece 7). The agent never changes it.
3. **Vanilla clients keep a working path.** Everything the console sends has an `/autosketch` command, and output falls back to chat. The console adds a better way in without taking the old one away.
4. **The world stays in front.** The console is an overlay beside play, not a screen that replaces it.
5. **No new MCP logic.** The MCP already takes `mode` on every `prompt`, queues and stops requests, and sends `chat` frames. Choosing the mode moves into the mod, and where output is shown is the mod's business.

## Part A — Persistent mode and commands

### Model

- The server half keeps a map from player UUID to `RequestMode` in memory (`ask | plan | select | build`). It starts empty, and a missing entry means `build`. Air mode (`AirMode`) is kept the same way.
- **`/autosketch mode <ask|plan|select|build>`** sets it. The command suggests only the modes the MCP's hello lists; any other mode is refused with `unsupported_mode`, and the setting doesn't change. `/autosketch mode` with no argument shows the current mode. A change is confirmed in the console, or on the action bar without it: `Mode: plan (read and propose only)`.
- **The wand mode** is cycled only by the swap-hands key while holding the wand (`WandControl`, unchanged). This works on a vanilla client because the server sees the key. The action bar still shows the wand mode, and `/autosketch status` lists it.

### Sending

- **From the console:** whatever the player types (that isn't a slash command) is sent in the current mode (*Part B*).
- **From chat** (vanilla clients, or by choice): `/autosketch ask|plan|select|build <text>` as now. It sends in that mode **for that request only** and leaves the setting as it is. There is no bare `/autosketch <text>`: next to the subcommands it would mean that a prompt starting with `stop`, `mode` or `clear` runs that subcommand.

### Changes to the read-only hold

This replaces `13`'s B6 rule ("a read-only request holds its mode until `/autosketch done`, the next delivered request or a disconnect").

- While the player's mode is `ask`, `plan` or `select`, every request they send is read-only. The MCP's mode rule is unchanged and still reads the mode of the open request.
- **Switching to `build` is how the player lifts it.** The next request carries `build`. The open read-only request keeps its mode until it ends, because a permission doesn't change halfway through a turn. Picking a choice with a `mode` (`18` piece 7) still switches the open request, and it now also sets the player's setting to that mode.
- **`/autosketch done` stays and keeps its job:** it ends the open read-only request (`prompt.close`) without changing the setting.
- The agent can't change either one. `world_reply` with `done` still leaves the request's mode in force.

### Removed

- `askAlias` (mod config) and the alias root it registered (`PromptModule.alias`), with its GameTests. The config key is ignored with a log line if it is still set.
- `/autosketch mode work|context|focus|canvas` (`VolumeCommands`). The new `mode` subcommand belongs to the prompt module.

### As built (M1, 2026-11-28)

- **The store** is `PlayerModes` (server half, `…prompt`): a map from UUID to `RequestMode`, a missing entry meaning `build`, emptied on server start. `set` refuses a mode the MCP's hello doesn't list (`unsupported_mode`, `no_link` without an MCP) and leaves the setting; a change tells its listeners and sends the `mode <m>` client action (op 3), which also goes out on join and when the link connects. `InGamePrompts.request(player, text, bridge)`, with no mode, sends in the setting (a `select` setting sends a select request with its grant): the console's entry point for S1.
- **The confirmation** is a plain action-bar line (`Mode: plan (read and propose only)`). The client half's `ActionBarHold` already keeps the wand's repeating line from overwriting a line that isn't a mode line, so the server half needed nothing more.
- **The hold rule needed no MCP change.** The MCP's hold already ends with the next delivered request, which now carries the player's setting, so switching to `build` lifts it with the next request; `/autosketch done` still sends `prompt.close` and leaves the setting.
- **A picked switch reaches the mod on `choices.answered`** (decided in M1). No frame the server half sees carried it: the pick's `ui.request` (`choices.pick {id, index}`) has no mode, a typed number is an ordinary `prompt`, and the choice reply names the mode only in its text, while the MCP may still refuse the switch (another player's pick). So `choices.answered` gained optional `mode` and `player` (`13`, *Folding*), sent only when the switch was taken, after the MCP's own checks; the mod sets that player's setting and confirms it on the action bar. Within protocol 4 and feature `choices.fold`, no vector changed (`choices-answered-mode` is new).
- **Without a player** (server console, RCON), `pos1`/`pos2 <x y z>` always set the work volume, and `context add <x y z> <x y z>` names a context box, since `mode context` is gone; the e2e harness uses it.
- **`askAlias`** is listed as a retired key (`AutosketchConfig.RETIRED_KEYS`): a file that still sets it logs one line on load and loses it on the next write.

## Part B — The console

### Three states

| State | What shows | Input |
|---|---|---|
| **Collapsed** | An icon only. | The game, as normal. |
| **Expanded** | The panel: recent transcript plus the input line, drawn as an overlay. | The game, as normal: the player moves, builds and uses the wand while watching. |
| **Focused** | The panel, taller and scrollable (*Size*), with a cursor in the input line. | The console, as chat takes input while open. The mouse is free and movement keys type. The game doesn't pause. |

- Focus and expansion are independent. Focusing a collapsed console expands it and focuses it. Esc from focus returns to whatever expansion state the console had before.
- Every state survives the others: the draft, the transcript's scroll position and the expansion stay.

### Keys

| Key | Where | Does |
|---|---|---|
| `'` (default, `console_focus`) | in game | Focuses the console, expanding it if it was collapsed. |
| Shift+`'` (default, `console_toggle`) | in game | Expands or collapses the console without focusing it. |
| Enter | focused | Sends the prompt in the current mode, or runs the slash command, then leaves focus (as chat closes after sending). After a sent prompt the panel stays expanded, even if it was collapsed before focusing, so the player watches the reply (changed with the user 2026-11-28 after the first in-game test). A prompt sent while a request runs is queued (`19`, *Queueing*). Empty input: does nothing (changed with the user 2026-11-28; Esc leaves). |
| Shift+Enter | focused | New line. |
| Shift+Tab | focused | Cycles the mode through the ones the MCP's hello lists: build → ask → plan → select → build. This sets the player's setting. |
| ↑ / ↓ | focused | On the first or last line of the input: earlier and later prompts from this session (client memory, at most 50). Otherwise moves the cursor. While a question is open: moves between its choices (*Questions*). |
| Ctrl+C | focused | With text selected: copies. With nothing selected: stops the running request (`19`, *Stop*), the same as `[Stop]` and `/autosketch stop`. With no request running: a line in the transcript, nothing else. |
| Ctrl+O | focused | Shows or hides activity detail in the transcript (*Transcript*), as Claude Code's transcript toggle does. |
| Scroll, PgUp/PgDn | focused | Scrolls the transcript. |
| Esc | focused | Leaves focus and keeps the draft. The panel stays expanded if it was. |

- Inside the input, keys type: the apostrophe and its shifted character are characters there, as in chat.
- **Why Esc doesn't stop the request** as it does in Claude Code: Esc is Minecraft's key for leaving every screen, and a player who presses it to get out of the console mustn't stop a build by accident. Ctrl+C stops.
- **Why Enter leaves focus:** in game the player usually sends and goes back to looking and building, as with chat. The panel stays expanded, so they keep watching. A setting (`console.keepFocus`, default off) keeps focus after sending.
- **Key conflicts.** NeoForge's key-binding screen already marks conflicts. `/autosketch status` and the install check (`14`) report when `console_focus` or `console_toggle` shares a key with another binding in the instance. Checked before building (2026-11-28): Craftoria binds grave to FTB Ultimine, and nothing to apostrophe, hence the default.

### Size and place

- **Bottom-right corner, above the hotbar's height.** Vanilla leaves that corner empty in play; chat is bottom-left and the HUD (`16`) top-left. The settings screen can move it to the left (`console.side`).
- **Expanded:** at most 40% of the screen's width and 8 transcript lines (both settings: `console.width`, `console.lines`), on a translucent background (`console.opacity`, default 40%). The newest entries show. Older ones scroll out of view and stay in the transcript.
- **Focused:** the same width, and up to 50% of the screen's height, scrollable. The background is a little darker so the text is easy to read while typing.
- **Collapsed:** a 12 px icon in the same corner showing:
  - the current mode as a coloured letter: A ask, P plan, S select, B build;
  - a spinner while a request is `working` or `stopping`;
  - a queue badge (`2`) when prompts are queued;
  - a dot when there are new entries the player hasn't seen;
  - `?` when the agent is waiting on a question.
  It doesn't expand by itself. When a reply arrives while collapsed, its first line shows beside the icon for 5 seconds (`console.peek`, default on).
- It hides under F1, while another screen is open (menus, inventories, the library), and in replay (`16`).

### Input line and footer

- The input sits at the bottom of the panel. It is one line and grows to at most 6 lines as the text wraps or gets new lines. The draft is kept until it is sent, but not past leaving the world.
- **The footer**, under the input, mirrors Claude Code's status row: the mode and its meaning (`⏸ plan mode — look and propose only · shift+tab to cycle`), then `n queued`, then `ctrl+c to stop` while a request runs. It shows while expanded as well as focused, so the mode is always visible.
- Prompts can be up to the protocol's prompt length (`13`), not chat's 256 characters, because the console sends them as a `ui.request` and not as a typed command (*Wire*).

### Slash commands

The input runs slash commands as Claude Code does. A line starting with `/` is a command, not a prompt.

- **Every `/autosketch` subcommand is reachable without the prefix:** `/stop`, `/queue cancel 2`, `/mode plan`, `/done`, `/select …`, `/canvas …`, `/focus clear`, `/status`. The console sends `/autosketch <rest>` through the normal command path, so permissions and results are exactly the command's. The command's feedback lands in the transcript, not chat.
- **Completion:** typing `/` lists the subcommands. Arguments complete from the server's command tree (the same suggestions request chat uses, rooted at `/autosketch`), shown as a list above the input. Tab accepts.
- **Console-only commands:**
  - `/help`: lists the keys and commands.
  - `/cls`: clears the panel's view of the transcript. It changes nothing on the MCP or in the world. It is named `/cls` because `/clear` is the `/autosketch clear` subcommand (it clears the volumes).
- **Not game commands.** `/tp` or `/gamemode` typed here are refused with "game commands go in chat", and nothing is run. Reason: a second place to run any command would make the console another chat, and some names exist in both trees with different effects (vanilla `/clear` empties the inventory; `/autosketch clear` clears the volumes).
- **Locked states** (`16`, *Mod side*): with no MCP connected, or one too old, prompts aren't sent and the footer says why. `/status`, `/help` and `/cls` still work.

### Transcript

One transcript per player per session, in client memory (at most 500 entries), cleared on leaving the world. Entries, oldest first:

- **The player's prompt**, with its mode chip, and `queued #n` while it waits.
- **The request's status row** (`19`, *Status line*): `⏳ Working · 14 calls · 0:42 [Stop]`, `✔ Done …`, `■ Stopped … [Undo request]`, `⧗ Queued [Send now] [Cancel]`. It is updated in place, as the client half already updates the status line in chat, except when a request that had ended works again (an answered question resumes it): its row then moves to the end of the transcript, under the question and the answer, so the working status shows where the player is reading.
- **Activity.** By default, a request's activity lines fold into its status row as its latest line, dimmed (`· fill 12×4×9 stone_bricks`). The panel then grows by one row per request, not one row per tool call. With Ctrl+O they show in full under the row, dimmed and italic, as in chat now.
- **The agent's replies**, as whole paragraphs wrapped to the panel's width, with `Agent` once at the top (*Part C*). Clickable lines (`17`, a candidates list) are underlined and clickable while focused.
- **Questions** (`18` piece 7): the question's text, then its choices as a list. While focused, ↑/↓ (or the digit) selects a choice and Enter answers. "Or type your own answer" means typing in the input, and Enter sends the text as the answer. Once answered, the list folds to the chosen line, as folding does in chat now. A question also sets the icon's `?`.
- **Notices** from the MCP (`notice`: stopped, cancelled, nothing running, refusals) and the delivery result of a prompt (`delivered`, `queued #2`, `not delivered: no_link`), as dim one-line entries. The action bar keeps only the wand's and the volumes' own messages.

## Output routing

- **A player whose client registered the UI channel, with the link `connected`:** the server half relays every frame for that player — `chat` of each kind (`activity`, `reply`, `status`), the choice replies, `choices.answered` and `notice` — to their client half (relay op 0, whole frames, as `status` and folded choices already are) and **prints nothing** to their chat. The client half adds them to the console.
- **Everyone else** (vanilla clients, an older client half without the console) gets chat as now, with replies as one message (*Part C*).
- **Other viewers.** A player with `/autosketch log all` sees other players' agent output in their own console if they have one, and in chat if not. `log off` still hides activity everywhere.
- **The relay is the mod's own.** Both halves ship in one jar, so this needs no MCP feature or protocol change. The server half learns that a client can take it from the channel registration it already tracks, plus a client-half feature marker `console` in the channel's version handshake, so a client half from before the console still gets chat.

## Part C — A reply is one message

### What happens now

1. `world_reply` takes `lines` (1–20 strings), and the agent puts one paragraph, often one sentence, in each.
2. The mod hard-wraps each line at 100 characters (`ChatRules.wrap`, `WRAP`) and prints **each piece as its own chat message**, each starting with `Agent: ` (`InGamePrompts.format`).

So one paragraph becomes several `Agent:` messages, broken at a character count unrelated to the chat's real width, and each one is a separate entry in chat's history.

### Change

- **One reply = one message.** `Agent` once, then the paragraphs. In the console, each paragraph is wrapped to the panel's width. In chat (the fallback), the paragraphs are joined with line breaks into one `Component`, so Minecraft wraps them to the chat width by pixels and treats them as one message (one history entry, one fade).
- **No hard wrap for replies.** `ChatRules.wrap` stays only for activity lines in chat.
- **Clickable lines and choices** keep their own message in chat, because a chat message carries one click action. In the console each is its own row.
- **Paragraphs, not lines.** `world_reply` gains `text`: one string of at most 4000 characters, with paragraphs separated by blank lines. `lines` stays accepted for older prompts and skills and is shown the same way, as paragraphs. The tool description asks for `text` and short paragraphs.
- **Simple formatting**, shown in the console and stripped in chat: `-` bullets, `**bold**`, `` `code` ``. Nothing else. The panel is small, so no headings or tables.
- **The wire doesn't change.** `chat` still carries `lines`, and the MCP sends the reply's paragraphs as its lines.

### As built (R1, 2026-11-28)

- **`world_reply`** takes `text` (1–4000 characters) or `lines` (1–20 entries of at most 1000), exactly one; both missing, both given, or a `text` with no paragraph is refused with nothing sent. `text` is split on blank lines (spaces, tabs and CRLF allowed in the blank line), each paragraph trimmed; `lines` entries go as they are. The result counts paragraphs (`ok · world_reply · 3 paragraphs to Dev (request 1)`). The choices' question text is the paragraphs joined with spaces. Helpers `paragraphsOf`, `replyLines` (`src/core/reply-text.ts`).
- **The per-line limit is the MCP's, not the wire's.** The protocol sets no limit on a `chat` line (only the frame's 256 MiB), so the MCP keeps lines at 1000 characters, the longest `lines` ever allowed and so shown by every mod version. A longer paragraph is split at the last sentence end (`.`, `!` or `?`, with an optional closing quote or bracket, before whitespace) within the limit, or at the last space when that sentence end is in the first half, or hard. Reason: the wire carries no continuation marker, so the mod shows the pieces as consecutive paragraphs; at 4000 characters this is rare and still reads in order.
- **The format** (`ReplyText`, mod common): each `lines` entry is split again on blank lines; inside a block a line starting with `- ` starts a bullet item and any other line continues the paragraph, joined with a space (as Markdown's soft break). Backticks pair first and their content is literal; `**` outside code toggles bold, an odd last `**` and a lone backtick are text, empty spans are dropped. In chat a bullet starts with `• ` (the marker replaced, not just stripped, so a list still reads as one), and bold and code are plain text.
- **Chat.** `InGamePrompts.format` gives a reply as one `Component` (`ReplyText.chat`), except an action's line: it is its own message for every player, clickable only for the client half, so the lines before and after it are one message each. Activity is still wrapped at `ChatRules.WRAP` (100), one message per piece.
- Tests: `test/unit/core/reply-text.test.ts`; `test/unit/world/prompt.test.ts` (*world_reply text*: `text` and `lines` give the identical frame, a 4000-character reply split at sentence ends and hard, refusals); JUnit `ReplyTextTest` (paragraphs, bullets, nested and unclosed markers, one `Agent: ` and no markers); GameTest `threeParagraphReplyIsOneChatMessage`, and `chatRespectsEachPlayersLogSetting` now expects a 150-character reply as one message. Frozen vectors unchanged.

## Wire

All within the current protocol, no bump. None of it reaches the MCP.

| Direction | Message | Notes |
|---|---|---|
| client → server (op 1) | `ui.request` `console.prompt {text}` | The server half sends it as a `prompt` in the player's current mode, with the game context captured at that moment (position, look, focus), through the same checks as `/autosketch <mode> <text>` (`InGamePrompts.request`). Answers with `ui.result`: `delivered`, `queued` with its position, or the refusal. |
| client → server (op 1) | `ui.request` `console.mode {mode}` | Same as `/autosketch mode <mode>`. Answers with the mode now in force. |
| client → server (op 1) | `ui.request` `console.command {line}` | Runs `/autosketch <line>` as the player. The command's feedback comes back as a `ui.result` and as relayed lines, not in chat. |
| server → client (op 3) | action `mode <m>` | Mod-internal: on every change and on join, for the icon, the footer and the HUD's request line. |
| server → client (op 0) | relayed `chat`, `notice`, `choices.answered` | The existing relay, widened to every agent frame for a console client (*Output routing*). |

Until now the server half forwarded every `ui.request` to the MCP (`16`, *Mod side*). It now handles these three itself, because the mode is the mod's setting, the prompt goes out as an ordinary `prompt`, and commands run in the mod.

### As built (S1, 2026-11-28)

- **The marker** is the client half's hello on the UI channel: relay op 5 `HELLO` (client → server, `UiPayload.hello`), its data the client half's features separated by spaces, at most 1024 bytes, sent once the channel is up after joining. The server half keeps it per player (`ConsoleClients`, `…ui/relay`) and forgets it when they leave; no hello means no features. Reason: NeoForge's payload negotiation requires the same version string on both sides, so the channel's registrar version can't carry a marker. C2 sends `console`; until then every client gets chat.
- **A console client** is a player whose client has the channel, listed `console`, while the link is `connected` (`Link.status()`, so an MCP without `ui` means chat).
- **The three requests** are answered by `ConsoleRequests` (`…ui/relay`), registered on the relay with `UiRelay.handleLocally`, which runs before the relay's `ui` gate: they work whatever the MCP lists, and offline `console.prompt` is refused `no_link` while `console.command status` still runs.
- **A refusal** is `ui.result` error `refused` whose `message` is the reason's wire name (`no_link`, `unsupported_mode`, `not_allowed`, `no_listener`, `busy`, …); the console words it with `ChatRules.resultText`. Reason: a `ui.result`'s errors are a closed list in both codecs and `unsupported_mode` and `no_link` aren't on it; adding them would be a protocol change for a mod-internal answer. A malformed request (no string `text`, `mode` or `line`) is `bad_request`.
- **`console.prompt`** goes through `InGamePrompts.request`'s path with an `Answer` (the command path's is `InGamePrompts.COMMAND`, the action bar), in the player's mode (a `select` setting sends a select request with its grant). It is answered when the MCP's `prompt.result` arrives: `{delivered:true}`, `{queued:true, request, position}`, or `refused` with the reason; prompts still waiting when the bridge disconnects are answered `refused` `no_link`. Empty text is `bad_request`, except in `select` (the crosshair block). The text is bounded only by the request packet (`UiPayload.MAX_REQUEST_BYTES`, 30,000 bytes); the protocol sets no prompt length.
- **`console.mode`** answers `{mode}`, or `refused` with `unsupported_mode` (also for a name that isn't a mode) or `no_link`.
- **`console.command`** runs `/autosketch <line>` with the player's command source re-pointed at a capture (`withSource`), the result from its callback: `{ok, lines, colours}`, `ok` when the command ran and returned more than 0, `lines` one entry per message (an entry may hold line breaks), `colours[i]` the RGB of that message's own style colour or null; the console draws a coloured line in its colour (the status line green when the MCP is connected, yellow when not) and the rest dim. While it runs, the lines the mod would put on that player's action bar or in their chat through `InGamePrompts`' output and the offline lock's are captured too, so `/plan x`'s `asking the agent…` or the lock's line come back in `lines`. The guard: the line's first word must be a child of `/autosketch` in the server's command tree, otherwise nothing runs and the answer is `{ok:false, lines:["Autosketch: not an /autosketch subcommand; game commands go in chat"]}`.
- **The mode confirmation** (decided in S1): a console client gets no action-bar line for a mode change. The console's confirmation is `console.mode`'s result and the `mode` client action, which comes on every change however it happened (`/autosketch mode` in chat or through `console.command`, a picked choice) and also on join and when the link connects, so the console shows a line only when the mode differs from the one it knew. `/mode plan` through `console.command` answers `ok` with no line. Reason: one source for the console, which already gets the action for every change, so nothing has to be shown twice or de-duplicated.
- **Routing.** `InGamePrompts.onChat` relays every `chat` to a console viewer whole (with `actionId`, the `/autosketch action` number, when it has an action, as choice lines carry it) and prints nothing; the log setting still decides who sees it. Status lines and `choices.answered` already went whole to every client half and are unchanged (`StatusEvents` now asks the relay's transport, so tests can stand in for clients). The MCP's `notice` is relayed whole instead of shown on the action bar (`Feedback.notice` with a `relayed` test); the mod's own lines (volumes and canvas set or extended, the protocol mismatch) stay on the action bar. A prompt a console client sends by command gets its `prompt.result` relayed whole; the command's own `asking the agent…` stays the command's feedback. A `console.prompt`'s result is its `ui.result` only.
- Tests: GameTests `ConsoleGameTests`: `consolePromptGoesOutInTheModeAndTheReplyComesBackRelayed` (fake MCP: `console.mode` set and refused, a 600-character `console.prompt` reaching the MCP in `plan` with its context and answered `delivered`, queued with its position, refused `not_allowed`; activity, reply, status line and notice relayed with chat and action bar empty; the marker off gives one chat message and nothing relayed), `consoleCommandRunsAsThePlayerAndCapturesItsFeedback` (`log all`, `mode plan` with no line and the action sent, a refused mode, `plan a tower`'s own line and its relayed `prompt.result`, game commands and empty lines refused, the offline lock's line captured, an offline `console.prompt` refused `no_link`), `eachPlayerGetsOutputInTheirConsoleOrChat` (a console client's activity, clickable reply with its action number and status line relayed with no chat; `log all` viewers with a console, with a client half without the marker, and vanilla; `log off`).

## Changes to other specs

- **`13`**: B6's read-only hold becomes *Part A*'s rule. M3 loses `/autosketch mode work|context|focus`, so the wand mode is the swap-hands key only. M13 loses the alias root. `mode` becomes the request mode. *What streams back*: replies are one message, and console clients get no agent output in chat.
- **`16`**: *Key bindings* adds `console_focus` (apostrophe) and `console_toggle` (Shift+apostrophe). *Settings* adds `console.side`, `console.width`, `console.lines`, `console.opacity`, `console.peek` and `console.keepFocus`. The HUD's request line reads the `mode` action. The HUD stays where it is. Its request line repeats the console's status for a player who keeps the console collapsed.
- **`19`**: *Status line* — for console clients the row lives in the console, not chat. *Stop* adds Ctrl+C.
- **`world_reply`** (`src/server/tools/world-prompt.ts`): `text` added, `lines` kept.

## Steps

1. **P1, mode and commands (mod, server half):**
   - the in-memory mode map and `/autosketch mode`;
   - remove the wand-mode command and `askAlias`;
   - the new hold rule;
   - the `mode` action.
   GameTests: each mode set and sent; a mode the MCP's hello doesn't list is refused; the per-request override leaves the setting; the swap-hands key still cycles the wand mode; the setting is gone after a restart.
2. **P2, whole replies:** `world_reply`'s `text`, the one-message chat format, the simple formatting stripped in chat. Unit tests on both sides; the frozen vectors are unchanged.
3. **P3, console (client half):**
   - the three states, keys, size and place, the icon and its peek;
   - input, footer, history and draft;
   - slash commands with completion;
   - the transcript (prompts, status rows, folded activity, Ctrl+O, replies, questions, notices);
   - the `console.*` requests and the widened relay.
   Client tests (`16`, *Testing*) cover:
   - focus and toggle independently;
   - typing and sending in each mode, and Shift+Tab reaching the server;
   - a queued send, and Ctrl+C stopping;
   - Esc keeping the draft and the expansion;
   - a slash command's result in the transcript;
   - a question answered by keys;
   - no agent output in chat for a console client, chat for a client without one.
4. **Z, in game on Craftoria:**
   - the panel over a live world while walking and building;
   - its size at the user's GUI scale;
   - the mode reset after a server restart;
   - a long reply as one message;
   - `'`, Shift+`'` and Ctrl+C with the instance's real key bindings.

## Implementation status

Briefs: `docs/briefs/console/` (one row per step; each silo edits only its own row).

| Step | Part | State |
|---|---|---|
| M1 | A: mode store, `/autosketch mode`, hold rule, `mode` action, removals | Built (2026-11-28; *As built (M1)*). Mod: `PlayerModes`, `RequestMode`, `PromptModule` (`mode` subcommand, `choiceSwitch`; alias removed), `VolumeCommands` (wand `mode` removed, `context add <from> <to>`, `status` lists both modes), `AutosketchConfig` (`askAlias` retired), `PromptEvents` (reset on server start, action on join). Wire: optional `mode`/`player` on `choices.answered`, both codecs, MCP sends them on a taken switch (`src/world/prompt.ts`). Tests: GameTests `eachModeSetIsTheModeRequestsGoOutIn`, `anUnlistedModeIsRefusedAndTheSettingStays`, `theModeActionIsSentOnChangeAndTheStoreResets`, `aPickedSwitchingChoiceSetsTheSetting`, `theSettingReachesTheMcpAndTheOverrideLeavesIt` (fake MCP), `wandClicksAndSwapHands` (swap-hands still cycles, `/autosketch mode` leaves the wand); JUnit `ConfigMigrationTest` (retired `askAlias`), `UiMessagesTest` (vector); `test/unit/ui/choices.test.ts` (the fold names mode and player on a switch) |
| R1 | C: `world_reply` `text`, one-message replies, `ReplyText` | Built (2026-11-28; *Part C*, *As built (R1)*). MCP: `world_reply` `text` (≤4000) or `lines`, exactly one (`src/server/tools/world-prompt.ts`), paragraphs as `chat` lines of at most 1000 characters (`src/core/reply-text.ts`). Mod: `ReplyText` (common: parse, bullets, bold and code; `chat` gives the fallback's one message), `InGamePrompts.format` (a reply as one `Component`, an action's line its own message), `ChatRules.wrap` only for activity. Spec: `13` *What streams back* (replies). Tests: `test/unit/core/reply-text.test.ts`, `test/unit/world/prompt.test.ts`, JUnit `ReplyTextTest`, GameTest `threeParagraphReplyIsOneChatMessage`; frozen vectors unchanged |
| C1 | B: console shell (states, keys, size, icon, input, footer, settings) | Built, in `mod/neoforge/.../client/ui/console/`. `ConsoleModel` (the README contract: states, draft, history 50, transcript 500 with `add`/`update`, unseen dot, queue count, question flag, peek), `ConsoleInput` (multi-line draft, wrapped rows, ↑/↓ by row), `ConsoleEntry` and `PlainEntry`; `ConsoleHud` draws the icon and expanded panel as a GUI layer and the focused panel for `ConsoleScreen`; `ConsoleClient` attaches `console_focus` (`'`) and `console_toggle` (Shift+`'`) in `AutosketchKeys`, reads the `mode` client action into the model, resets on leaving the world. The HUD's request line and collapsed line show the mode once the action arrived. Enter and Shift+Tab go through stand-ins C2 replaces (`ConsoleClient.setSender`, `setModeSender`): C1 keeps the prompt in the history and shows it as not sent, and Shift+Tab only changes the footer. Settings in `ConsoleSettings`, key conflicts in `ConsoleClient.keyConflicts` and `src/assets/discover/keys.ts` (*Decisions of the build*). Client suite `console` (8 tests): focus and toggle through the real key mappings, Esc keeping draft, scroll and expansion, PgUp/PgDn, history on the first and last rows and its 50 cap, input growth to 6 rows, the icon, footer and HUD from a fed model, Shift+Tab, hidden under F1, behind chat and offline, the settings and `keepFocus`, the key-conflict report, and the panel's bounds clear of the crosshair at GUI scale 2 and 4 (a screenshot pair whose changed pixels lie inside the drawn bounds); the `screen` suite saves and resets a console row |
| S1 | *Wire*, *Output routing*: `console.*` requests, marker, relay | Built (2026-11-28; *As built (S1)*). Mod: `ConsoleClients` and `ConsoleRequests` (`…ui/relay`), `UiRelay.handleLocally`, relay op 5 `HELLO` (`UiPayload`, `UiNetwork`), `InGamePrompts` (`Answer`, chat relayed to console clients), `PromptModule.confirm`, `Feedback.notice` relayed. Specs: `13` *What streams back* (console clients), `19` *Status line*. Tests: GameTests `ConsoleGameTests` (3). S1-fix (2026-11-28): the flaky `consolePromptGoesOutInTheModeAndTheReplyComesBackRelayed` was the test's budget, not a race in the server half: its six fake-MCP round trips are wall-clock bound while the timeout counts game ticks, which the test server runs back to back when catching up after a slow batch (≈440 ticks in 250 ms in the failing log), so 400 ticks could lapse mid-sequence; now 2400, as the other bridge-heavy tests |
| C2 | B: sending and the transcript | Built (2026-11-28; *Decisions of the build*, C2). Client half, `client/ui/console/`: `ConsoleTranscript` (frames to entries, `console.prompt`, `console.mode`, Ctrl+C's `request.stop`, a question's `choices.pick`), `ConsoleEntries` (`Prompt` with its mode chip and `queued #n`, `Request` status row with activity folded or in full under Ctrl+O, `Reply` via `ReplyText`, `Question` folding on `choices.answered`), notices and delivery results as dim `PlainEntry` lines; `ConsoleInput` gains a selection (Shift+arrows, Ctrl+A), Ctrl+C copies it; `ConsoleClient` sends the `console` marker (`UiPayload.hello`) on joining, and a mode line only on a real change. `UiClient` decodes relayed `notice` and `prompt.result`; `StatusLineClient` keeps statuses for the HUD but adds no chat line, and `ChoiceLinesClient` adds none, for a console client. Specs: `19` *Stop* (Ctrl+C). Tests: client suite `console`, `ConsoleTranscriptClientTests` (a `plan` prompt through Shift+Tab reaching the MCP, its row working → done in place with folded activity and Ctrl+O, the reply as one formatted entry with the dot and peek, chat and action bar empty; a queued send and Ctrl+C stopping and copying, the MCP's notice as a dim line; a question answered by ↑/↓, a digit and Enter, folded; the marker off giving chat); C1's tests now send through the server (`[build] second`, Shift+Tab answered by the server) |
| C3 | B: slash commands | Built (2026-11-28; *Decisions of the build*, C3). Client half, `client/ui/console/`: `ConsoleCommands` (a `/` line: `/help`, `/cls`, an `/autosketch` child of the client's command tree through `console.command` with its lines in the transcript, anything else refused "game commands go in chat" and not sent; `/status` adds the key conflicts; completion through the client's `CommandDispatcher` and `ClientSuggestionProvider` rooted at `autosketch`, plus `help`/`cls`), the list drawn above the input (`ConsoleHud.drawCompletions`), Tab accepting and ↑/↓ choosing in `ConsoleScreen`; locked states (`ConsoleClient.lockReason`, the footer's `⏹ locked — …`, a prompt kept as draft and refused by a line; `console_focus` exempt from the key lock in `AutosketchKeys`); clickable rows (`ConsoleEntry.click(font, width, row)`: a reply's action line runs `/autosketch action <actionId>` through `console.command`, a question's choice sends its pick; `ConsoleHud.clickAt`). C1's join-time key-conflict line moved into `/status`. Spec: `16` *Key bindings* (the lock exemption). Tests: client suite `console`, `ConsoleCommandsClientTests` (`/mode build` changing the server's setting and the footer with one mode line and chat empty, `/mode` and a refused mode's lines; `/` listing the subcommands with `help` and `cls`, `/mo` → `/mode ` by Tab, its argument from the server, ↑/↓ and narrowing, Enter running it; `/tp` refused and not run, `/help`, `/cls` keeping the history, `/status` with a key conflict; offline and too old: `'` still focusing, the footer's reason, a prompt not sent and kept, `/help`, `/status`, `/cls`; a reply's action row and a choice clicked, the first row not clickable). **Review fix:** a status row's buttons clickable on their own span (`ConsoleEntries.Request` with the frame's `actionIds`, `ConsoleEntry.click(font, width, row, x)`, `StatusLineClient.actionIds`); test `statusRowButtonsWhileFocused` ([Stop] → `request.stop {request}`, a queued row's [Cancel] → `queue.cancel`, a stopped row's [Undo request] → `request.undo`, a click on the row's text or beside a button sending nothing, each state's buttons only) |
| S1-fix | review fix of S1 | Built (2026-11-28, merge `117a887`; S1 row). `ConsoleGameTests.consolePromptGoesOutInTheModeAndTheReplyComesBackRelayed` budget 400 → 2400 ticks. The lead's follow-up (`bcae363`) did the same for `RequestGameTests.serverPathOverTheBridge` (and waits for the mod's hello before reading it) and `VolumeGameTests.extensionKeepsTheLinkAndIsDroppedOnRelink` |
| C3-fix | review fix of C3 | Built (2026-11-28, merge `29eca6f`; C3 row, **Review fix**, and *Decisions of the build*, C3). A status row's buttons clickable on their own span while focused |
| Z1 | Z: restart and long-reply checks, statuses | Built (2026-11-28; *Decisions of the build*, Z1). On the headless Craftoria server (1.37.0, NeoForge 21.1.249) with a jar built from this set: e2e world tier `test/e2e/world/console.test.ts` (a 2000-character, three-paragraph `world_reply` `text` leaves the MCP as one reply `chat` with the paragraphs as its lines and the mod takes it with no error or warning in the log and the link up; `/autosketch mode plan` from RCON is refused for want of a player; after a restart the mod comes back and the MCP relinks in protocol 4 with no mod error), and the rest of the tier with the same jar passing except `components.test.ts`, which failed since `19`'s queueing for a reason in that test (`docs/briefs/console/HANDOFF.md`, *Deferred*); fixed in the test after Z1, tier 17 of 17. The player's side (one chat message, the mode back to `build`) can't be seen headless; it stays with the GameTests and Z2. `docs/briefs/world/test-setup.md`: step 4 corrected (`/autosketch context add`), section *4. Console* (the in-client checks Z2 repeats). `docs/briefs/console/HANDOFF.md` |
| Z2 | Z: hands-on in game with the user | not done |

## Decisions of the build

Made while building C1 (2026-11-28).

- **Focus is a `Screen` that draws only the panel** (`ConsoleScreen`): no background or blur, no widgets, `isPauseScreen` false. It is the smallest way to take input as chat does (the mouse is free, movement keys type, other key mappings stay quiet), and the world stays in view behind it. The screen holds nothing: draft, history, scroll and expansion live in `ConsoleModel`, so closing it (Esc, another screen opening, the link dropping, a replay opening) loses nothing.
- **Placement above the status bars where needed.** The panel's bottom edge sits above the hotbar's height (26 GUI px from the bottom); where the panel's column meets the hotbar's (small windows, high GUI scales) it moves up to 52 px so the hunger and air rows stay visible. `console.width` is capped at 40, so the panel never reaches the screen's middle and the crosshair; focused it takes at most half the screen's height.
- **The `console.*` settings live in the client half**, in `config/autosketch-console.properties` of the game folder, and the settings screen (`16`) shows them as a `Console` group after the MCP's rows, with the same controls, saving to that file. Reason: they are this client's layout, read every frame, needed before any MCP answer, and nothing about them is the MCP's business (*Principle 5*; the console README keeps everything but R1 out of the MCP). Bounds: `side` right|left, `width` 20–40 (percent), `lines` 2–20, `opacity` 0–100, `peek` and `keepFocus` toggles.
- **Key conflicts** are a binding with the same key and the same modifier in a conflicting context, so one press fires both. The client half lists them in the console's transcript on joining (a warning line, kept once) and in the game log, until the console's `/status` (C3) shows them; `npx autosketch instances` and `setup` print the same from the instance's `options.txt` (`14`, *Instance discovery*), using the defaults when the game never wrote the console's lines. NeoForge's key-binding screen also marks `console_focus` against `console_toggle`, because in game it treats a modifier-less binding of the same key as a conflict; its key lookup fires only the Shift binding while Shift is held, so the pair works, and neither report lists it.
- **The icon's extras** (`?`, the queue count, the unseen dot, then the peek) sit beside the 12 px icon, toward the screen's middle; the spinner is a dot going round the icon's inside border. The footer wraps to two rows at most, then ends with an ellipsis.

Made while building C2 (2026-11-28).

- **The marker** goes out as the client half's hello (`UiPayload.hello(["console"])`) when the player joins a server whose connection has the UI channel (`ClientPlayerNetworkEvent.LoggingIn`). `ConsoleClient.setMarker(false)` sends an empty hello, so a client half can act as one without the console; the client test driver uses it to run every suite but `console` as such a client, since those suites test the chat paths (status and choice lines in chat) that stay for clients without the marker.
- **The client decides by the same rule as the server half:** output goes to the console while the marker is on and the link is `connected` (`ConsoleTranscript.active`). Status lines still reach `StatusLineClient`, which keeps them for the HUD's request line but adds nothing to chat then; `ChoiceLinesClient` adds nothing either. The console's request row is keyed by request id, created by its first status or activity line, and replaced in place.
- **A prompt's answer** is a dim line under it (`delivered`, `queued #n`, or the refusal worded by `ChatRules.resultText`), and a queued prompt's row says `queued #n` too. The row loses it when the player's queued count drops, oldest first, since the MCP delivers its queue in order. Reason: `console.prompt`'s answer names the request it waits behind, not the one it becomes, so nothing on the wire ties the prompt to its later status row.
- **Shift+Tab skips a mode the MCP refuses.** The client half doesn't see the MCP's hello, so it cycles through all four and, on `unsupported_mode`, drops that mode for the connection and asks for the next one. The footer follows `console.mode`'s answer; the transcript gets `Mode: plan (read and propose only)` only when the mode differs from the one the console knew, whether the change came from that answer or the `mode` action.
- **Ctrl+C** copies the input's selection when there is one. C1's input had none, so C2 added the smallest: Shift with the arrow keys, Home and End extends it, Ctrl+A selects all, and typing, Backspace or Delete replace it. With nothing selected it sends the running request's own `[Stop]` action (`request.stop {request}`, as clicking the button would); while the request is already stopping, or with none running, it adds a line and sends nothing. The MCP's notice that follows is a dim line.
- **Questions by keys** only while the input is empty, so typing an answer is never taken for a selection: ↑/↓ move between the open question's choices (from none, ↓ takes the first), a digit in range selects that choice, and Enter with a choice selected sends that choice's own action (`choices.pick {id, index}`). Typed text goes as an ordinary prompt, as "or type your own answer" means in chat. The open question is the newest one with choices not yet answered.
- **Reply layout.** `Agent: ` starts the first paragraph, or stands on its own row above a reply that starts with a bullet; bullets hang; bold is bold; code is drawn in its own colour, since Minecraft's default font has no monospace face. A reply's action line is underlined; clicking it is C3's. The peek is the reply's first paragraph. Console lines from the MCP drop chat's `Autosketch: ` prefix.

Made while building C3 (2026-11-28).

- **A game command is refused on the client** when its first word isn't a child of `/autosketch` in the command tree the server sent this client (the tree chat completes from), with `/<word> isn't an /autosketch subcommand: game commands go in chat`, and nothing is sent. Without an `autosketch` node in that tree (a player not allowed it) the line goes to the server half, whose own guard answers (*As built (S1)*). A command is one line: line breaks become spaces and the ends are trimmed, as chat normalises what it sends.
- **The command echoes** as a white `/<line>` entry, then its feedback lines dimmed without chat's `Autosketch: ` prefix. `/mode <m>` adds nothing more: its confirmation is the `Mode: …` line the `mode` action brings on a real change (C2). `/cls` clears the panel's view of the transcript (not the history of earlier inputs, nor anything on the MCP), and isn't echoed.
- **Focus stays after a slash command**, unlike after a prompt (*Keys* says Enter leaves focus). Reason: a command's answer arrives at once and is there to be read; leaving focus would hide it when the console was collapsed underneath, and `/mode`'s footer change would go unseen. Esc leaves as always.
- **Completion** asks exactly what chat's input asks: Brigadier's `getCompletionSuggestions` over the client's `CommandDispatcher` with the connection's `ClientSuggestionProvider` (so an `ask_server` argument such as `/mode`'s goes to the server), for `autosketch <rest>` up to the cursor, the ranges shifted back into the input. `help` and `cls` join the first word's list. The list sits above the input, at most 8 rows, a window that keeps the selected row in view; ↑/↓ move in it while it shows (before history or a question's choices) and Tab accepts, adding a space at the end of the input so the next argument's completions follow. A stale answer is dropped.
- **Locked states.** `console_focus` opens the console offline and with a too-old MCP (the one key exempt from the lock line, `16`), while the unfocused icon and panel stay hidden, as `16` draws nothing then. The footer reads `⏹ locked — the Autosketch MCP isn't connected · /status, /help and /cls work` (or `… is too old for the console; update the Autosketch MCP server`); Enter on a prompt keeps the draft and focus and adds a `Not sent: …` line. Slash commands still go through `console.command`, so `/status` answers and the others get the server's lock line. The focused console no longer closes when the link drops.
- **Clickable lines while focused:** a reply's action line runs `/autosketch action <actionId>` through `console.command` (the server half then hands back the `chat.action` client action, as a click in chat does, so `candidates.open` opens its screen); a question's choice row marks that choice and sends its `choices.pick`. Other rows aren't clickable; a status row's buttons are (next point).
- **A status row's buttons are clickable while focused** (C3 review fix; decided by Claude on the user's instruction): `[Stop]`, `[Undo request]`, `[Send now]` and `[Cancel]`, whichever the state's `actions` offer, as in chat, each running `/autosketch action <n>` with the `actionIds` number the server half added to the relayed frame (`19`, *Status line*), so it goes out as the same `ui.request` the chat button sends. Only the button's own span is clickable: the entry hit-tests the x within the row (`ConsoleEntry.click(font, width, row, x)`, defaulting to the row-only `click`, through the style at that width). A button without a number is dark grey and does nothing, as in chat. Reason: a console client no longer gets the chat status line, and `[Undo request]` and `[Send now]` have no command form, so without this they were unreachable from the console.
- **Key conflicts** are listed by the console's `/status` after the server's lines (and logged when the link connects), not added to the transcript on joining.

Made in Z1 (2026-11-28).

- **The headless checks stand in for the player at the MCP's edge**, as the e2e world tier always has (`requests.test.ts`, `select.test.ts`). No player can be on the headless Craftoria server: the pack's other mods are required on the client (`test-setup.md`, step 9; `mod/clienttest-craftoria.sh`), the server runs in online mode, and no mod in the pack makes fake players; RCON isn't a player, so `/autosketch mode plan` from it is refused. So Z1 checks what the real server shows (the reply as one frame the mod takes, the mod and the link coming back after a restart) and leaves what a player sees to the GameTests with mock players (`threeParagraphReplyIsOneChatMessage`, `consolePromptGoesOutInTheModeAndTheReplyComesBackRelayed`'s marker-off case, `theModeActionIsSentOnChangeAndTheStoreResets`) and to Z2 in a real client (`test-setup.md`, *4. Console*). Nothing found on the real server that the tests didn't show.
- **A restart that fails in the pack is started once more** by `console.test.ts`. Once in Z1 the server failed to load before Autosketch ran (Integrated Dynamics' parallel registration: `Trying to access unbound value: ResourceKey[minecraft:block / integrateddynamics:menril_torch_stone]`); the next start was clean.

## Open

For Z2 (the checks are in `docs/briefs/world/test-setup.md`, *4. Console*):

- **Shift+apostrophe** for `console_toggle` is a guess. Check it on the user's keyboard layout during Z, and whether NeoForge's red conflict mark on the pair in the key-binding screen bothers the user (*Decisions of the build*), or the toggle needs another default.
- **Activity folding.** Is one latest line per request, with Ctrl+O for the rest, enough to follow the agent's work while moving? Judge it in Z.
- **Size at the user's GUI scale.** C1 found GUI scale 4 cramped at 854×480; check the panel at the user's own window size and scale, walking and building.
- **Focus after a slash command** stays (C3, *Decisions of the build*), against *Keys*' "then leaves focus". Confirm with the user.
- **Seen from the client:** a long reply as one console entry, a question answered by keys, a status row's buttons clicked in the console, and the mode back to `build` after the server restarts (Z1 could check these only up to the server half).
- Whether the transcript should be kept across a reconnect within the same server session (the MCP keeps the requests, and the client forgets on leaving the world).
