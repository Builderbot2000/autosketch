package dev.autosketch.mod.gametest.client.console;

import static dev.autosketch.mod.gametest.client.ClientTestSuite.check;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.chat;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.chatStaysEmpty;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.dim;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.end;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.entries;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.key;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.model;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.plains;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.prompts;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.relay;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.screen;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.start;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.type;
import static dev.autosketch.mod.gametest.client.console.ConsoleTranscriptClientTests.uiRequests;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.autosketch.mod.client.ui.AutosketchKeys;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.console.ConsoleClient;
import dev.autosketch.mod.client.ui.console.ConsoleCommands;
import dev.autosketch.mod.client.ui.console.ConsoleEntries;
import dev.autosketch.mod.client.ui.console.ConsoleHud;
import dev.autosketch.mod.client.ui.console.ConsoleScreen;
import dev.autosketch.mod.gametest.client.ClientTest;
import dev.autosketch.mod.gametest.client.ClientTestSuite;
import dev.autosketch.mod.gametest.RequestGameTests;
import dev.autosketch.mod.prompt.PlayerModes;
import dev.autosketch.mod.prompt.RequestMode;
import dev.autosketch.mod.protocol.Messages;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * The console's slash commands (21, *Slash commands*; briefs/console/C, C3) against the real server
 * half and the suite's fake MCP: an {@code /autosketch} subcommand without its prefix, its feedback
 * in the transcript and not in chat ({@code /mode build} changing the footer, C3's *Done when*);
 * completion from the server's command tree ({@code /mo} → {@code /mode}, then its argument, asked
 * of the server); {@code /tp} refused and not run; {@code /help} and {@code /cls}; {@code /status}
 * with a key conflict; the locked states; clickable reply and choice lines; and a status row's
 * buttons, clickable on their own span.
 */
public final class ConsoleCommandsClientTests {
    private ConsoleCommandsClientTests() {}

    static List<String> completions() {
        return ConsoleCommands.items().stream().map(ConsoleCommands.Item::text).toList();
    }

