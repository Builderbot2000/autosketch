package dev.autosketch.mod.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.api.Bridge;
import dev.autosketch.mod.api.BridgeSession;
import dev.autosketch.mod.api.LinkState;
import dev.autosketch.mod.api.LinkVolumes;
import dev.autosketch.mod.protocol.Box;
import dev.autosketch.mod.protocol.Frame;
import dev.autosketch.mod.protocol.Json;
import dev.autosketch.mod.protocol.Messages;
import dev.autosketch.mod.prompt.ChatRules.LogMode;
import dev.autosketch.mod.prompt.InGamePrompts;
import dev.autosketch.mod.prompt.PlayerModes;
import dev.autosketch.mod.prompt.PromptModule;
import dev.autosketch.mod.prompt.RequestMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * In-game requests in a running server (13, *Prompting from the game*, M13; briefs/world/S, *Done
 * when*). Each test swaps in a recording bridge, a fixed link and a recording output, and restores
 * them before returning, all within one call on the server thread, so no other test sees them.
 */
@GameTestHolder(Autosketch.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PromptGameTests {
    private PromptGameTests() {}

    /** A connected bridge that keeps what it is sent. */
    private static final class RecordingBridge implements Bridge {
        final List<Frame> sent = new ArrayList<>();
        final boolean connected;
        final List<String> modes;
        final List<String> features;

        RecordingBridge(boolean connected) {
            this(connected, List.of("ask", "plan", "build"));
        }

        /** Connected, to an MCP whose hello lists these request modes. */
        RecordingBridge(boolean connected, List<String> modes) {
            this(connected, modes, List.of());
        }

        /** Connected, to an MCP whose hello lists these request modes and features. */
        RecordingBridge(boolean connected, List<String> modes, List<String> features) {
            this.connected = connected;
            this.modes = modes;
            this.features = features;
        }

        @Override
        public boolean connected() {
            return connected;
        }

        @Override
        public @Nullable BridgeSession session() {
            return connected ? new BridgeSession(1, "test", "0", new JsonObject(), modes, features) : null;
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

    private static LinkState fixed(@Nullable LinkVolumes v) {
        return new LinkState() {
            @Override
            public @Nullable LinkVolumes current() {
                return v;
            }

            @Override
            public void addListener(Listener listener) {}
        };
    }

    /** What players were shown: action-bar and chat lines by player. */
    private static final class Recorder implements InGamePrompts.Output {
        final Map<UUID, List<String>> bar = new HashMap<>();
        final Map<UUID, List<String>> chat = new HashMap<>();
        final Map<UUID, List<Component>> components = new HashMap<>();

        @Override
        public void actionBar(ServerPlayer player, Component text) {
            bar.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(text.getString());
        }

        @Override
        public void chat(ServerPlayer player, Component text) {
            chat.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(text.getString());
            components.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(text);
        }

        List<String> chatOf(ServerPlayer p) {
            return chat.getOrDefault(p.getUUID(), List.of());
        }

        List<String> barOf(ServerPlayer p) {
            return bar.getOrDefault(p.getUUID(), List.of());
        }
    }

    /** Runs {@code body} with the given services and output installed, restoring them afterwards. */
    private static void with(Bridge bridge, LinkState link, Recorder out, Runnable body) {
        Bridge oldBridge = Autosketch.bridge();
        LinkState oldLink = Autosketch.link();
        InGamePrompts.Output oldOut = InGamePrompts.setOutput(out);
        Autosketch.install(bridge, link, Autosketch.patchStatus(), Autosketch.wandModes());
        try {
            body.run();
        } finally {
            Autosketch.install(oldBridge, oldLink, Autosketch.patchStatus(), Autosketch.wandModes());
            InGamePrompts.setOutput(oldOut);
        }
    }

    private static void run(ServerPlayer player, String command) {
        MinecraftServer server = player.getServer();
        server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(2), command);
    }

    private static void leave(ServerPlayer... players) {
        for (ServerPlayer p : players) {
            p.getServer().getPlayerList().deop(p.getGameProfile());
            p.getServer().getPlayerList().remove(p);
        }
    }

    private static int[] ints(JsonArray a) {
        return new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
    }

    @GameTest(template = "empty")
    public static void askSendsThePromptWithItsGameContext(GameTestHelper helper) {
        BlockPos block = helper.absolutePos(new BlockPos(1, 1, 2));
        helper.setBlock(new BlockPos(1, 1, 2), Blocks.OAK_PLANKS);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        Box work = new Box(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + 2, origin.getY() + 2, origin.getZ() + 2);
        LinkVolumes volumes = new LinkVolumes(1, helper.getLevel().dimension(), work, null, List.of(work.grow(1)));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // Eye at the centre of the column x=1, level with the block, two blocks north of it, facing south.
        player.moveTo(block.getX() + 0.5, block.getY() + 0.5 - player.getEyeHeight(), block.getZ() - 1.5, 0f, 0f);
        RecordingBridge bridge = new RecordingBridge(true);
        Recorder out = new Recorder();
        with(bridge, fixed(volumes), out, () -> {
            InGamePrompts.clearFocus(player);
            PromptModule.FOCUS_MODE.setCorner(player, 1, origin);
            PromptModule.FOCUS_MODE.setCorner(player, 2, origin.offset(5, 1, 1)); // past the context box: clipped
            helper.assertTrue(out.barOf(player).getLast().contains("clipped"), "the player is warned that the focus box was clipped");
            helper.assertTrue(PromptModule.FOCUS_MODE.outline(player).equals(List.of(new Box(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + 3, origin.getY() + 1, origin.getZ() + 1))),
                    "the focus outline is the clipped box");
            run(player, "autosketch build put a balcony here");
        });
        helper.assertTrue(bridge.sent.size() == 1, "one prompt sent, got " + bridge.sent.size());
        JsonObject h = bridge.sent.getFirst().header();
        helper.assertTrue(h.get("type").getAsString().equals("prompt"), "type prompt");
        helper.assertTrue(h.get("mode").getAsString().equals("build"), "mode build (B6): " + h.get("mode"));
        helper.assertTrue(!h.has("scan"), "no scan grant field (retired in protocol 4)");
        helper.assertTrue(h.get("text").getAsString().equals("put a balcony here"), "text");
        helper.assertTrue(h.getAsJsonObject("player").get("uuid").getAsString().equals(player.getUUID().toString()), "player uuid");
        helper.assertTrue(h.getAsJsonObject("player").get("name").getAsString().equals(player.getGameProfile().getName()), "player name");
        JsonObject c = h.getAsJsonObject("context");
        helper.assertTrue(c.get("dimension").getAsString().equals(helper.getLevel().dimension().location().toString()), "dimension");
        helper.assertTrue(c.get("yaw").getAsDouble() == 0 && c.get("pitch").getAsDouble() == 0, "yaw and pitch " + c.get("yaw") + " " + c.get("pitch"));
        helper.assertTrue(c.get("facing").getAsString().equals("south"), "facing south");
        JsonArray eye = c.getAsJsonArray("eye");
        helper.assertTrue(Math.abs(eye.get(0).getAsDouble() - (block.getX() + 0.5)) < 1e-6 && Math.abs(eye.get(1).getAsDouble() - (block.getY() + 0.5)) < 1e-6, "eye position " + eye);
        JsonObject t = c.getAsJsonObject("target");
        helper.assertTrue(t != null, "a crosshair target");
        int[] tp = ints(t.getAsJsonArray("pos"));
        helper.assertTrue(tp[0] == block.getX() && tp[1] == block.getY() && tp[2] == block.getZ(), "target position");
        helper.assertTrue(t.get("state").getAsString().equals("minecraft:oak_planks"), "target state " + t.get("state"));
        helper.assertTrue(t.get("face").getAsString().equals("north"), "target face " + t.get("face"));
        Box focus;
        try {
            focus = Box.fromJson(c.get("focus"), "focus", null);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        helper.assertTrue(focus.equals(new Box(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + 3, origin.getY() + 1, origin.getZ() + 1)), "focus clipped to the context box: " + focus);
        helper.assertTrue(c.has("focusClipped") && c.get("focusClipped").getAsBoolean(), "focusClipped");
        helper.assertTrue(out.barOf(player).getLast().contains("asking"), "the action bar says the request went out");
        InGamePrompts.clearFocus(player);
        leave(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void refusedResultShowsItsReasonOnTheActionBar(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        RecordingBridge bridge = new RecordingBridge(true);
        Recorder out = new Recorder();
        with(bridge, fixed(null), out, () -> {
            run(player, "autosketch ask hello");
            long id = bridge.sent.getFirst().id();
            JsonObject result = Json.header("prompt.result");
            result.addProperty("id", id);
            result.addProperty("delivered", false);
            result.addProperty("reason", "not_allowed");
            try {
                InGamePrompts.onResult(result, player.getServer());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        helper.assertTrue(out.barOf(player).getLast().contains("not on the agent's allowed players"), "the reason on the action bar: " + out.barOf(player));
        // With no MCP connected at all, the offline lock (16) answers before the request is built: nothing sent.
        RecordingBridge down = new RecordingBridge(false);
        int shown = out.barOf(player).size();
        with(down, fixed(null), out, () -> run(player, "autosketch ask hello"));
        helper.assertTrue(down.sent.isEmpty(), "nothing sent while disconnected");
        helper.assertTrue(out.barOf(player).size() == shown, "the lock's line, not the request's: " + out.barOf(player));
        leave(player);
        helper.succeed();
    }

    /** B6: each subcommand sends its mode; a mode the MCP's hello doesn't list is refused here and nothing is sent. */
    @GameTest(template = "empty")
    public static void subcommandsSendTheirModeAndUnlistedModesAreRefused(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        RecordingBridge all = new RecordingBridge(true);
        with(all, fixed(null), out, () -> {
            run(player, "autosketch ask what is this made of?");
            run(player, "autosketch plan a gatehouse");
            run(player, "autosketch build a gatehouse");
        });
        List<String> modes = all.sent.stream().map(f -> f.header().get("mode").getAsString()).toList();
        helper.assertTrue(modes.equals(List.of("ask", "plan", "build")), "modes sent: " + modes);
        helper.assertTrue(all.sent.getFirst().header().get("text").getAsString().equals("what is this made of?"), "text");

        RecordingBridge buildOnly = new RecordingBridge(true, List.of("build"));
        with(buildOnly, fixed(null), out, () -> run(player, "autosketch ask what is this?"));
        helper.assertTrue(buildOnly.sent.isEmpty(), "an ask request to an MCP listing only build sends nothing");
        helper.assertTrue(out.barOf(player).getLast().contains("doesn't accept ask requests"), "unsupported_mode on the action bar: " + out.barOf(player));
        with(buildOnly, fixed(null), out, () -> run(player, "autosketch plan a wall"));
        helper.assertTrue(buildOnly.sent.isEmpty() && out.barOf(player).getLast().contains("doesn't accept plan requests"), "plan refused too");

        // The MCP refusing a mode itself shows the same way.
        with(all, fixed(null), out, () -> {
            run(player, "autosketch ask hello");
            JsonObject result = Json.header("prompt.result");
            result.addProperty("id", all.sent.getLast().id());
            result.addProperty("delivered", false);
            result.addProperty("reason", "unsupported_mode");
            try {
                InGamePrompts.onResult(result, player.getServer());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        helper.assertTrue(out.barOf(player).getLast().contains("doesn't accept this request mode"), "prompt.result unsupported_mode: " + out.barOf(player));
        leave(player);
        helper.succeed();
    }

    /** 18, *Removal*: {@code /autosketch scan} is gone. */
    @GameTest(template = "empty")
    public static void scanIsNoLongerACommand(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        RecordingBridge all = new RecordingBridge(true, List.of("ask", "plan", "build", "select"));
        with(all, fixed(null), out, () -> run(player, "autosketch scan the tower"));
        helper.assertTrue(all.sent.isEmpty(), "nothing sent for /autosketch scan: " + all.sent.size());
        leave(player);
        helper.succeed();
    }

    /**
     * 18, piece 1: {@code /autosketch select [text]} sends a {@code select} request with the game
     * context and no grant field; the select grant is fixed at the prompt's dimension and position as
     * it goes out, and an MCP whose hello lacks {@code select} gets nothing and
     * grants nothing.
     */
    @GameTest(template = "empty")
    public static void selectSendsItsModeWithoutAGrantAndIsRefusedWhenUnlisted(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        List<String> granted = new ArrayList<>();
        var prevGrant = InGamePrompts.setSelectGrant((dim, pos) -> granted.add(dim.location() + " " + pos.toShortString()));
        try {
            RecordingBridge noSelect = new RecordingBridge(true, List.of("ask", "plan", "build"));
            with(noSelect, fixed(null), out, () -> run(player, "autosketch select the mossy house"));
            helper.assertTrue(noSelect.sent.isEmpty(), "a select request to an MCP whose hello lacks select sends nothing");
            helper.assertTrue(out.barOf(player).getLast().contains("doesn't accept select requests"), "unsupported_mode on the action bar: " + out.barOf(player));
            helper.assertTrue(granted.isEmpty(), "and grants nothing");

            RecordingBridge offline = new RecordingBridge(false);
            with(offline, fixed(null), out, () -> run(player, "autosketch select"));
            helper.assertTrue(offline.sent.isEmpty() && granted.isEmpty(), "no link: nothing sent, nothing granted");

            RecordingBridge all = new RecordingBridge(true, List.of("ask", "plan", "build", "select"));
            with(all, fixed(null), out, () -> {
                run(player, "autosketch select");
                run(player, "autosketch select the mossy house up the hill");
            });
            helper.assertTrue(all.sent.size() == 2, "two select requests sent: " + all.sent.size());
            var bare = Messages.Prompt.decode(all.sent.get(0));
            var texted = Messages.Prompt.decode(all.sent.get(1));
            helper.assertTrue(bare.mode().equals("select") && bare.text().isEmpty(), "mode select, no text: " + bare);
            helper.assertTrue(texted.mode().equals("select") && texted.text().equals("the mossy house up the hill"), "the text: " + texted.text());
            helper.assertTrue(!all.sent.get(0).header().has("scan"), "no grant field on the wire: " + all.sent.get(0).header());
            JsonObject ctx = all.sent.get(0).header().getAsJsonObject("context");
            helper.assertTrue(ctx.has("position") && ctx.has("yaw") && ctx.has("facing") && ctx.has("dimension"), "the usual game context: " + ctx);
            String want = helper.getLevel().dimension().location() + " " + BlockPos.containing(player.position()).toShortString();
            helper.assertTrue(granted.equals(List.of(want, want)), "each request fixes the grant at the prompt's position: " + granted);
            helper.assertTrue(out.barOf(player).getLast().contains("asking the agent"), "asking on the action bar: " + out.barOf(player));
        } catch (dev.autosketch.mod.protocol.ProtocolException e) {
            throw new RuntimeException(e);
        } finally {
            InGamePrompts.setSelectGrant(prevGrant);
        }

        leave(player);
        helper.succeed();
    }

    /**
     * 18, piece 7: a choice is its own reply message whose one line is clickable ({@code choices.pick},
     * one action per {@code chat}); the click runs {@code /autosketch action <n>}, which hands the
     * client {@code choices.pick} with the question's id and the choice's index. A client without the
     * client half sees the same numbered line as plain text.
     */
    @GameTest(template = "empty")
    public static void choiceLinesAreClickableOnePerMessage(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer modded = helper.makeMockServerPlayerInLevel();
        ServerPlayer vanilla = helper.makeMockServerPlayerInLevel();
        for (ServerPlayer p : List.of(modded, vanilla)) server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(), 2, false));
        InGamePrompts.setLogMode(vanilla, LogMode.ALL);
        Recorder out = new Recorder();
        List<String> choices = List.of("[1] mossy stone brick house, 40 blocks north-east", "[2] the ruin by the river");
        var prev = InGamePrompts.setClickable(p -> p == modded);
        try {
            with(new RecordingBridge(true), fixed(null), out, () -> {
                chat(server, 21L, modded.getUUID(), "reply", "Which one do you mean?");
                for (int i = 0; i < choices.size(); i++) {
                    JsonObject args = new JsonObject();
                    args.addProperty("id", "q1");
                    args.addProperty("index", i);
                    InGamePrompts.onChat(new Messages.Chat(21L, modded.getUUID(), Messages.Chat.REPLY, List.of(choices.get(i)), new Messages.ChatAction(0, "choices.pick", args)), server);
                }
                chat(server, 21L, modded.getUUID(), "reply", "or type your own answer");
            });
        } finally {
            InGamePrompts.setClickable(prev);
        }
        List<String> want = List.of("Agent: Which one do you mean?", "Agent: " + choices.get(0), "Agent: " + choices.get(1), "Agent: or type your own answer");
        helper.assertTrue(out.chatOf(modded).equals(want) && out.chatOf(vanilla).equals(want), "same text for both: " + out.chatOf(modded) + " / " + out.chatOf(vanilla));
        List<Component> m = out.components.get(modded.getUUID()), v = out.components.get(vanilla.getUUID());
        helper.assertTrue(click(m.get(0)) == null && click(m.get(3)) == null, "the question and the free-text line aren't clickable");
        for (int i = 0; i < choices.size(); i++) {
            String command = click(m.get(i + 1));
            helper.assertTrue(command != null && command.startsWith("/autosketch action "), "choice " + i + " runs /autosketch action <n>: " + command);
            helper.assertTrue(InGamePrompts.CHOICE_HOVER.equals(hover(m.get(i + 1))), "a choice's hover says the click answers: " + hover(m.get(i + 1)));
            var action = InGamePrompts.action(Long.parseLong(command.substring("/autosketch action ".length())));
            helper.assertTrue(action != null && action.kind().equals("choices.pick") && action.args().get("index").getAsInt() == i, "the number names the choice: " + action);
            String client = dev.autosketch.mod.ui.ReplyActionCommand.clientAction(action);
            helper.assertTrue(client.equals("chat.action choices.pick {\"id\":\"q1\",\"index\":" + i + "}"), "the client action: " + client);
            helper.assertTrue(click(v.get(i + 1)) == null, "a client without the client half gets plain text");
        }
        helper.assertTrue(InGamePrompts.actionHover("candidates.open").equals(InGamePrompts.ACTION_HOVER), "other actions keep their hover");
        leave(modded, vanilla);
        helper.succeed();
    }

    /**
     * B6: {@code /autosketch done} sends {@code prompt.close} only to an MCP
     * whose hello lists {@code prompt.close}; an older MCP is refused on the action bar with nothing
     * sent, and with no connection the player hears no_link. The MCP's answer is a notice to that
     * player, shown whatever their notices setting.
     */
    @GameTest(template = "empty")
    public static void doneIsSentOnlyToAnMcpListingPromptClose(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        RecordingBridge listed = new RecordingBridge(true, List.of("ask", "plan", "build"), List.of("prompt.close"));
        with(listed, fixed(null), out, () -> run(player, "autosketch done"));
        helper.assertTrue(listed.sent.size() == 1, "one prompt.close sent, got " + listed.sent.size());
        Frame f = listed.sent.getFirst();
        helper.assertTrue(f.type().equals("prompt.close") && f.id() == null, "type prompt.close, no id: " + f.header());
        try {
            var close = dev.autosketch.mod.protocol.Messages.PromptClose.decode(f);
            helper.assertTrue(close.player().uuid().equals(player.getUUID()) && close.player().name().equals(player.getGameProfile().getName()), "the player: " + close.player());
        } catch (dev.autosketch.mod.protocol.ProtocolException e) {
            throw new RuntimeException(e);
        }
        helper.assertTrue(out.barOf(player).getLast().contains("ending the open request"), "the action bar says it went out: " + out.barOf(player));

        RecordingBridge old = new RecordingBridge(true, List.of("ask", "plan", "build"));
        with(old, fixed(null), out, () -> run(player, "autosketch done"));
        helper.assertTrue(old.sent.isEmpty(), "nothing sent to an MCP whose hello lacks prompt.close");
        helper.assertTrue(out.barOf(player).getLast().equals(InGamePrompts.DONE_UNSUPPORTED), "the MCP needs updating, on the action bar: " + out.barOf(player));

        RecordingBridge down = new RecordingBridge(false);
        int shown = out.barOf(player).size();
        with(down, fixed(null), out, () -> run(player, "autosketch done"));
        helper.assertTrue(down.sent.isEmpty() && out.barOf(player).size() == shown, "locked while disconnected (16), nothing sent: " + out.barOf(player));
        leave(player);
        helper.succeed();
    }

    /** The {@code mode} subcommand's modes, all listed by the recording MCP. */
    private static final List<String> ALL_MODES = List.of("ask", "plan", "build", "select");

    /**
     * 21, *Part A*: {@code /autosketch mode <m>} sets the player's mode for each of the four, confirmed
     * on the action bar, and a request with no mode (the console's entry point) goes out in it;
     * {@code /autosketch <mode> <text>} sends its own mode for that request only and {@code done}
     * leaves the setting as it is.
     */
    @GameTest(template = "empty")
    public static void eachModeSetIsTheModeRequestsGoOutIn(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        RecordingBridge all = new RecordingBridge(true, ALL_MODES, List.of("prompt.close"));
        var prevGrant = InGamePrompts.setSelectGrant((dim, pos) -> {});
        try {
            helper.assertTrue(PlayerModes.get(player) == RequestMode.BUILD, "build before any setting");
            with(all, fixed(null), out, () -> {
                for (RequestMode m : List.of(RequestMode.ASK, RequestMode.PLAN, RequestMode.SELECT, RequestMode.BUILD)) {
                    run(player, "autosketch mode " + m.id());
                    helper.assertTrue(PlayerModes.get(player) == m, "the setting is " + m.id() + ": " + PlayerModes.get(player));
                    helper.assertTrue(out.barOf(player).getLast().equals(m.line()), "confirmed on the action bar: " + out.barOf(player));
                    InGamePrompts.request(player, "hello", Autosketch.bridge());
                    String sent = all.sent.getLast().header().get("mode").getAsString();
                    helper.assertTrue(sent.equals(m.id()), "sent in " + m.id() + ": " + sent);
                }
                helper.assertTrue(out.barOf(player).contains("Mode: plan (read and propose only)"), "the plan line as 21 words it: " + out.barOf(player));
                run(player, "autosketch mode plan");
                run(player, "autosketch build a wall");
                helper.assertTrue(all.sent.getLast().header().get("mode").getAsString().equals("build"), "the subcommand's mode goes out");
                helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "and the setting stays plan");
                run(player, "autosketch done");
                helper.assertTrue(all.sent.getLast().type().equals("prompt.close"), "done sends prompt.close");
                helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "done leaves the setting");
                run(player, "autosketch mode build");
            });
        } finally {
            InGamePrompts.setSelectGrant(prevGrant);
        }
        leave(player);
        helper.succeed();
    }

    /**
     * 21, *Part A*: a mode the MCP's hello doesn't list (or no mode at all, such as the removed wand
     * modes) is refused with {@code unsupported_mode} on the action bar and the setting stays; the
     * command suggests only the listed modes.
     */
    @GameTest(template = "empty")
    public static void anUnlistedModeIsRefusedAndTheSettingStays(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        RecordingBridge all = new RecordingBridge(true, ALL_MODES);
        with(all, fixed(null), out, () -> run(player, "autosketch mode plan"));
        RecordingBridge buildOnly = new RecordingBridge(true, List.of("build", "plan"));
        with(buildOnly, fixed(null), out, () -> {
            helper.assertTrue(PlayerModes.accepted(Autosketch.bridge()).equals(List.of(RequestMode.PLAN, RequestMode.BUILD)), "suggested: " + PlayerModes.accepted(Autosketch.bridge()));
            var suggested = player.getServer().getCommands().getDispatcher()
                    .getCompletionSuggestions(player.getServer().getCommands().getDispatcher().parse("autosketch mode ", player.createCommandSourceStack().withPermission(2))).join();
            List<String> texts = suggested.getList().stream().map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
            helper.assertTrue(texts.equals(List.of("build", "plan")), "only the listed modes suggested: " + texts);
            run(player, "autosketch mode ask");
            helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "refused: the setting stays plan");
            helper.assertTrue(out.barOf(player).getLast().equals(InGamePrompts.modeRefusedText("ask", RequestMode.PLAN)), "unsupported_mode on the action bar: " + out.barOf(player));
            run(player, "autosketch mode work");
            helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN && out.barOf(player).getLast().contains("doesn't accept work"), "the wand's mode names are no request mode: " + out.barOf(player));
            helper.assertTrue(buildOnly.sent.isEmpty(), "nothing sent");
        });
        with(all, fixed(null), out, () -> run(player, "autosketch mode build"));
        leave(player);
        helper.succeed();
    }

    /**
     * 21, *Wire*: the {@code mode} client action goes to the player's client half on every change
     * (not on a repeat) and on join; the store is empty after a server start ({@link
     * PlayerModes#reset}), so everyone is back to {@code build}.
     */
    @GameTest(template = "empty")
    public static void theModeActionIsSentOnChangeAndTheStoreResets(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        List<String> actions = new ArrayList<>();
        var prev = PlayerModes.setActions((p, a) -> p == player && actions.add(a));
        try {
            with(new RecordingBridge(true, ALL_MODES), fixed(null), out, () -> {
                run(player, "autosketch mode plan");
                run(player, "autosketch mode plan");
                run(player, "autosketch mode ask");
            });
            helper.assertTrue(actions.equals(List.of("mode plan", "mode ask")), "one action per change: " + actions);
            PlayerModes.sendTo(player); // what a join and a link connecting do
            helper.assertTrue(actions.getLast().equals("mode ask"), "the mode in force: " + actions);
            PlayerModes.reset();
            helper.assertTrue(PlayerModes.get(player) == RequestMode.BUILD, "after a restart the mode is build");
        } finally {
            PlayerModes.setActions(prev);
        }
        leave(player);
        helper.succeed();
    }

    /**
     * 21, *Changes to the read-only hold*; 18, piece 7, *Mode switch*: a {@code choices.answered}
     * naming a mode and the player who picked it sets that player's setting (confirmed on the action
     * bar); one without a mode, or naming another player, leaves it.
     */
    @GameTest(template = "empty")
    public static void aPickedSwitchingChoiceSetsTheSetting(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Recorder out = new Recorder();
        MinecraftServer server = player.getServer();
        with(new RecordingBridge(true, ALL_MODES), fixed(null), out, () -> {
            try {
                run(player, "autosketch mode plan");
                helper.assertTrue(!PromptModule.choiceSwitch(Messages.ChoicesAnswered.decode(new Messages.ChoicesAnswered("q1", 0).encode()), server), "no mode, no switch");
                helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "a plain answer leaves plan");
                PromptModule.choiceSwitch(new Messages.ChoicesAnswered("q2", 0, "build", UUID.randomUUID()), server);
                helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "another player's switch leaves this one's");
                Messages.ChoicesAnswered a = Messages.ChoicesAnswered.decode(new Messages.ChoicesAnswered("q3", 1, "build", player.getUUID()).encode());
                helper.assertTrue(PromptModule.choiceSwitch(a, server), "the switch is taken");
                helper.assertTrue(PlayerModes.get(player) == RequestMode.BUILD, "the setting follows the pick: " + PlayerModes.get(player));
                helper.assertTrue(out.barOf(player).getLast().equals(RequestMode.BUILD.line()), "confirmed: " + out.barOf(player));
                // Escalation to select (2026-11-28): the pick also fixes the select read grant where the player stands.
                java.util.List<net.minecraft.core.BlockPos> grants = new java.util.ArrayList<>();
                var prev = InGamePrompts.setSelectGrant((dim, pos) -> grants.add(pos));
                try {
                    helper.assertTrue(PromptModule.choiceSwitch(new Messages.ChoicesAnswered("q4", 0, "select", player.getUUID()), server), "the select switch is taken");
                    helper.assertTrue(PlayerModes.get(player) == RequestMode.SELECT, "the setting is select: " + PlayerModes.get(player));
                    helper.assertTrue(grants.equals(java.util.List.of(net.minecraft.core.BlockPos.containing(player.position()))), "granted at the player: " + grants);
                } finally {
                    InGamePrompts.setSelectGrant(prev);
                }
            } catch (dev.autosketch.mod.protocol.ProtocolException e) {
                throw new RuntimeException(e);
            }
        });
        leave(player);
        helper.succeed();
    }

    /**
     * briefs/console/M, *Done when*: with a fake MCP paired, {@code plan} set, a request from the
     * console's entry point (no mode argument) reaches the MCP as {@code mode: plan}; then
     * {@code /autosketch build x} goes out as {@code build} and the setting is still {@code plan}.
     */
    @GameTest(template = "empty", batch = "cs_m_mode_reaches_mcp", timeoutTicks = 200)
    public static void theSettingReachesTheMcpAndTheOverrideLeavesIt(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        FakeMcp mcp = FakeMcp.open();
        mcp.finish(mcp.start(helper)
                .thenExecute(() -> {
                    run(player, "autosketch mode plan");
                    helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "plan set");
                    InGamePrompts.request(player, "a gatehouse here", Autosketch.bridge());
                })
                .thenWaitUntil(() -> helper.assertTrue(mcp.received("prompt").size() == 1, "waiting for the prompt"))
                .thenExecute(() -> {
                    String mode = mcp.received("prompt").getFirst().header().get("mode").getAsString();
                    helper.assertTrue(mode.equals("plan"), "mode plan in the MCP's prompt: " + mode);
                    run(player, "autosketch build x");
                })
                .thenWaitUntil(() -> helper.assertTrue(mcp.received("prompt").size() == 2, "waiting for the second prompt"))
                .thenExecute(() -> {
                    var second = mcp.received("prompt").get(1).header();
                    helper.assertTrue(second.get("mode").getAsString().equals("build") && second.get("text").getAsString().equals("x"), "build x: " + second);
                    helper.assertTrue(PlayerModes.get(player) == RequestMode.PLAN, "the setting is still plan");
                    run(player, "autosketch mode build");
                    leave(player);
                }));
    }

    @GameTest(template = "empty")
    public static void chatRespectsEachPlayersLogSetting(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer asker = helper.makeMockServerPlayerInLevel();
        ServerPlayer watcher = helper.makeMockServerPlayerInLevel();
        ServerPlayer quiet = helper.makeMockServerPlayerInLevel();
        // The GameTest server's default op level is 0, so op the players at level 2 explicitly.
        for (ServerPlayer p : List.of(asker, watcher, quiet)) server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(), 2, false));
        ServerPlayer stranger = helper.makeMockServerPlayerInLevel(); // not an op: never sees agent output
        Recorder out = new Recorder();
        with(new RecordingBridge(true), fixed(null), out, () -> {
            run(watcher, "autosketch log all");
            run(quiet, "autosketch log off");
            InGamePrompts.setLogMode(stranger, LogMode.ALL); // as if set while still an op
            helper.assertTrue(InGamePrompts.logMode(asker) == LogMode.MINE, "mine by default");
            helper.assertTrue(InGamePrompts.logMode(watcher) == LogMode.ALL && InGamePrompts.logMode(quiet) == LogMode.OFF, "log commands set the mode");
            chat(server, 1L, asker.getUUID(), "activity", "fill: 1,204 blocks");
            chat(server, 1L, asker.getUUID(), "reply", "Done: a balcony on the south wall.");
            chat(server, null, null, "activity", "render: 1 image");
            chat(server, 2L, quiet.getUUID(), "activity", "fill: 3 blocks");
            chat(server, 2L, quiet.getUUID(), "reply", "x".repeat(150));
        });
        helper.assertTrue(out.chatOf(asker).equals(List.of("· fill: 1,204 blocks", "Agent: Done: a balcony on the south wall.")), "asker (mine): " + out.chatOf(asker));
        helper.assertTrue(out.chatOf(watcher).size() == 5, "watcher (all) sees everything, the long reply as one message: " + out.chatOf(watcher));
        helper.assertTrue(out.chatOf(watcher).get(2).equals("· render: 1 image"), "watcher sees unprompted activity");
        helper.assertTrue(out.chatOf(quiet).equals(List.of("Agent: " + "x".repeat(150))), "quiet (off) sees only replies to itself, not hard-wrapped: " + out.chatOf(quiet));
        helper.assertTrue(out.chatOf(stranger).isEmpty(), "a player who isn't an op sees nothing: " + out.chatOf(stranger));
        leave(asker, watcher, quiet, stranger);
        helper.succeed();
    }

    /**
     * A reply is one message (21, *Part C*): three paragraphs (one of them two bullet items, with bold
     * and code) reach chat as one {@code Component} with {@code Agent: } once, the paragraphs on their
     * own lines and the markers stripped; activity is still wrapped per line.
     */
    @GameTest(template = "empty")
    public static void threeParagraphReplyIsOneChatMessage(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer asker = helper.makeMockServerPlayerInLevel();
        server.getPlayerList().getOps().add(new ServerOpListEntry(asker.getGameProfile(), 2, false));
        Recorder out = new Recorder();
        String long1 = "The south wall is " + "very ".repeat(30) + "tall.";
        with(new RecordingBridge(true), fixed(null), out, () -> {
            chat(server, 3L, asker.getUUID(), "reply", long1, "- **two** towers\n- one `oak_planks` roof", "Anything else?");
            chat(server, 3L, asker.getUUID(), "activity", "x".repeat(150));
        });
        List<String> got = out.chatOf(asker);
        String want = "Agent: " + long1 + "\n• two towers\n• one oak_planks roof\nAnything else?";
        helper.assertTrue(got.size() == 3 && got.get(0).equals(want), "one reply message: " + got);
        helper.assertTrue(got.get(0).indexOf("Agent: ", 1) < 0 && !got.get(0).contains("**") && !got.get(0).contains("`"), "Agent once, no markers: " + got.get(0));
        helper.assertTrue(got.subList(1, 3).equals(List.of("· " + "x".repeat(100), "· " + "x".repeat(50))), "activity still wrapped: " + got);
        leave(asker);
        helper.succeed();
    }

    /**
     * A reply's action (17, piece 3): the line it names is clickable, running
     * {@code /autosketch action <n>} that looks the action up, only for players whose client runs the
     * client half; everyone else, and every other line, is plain text, worded the same.
     */
    @GameTest(template = "empty")
    public static void replyActionIsClickableOnlyForTheClientHalf(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer modded = helper.makeMockServerPlayerInLevel();
        ServerPlayer vanilla = helper.makeMockServerPlayerInLevel();
        for (ServerPlayer p : List.of(modded, vanilla)) server.getPlayerList().getOps().add(new ServerOpListEntry(p.getGameProfile(), 2, false));
        InGamePrompts.setLogMode(vanilla, LogMode.ALL);
        Recorder out = new Recorder();
        JsonObject args = new JsonObject();
        args.addProperty("id", "c1");
        var prev = InGamePrompts.setClickable(p -> p == modded);
        try {
            with(new RecordingBridge(true), fixed(null), out, () -> InGamePrompts.onChat(new Messages.Chat(12L, modded.getUUID(), Messages.Chat.REPLY,
                    List.of("Three towers match.", "[Show candidates (3)]"), new Messages.ChatAction(1, "candidates.open", args)), server));
        } finally {
            InGamePrompts.setClickable(prev);
        }
        List<String> want = List.of("Agent: Three towers match.", "Agent: [Show candidates (3)]");
        helper.assertTrue(out.chatOf(modded).equals(want) && out.chatOf(vanilla).equals(want), "same text for both: " + out.chatOf(modded) + " / " + out.chatOf(vanilla));
        List<Component> m = out.components.get(modded.getUUID()), v = out.components.get(vanilla.getUUID());
        helper.assertTrue(click(m.get(0)) == null, "the agent's own line isn't clickable");
        String command = click(m.get(1));
        helper.assertTrue(command != null && command.startsWith("/autosketch action "), "the action line runs /autosketch action <n>: " + command);
        var action = InGamePrompts.action(Long.parseLong(command.substring("/autosketch action ".length())));
        helper.assertTrue(action != null && action.kind().equals("candidates.open") && action.args().equals(args) && action.line() == 1, "the number names the action: " + action);
        helper.assertTrue(dev.autosketch.mod.ui.ReplyActionCommand.clientAction(action).equals("chat.action candidates.open {\"id\":\"c1\"}"), "the client action: " + dev.autosketch.mod.ui.ReplyActionCommand.clientAction(action));
        helper.assertTrue(click(v.get(0)) == null && click(v.get(1)) == null, "a client without the client half gets plain text");
        leave(modded, vanilla);
        helper.succeed();
    }

    /** The click command anywhere in a chat line, or null. */
    private static @Nullable String click(Component c) {
        String[] found = {null};
        c.visit((style, text) -> {
            if (style.getClickEvent() != null) found[0] = style.getClickEvent().getValue();
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return found[0];
    }

    /** The hover text anywhere in a chat line, or null. */
    private static @Nullable String hover(Component c) {
        String[] found = {null};
        c.visit((style, text) -> {
            var h = style.getHoverEvent();
            if (h != null && h.getValue(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT) != null)
                found[0] = h.getValue(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT).getString();
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return found[0];
    }

    private static void chat(MinecraftServer server, @Nullable Long request, @Nullable UUID player, String kind, String... lines) {
        JsonObject h = Json.header("chat");
        h.add("request", Json.nullable(request));
        h.add("player", Json.nullable(player == null ? null : player.toString()));
        h.addProperty("kind", kind);
        h.add("lines", Json.strings(List.of(lines)));
        try {
            InGamePrompts.onChat(Messages.Chat.decode(new Frame(h)), server);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
