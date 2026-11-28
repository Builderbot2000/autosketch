package dev.autosketch.mod.client.ui.console;

import com.mojang.logging.LogUtils;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.client.ui.AutosketchKeys;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.UiClient;
import java.util.ArrayList;
import java.util.List;
import dev.autosketch.mod.ui.UiNetwork;
import dev.autosketch.mod.ui.relay.ConsoleClients;
import dev.autosketch.mod.ui.relay.UiPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * The console's client entry (21, Part B; briefs/console/C): holds the one {@link ConsoleModel},
 * attaches {@code console_focus} and {@code console_toggle} to {@link AutosketchKeys} (the console's
 * block), registers the HUD layer ({@link ConsoleHud}), reads the {@code mode} client action (op 3
 * {@code mode <ask|plan|select|build>}, sent by the server half on join, on link {@code connected} and
 * on every change) into the model, forgets everything on leaving the world, and reports a console key
 * that shares its key with another binding ({@link #keyConflicts}).
 *
 * <p>Enter, Shift+Tab, Ctrl+C and the transcript are {@link ConsoleTranscript}'s (C2). The client
 * half lists the {@code console} marker in its hello on the UI channel ({@link #sendHello}), so the
 * server half relays agent output here instead of printing it in chat.
 * A second client entry point of the mod, as {@code OverlayClient} is. Client thread.
 */
@Mod(value = Autosketch.MOD_ID, dist = Dist.CLIENT)
public final class ConsoleClient {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ConsoleModel MODEL = new ConsoleModel();

    /** Whether this client half lists the {@code console} marker in its hello (21, *Output routing*); on unless a test turns it off. */
    private static boolean marker = true;

    public ConsoleClient(IEventBus modBus) {
        modBus.addListener(ConsoleHud::register);
        UiClient.onAction("mode", ConsoleClient::onModeAction);
        ConsoleTranscript.init();
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> sendHello());
        AutosketchKeys.on(AutosketchKeys.CONSOLE_FOCUS, ConsoleClient::focus);
        AutosketchKeys.on(AutosketchKeys.CONSOLE_TOGGLE, MODEL::toggle);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            MODEL.reset();
            ConsoleTranscript.reset();
        });
        LinkState.addListener(s -> {
            if (s == LinkState.State.CONNECTED) reportKeyConflicts();
        });
    }

    public static ConsoleModel model() {
        return MODEL;
    }

    /** The {@code mode} client action: the player's request mode as the server half holds it (a transcript line only on a real change). */
    public static void onModeAction(String args) {
        if (ConsoleModel.MODE_ORDER.contains(args.trim().toLowerCase(java.util.Locale.ROOT))) ConsoleTranscript.mode(args);
        else LOG.debug("Autosketch console: ignoring mode action \"{}\"", args);
    }

    // ── the console marker (21, *Output routing*) ───────────────────────────────────────────────

    /** Whether the client half lists {@code console} in its hello, so the server half relays agent output here and not to chat. */
    public static boolean marker() {
        return marker;
    }

    /**
     * Turns the marker on or off and tells the server half at once (a new hello replaces the last).
     * Off, this client gets agent output in chat as one without the console would (tests of the chat
     * paths).
     */
    public static void setMarker(boolean on) {
        marker = on;
        sendHello();
    }

    /** The client half's hello on the UI channel ({@code UiPayload.HELLO}), once the channel is up after joining. */
    static void sendHello() {
        var conn = Minecraft.getInstance().getConnection();
        if (conn == null || !conn.hasChannel(UiPayload.TYPE)) return;
        UiNetwork.sendToServer(UiPayload.hello(marker ? List.of(ConsoleClients.FEATURE_CONSOLE) : List.of()));
    }

    /** {@code console_focus}: takes input, expanding the panel's view if it was collapsed. */
    public static void focus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null) return;
        MODEL.focus();
        mc.setScreen(new ConsoleScreen());
    }

    /** Leaves focus (Esc, or Enter after sending): back to the expansion the console had (expanded after a sent prompt). */
    public static void unfocus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ConsoleScreen) mc.setScreen(null);
        MODEL.unfocus();
    }

    /**
     * Enter: with an open question, an empty input and a choice selected, answers with it; an empty
     * input does nothing; a line starting with {@code /} runs as a slash command ({@link ConsoleCommands})
     * and keeps focus;
     * otherwise the text is sent (a typed answer is a prompt like any other), kept in the history, and
     * the panel stays expanded after focus leaves, so the reply is in view.
     * In the locked states (no MCP, or one too old: 21, *Slash commands*) a prompt isn't sent: the
     * draft stays, focus stays, and a line says why, as the footer does.
     */
    static void submit() {
        if (MODEL.input().text().isBlank() && ConsoleTranscript.answerSelected()) {
            MODEL.input().clear();
            if (!ConsoleSettings.bool(ConsoleSettings.KEEP_FOCUS)) unfocus();
            return;
        }
        // Nothing typed: Enter does nothing (focus stays; Esc leaves).
        if (MODEL.input().text().isBlank()) return;
        if (ConsoleCommands.isCommand(MODEL.input().text())) {
            String line = MODEL.take();
            ConsoleCommands.clear();
            // Focus stays: a command's answer comes at once and is there to be read (21, *Decisions of the build*, C3).
            ConsoleCommands.run(line);
            return;
        }
        if (ConsoleCommands.locked()) {
            MODEL.add(PlainEntry.dim("Not sent: " + lockReason() + "; /status, /help and /cls still work"));
            return;
        }
        String text = MODEL.take();
        ConsoleTranscript.prompt(text);
        // A sent prompt leaves the panel expanded, so the player watches the reply come in (21, *Keys*).
        MODEL.setExpanded(true);
        if (!ConsoleSettings.bool(ConsoleSettings.KEEP_FOCUS)) unfocus();
    }

    /** Why prompts are locked, for the footer and the refusal (16, *Mod side*), or null while connected. */
    public static @org.jetbrains.annotations.Nullable String lockReason() {
        return switch (LinkState.get()) {
            case CONNECTED -> null;
            case TOO_OLD -> "the Autosketch MCP is too old for the console; update the Autosketch MCP server";
            case OFFLINE -> "the Autosketch MCP isn't connected";
        };
    }

    /** Shift+Tab: the next mode in 21's cycle, as {@code console.mode}; the footer follows the answer. */
    static void cycleMode() {
        ConsoleTranscript.cycleMode();
    }

    // ── key conflicts (21, *Keys*) ──────────────────────────────────────────────────────────────

    /**
     * One line per binding that shares a console key: the same key and the same modifier, in a
     * conflicting context, so one press fires both. (NeoForge's key-binding screen also marks a
     * modifier-less binding of the same key in game, such as {@code console_focus} against
     * {@code console_toggle}; its key lookup fires only the Shift binding while Shift is held, so that
     * pair isn't a conflict here.) Empty when there are none or a console key is unbound. Logged when
     * the link connects and listed by the console's {@code /status} ({@link ConsoleCommands}).
     */
    public static List<String> keyConflicts() {
        Minecraft mc = Minecraft.getInstance();
        List<String> out = new ArrayList<>();
        for (KeyMapping k : List.of(AutosketchKeys.CONSOLE_FOCUS, AutosketchKeys.CONSOLE_TOGGLE)) {
            if (k.isUnbound()) continue;
            for (KeyMapping o : mc.options.keyMappings) {
                if (o == k || o.isUnbound() || !o.getKey().equals(k.getKey()) || o.getKeyModifier() != k.getKeyModifier()) continue;
                if (!o.getKeyConflictContext().conflicts(k.getKeyConflictContext()) && !k.getKeyConflictContext().conflicts(o.getKeyConflictContext())) continue;
                out.add(name(k) + " (" + keyText(k) + ") shares its key with " + name(o));
            }
        }
        return out;
    }

    private static String name(KeyMapping k) {
        return net.minecraft.network.chat.Component.translatable(k.getName()).getString();
    }

    private static String keyText(KeyMapping k) {
        String key = k.getKey().getDisplayName().getString();
        return k.getKeyModifier() == KeyModifier.NONE ? key : k.getKeyModifier().getCombinedName(k.getKey(), () -> k.getKey().getDisplayName()).getString();
    }

    private static void reportKeyConflicts() {
        for (String line : keyConflicts()) LOG.warn("Autosketch console: {}", line);
    }
}
