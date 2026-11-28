package dev.autosketch.mod.gametest.client.console;

import static dev.autosketch.mod.gametest.client.ClientTestSuite.check;

import com.google.gson.JsonObject;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.chat.StatusLineClient;
import dev.autosketch.mod.client.ui.chat.mixin.ChatComponentAccess;
import dev.autosketch.mod.client.ui.console.ConsoleClient;
import dev.autosketch.mod.client.ui.console.ConsoleEntries;
import dev.autosketch.mod.client.ui.console.ConsoleEntry;
import dev.autosketch.mod.client.ui.console.ConsoleHud;
import dev.autosketch.mod.client.ui.console.ConsoleModel;
import dev.autosketch.mod.client.ui.console.ConsoleScreen;
import dev.autosketch.mod.client.ui.console.ConsoleTranscript;
import dev.autosketch.mod.client.ui.console.PlainEntry;
import dev.autosketch.mod.gametest.RequestGameTests;
import dev.autosketch.mod.gametest.client.ClientTest;
import dev.autosketch.mod.gametest.client.ClientTestSuite;
import dev.autosketch.mod.protocol.Messages;
import dev.autosketch.mod.prompt.ChoiceLines;
import dev.autosketch.mod.prompt.InGamePrompts;
import dev.autosketch.mod.prompt.PlayerModes;
import dev.autosketch.mod.prompt.RequestMode;
import dev.autosketch.mod.prompt.StatusLines;
import dev.autosketch.mod.protocol.RequestMessages.Status;
import dev.autosketch.mod.ui.relay.ConsoleClients;
import java.util.List;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/**
 * The console's transcript and sending (21, Part B, *Transcript*, *Keys*; briefs/console/C, C2),
 * against the real server half and the suite's fake MCP ({@code clienttest/console.json}): Enter's
 * {@code console.prompt} reaching the MCP in the mode Shift+Tab set, its answer on the prompt's row,
 * the request's status row going working → done in place with its activity folded (Ctrl+O for all of
 * it), the reply as one entry with its formats, a queued send, Ctrl+C stopping and copying, a
 * question answered by keys and folded, notices as dim lines, and the player's chat empty
 * throughout; with the console marker off, the same output in chat. Agent frames go through the
 * server half's own handlers ({@link InGamePrompts#onChat}, {@link StatusLines#onStatus},
 * {@link InGamePrompts#onResult}), so they take the real relay.
 */
public final class ConsoleTranscriptClientTests {
    private ConsoleTranscriptClientTests() {}

    static final long REQ = 7101, QUEUED = 7102;
    static final String PROMPT = "build a watchtower by the river";

    static ConsoleModel model() {
        return ConsoleClient.model();
    }

    static ConsoleScreen screen() {
        check(Minecraft.getInstance().screen instanceof ConsoleScreen, "screen is " + Minecraft.getInstance().screen);
        return (ConsoleScreen) Minecraft.getInstance().screen;
    }

    static void key(int key, int mods) {
        screen().keyPressed(key, 0, mods);
    }

    static void type(String text) {
        for (char c : text.toCharArray()) screen().charTyped(c, 0);
    }

    static <T extends ConsoleEntry> List<T> entries(Class<T> kind) {
        return model().transcript().stream().filter(kind::isInstance).map(kind::cast).toList();
    }

    static boolean dim(String text) {
        return model().transcript().stream().anyMatch(e -> e instanceof PlainEntry p && p.colour() == PlainEntry.DIM && p.text().equals(text));
    }

    static List<String> plains() {
        return model().transcript().stream().map(ConsoleEntry::plain).toList();
    }

    /** Chat's whole history as text, newest first (the client half's own lines included). */
    static List<String> history(ClientTestSuite s) {
        List<GuiMessage> all = ((ChatComponentAccess) s.mc().gui.getChat()).autosketch$allMessages();
        return all.stream().map(m -> m.content().getString()).toList();
    }

