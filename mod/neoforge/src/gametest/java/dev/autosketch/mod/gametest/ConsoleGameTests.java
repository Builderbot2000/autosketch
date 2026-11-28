package dev.autosketch.mod.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.api.Bridge;
import dev.autosketch.mod.api.BridgeSession;
import dev.autosketch.mod.link.Link;
import dev.autosketch.mod.protocol.Frame;
import dev.autosketch.mod.protocol.Messages;
import dev.autosketch.mod.protocol.RequestMessages;
import dev.autosketch.mod.prompt.ChatRules.LogMode;
import dev.autosketch.mod.prompt.ChoiceLines;
import dev.autosketch.mod.prompt.InGamePrompts;
import dev.autosketch.mod.prompt.PlayerModes;
import dev.autosketch.mod.prompt.RequestMode;
import dev.autosketch.mod.prompt.StatusLines;
import dev.autosketch.mod.ui.UiNetwork;
import dev.autosketch.mod.ui.relay.ConsoleClients;
import dev.autosketch.mod.ui.relay.ConsoleRequests;
import dev.autosketch.mod.ui.relay.UiPayload;
import dev.autosketch.mod.ui.relay.UiRelay;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The console's path and routing, server half (21, *Wire*, *Output routing*; briefs/console/S): the
 * {@code console.*} requests answered in the server half, and every agent frame for a console client
 * relayed whole with nothing in their chat. The clients are simulated: a recording transport on the
 * live UI relay ({@link UiRelayGameTests.Recording}) stands for the channel, and
 * {@link ConsoleClients#hello} for the client half's {@code console} marker (on, or never sent).
 */
@GameTestHolder(Autosketch.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConsoleGameTests {
    private ConsoleGameTests() {}

    /** What players were shown through the mod's output: action-bar and chat lines by player. */
    private static final class Recorder implements InGamePrompts.Output {
        final Map<UUID, List<String>> bar = new HashMap<>();
        final Map<UUID, List<String>> chat = new HashMap<>();

        @Override
        public void actionBar(ServerPlayer player, Component text) {
            bar.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(text.getString());
        }

        @Override
        public void chat(ServerPlayer player, Component text) {
            chat.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(text.getString());
        }

        List<String> chatOf(ServerPlayer p) {
            return chat.getOrDefault(p.getUUID(), List.of());
        }

        List<String> barOf(ServerPlayer p) {
            return bar.getOrDefault(p.getUUID(), List.of());
        }
    }

    /** A connected bridge (or not) whose MCP lists {@code ui} and modes ask, plan, build; keeps what it is sent. */
    private static final class RecordingBridge implements Bridge {
        final List<Frame> sent = new ArrayList<>();
        final boolean connected;

        RecordingBridge(boolean connected) {
            this.connected = connected;
        }

        @Override
        public boolean connected() {
            return connected;
        }

        @Override
        public @Nullable BridgeSession session() {
            return connected ? new BridgeSession(1, "test", "0", new JsonObject(), List.of("ask", "plan", "build"), List.of("ui", Messages.MCP_FEATURE_PROMPT_CLOSE)) : null;
        }

        @Override
        public boolean send(Frame frame) {
            if (!connected) return false;
            sent.add(frame);
            return true;
        }

        @Override
        public void addListener(Listener listener) {}
    }

    static void check(boolean condition, String message) {
        UiRelayGameTests.check(condition, message);
    }

    private static void request(ServerPlayer p, long id, String kind, String argsJson) {
        UiNetwork.relay().clientRequest(p, UiPayload.request("{\"type\":\"ui.request\",\"request\":" + id + ",\"kind\":\"" + kind + "\",\"args\":" + argsJson + "}"));
    }

    /** The {@code ui.result} the client got for its request {@code id}, or null. */
    private static @Nullable Frame result(UiRelayGameTests.Recording rec, ServerPlayer p, long id) {
        Frame got = null;
        for (Frame f : rec.frames(p)) if (f.type().equals("ui.result") && f.header().get("request").getAsLong() == id) got = f;
        return got;
    }

    private static JsonObject ok(UiRelayGameTests.Recording rec, ServerPlayer p, long id) {
        Frame f = result(rec, p, id);
        check(f != null && f.header().get("ok").getAsBoolean(), "an ok result for request " + id + ": " + (f == null ? null : f.header()));
        return f.header().getAsJsonObject("result");
    }

    private static String refusal(UiRelayGameTests.Recording rec, ServerPlayer p, long id) {
        Frame f = result(rec, p, id);
        check(f != null && !f.header().get("ok").getAsBoolean() && f.header().get("error").getAsString().equals("refused"), "a refused result for request " + id + ": " + (f == null ? null : f.header()));
        return f.header().get("message").getAsString();
    }

    /** The relayed agent frames of {@code type} (not {@code ui.result}s) a client got. */
    private static List<Frame> relayed(UiRelayGameTests.Recording rec, ServerPlayer p, String type) {
        return rec.frames(p).stream().filter(f -> f.type().equals(type)).toList();
    }

    private static List<String> actions(UiRelayGameTests.Recording rec, ServerPlayer p) {
        return rec.of(p).stream().filter(u -> u.op() == UiPayload.CLIENT_ACTION).map(u -> new String(u.data(), StandardCharsets.UTF_8)).toList();
    }

    private static List<String> lines(JsonObject result) {
        List<String> out = new ArrayList<>();
        for (var e : result.getAsJsonArray("lines")) out.add(e.getAsString());
        return out;
    }

    private static void leave(MinecraftServer server, ServerPlayer... players) {
        for (ServerPlayer p : players) {
            ConsoleClients.left(p);
            server.getPlayerList().deop(p.getGameProfile());
            server.getPlayerList().remove(p);
        }
    }

    /**
     * briefs/console/S, *Done when*, against the fake MCP through the real bridge: a console client
     * sets {@code plan} with {@code console.mode} (answered {@code {mode}}, no action-bar line, the
     * {@code mode} action sent) and is refused a mode the MCP's hello lacks; its {@code console.prompt}
     * of 600 characters reaches the MCP as a {@code prompt} in {@code plan} and is answered
     * {@code delivered}; a queued prompt is answered with its position and a refused one with the
     * reason; the reply, an activity line, a status line and a notice come back relayed whole, with
     * the player's chat and action bar empty. With the marker off, the same reply is one chat message
     * and nothing is relayed.
     *
     * <p>Six fake-MCP round trips, each wall-clock bound (socket, bridge thread, server task), while
     * the timeout counts game ticks, which the test server runs back to back when it is catching up
     * after a slow batch (about 20 ticks in 3 ms seen): 400 ticks could pass in under 100 ms. 2400, as
     * the other bridge-heavy tests have, leaves seconds after any catch-up.
     */
    @GameTest(template = "empty", batch = "cs_s_console_prompt", timeoutTicks = 2400)
    public static void consolePromptGoesOutInTheModeAndTheReplyComesBackRelayed(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        UiRelay relay = UiNetwork.relay();
        UiRelayGameTests.Recording rec = new UiRelayGameTests.Recording();
        UiRelay.Transport oldTransport = relay.setTransport(rec);
        Recorder out = new Recorder();
        InGamePrompts.Output oldOut = InGamePrompts.setOutput(out);
        ServerPlayer a = VolumeGameTests.op(h);
        rec.withChannel.add(a.getUUID());
        ConsoleClients.hello(a, "console");
        String text = "a long request ".repeat(40);
        long[] ids = new long[3];
        int[] before = new int[1];
        FakeMcp mcp = FakeMcp.open();
        mcp.finish(mcp.start(h)
                .thenExecute(() -> {
                    check(ConsoleClients.console(a), "a console client with the link connected");
                    request(a, 1, ConsoleRequests.MODE, "{\"mode\":\"plan\"}");
                    check(ok(rec, a, 1).get("mode").getAsString().equals("plan"), "console.mode answers the mode in force");
                    check(PlayerModes.get(a) == RequestMode.PLAN, "and sets it");
                    check(actions(rec, a).contains("mode plan"), "the mode action went out: " + actions(rec, a));
                    request(a, 2, ConsoleRequests.MODE, "{\"mode\":\"select\"}");
                    check(refusal(rec, a, 2).equals("unsupported_mode"), "a mode the MCP's hello lacks is refused");
                    check(PlayerModes.get(a) == RequestMode.PLAN, "and the setting stays");
                    request(a, 3, ConsoleRequests.PROMPT, "{\"text\":\"" + text + "\"}");
                })
                .thenWaitUntil(() -> check(mcp.received("prompt").size() == 1, "waiting for the prompt"))
                .thenExecute(() -> {
                    JsonObject p = mcp.received("prompt").get(0).header();
                    check(p.get("mode").getAsString().equals("plan"), "the prompt goes out in the player's mode: " + p.get("mode"));
                    check(p.get("text").getAsString().equals(text.strip()) && text.strip().length() > 256, "the whole text, past chat's 256");
                    check(p.getAsJsonObject("context").has("position"), "with the game context");
                    check(result(rec, a, 3) == null, "no answer before the MCP's prompt.result");
                    ids[0] = p.get("id").getAsLong();
                    mcp.send(new Messages.PromptResult(ids[0], true, null).encode());
                    mcp.send(new Messages.Chat(ids[0], a.getUUID(), Messages.Chat.ACTIVITY, List.of("fill 12×4×9 stone_bricks"), null).encode());
                    mcp.send(new Messages.Chat(ids[0], a.getUUID(), Messages.Chat.REPLY, List.of("Here is the plan.", "- a gate\n- two towers"), null).encode());
                    mcp.send(new RequestMessages.Status(ids[0], a.getUUID(), List.of("Working · 3 calls"), "working", "Working", 3, 4000, null, false, List.of()).encode());
                    mcp.send(new Messages.Notice("Autosketch: stopped request " + ids[0], a.getUUID()).encode());
                })
                .thenWaitUntil(() -> check(relayed(rec, a, "notice").size() == 1, "waiting for the notice"))
                .thenExecute(() -> {
                    check(ok(rec, a, 3).get("delivered").getAsBoolean(), "console.prompt answered delivered");
                    check(relayed(rec, a, "prompt.result").isEmpty(), "the console prompt's result is its ui.result only");
                    List<Frame> chats = relayed(rec, a, "chat");
                    check(chats.size() == 3, "activity, reply and status relayed: " + chats.size());
                    check(chats.get(0).header().get("kind").getAsString().equals("activity"), "the activity line whole");
                    JsonArray reply = chats.get(1).header().getAsJsonArray("lines");
                    check(chats.get(1).header().get("kind").getAsString().equals("reply") && reply.size() == 2 && reply.get(1).getAsString().equals("- a gate\n- two towers"), "the reply whole, markers kept: " + reply);
                    check(chats.get(2).header().get("kind").getAsString().equals("status"), "the status line");
                    check(relayed(rec, a, "notice").get(0).header().get("text").getAsString().startsWith("Autosketch: stopped"), "the notice whole");
                    check(out.chatOf(a).isEmpty(), "nothing in the console client's chat: " + out.chatOf(a));
                    check(out.barOf(a).isEmpty(), "nor on its action bar: " + out.barOf(a));
                    request(a, 4, ConsoleRequests.PROMPT, "{\"text\":\"two\"}");
                    request(a, 5, ConsoleRequests.PROMPT, "{\"text\":\"three\"}");
                })
                .thenWaitUntil(() -> check(mcp.received("prompt").size() == 3, "waiting for two more prompts"))
                .thenExecute(() -> {
                    ids[1] = mcp.received("prompt").get(1).header().get("id").getAsLong();
                    ids[2] = mcp.received("prompt").get(2).header().get("id").getAsLong();
                    mcp.send(new Messages.PromptResult(ids[1], false, null, ids[0], 2).encode());
                    mcp.send(new Messages.PromptResult(ids[2], false, "not_allowed").encode());
                })
                .thenWaitUntil(() -> check(result(rec, a, 5) != null, "waiting for the answers"))
                .thenExecute(() -> {
                    JsonObject q = ok(rec, a, 4);
                    check(q.get("queued").getAsBoolean() && q.get("request").getAsLong() == ids[0] && q.get("position").getAsInt() == 2, "a queued prompt's position: " + q);
                    check(refusal(rec, a, 5).equals("not_allowed"), "a refused prompt's reason");
                    check(out.barOf(a).isEmpty() && out.chatOf(a).isEmpty(), "still nothing shown: " + out.barOf(a) + out.chatOf(a));
                    ConsoleClients.left(a); // the marker off: a client half from before the console
                    before[0] = rec.frames(a).size();
                    mcp.send(new Messages.Chat(ids[0], a.getUUID(), Messages.Chat.REPLY, List.of("Here is the plan.", "- a gate\n- two towers"), null).encode());
                })
                .thenWaitUntil(() -> check(out.chatOf(a).size() == 1, "waiting for the chat message"))
                .thenExecute(() -> {
                    check(out.chatOf(a).get(0).equals("Agent: Here is the plan.\n• a gate\n• two towers"), "one chat message without the marker: " + out.chatOf(a));
                    check(rec.frames(a).size() == before[0], "and nothing relayed");
                    ConsoleClients.hello(a, "console");
                    request(a, 6, ConsoleRequests.MODE, "{\"mode\":\"build\"}");
                    relay.setTransport(oldTransport);
                    InGamePrompts.setOutput(oldOut);
                    leave(server, a);
                }));
    }

    /**
     * {@code console.command} (21, *Slash commands*, server side): runs {@code /autosketch <line>} as
     * the player with its feedback, and the mod's action-bar lines for them, in {@code lines[]} and not
     * shown; {@code /mode plan} sets the mode with no line (the {@code mode} action is the console's
     * confirmation); a refused mode's line comes back with {@code ok} false; a request's delivery
     * result comes back relayed; a game command or an empty line runs nothing; offline, the lock's line
     * is captured too.
     */
    @GameTest(template = "empty")
    public static void consoleCommandRunsAsThePlayerAndCapturesItsFeedback(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        UiRelay relay = UiNetwork.relay();
        UiRelayGameTests.Recording rec = new UiRelayGameTests.Recording();
        UiRelay.Transport oldTransport = relay.setTransport(rec);
        Recorder out = new Recorder();
        InGamePrompts.Output oldOut = InGamePrompts.setOutput(out);
        Bridge oldBridge = Autosketch.bridge();
        RecordingBridge bridge = new RecordingBridge(true);
        Autosketch.install(bridge, Autosketch.link(), Autosketch.patchStatus(), Autosketch.wandModes());
        ServerPlayer a = VolumeGameTests.op(h);
        rec.withChannel.add(a.getUUID());
        ConsoleClients.hello(a, "console");
        try {
            request(a, 1, ConsoleRequests.COMMAND, "{\"line\":\"log all\"}");
            JsonObject r = ok(rec, a, 1);
            check(r.get("ok").getAsBoolean() && lines(r).equals(List.of("Autosketch: log all")), "the command's feedback in lines: " + r);
            check(InGamePrompts.logMode(a) == LogMode.ALL, "run as the player");

            request(a, 2, ConsoleRequests.COMMAND, "{\"line\":\"mode plan\"}");
            r = ok(rec, a, 2);
            check(r.get("ok").getAsBoolean() && lines(r).isEmpty(), "/mode plan: ok, no line: " + r);
            check(PlayerModes.get(a) == RequestMode.PLAN && actions(rec, a).contains("mode plan"), "the mode set and its action sent");

            request(a, 3, ConsoleRequests.COMMAND, "{\"line\":\"mode bogus\"}");
            r = ok(rec, a, 3);
            check(!r.get("ok").getAsBoolean() && lines(r).equals(List.of(InGamePrompts.modeRefusedText("bogus", RequestMode.PLAN))), "a refused mode's line: " + r);

            request(a, 4, ConsoleRequests.COMMAND, "{\"line\":\"plan a tower\"}");
            r = ok(rec, a, 4);
            check(r.get("ok").getAsBoolean() && lines(r).equals(List.of("Autosketch: asking the agent…")), "a request's own line captured: " + r);
            check(bridge.sent.size() == 1 && bridge.sent.get(0).header().get("mode").getAsString().equals("plan"), "the prompt went out in plan");
            long id = bridge.sent.get(0).header().get("id").getAsLong();
            try {
                InGamePrompts.onResult(new Messages.PromptResult(id, true, null).encode().header(), server);
            } catch (dev.autosketch.mod.protocol.ProtocolException e) {
                throw new RuntimeException(e);
            }
            List<Frame> results = relayed(rec, a, "prompt.result");
            check(results.size() == 1 && results.get(0).header().get("id").getAsLong() == id && results.get(0).header().get("delivered").getAsBoolean(), "its delivery result relayed whole");

            for (String line : List.of("tp 0 0 0", "", "autosketch status")) {
                long n = 10 + line.length();
                request(a, n, ConsoleRequests.COMMAND, "{\"line\":\"" + line + "\"}");
                r = ok(rec, a, n);
                check(!r.get("ok").getAsBoolean() && lines(r).equals(List.of(ConsoleRequests.NOT_A_SUBCOMMAND)), "'" + line + "' runs nothing: " + r);
            }
            check(out.chatOf(a).isEmpty() && out.barOf(a).isEmpty(), "nothing shown in chat or on the action bar: " + out.chatOf(a) + out.barOf(a));

            Autosketch.install(new RecordingBridge(false), Autosketch.link(), Autosketch.patchStatus(), Autosketch.wandModes());
            request(a, 5, ConsoleRequests.COMMAND, "{\"line\":\"focus clear\"}");
            r = ok(rec, a, 5);
            check(!r.get("ok").getAsBoolean() && lines(r).equals(List.of(Link.OFFLINE_LINE)), "offline, the lock's line captured: " + r);
            request(a, 7, ConsoleRequests.COMMAND, "{\"line\":\"status\"}");
            r = ok(rec, a, 7);
            JsonArray colours = r.getAsJsonArray("colours");
            check(lines(r).get(0).equals("Autosketch: MCP not connected") && colours.size() == lines(r).size()
                    && colours.get(0).getAsInt() == 0xFFFF55 && colours.get(1).isJsonNull(), "/status keeps its colours (yellow offline, the rest none): " + r);
            request(a, 6, ConsoleRequests.PROMPT, "{\"text\":\"hello\"}");
            check(refusal(rec, a, 6).equals("no_link"), "a console prompt offline is refused no_link");
            check(out.barOf(a).isEmpty(), "still nothing on the action bar: " + out.barOf(a));
        } finally {
            Autosketch.install(oldBridge, Autosketch.link(), Autosketch.patchStatus(), Autosketch.wandModes());
            relay.setTransport(oldTransport);
            InGamePrompts.setOutput(oldOut);
            PlayerModes.reset();
            InGamePrompts.setLogMode(a, LogMode.MINE);
            leave(server, a);
        }
        h.succeed();
    }

    /**
     * Routing by each player's client (21, *Output routing*): a console client gets its activity, its
     * reply (a clickable one with its action number) and its status line relayed and no chat; a
     * {@code log all} viewer gets other players' output in their console if they have one and in chat
     * if not (a client half without the marker counts as not); {@code log off} hides activity
     * everywhere; a vanilla player's own reply and status line are still printed.
     */
    @GameTest(template = "empty")
    public static void eachPlayerGetsOutputInTheirConsoleOrChat(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        UiRelay relay = UiNetwork.relay();
        UiRelayGameTests.Recording rec = new UiRelayGameTests.Recording();
        UiRelay.Transport oldTransport = relay.setTransport(rec);
        Recorder out = new Recorder();
        InGamePrompts.Output oldOut = InGamePrompts.setOutput(out);
        Bridge oldBridge = Autosketch.bridge();
        Autosketch.install(new RecordingBridge(true), Autosketch.link(), Autosketch.patchStatus(), Autosketch.wandModes());
        ServerPlayer asker = VolumeGameTests.op(h), watcher = VolumeGameTests.op(h), oldClient = VolumeGameTests.op(h), vanilla = VolumeGameTests.op(h), quiet = VolumeGameTests.op(h);
        for (ServerPlayer p : List.of(asker, watcher, oldClient, quiet)) rec.withChannel.add(p.getUUID());
        for (ServerPlayer p : List.of(asker, watcher, quiet)) ConsoleClients.hello(p, "console");
        ConsoleClients.hello(oldClient, "");
        for (ServerPlayer p : List.of(watcher, oldClient, vanilla)) InGamePrompts.setLogMode(p, LogMode.ALL);
        InGamePrompts.setLogMode(quiet, LogMode.OFF);
        try {
            JsonObject args = new JsonObject();
            args.addProperty("id", "c1");
            InGamePrompts.onChat(new Messages.Chat(1L, asker.getUUID(), Messages.Chat.ACTIVITY, List.of("fill 3 blocks"), null), server);
            InGamePrompts.onChat(new Messages.Chat(1L, asker.getUUID(), Messages.Chat.REPLY, List.of("Three towers match.", "[Show candidates (3)]"), new Messages.ChatAction(1, "candidates.open", args)), server);
            InGamePrompts.onChat(new Messages.Chat(2L, quiet.getUUID(), Messages.Chat.ACTIVITY, List.of("fill 9 blocks"), null), server);
            InGamePrompts.onChat(new Messages.Chat(3L, vanilla.getUUID(), Messages.Chat.REPLY, List.of("Done."), null), server);
            String s1 = StatusLines.onStatus(new RequestMessages.Status(1L, asker.getUUID(), List.of("Done · 3 calls"), "done", "Done", 3, 1000, null, false, List.of()), server);
            String s3 = StatusLines.onStatus(new RequestMessages.Status(3L, vanilla.getUUID(), List.of("Done · 1 call"), "done", "Done", 1, 1000, null, false, List.of()), server);

            List<Frame> ask = relayed(rec, asker, "chat");
            check(ask.size() == 3, "the asker's activity, reply and status relayed: " + ask.size());
            check(ask.get(1).header().has(ChoiceLines.ACTION_ID) && InGamePrompts.action(ask.get(1).header().get(ChoiceLines.ACTION_ID).getAsLong()) != null, "the clickable reply carries its action number");
            check(out.chatOf(asker).isEmpty(), "and no chat: " + out.chatOf(asker));
            check(s1.equals("relayed") && s3.equals("printed"), "status lines: " + s1 + ", " + s3);

            check(relayed(rec, watcher, "chat").size() == 4 && out.chatOf(watcher).isEmpty(), "a log-all console viewer sees everything in the console: " + relayed(rec, watcher, "chat").size() + " " + out.chatOf(watcher));
            check(relayed(rec, oldClient, "chat").isEmpty() && out.chatOf(oldClient).size() == 5, "a log-all viewer without the marker sees it in chat (the reply as two messages): " + out.chatOf(oldClient));
            check(rec.frames(vanilla).isEmpty() && out.chatOf(vanilla).size() == 6, "a vanilla log-all viewer, in chat, its own status line too: " + out.chatOf(vanilla));
            check(relayed(rec, quiet, "chat").isEmpty() && out.chatOf(quiet).isEmpty(), "log off: no activity anywhere, even its own: " + out.chatOf(quiet));
        } finally {
            Autosketch.install(oldBridge, Autosketch.link(), Autosketch.patchStatus(), Autosketch.wandModes());
            relay.setTransport(oldTransport);
            InGamePrompts.setOutput(oldOut);
            for (ServerPlayer p : List.of(watcher, oldClient, vanilla, quiet)) InGamePrompts.setLogMode(p, LogMode.MINE);
            leave(server, asker, watcher, oldClient, vanilla, quiet);
        }
        h.succeed();
    }
}
