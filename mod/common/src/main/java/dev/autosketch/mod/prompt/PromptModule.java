package dev.autosketch.mod.prompt;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.api.AutosketchSetup;
import dev.autosketch.mod.api.CommandExtension;
import dev.autosketch.mod.api.WandMode;
import dev.autosketch.mod.platform.Platform;
import dev.autosketch.mod.protocol.Box;
import dev.autosketch.mod.prompt.ChatRules.LogMode;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers in-game requests (13, *Prompting from the game*, M13) through the skeleton's hooks:
 * {@code /autosketch mode [ask|plan|select|build]} (21, *Part A*: the player's request mode, {@link
 * PlayerModes}), {@code /autosketch ask|plan|build <text>} (B6: the subcommand names the mode for
 * that request only), {@code /autosketch done} (B6: the player ends the open read-only request), {@code /autosketch select [text]} (18, piece 1), {@code /autosketch focus clear},
 * {@code /autosketch log off|mine|all}, {@code /autosketch stop|queue} (19, {@link
 * dev.autosketch.mod.command.RequestCommands}), the wand's {@code focus} mode, and the handlers for
 * {@code prompt.result} and {@code chat} (status lines included, {@link StatusLines}). Each loader's setup event calls {@link #setup} (on
 * NeoForge, {@code PromptEvents}).
 */
public final class PromptModule {
    private PromptModule() {}

    /** The focus mode's outline colour (gold), distinct from work and context. */
    public static final int FOCUS_COLOUR = 0xFFC233;

    public static void setup(AutosketchSetup e) {
        e.messages().register("prompt.result", (m, x) -> {
            var server = Platform.get().currentServer();
            if (server != null) InGamePrompts.onResult(m.header(), server);
        });
        e.messages().register("chat", (m, x) -> {
            var server = Platform.get().currentServer();
            if (server == null) return;
            // 19: a status line (feature requests) has its own handling; the hello lists requests because of it.
            if (dev.autosketch.mod.protocol.RequestMessages.isStatus(m.frame())) StatusLines.onStatus(dev.autosketch.mod.protocol.RequestMessages.Status.decode(m.frame()), server);
            else InGamePrompts.onChat(dev.autosketch.mod.protocol.Messages.Chat.decode(m.frame()), server);
        });
        // 18, piece 7, *Folding*: the hello lists choices.fold because of this handler.
        e.messages().register("choices.answered", (m, x) -> {
            var server = Platform.get().currentServer();
            if (server == null) return;
            var answered = dev.autosketch.mod.protocol.Messages.ChoicesAnswered.decode(m.frame());
            choiceSwitch(answered, server);
            ChoiceLines.onAnswered(answered, server);
        });
        Autosketch.bridge().addListener(new dev.autosketch.mod.api.Bridge.Listener() {
            @Override
            public void disconnected(dev.autosketch.mod.api.BridgeSession session) {
                StatusLines.reset();
            }

            @Override
            public void connected(dev.autosketch.mod.api.BridgeSession session) {
                // 21, *Wire*: each client half hears the player's mode on the link connecting.
                var server = Platform.get().currentServer();
                if (server != null) server.execute(() -> PlayerModes.sendToAll(server));
            }
        });
        e.commands(PromptModule::commands);
        e.wandModes(FOCUS_MODE);
    }

    public static final WandMode FOCUS_MODE = new WandMode() {
        @Override
        public String name() {
            return "focus";
        }

        @Override
        public int colour() {
            return FOCUS_COLOUR;
        }

        @Override
        public void setCorner(ServerPlayer player, int corner, BlockPos pos) {
            InGamePrompts.setFocusCorner(player, corner, pos);
        }

        @Override
        public List<Box> outline(ServerPlayer player) {
            FocusClip.Result f = InGamePrompts.focus(player);
            return f == null ? List.of() : List.of(f.box());
        }
    };

    static void commands(CommandExtension.Registration r) {
        requests(r.root());
        r.root().then(Commands.literal("focus").then(Commands.literal("clear").executes(ctx -> {
            boolean had = InGamePrompts.clearFocus(ctx.getSource().getPlayerOrException());
            ctx.getSource().sendSuccess(() -> Component.literal(had ? "Autosketch: focus box cleared" : "Autosketch: no focus box was set"), false);
            return had ? 1 : 0;
        })));
        LiteralArgumentBuilder<CommandSourceStack> log = Commands.literal("log").executes(ctx -> {
            LogMode m = InGamePrompts.logMode(ctx.getSource().getPlayerOrException());
            ctx.getSource().sendSuccess(() -> Component.literal("Autosketch: log " + m.id() + " (off: nothing but replies to you; mine: activity after your requests; all: everything the agent does on the linked document)"), false);
            return 1;
        });
        for (LogMode m : LogMode.values())
            log.then(Commands.literal(m.id()).executes(ctx -> {
                InGamePrompts.setLogMode(ctx.getSource().getPlayerOrException(), m);
                ctx.getSource().sendSuccess(() -> Component.literal("Autosketch: log " + m.id()), false);
                return 1;
            }));
        r.root().then(log);
    }