    /** Nothing of the agent's in chat or on the action bar since the suite's last clear, nor in chat's history. */
    static void chatStaysEmpty(ClientTestSuite s, String... texts) {
        for (String t : texts) {
            check(s.chat().stream().noneMatch(l -> l.contains(t)), "chat has \"" + t + "\": " + s.chat());
            check(s.actionBar().stream().noneMatch(l -> l.contains(t)), "action bar has \"" + t + "\": " + s.actionBar());
            check(history(s).stream().noneMatch(l -> l.contains(t)), "chat history has \"" + t + "\"");
        }
    }

    static void relay(ClientTestSuite s, Status st) throws Exception {
        check(s.onServer(server -> StatusLines.onStatus(st, server)).equals("relayed"), "status relayed");
    }

    static void chat(ClientTestSuite s, Messages.Chat c) throws Exception {
        check(s.onServer(server -> InGamePrompts.onChat(c, server)) == 1, "the chat reached one player");
    }

    static List<JsonObject> prompts(ClientTestSuite s, String text) {
        return s.mcp().received("prompt").stream().filter(p -> p.has("text") && p.get("text").getAsString().equals(text)).toList();
    }

    static List<JsonObject> uiRequests(ClientTestSuite s, String kind) {
        return s.mcp().received("ui.request").stream().filter(r -> r.get("kind").getAsString().equals(kind)).toList();
    }

    /** Connected, a fresh console and transcript, the marker on and heard, the server's mode {@code mode}. */
    static void start(ClientTestSuite s, RequestMode mode) {
        s.waitUntil("connected", () -> LinkState.connected(), 400);
        s.step("a fresh console; the marker on; the mode " + mode.id(), () -> {
            s.mc().setScreen(null);
            model().reset();
            ConsoleTranscript.reset();
            StatusLineClient.reset();
            ConsoleClient.setMarker(true);
            // Set, then sent: an unchanged setting sends no action, and the model starts knowing none.
            check(s.onServer(server -> PlayerModes.set(s.serverPlayer(server), mode, Autosketch.bridge()).ok() && PlayerModes.sendTo(s.serverPlayer(server))), "mode set");
            s.mc().gui.getChat().clearMessages(false);
        });
        s.waitUntil("the server half treats this client as a console client, in " + mode.id(), () -> {
            check(s.onServer(server -> ConsoleClients.console(s.serverPlayer(server))), "not a console client yet");
            check(model().mode().equals(mode.id()), "mode " + model().mode());
            return true;
        }, 200);
        s.step("clear the recorded chat", s::clearMessages);
    }

    static void end(ClientTestSuite s) {
        s.cleanup("close and forget the console; clear chat (later suites look for the status lines' text)", () -> {
            s.mc().setScreen(null);
            s.mc().gui.getChat().clearMessages(false);
            model().reset();
            ConsoleTranscript.reset();
            StatusLineClient.reset();
        });
    }

