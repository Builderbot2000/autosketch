package dev.autosketch.mod.ui.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.tree.CommandNode;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.api.Bridge;
import dev.autosketch.mod.api.BridgeSession;
import dev.autosketch.mod.link.Link;
import dev.autosketch.mod.protocol.Frame;
import dev.autosketch.mod.protocol.Messages;
import dev.autosketch.mod.protocol.UiMessages.UiResult;
import dev.autosketch.mod.prompt.InGamePrompts;
import dev.autosketch.mod.prompt.PlayerModes;
import dev.autosketch.mod.prompt.RequestMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * The console's requests, answered in the server half and never forwarded to the MCP (21, *Wire*):
 *
 * <ul>
 *   <li>{@code console.prompt {text}}: a {@code prompt} in the player's mode ({@link PlayerModes}),
 *       with the game context captured now, through {@link InGamePrompts#request}'s checks. Answered
 *       once the MCP's {@code prompt.result} arrives: {@code {delivered:true}}, or
 *       {@code {queued:true, request, position}}; a refusal is error {@code refused} whose
 *       {@code message} is the reason's wire name ({@code no_link}, {@code unsupported_mode},
 *       {@code not_allowed}, {@code no_listener}, {@code busy}, ...), which the console words as
 *       {@code ChatRules.resultText} does. The text may be as long as the request packet allows
 *       ({@link UiPayload#MAX_REQUEST_BYTES}), not chat's 256 characters.
 *   <li>{@code console.mode {mode}}: as {@code /autosketch mode <mode>}; answered {@code {mode}}, or
 *       error {@code refused} with {@code unsupported_mode} or {@code no_link}. No action-bar line:
 *       the result and the {@code mode} client action are the console's confirmation.
 *   <li>{@code console.command {line}}: runs {@code /autosketch <line>} as the player through the
 *       server's dispatcher, with a command source whose feedback, and the lines the mod would put on
 *       the player's action bar meanwhile, are captured into {@code lines[]} instead of shown;
 *       answered {@code {ok, lines, colours}}, {@code ok} when the command ran and returned more than 0,
 *       {@code colours[i]} the RGB of line i's own style colour or null. A line
 *       whose first word isn't an {@code /autosketch} subcommand runs nothing ({@link #NOT_A_SUBCOMMAND}).
 * </ul>
 *
 * Server thread only.
 */
public final class ConsoleRequests {
    public static final String PROMPT = "console.prompt", MODE = "console.mode", COMMAND = "console.command";

    /** The one line of a {@code console.command} refused because its first word isn't an {@code /autosketch} subcommand. */
    public static final String NOT_A_SUBCOMMAND = "Autosketch: not an /autosketch subcommand; game commands go in chat";

    private record Waiting(UUID player, long clientId) {}

    private final UiRelay relay;
    /** Console prompts sent and not yet answered: prompt id → the asking client's request. */
    private final Map<Long, Waiting> waiting = new ConcurrentHashMap<>();

    private ConsoleRequests(UiRelay relay) {
        this.relay = relay;
    }

    /** Answers the three {@code console.*} kinds on {@code relay}; on a disconnect, a console prompt still waiting is answered {@code no_link}. */
    public static ConsoleRequests install(UiRelay relay, Bridge bridge) {
        ConsoleRequests c = new ConsoleRequests(relay);
        relay.handleLocally(PROMPT, c::prompt);
        relay.handleLocally(MODE, c::mode);
        relay.handleLocally(COMMAND, c::command);
        bridge.addListener(new Bridge.Listener() {
            @Override
            public void disconnected(BridgeSession session) {
                c.failWaiting();
            }
        });
        return c;
    }

    /** Console prompts waiting for their {@code prompt.result} (tests). */
    public int waiting() {
        return waiting.size();
    }

    // ── console.prompt ────────────────────────────────────────────────────────────────────────

    void prompt(ServerPlayer p, long clientId, JsonObject args) {
        String text = string(args, "text");
        if (text == null) {
            error(p, clientId, "bad_request", "console.prompt needs a string text");
            return;
        }
        text = text.strip();
        if (text.isEmpty() && PlayerModes.get(p) != RequestMode.SELECT) {
            error(p, clientId, "bad_request", "an empty prompt");
            return;
        }
        InGamePrompts.request(p, text, Autosketch.bridge(), new InGamePrompts.Answer() {
            @Override
            public void refused(ServerPlayer player, String reason, Component line) {
                error(player, clientId, "refused", reason);
            }

            @Override
            public void sent(ServerPlayer player, long id) {
                waiting.put(id, new Waiting(player.getUUID(), clientId));
            }

            @Override
            public void result(ServerPlayer player, Messages.PromptResult r, Frame frame) {
                if (waiting.remove(r.id()) == null) return;
                answerPrompt(player, clientId, r);
            }
        });
    }

    private void answerPrompt(ServerPlayer p, long clientId, Messages.PromptResult r) {
        JsonObject res = new JsonObject();
        if (r.queued()) {
            res.addProperty("queued", true);
            res.addProperty("request", r.queuedBehind());
            if (r.position() != null) res.addProperty("position", r.position());
        } else if (r.delivered()) res.addProperty("delivered", true);
        else {
            error(p, clientId, "refused", r.reason() == null ? "refused" : r.reason());
            return;
        }
        relay.answer(p, UiResult.ok(clientId(clientId), p.getUUID(), res));
    }

    private void failWaiting() {
        MinecraftServer server = dev.autosketch.mod.platform.Platform.get().currentServer();
        for (Map.Entry<Long, Waiting> e : List.copyOf(waiting.entrySet())) {
            waiting.remove(e.getKey());
            InGamePrompts.forget(e.getKey());
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(e.getValue().player());
            if (p != null) error(p, e.getValue().clientId(), "refused", "no_link");
        }
    }

    // ── console.mode ──────────────────────────────────────────────────────────────────────────

    void mode(ServerPlayer p, long clientId, JsonObject args) {
        String name = string(args, "mode");
        if (name == null) {
            error(p, clientId, "bad_request", "console.mode needs a string mode");
            return;
        }
        RequestMode m = RequestMode.parse(name);
        PlayerModes.Result r = m == null ? new PlayerModes.Result(PlayerModes.get(p), "unsupported_mode") : PlayerModes.set(p, m, Autosketch.bridge());
        if (!r.ok()) {
            error(p, clientId, "refused", r.refusal());
            return;
        }
        JsonObject res = new JsonObject();
        res.addProperty("mode", r.mode().id());
        relay.answer(p, UiResult.ok(clientId(clientId), p.getUUID(), res));
    }

    // ── console.command ───────────────────────────────────────────────────────────────────────

    void command(ServerPlayer p, long clientId, JsonObject args) {
        String line = string(args, "line");
        if (line == null) {
            error(p, clientId, "bad_request", "console.command needs a string line");
            return;
        }
        List<Component> lines = new ArrayList<>();
        boolean subcommand = isSubcommand(p.getServer(), line);
        boolean ok = subcommand && run(p, line.strip(), lines);
        if (!subcommand) lines.add(Component.literal(NOT_A_SUBCOMMAND));
        JsonObject res = new JsonObject();
        res.addProperty("ok", ok);
        JsonArray a = new JsonArray(), colours = new JsonArray();
        for (Component l : lines) {
            a.add(l.getString());
            TextColor c = l.getStyle().getColor();
            if (c == null) colours.add(com.google.gson.JsonNull.INSTANCE);
            else colours.add(c.getValue());
        }
        res.add("lines", a);
        res.add("colours", colours);
        relay.answer(p, UiResult.ok(clientId(clientId), p.getUUID(), res));
    }

    /** Whether the line's first word is a subcommand of {@code /autosketch} in the server's command tree (the server's guard; the console refuses game commands first). */
    public static boolean isSubcommand(MinecraftServer server, String line) {
        String first = line.strip().split("\\s+", 2)[0];
        if (first.isEmpty()) return false;
        CommandNode<CommandSourceStack> root = server.getCommands().getDispatcher().getRoot().getChild(dev.autosketch.mod.command.AutosketchCommand.ROOT);
        return root != null && root.getChild(first) != null;
    }

    /**
     * Runs {@code /autosketch <line>} as the player, capturing the command's feedback and the mod's
     * action-bar lines for that player ({@link InGamePrompts#output}, the offline lock's) into
     * {@code lines}. Returns whether it ran and returned more than 0.
     */
    static boolean run(ServerPlayer p, String line, List<Component> lines) {
        boolean[] ok = {false};
        CommandSource capture = new CommandSource() {
            @Override
            public void sendSystemMessage(Component c) {
                lines.add(c);
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = p.createCommandSourceStack().withSource(capture).withCallback((success, result) -> ok[0] = success && result > 0);
        InGamePrompts.Output prevOut = InGamePrompts.output();
        InGamePrompts.setOutput(new InGamePrompts.Output() {
            @Override
            public void actionBar(ServerPlayer player, Component text) {
                if (player == p) lines.add(text);
                else prevOut.actionBar(player, text);
            }

            @Override
            public void chat(ServerPlayer player, Component text) {
                if (player == p) lines.add(text);
                else prevOut.chat(player, text);
            }
        });
        Link.Output[] prevLink = new Link.Output[1];
        prevLink[0] = Link.setOutput((player, text) -> {
            if (player == p) lines.add(text);
            else prevLink[0].actionBar(player, text);
        });
        try {
            p.getServer().getCommands().performPrefixedCommand(source, dev.autosketch.mod.command.AutosketchCommand.ROOT + " " + line);
        } finally {
            InGamePrompts.setOutput(prevOut);
            Link.setOutput(prevLink[0]);
        }
        return ok[0];
    }

    // ── helpers ───────────────────────────────────────────────────────────────────────────────

    private void error(ServerPlayer p, long clientId, String error, @Nullable String message) {
        relay.answer(p, UiResult.error(clientId(clientId), p.getUUID(), error, message == null ? error : message));
    }

    private static long clientId(long id) {
        return Math.max(id, 1);
    }

    private static @Nullable String string(JsonObject args, String key) {
        var e = args.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