    /**
     * {@code /autosketch mode [ask|plan|select|build]} (21, *Part A*, *Model*): with a mode, sets the
     * player's request mode ({@link PlayerModes}), confirmed on the action bar
     * ({@code Mode: plan (read and propose only)}; the client half's {@code ActionBarHold} keeps the
     * wand's repeating line from overwriting it), or for a console client by the {@code mode} action
     * alone ({@link #confirm}). Suggests only the modes the MCP's hello lists; any
     * other is refused on the action bar ({@code unsupported_mode}) and the mode stays. Without one,
     * shows the mode in force.
     */
    static LiteralArgumentBuilder<CommandSourceStack> modeCommand() {
        return Commands.literal("mode")
                .executes(ctx -> {
                    RequestMode m = PlayerModes.get(ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal("Autosketch: " + m.line() + "; /autosketch mode <" + String.join("|", PlayerModes.accepted(Autosketch.bridge()).stream().map(RequestMode::id).toList()) + "> changes it"), false);
                    return 1;
                })
                .then(Commands.argument("mode", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(PlayerModes.accepted(Autosketch.bridge()).stream().map(RequestMode::id), b))
                        .executes(ctx -> setMode(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "mode"))));
    }

    /** {@code /autosketch mode <m>}: 1 when the mode is now {@code m}, 0 when refused. */
    static int setMode(ServerPlayer player, String name) {
        RequestMode m = RequestMode.parse(name);
        RequestMode now = PlayerModes.get(player);
        PlayerModes.Result r = m == null ? new PlayerModes.Result(now, "unsupported_mode") : PlayerModes.set(player, m, Autosketch.bridge());
        if (!r.ok()) {
            InGamePrompts.output().actionBar(player, "no_link".equals(r.refusal()) ? InGamePrompts.refusal("no_link")
                    : Component.literal(InGamePrompts.modeRefusedText(name, now)).withStyle(ChatFormatting.RED));
            return 0;
        }
        confirm(player, r.mode());
        return 1;
    }

    /**
     * The mode's confirmation ({@code Mode: plan (read and propose only)}) on the action bar; nothing
     * for a console client (21, *Output routing*), whose console hears every change from the
     * {@code mode} client action ({@link PlayerModes#sendTo}).
     */
    static void confirm(ServerPlayer player, RequestMode mode) {
        if (!dev.autosketch.mod.ui.relay.ConsoleClients.console(player)) InGamePrompts.output().actionBar(player, Component.literal(mode.line()));
    }

    /**
     * A taken choice that switched its request's mode (18, piece 7, *Mode switch*; 21, *Changes to
     * the read-only hold*): the player who took it gets that mode as their setting too, confirmed on
     * the action bar as {@code /autosketch mode} is. The MCP names the mode and the player only after
     * its own checks passed (the pick was the request's player's, the mode is one the mod lists). An
     * answer without a mode, or a player no longer online, changes nothing. A switch to {@code select}
     * also fixes the select read grant at the player's position. Returns whether the
     * setting is now the choice's mode.
     */
    public static boolean choiceSwitch(dev.autosketch.mod.protocol.Messages.ChoicesAnswered a, net.minecraft.server.MinecraftServer server) {
        RequestMode m = RequestMode.parse(a.mode());
        if (m == null || a.player() == null) return false;
        ServerPlayer p = server.getPlayerList().getPlayer(a.player());
        if (p == null) return false;
        boolean changed = PlayerModes.get(p) != m;
        PlayerModes.Result r = PlayerModes.set(p, m, Autosketch.bridge());
        if (r.ok() && changed) confirm(p, r.mode());
        // A switch to select (any mode may escalate, 2026-11-28): the select tools read within the grant, fixed where the player stands as they pick.
        if (r.ok() && m == RequestMode.SELECT) InGamePrompts.grantSelect(p);
        return r.ok();
    }

    /** The request modes with a plain {@code <text>} subcommand; {@code select} (18) has its own. */
    static final List<String> TEXT_MODES = List.of("ask", "plan", "build");

    /**
     * Adds the request subcommands under {@code root} ({@code /autosketch}), including
     * {@code select [text]} (18, piece 1: the text is optional, none means the crosshair
     * block) and {@code done} (B6: ends the open read-only request).
     */
    static void requests(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(modeCommand());
        root.then(Commands.literal("done").executes(ctx -> InGamePrompts.done(ctx.getSource().getPlayerOrException(), Autosketch.bridge())));
        dev.autosketch.mod.command.RequestCommands.register(root); // 19: stop, queue, queue cancel <n>
        for (String mode : TEXT_MODES)
            root.then(Commands.literal(mode).then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(ctx -> InGamePrompts.request(ctx.getSource().getPlayerOrException(), mode, StringArgumentType.getString(ctx, "text"), Autosketch.bridge()))));
        root.then(Commands.literal("select")
                .executes(ctx -> InGamePrompts.select(ctx.getSource().getPlayerOrException(), "", Autosketch.bridge()))
                .then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(ctx -> InGamePrompts.select(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "text"), Autosketch.bridge()))));
    }
}