    /**
     * C2's *Done when*: a prompt sent in {@code plan} (set with Shift+Tab, reaching the server), the
     * request's row going working → done in place with folded activity, the reply as one entry, and
     * the player's chat empty.
     */
    @ClientTest("console")
    public static void aPlanPromptAndItsRequestReadInPlace(ClientTestSuite s) {
        UUID[] me = new UUID[1];
        long[] id = new long[1];
        start(s, RequestMode.ASK);
        s.step("focus; Shift+Tab", () -> {
            me[0] = s.player().getUUID();
            ConsoleClient.focus();
            key(GLFW.GLFW_KEY_TAB, GLFW.GLFW_MOD_SHIFT);
        });
        s.waitUntil("ask → plan on the server, the footer and one mode line", () -> {
            check(model().mode().equals("plan") && ConsoleHud.footer(model()).startsWith("⏸ plan mode"), "mode " + model().mode());
            check(s.onServer(server -> PlayerModes.get(s.serverPlayer(server))) == RequestMode.PLAN, "the server's setting");
            check(plains().stream().filter(p -> p.equals("Mode: plan (read and propose only)")).count() == 1, "transcript " + plains());
            return true;
        }, 100);
        s.step("the same mode again (as on join or connect): no second line", () -> {
            ConsoleClient.onModeAction("plan");
            check(plains().stream().filter(p -> p.startsWith("Mode: ")).count() == 1, "transcript " + plains());
        });
        s.step("type the prompt, Enter", () -> {
            type(PROMPT);
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(s.mc().screen == null, "Enter left focus");
            List<ConsoleEntries.Prompt> ps = entries(ConsoleEntries.Prompt.class);
            check(ps.size() == 1 && ps.get(0).plain().equals("[plan] " + PROMPT), "prompt rows " + plains());
        });
        s.waitUntil("the prompt reaches the MCP in plan", () -> {
            List<JsonObject> ps = prompts(s, PROMPT);
            check(ps.size() == 1, ps.size() + " prompts");
            check(ps.get(0).get("mode").getAsString().equals("plan"), "mode " + ps.get(0).get("mode"));
            id[0] = ps.get(0).get("id").getAsLong();
            return true;
        }, 200);
        s.step("the MCP: delivered", () -> s.onServer(server -> {
            try {
                InGamePrompts.onResult(new Messages.PromptResult(id[0], true, null).encode().header(), server);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return null;
        }));
        s.waitUntil("a dim delivered line", () -> dim("delivered"), 100);
        s.step("working", () -> relay(s, RequestGameTests.status(REQ, me[0], "working", 3, null)));
        s.waitUntil("one request row, working, with [Stop]; the spinner and ctrl+c to stop", () -> {
            List<ConsoleEntries.Request> rs = entries(ConsoleEntries.Request.class);
            check(rs.size() == 1, "rows " + plains());
            check(rs.get(0).plain().equals("⏳ Working · \"build a gatehouse on the east wall\" · 3 calls · 0:42  [Stop]"), "row " + rs.get(0).plain());
            check(model().working() && ConsoleHud.footer(model()).endsWith("ctrl+c to stop"), "footer " + ConsoleHud.footer(model()));
            return true;
        }, 100);
        s.step("two activity lines", () -> {
            chat(s, new Messages.Chat(REQ, me[0], Messages.Chat.ACTIVITY, List.of("fill 12×4×9 stone_bricks"), null));
            chat(s, new Messages.Chat(REQ, me[0], Messages.Chat.ACTIVITY, List.of("set_blocks 4 blocks"), null));
        });
        s.waitUntil("folded into the row: its latest line only", () -> {
            List<ConsoleEntries.Request> rs = entries(ConsoleEntries.Request.class);
            check(rs.size() == 1, "rows " + plains());
            check(rs.get(0).plain().endsWith("[Stop]\n· set_blocks 4 blocks"), "row " + rs.get(0).plain());
            return true;
        }, 100);
        s.step("Ctrl+O shows all of it; Ctrl+O again folds it", () -> {
            ConsoleClient.focus();
            key(GLFW.GLFW_KEY_O, GLFW.GLFW_MOD_CONTROL);
            String row = entries(ConsoleEntries.Request.class).get(0).plain();
            check(model().detail() && row.endsWith("[Stop]\n· fill 12×4×9 stone_bricks\n· set_blocks 4 blocks"), "detail row " + row);
            key(GLFW.GLFW_KEY_O, GLFW.GLFW_MOD_CONTROL);
            check(!model().detail() && !entries(ConsoleEntries.Request.class).get(0).plain().contains("fill 12"), "folded again");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        s.step("done", () -> relay(s, RequestGameTests.status(REQ, me[0], "done", 9, null)));
        s.waitUntil("the same row, now done; no spinner", () -> {
            List<ConsoleEntries.Request> rs = entries(ConsoleEntries.Request.class);
            check(rs.size() == 1 && rs.get(0).plain().startsWith("✔ Done"), "rows " + plains());
            check(!model().working(), "still working");
            return true;
        }, 100);
        s.step("the reply, while collapsed (a sent prompt left the panel expanded)", () -> {
            model().setExpanded(false);
            chat(s, new Messages.Chat(REQ, me[0], Messages.Chat.REPLY, List.of("The tower stands **24 blocks** tall.\n\n- stone bricks\n- a `slab` roof"), null));
        });
        s.waitUntil("one reply entry, Agent once, the formats parsed; the dot and the peek", () -> {
            List<ConsoleEntries.Reply> rs = entries(ConsoleEntries.Reply.class);
            check(rs.size() == 1, "replies " + plains());
            check(rs.get(0).plain().equals("Agent: The tower stands 24 blocks tall.\n• stone bricks\n• a slab roof"), "reply " + rs.get(0).plain());
            var rows = rs.get(0).rows(s.mc().font, 400);
            check(rows.size() == 3, rows.size() + " rows at 400 px");
            ConsoleHud.Icon i = ConsoleHud.icon(model(), Util.getMillis());
            check(i.dot() && "The tower stands 24 blocks tall.".equals(i.peek()), "icon " + i);
            return true;
        }, 100);
        s.step("expand", () -> model().setExpanded(true));
        s.waitFrames("an expanded frame", 3);
        s.step("a screenshot of the panel (clienttest-screenshots/console/transcript.png)", () -> s.screenshot("transcript").close());
        s.step("collapse", () -> model().setExpanded(false));
        s.step("the player's chat and action bar stayed empty", () -> chatStaysEmpty(s, "watchtower", "gatehouse", "fill 12", "Agent:", "tower stands", "delivered", "Mode: plan"));
        end(s);
    }

    /** A prompt sent while a request works is queued (its row says so until its turn); Ctrl+C stops the running one, or copies a selection. */
    @ClientTest("console")
    public static void aQueuedSendAndCtrlCStopping(ClientTestSuite s) {
        UUID[] me = new UUID[1];
        long[] id = new long[1];
        int[] stops = new int[1];
        start(s, RequestMode.BUILD);
        s.step("notices on; a request working", () -> {
            me[0] = s.player().getUUID();
            s.command("autosketch notices on");
            relay(s, RequestGameTests.status(REQ, me[0], "working", 3, null));
        });
        s.waitUntil("working", () -> model().working(), 100);
        s.step("send a second prompt", () -> {
            ConsoleClient.focus();
            type("and a gate");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("it reaches the MCP in build", () -> {
            List<JsonObject> ps = prompts(s, "and a gate");
            check(ps.size() == 1 && ps.get(0).get("mode").getAsString().equals("build"), "prompts " + ps);
            id[0] = ps.get(0).get("id").getAsLong();
            return true;
        }, 200);
        s.step("the MCP: queued behind it, #1; then its queued status line", () -> {
            s.onServer(server -> {
                try {
                    InGamePrompts.onResult(new Messages.PromptResult(id[0], false, null, REQ, 1).encode().header(), server);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                return null;
            });
            relay(s, RequestGameTests.status(QUEUED, me[0], "queued", 0, 1));
        });
        s.waitUntil("the prompt's row says queued #1; the badge and footer count it", () -> {
            check(plains().contains("[build] and a gate  queued #1") && dim("queued #1"), "transcript " + plains());
            check(model().queued() == 1 && ConsoleHud.footer(model()).contains("1 queued"), "queued " + model().queued());
            return true;
        }, 100);
        s.step("Ctrl+C with a selection copies, and stops nothing", () -> {
            stops[0] = uiRequests(s, "request.stop").size();
            ConsoleClient.focus();
            type("copy me");
            key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
            key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL);
            check(s.mc().keyboardHandler.getClipboard().equals("copy me"), "clipboard " + s.mc().keyboardHandler.getClipboard());
            key(GLFW.GLFW_KEY_BACKSPACE, 0);
            check(model().input().isEmpty(), "Backspace removed the selection");
        });
        s.step("Ctrl+C with nothing selected", () -> key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL));
        s.waitUntil("request.stop {request: 7101} reaches the MCP; its notice is a dim line, not on the action bar", () -> {
            List<JsonObject> rs = uiRequests(s, "request.stop");
            check(rs.size() == stops[0] + 1, rs.size() + " request.stop");
            check(rs.get(rs.size() - 1).getAsJsonObject("args").toString().equals("{\"request\":7101}"), "args " + rs.get(rs.size() - 1));
            check(dim("The fake MCP is stopping your request"), "transcript " + plains());
            return true;
        }, 200);
        s.step("stopped; the queued one working", () -> {
            relay(s, RequestGameTests.status(REQ, me[0], "stopped", 4, null));
            relay(s, RequestGameTests.status(QUEUED, me[0], "working", 1, null));
        });
        s.waitUntil("the prompt's row no longer says queued", () -> {
            check(plains().contains("[build] and a gate") && model().queued() == 0, "transcript " + plains());
            return true;
        }, 100);
        s.step("done", () -> relay(s, RequestGameTests.status(QUEUED, me[0], "done", 2, null)));
        s.waitUntil("nothing running", () -> !model().working(), 100);
        s.step("Ctrl+C with nothing running", () -> {
            key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL);
            check(dim("Nothing running to stop"), "transcript " + plains());
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        s.step("nothing in chat or on the action bar", () -> chatStaysEmpty(s, "and a gate", "queued", "gatehouse", "stopping your request"));
        s.cleanup("notices off", () -> s.command("autosketch notices off"));
        end(s);
    }

    /** A question's choices: ↑/↓ and a digit select, Enter sends the pick, {@code choices.answered} folds it. */
    @ClientTest("console")
    public static void aQuestionAnsweredByKeys(ClientTestSuite s) {
        UUID[] me = new UUID[1];
        int[] picks = new int[1];
        start(s, RequestMode.PLAN);
        s.step("the agent asks q9: its text, two tagged choices, the closing line", () -> {
            me[0] = s.player().getUUID();
            picks[0] = uiRequests(s, "choices.pick").size();
            relay(s, RequestGameTests.status(21L, me[0], "done", 2, null));
            chat(s, new Messages.Chat(21L, me[0], Messages.Chat.REPLY, List.of("Which tower should I keep?"), null));
            for (int i = 0; i < 2; i++) {
                JsonObject args = new JsonObject();
                args.addProperty("id", "q9");
                args.addProperty("index", i);
                chat(s, new Messages.Chat(21L, me[0], Messages.Chat.REPLY, List.of(i == 0 ? "[1] the north tower" : "[2] the south tower"), new Messages.ChatAction(0, "choices.pick", args), "q9"));
            }
            chat(s, new Messages.Chat(21L, me[0], Messages.Chat.REPLY, List.of("or type your own answer"), null, "q9"));
        });
        s.waitUntil("one question entry, open; the icon's ?", () -> {
            List<ConsoleEntries.Question> qs = entries(ConsoleEntries.Question.class);
            check(qs.size() == 1 && qs.get(0).plain().equals("  [1] the north tower\n  [2] the south tower\n  or type your own answer"), "transcript " + plains());
            check(model().question() && ConsoleHud.icon(model(), 0).question(), "no question flag");
            check(entries(ConsoleEntries.Reply.class).size() == 1, "the question's text is a reply");
            return true;
        }, 100);
        s.step("↓ ↓ ↑ moves the selection; the digit 2 selects the second", () -> {
            ConsoleClient.focus();
            key(GLFW.GLFW_KEY_DOWN, 0);
            check(ConsoleTranscript.openQuestion().selected() == 0, "↓ from none: the first");
            key(GLFW.GLFW_KEY_DOWN, 0);
            check(ConsoleTranscript.openQuestion().selected() == 1, "↓: the second");
            key(GLFW.GLFW_KEY_UP, 0);
            check(ConsoleTranscript.openQuestion().selected() == 0, "↑: the first");
            type("2");
            check(ConsoleTranscript.openQuestion().selected() == 1 && model().input().isEmpty(), "2 selects, nothing typed");
            check(entries(ConsoleEntries.Question.class).get(0).plain().startsWith("  [1] the north tower\n› [2]"), "marked " + entries(ConsoleEntries.Question.class).get(0).plain());
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        s.waitUntil("choices.pick {id: q9, index: 1} sent; a dim line says so", () -> {
            List<JsonObject> rs = uiRequests(s, "choices.pick");
            check(rs.size() == picks[0] + 1, rs.size() + " picks");
            check(rs.get(rs.size() - 1).getAsJsonObject("args").toString().equals("{\"id\":\"q9\",\"index\":1}"), "args " + rs.get(rs.size() - 1));
            check(dim("Answer sent to the agent"), "transcript " + plains());
            return true;
        }, 200);
        s.step("choices.answered {q9, 1} from the MCP", () -> s.onServer(server -> ChoiceLines.onAnswered(new Messages.ChoicesAnswered("q9", 1), server)));
        s.waitUntil("folded to the chosen line; no ? any more", () -> {
            List<ConsoleEntries.Question> qs = entries(ConsoleEntries.Question.class);
            check(qs.size() == 1 && qs.get(0).plain().equals("✔ [2] the south tower"), "transcript " + plains());
            check(!model().question() && ConsoleTranscript.openQuestion() == null, "still a question");
            return true;
        }, 100);
        s.step("the answer resumes request 21: working again", () -> relay(s, RequestGameTests.status(21L, me[0], "working", 0, null)));
        s.waitUntil("its row moves to the end, under the answer, and the spinner turns", () -> {
            List<ConsoleEntry> t = model().transcript();
            check(t.get(t.size() - 1) instanceof ConsoleEntries.Request r && r.plain().contains("Working"), "transcript " + plains());
            check(entries(ConsoleEntries.Request.class).size() == 1, "one row for request 21: " + plains());
            check(model().working(), "not working");
            return true;
        }, 100);
        s.step("nothing in chat", () -> chatStaysEmpty(s, "Which tower", "north tower", "south tower", "own answer"));
        end(s);
    }

    /** With the marker off the server half prints in chat as for any client half without the console, and the console gets nothing. */
    @ClientTest("console")
    public static void withTheMarkerOffOutputGoesToChat(ClientTestSuite s) {
        UUID[] me = new UUID[1];
        start(s, RequestMode.BUILD);
        s.step("marker off", () -> ConsoleClient.setMarker(false));
        s.waitUntil("the server half no longer treats it as a console client", () -> !s.onServer(server -> ConsoleClients.console(s.serverPlayer(server))), 200);
        s.step("a reply and a status line", () -> {
            me[0] = s.player().getUUID();
            s.clearMessages();
            chat(s, new Messages.Chat(REQ, me[0], Messages.Chat.REPLY, List.of("Marker off: one **chat** message."), null));
            relay(s, RequestGameTests.status(REQ, me[0], "working", 3, null));
        });
        s.waitUntil("both in chat; the console has neither", () -> {
            check(s.chat().contains("Agent: Marker off: one chat message."), "chat " + s.chat());
            check(history(s).stream().anyMatch(l -> l.startsWith("⏳ Working · \"build a gatehouse")), "no status line in chat");
            check(entries(ConsoleEntries.Reply.class).isEmpty() && entries(ConsoleEntries.Request.class).isEmpty(), "transcript " + plains());
            return true;
        }, 100);
        s.cleanup("marker on again", () -> ConsoleClient.setMarker(true));
        s.waitUntil("a console client again", () -> s.onServer(server -> ConsoleClients.console(s.serverPlayer(server))), 200);
        end(s);
    }
}