    /** C3's *Done when*: {@code /mode build} from the console changes the footer and leaves chat empty. */
    @ClientTest("console")
    public static void aCommandRunsAsAutosketchAndAnswersInTheTranscript(ClientTestSuite s) {
        start(s, RequestMode.PLAN);
        s.step("focus; /mode build, Enter", () -> {
            ConsoleClient.focus();
            type("/mode build");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(s.mc().screen instanceof ConsoleScreen, "focus stays after a command");
            check(model().input().isEmpty() && model().history().contains("/mode build"), "taken into the history");
        });
        s.waitUntil("the server's setting, the footer and one mode line; no other confirmation", () -> {
            check(s.onServer(server -> PlayerModes.get(s.serverPlayer(server))) == RequestMode.BUILD, "the server's setting");
            check(model().mode().equals("build") && ConsoleHud.footer(model()).startsWith("⏵⏵ build mode"), "footer " + ConsoleHud.footer(model()));
            check(plains().equals(List.of("/mode build", RequestMode.BUILD.line())), "transcript " + plains());
            return true;
        }, 200);
        s.step("/mode alone: the command's own line", () -> {
            type("/mode");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("its feedback as a dim line, without the Autosketch: prefix", () -> {
            check(model().transcript().stream().anyMatch(e -> e.plain().startsWith(RequestMode.BUILD.line()) && e.plain().contains("/autosketch mode <")), "transcript " + plains());
            return true;
        }, 200);
        s.step("/mode nonsense: the refusal in the transcript", () -> {
            type("/mode nonsense");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("a refusal line; the setting stays", () -> {
            check(plains().indexOf("/mode nonsense") >= 0 && plains().size() > plains().indexOf("/mode nonsense") + 1, "transcript " + plains());
            check(model().mode().equals("build"), "mode " + model().mode());
            return true;
        }, 200);
        s.step("Esc; nothing in chat or on the action bar", () -> {
            key(GLFW.GLFW_KEY_ESCAPE, 0);
            chatStaysEmpty(s, "Mode:", "mode is", "build mode", "/autosketch mode", "nonsense");
        });
        end(s);
    }

    /** Completion from the server's tree rooted at {@code /autosketch}: {@code /mo} → {@code /mode}, then its argument; Tab accepts, ↑/↓ choose. */
    @ClientTest("console")
    public static void completionFromTheServersTree(ClientTestSuite s) {
        start(s, RequestMode.BUILD);
        s.step("focus; /", () -> {
            ConsoleClient.focus();
            type("/");
        });
        s.waitUntil("every subcommand and the console's own listed", () -> {
            List<String> c = completions();
            check(c.containsAll(List.of("cls", "help", "mode", "status", "stop")) && !c.contains("autosketch") && !c.contains("tp"), "completions " + c);
            return true;
        }, 200);
        s.step("mo", () -> type("mo"));
        s.waitUntil("mode", () -> {
            check(completions().equals(List.of("mode")), "completions " + completions());
            return true;
        }, 200);
        s.waitFrames("a focused frame with the list", 2);
        s.step("the list is drawn above the input; Tab accepts", () -> {
            check(ConsoleHud.lastDrawn() == ConsoleHud.Shown.FOCUSED, "drawn " + ConsoleHud.lastDrawn());
            s.screenshot("completion").close(); // clienttest-screenshots/console/completion.png
            key(GLFW.GLFW_KEY_TAB, 0);
            check(model().input().text().equals("/mode "), "input \"" + model().input().text() + "\"");
        });
        s.waitUntil("the argument's completions, asked of the server (the modes the MCP accepts)", () -> {
            check(completions().equals(List.of("ask", "build", "plan", "select")), "completions " + completions());
            return true;
        }, 200);
        s.step("↓ ↓ selects the third; ↑ the second", () -> {
            key(GLFW.GLFW_KEY_DOWN, 0);
            key(GLFW.GLFW_KEY_DOWN, 0);
            check(ConsoleCommands.selected() == 2, "selected " + ConsoleCommands.selected());
            key(GLFW.GLFW_KEY_UP, 0);
            check(ConsoleCommands.selected() == 1 && model().input().text().equals("/mode "), "selected " + ConsoleCommands.selected() + ", input " + model().input().text());
        });
        s.step("pl narrows it", () -> type("pl"));
        s.waitUntil("plan", () -> {
            check(completions().equals(List.of("plan")), "completions " + completions());
            return true;
        }, 200);
        s.step("Tab: /mode plan; Enter runs it", () -> {
            key(GLFW.GLFW_KEY_TAB, 0);
            check(model().input().text().equals("/mode plan "), "input \"" + model().input().text() + "\"");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("the setting is plan", () -> s.onServer(server -> PlayerModes.get(s.serverPlayer(server))) == RequestMode.PLAN && model().mode().equals("plan"), 200);
        s.step("a prompt lists nothing", () -> {
            type("build a wall");
            check(ConsoleCommands.items().isEmpty(), "completions " + completions());
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        s.cleanup("the mode back to build", () -> s.onServer(server -> PlayerModes.set(s.serverPlayer(server), RequestMode.BUILD, dev.autosketch.mod.api.Autosketch.bridge())));
        end(s);
    }

    /** {@code /tp} is refused and not run; {@code /help} lists keys and commands; {@code /cls} clears the view; {@code /status} lists a key conflict. */
    @ClientTest("console")
    public static void gameCommandsRefusedHelpClsAndStatus(ClientTestSuite s) {
        Vec3[] at = new Vec3[1];
        start(s, RequestMode.BUILD);
        s.step("/tp 0 300 0", () -> {
            at[0] = s.player().position();
            ConsoleClient.focus();
            type("/tp ~ ~100 ~");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(dim("/tp isn't an /autosketch subcommand: game commands go in chat"), "transcript " + plains());
        });
        s.waitFrames("a few frames", 5);
        s.step("the player didn't move", () -> check(s.player().position().distanceTo(at[0]) < 1, "moved to " + s.player().position()));
        s.step("/help", () -> {
            type("/help");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(plains().stream().anyMatch(p -> p.startsWith("Keys: ") && p.contains("Shift+Tab mode")), "keys " + plains());
            check(plains().stream().anyMatch(p -> p.startsWith("Commands: /help, /cls") && p.contains("/mode") && p.contains("/stop")), "commands " + plains());
        });
        s.step("/cls clears the view, and only the view", () -> {
            type("/cls");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(model().transcript().isEmpty(), "transcript " + plains());
            check(model().history().containsAll(List.of("/help", "/cls")), "history " + model().history());
        });
        s.step("a binding on ' (chat); /status", () -> {
            s.mc().options.keyChat.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_APOSTROPHE));
            net.minecraft.client.KeyMapping.resetMapping();
            type("/status");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("the status lines, then the key conflict", () -> {
            List<String> p = plains();
            check(p.contains("MCP connected (fake-mcp 0.0.0)") || p.stream().anyMatch(l -> l.startsWith("MCP connected")), "transcript " + p);
            check(p.get(p.size() - 1).startsWith("Key conflict: Type in the console (") && p.get(p.size() - 1).contains("shares its key with Open Chat"), "last " + p.get(p.size() - 1));
            return true;
        }, 200);
        s.cleanup("chat back on T", () -> {
            s.mc().options.keyChat.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_T));
            net.minecraft.client.KeyMapping.resetMapping();
        });
        s.step("nothing in chat", () -> {
            key(GLFW.GLFW_KEY_ESCAPE, 0);
            chatStaysEmpty(s, "game commands", "MCP connected", "Key conflict", "Commands:");
        });
        end(s);
    }

    /** No MCP, or one too old: the console still opens, prompts aren't sent and the footer says why, while {@code /status}, {@code /help} and {@code /cls} work. */
    @ClientTest("console")
    public static void lockedStatesBlockPromptsButNotTheConsolesCommands(ClientTestSuite s) {
        int[] sent = new int[1];
        start(s, RequestMode.BUILD);
        s.step("offline (the client's link state)", () -> {
            sent[0] = prompts(s, "a locked prompt").size();
            LinkState.set(LinkState.State.OFFLINE);
            s.click(AutosketchKeys.CONSOLE_FOCUS);
        });
        s.waitUntil("console_focus opens the console offline; the footer says why", () -> {
            check(s.mc().screen instanceof ConsoleScreen && ConsoleHud.shown() == ConsoleHud.Shown.FOCUSED, "screen " + s.mc().screen);
            check(ConsoleHud.footer(model()).equals("⏹ locked — the Autosketch MCP isn't connected · /status, /help and /cls work"), "footer " + ConsoleHud.footer(model()));
            return true;
        }, 100);
        s.step("a prompt isn't sent: the draft and focus stay", () -> {
            type("a locked prompt");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(model().input().text().equals("a locked prompt") && s.mc().screen instanceof ConsoleScreen, "draft " + model().input().text());
            check(dim("Not sent: the Autosketch MCP isn't connected; /status, /help and /cls still work"), "transcript " + plains());
            model().input().clear();
            type("/help");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(plains().stream().anyMatch(p -> p.startsWith("Keys: ")), "help " + plains());
            type("/status");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("/status answered", () -> plains().stream().anyMatch(p -> p.startsWith("MCP ")), 200);
        s.step("/cls; too old: its own reason", () -> {
            type("/cls");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(model().transcript().isEmpty(), "transcript " + plains());
            LinkState.set(LinkState.State.TOO_OLD);
            check(ConsoleHud.footer(model()).startsWith("⏹ locked — the Autosketch MCP is too old"), "footer " + ConsoleHud.footer(model()));
            type("still locked");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(model().input().text().equals("still locked"), "draft " + model().input().text());
        });
        s.waitFrames("a few frames", 5);
        s.step("nothing reached the MCP; connected again", () -> {
            check(prompts(s, "a locked prompt").size() == sent[0] && prompts(s, "still locked").isEmpty(), "a locked prompt was sent");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        s.cleanup("connected again", () -> LinkState.set(LinkState.State.CONNECTED));
        end(s);
    }

    /** A reply's action line and a question's choices are clickable while focused; the rest of the reply isn't. */
    @ClientTest("console")
    public static void clickableLinesWhileFocused(ClientTestSuite s) {
        UUID[] me = new UUID[1];
        int[] before = new int[2];
        start(s, RequestMode.BUILD);
        s.step("a reply with an action on its second line; a question", () -> {
            me[0] = s.player().getUUID();
            before[0] = uiRequests(s, "test.open").size();
            before[1] = uiRequests(s, "choices.pick").size();
            JsonObject args = new JsonObject();
            args.addProperty("id", "c1");
            chat(s, new Messages.Chat(31L, me[0], Messages.Chat.REPLY, List.of("Three candidates:", "open them"), new Messages.ChatAction(1, "test.open", args)));
            for (int i = 0; i < 2; i++) {
                JsonObject a = new JsonObject();
                a.addProperty("id", "q31");
                a.addProperty("index", i);
                chat(s, new Messages.Chat(31L, me[0], Messages.Chat.REPLY, List.of(i == 0 ? "[1] keep it" : "[2] tear it down"), new Messages.ChatAction(0, "choices.pick", a), "q31"));
            }
        });
        s.waitUntil("the reply and the question in the transcript", () -> entries(ConsoleEntries.Reply.class).size() == 1 && entries(ConsoleEntries.Question.class).size() == 1, 100);
        s.step("focus", () -> ConsoleClient.focus());
        s.waitFrames("focused frames", 3);
        s.step("the reply's first row isn't clickable; its action row is", () -> {
            ConsoleEntries.Reply r = entries(ConsoleEntries.Reply.class).get(0);
            check(r.actionId() > 0, "no action id");
            int[] first = ConsoleHud.rowPosition(r, 0), action = ConsoleHud.rowPosition(r, 1);
            check(first != null && action != null, "rows not in view");
            check(ConsoleHud.clickAt(s.mc().font, first[0], first[1]) == null, "the first row is clickable");
            check(screen().mouseClicked(action[0], action[1], 0), "the click wasn't taken");
        });
        s.waitUntil("the line's action reached the MCP (through /autosketch action)", () -> {
            List<JsonObject> rs = uiRequests(s, "test.open");
            check(rs.size() == before[0] + 1 && rs.get(rs.size() - 1).getAsJsonObject("args").toString().equals("{\"id\":\"c1\"}"), "test.open " + rs);
            return true;
        }, 200);
        s.step("click the second choice", () -> {
            ConsoleEntries.Question q = entries(ConsoleEntries.Question.class).get(0);
            int[] second = ConsoleHud.rowPosition(q, 1);
            check(second != null, "choice not in view");
            check(screen().mouseClicked(second[0], second[1], 0), "the click wasn't taken");
        });
        s.waitUntil("choices.pick {q31, 1} sent", () -> {
            List<JsonObject> rs = uiRequests(s, "choices.pick");
            check(rs.size() == before[1] + 1 && rs.get(rs.size() - 1).getAsJsonObject("args").toString().equals("{\"id\":\"q31\",\"index\":1}"), "picks " + rs);
            return true;
        }, 200);
        s.step("Esc; chat empty", () -> {
            key(GLFW.GLFW_KEY_ESCAPE, 0);
            chatStaysEmpty(s, "candidates", "open them", "tear it down");
        });
        end(s);
    }

    static ConsoleEntries.@org.jetbrains.annotations.Nullable Request row(long request) {
        return entries(ConsoleEntries.Request.class).stream().filter(r -> r.request() == request).findFirst().orElse(null);
    }

    /** Clicks the middle of a request row's button; fails when the row offers no clickable such button or it isn't in view. */
    static void clickButton(ClientTestSuite s, long request, String label) {
        ConsoleEntries.Request r = row(request);
        check(r != null, "no row for " + request);
        int[] b = r.button(s.mc().font, ConsoleHud.rowWidth(), label);
        check(b != null, "no [" + label + "] on " + r.plain());
        int[] at = ConsoleHud.rowPosition(r, b[0], b[1]);
        check(at != null, "[" + label + "] not in view");
        check(screen().mouseClicked(at[0], at[1], 0), "the click on [" + label + "] wasn't taken");
    }

    static void sentOnce(ClientTestSuite s, String kind, int before, long request) {
        List<JsonObject> rs = uiRequests(s, kind);
        check(rs.size() == before + 1, rs.size() + " " + kind + ", expected " + (before + 1));
        check(rs.get(rs.size() - 1).getAsJsonObject("args").toString().equals("{\"request\":" + request + "}"), kind + " " + rs.get(rs.size() - 1));
    }

    /**
     * A status row's buttons are clickable while focused, each sending its own {@code ui.request} as
     * the chat button does (through {@code /autosketch action <n>}): a working row's [Stop], a queued
     * row's [Cancel], a stopped row's [Undo request]; a click elsewhere on the row does nothing, and a
     * row shows only the buttons its state offers.
     */
    @ClientTest("console")
    public static void statusRowButtonsWhileFocused(ClientTestSuite s) {
        long working = 7301, queued = 7302;
        UUID[] me = new UUID[1];
        int[] before = new int[3];
        start(s, RequestMode.BUILD);
        s.step("a request working, another queued", () -> {
            me[0] = s.player().getUUID();
            before[0] = uiRequests(s, "request.stop").size();
            before[1] = uiRequests(s, "queue.cancel").size();
            before[2] = uiRequests(s, "request.undo").size();
            relay(s, RequestGameTests.status(working, me[0], "working", 3, null));
            relay(s, RequestGameTests.status(queued, me[0], "queued", 0, 1));
        });
        s.waitUntil("both rows", () -> row(working) != null && row(queued) != null && row(queued).plain().contains("[Cancel]"), 100);
        s.step("focus", () -> ConsoleClient.focus());
        s.waitFrames("focused frames", 3);
        s.step("the buttons each row offers; a click beside [Stop] does nothing", () -> {
            var font = s.mc().font;
            int w = ConsoleHud.rowWidth();
            check(w > 0, "the panel hasn't drawn");
            ConsoleEntries.Request r = row(working), q = row(queued);
            check(r.button(font, w, "Stop") != null && r.button(font, w, "Cancel") == null && r.button(font, w, "Undo request") == null, "working row " + r.plain());
            check(q.button(font, w, "Send now") != null && q.button(font, w, "Cancel") != null && q.button(font, w, "Stop") == null, "queued row " + q.plain());
            int[] stop = r.button(font, w, "Stop");
            int[] text = ConsoleHud.rowPosition(r, 0, 4), beside = ConsoleHud.rowPosition(r, stop[0], stop[1] - font.width("[Stop]") / 2 - 4);
            check(text != null && beside != null, "row not in view");
            check(ConsoleHud.clickAt(font, text[0], text[1]) == null, "the row's text is clickable");
            check(ConsoleHud.clickAt(font, beside[0], beside[1]) == null, "the gap before [Stop] is clickable");
            check(!screen().mouseClicked(text[0], text[1], 0), "a click on the row's text was taken");
        });
        s.waitFrames("nothing sent for the stray click", 10);
        s.step("click [Stop]", () -> {
            check(uiRequests(s, "request.stop").size() == before[0], "the stray click sent request.stop");
            clickButton(s, working, "Stop");
        });
        s.waitUntil("request.stop {request} reaches the MCP", () -> {
            sentOnce(s, "request.stop", before[0], working);
            return true;
        }, 200);
        s.step("click the queued row's [Cancel]", () -> clickButton(s, queued, "Cancel"));
        s.waitUntil("queue.cancel {request} reaches the MCP", () -> {
            sentOnce(s, "queue.cancel", before[1], queued);
            return true;
        }, 200);
        s.step("the request stopped", () -> relay(s, RequestGameTests.status(working, me[0], "stopped", 4, null)));
        s.waitUntil("the stopped row offers [Undo request], not [Stop]", () -> {
            ConsoleEntries.Request r = row(working);
            int w = ConsoleHud.rowWidth();
            return r != null && r.button(s.mc().font, w, "Undo request") != null && r.button(s.mc().font, w, "Stop") == null;
        }, 100);
        s.waitFrames("drawn", 3);
        s.step("click [Undo request]", () -> clickButton(s, working, "Undo request"));
        s.waitUntil("request.undo {request} reaches the MCP; no further stop", () -> {
            sentOnce(s, "request.undo", before[2], working);
            check(uiRequests(s, "request.stop").size() == before[0] + 1, "request.stop sent again");
            return true;
        }, 200);
        s.step("Esc; chat empty", () -> {
            key(GLFW.GLFW_KEY_ESCAPE, 0);
            chatStaysEmpty(s, "Working", "Queued", "Stopped");
        });
        end(s);
    }
}
