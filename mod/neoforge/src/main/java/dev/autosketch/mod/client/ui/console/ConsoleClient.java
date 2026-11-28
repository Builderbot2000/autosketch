package dev.autosketch.mod.client.ui.console;

import com.mojang.logging.LogUtils;
import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.client.ui.AutosketchKeys;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.UiClient;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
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
 * <p>Sending is the next step's (C2): Enter and Shift+Tab go through {@link #setSender} and
 * {@link #setModeSender}, which until then only keep the prompt in the history and change the footer.
 * A second client entry point of the mod, as {@code OverlayClient} is. Client thread.
 */
@Mod(value = Autosketch.MOD_ID, dist = Dist.CLIENT)
public final class ConsoleClient {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ConsoleModel MODEL = new ConsoleModel();

    /** C1's stand-in for sending: the prompt shows in the transcript as not sent. */
    private static Consumer<String> sender = text -> {
        MODEL.add(new PlainEntry("> " + text));
        MODEL.add(PlainEntry.dim("not sent: this console can't send prompts yet"));
    };
    /** C1's stand-in for {@code console.mode}: the footer follows at once. */
    private static Consumer<String> modeSender = MODEL::setMode;

    public ConsoleClient(IEventBus modBus) {
        modBus.addListener(ConsoleHud::register);
        UiClient.onAction("mode", ConsoleClient::onModeAction);
        AutosketchKeys.on(AutosketchKeys.CONSOLE_FOCUS, ConsoleClient::focus);
        AutosketchKeys.on(AutosketchKeys.CONSOLE_TOGGLE, MODEL::toggle);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> MODEL.reset());
        LinkState.addListener(s -> {
            if (s == LinkState.State.CONNECTED) reportKeyConflicts();
        });
    }

    public static ConsoleModel model() {
        return MODEL;
    }

    /** The {@code mode} client action: the player's request mode as the server half holds it. */
    public static void onModeAction(String args) {
        if (!MODEL.setMode(args)) LOG.debug("Autosketch console: ignoring mode action \"{}\"", args);
    }

    /** {@code console_focus}: takes input, expanding the panel's view if it was collapsed. */
    public static void focus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        MODEL.focus();
        mc.setScreen(new ConsoleScreen());
    }

    /** Leaves focus (Esc, or Enter after sending): back to the expansion the console had. */
    public static void unfocus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ConsoleScreen) mc.setScreen(null);
        MODEL.unfocus();
    }

    /** Enter: an empty input leaves focus; otherwise the text is sent and kept in the history. */
    static void submit() {
        if (MODEL.input().text().isBlank()) {
            MODEL.input().clear();
            unfocus();
            return;
        }
        String text = MODEL.take();
        sender.accept(text);
        if (!ConsoleSettings.bool(ConsoleSettings.KEEP_FOCUS)) unfocus();
    }

    /** Shift+Tab: the next mode in 21's cycle. */
    static void cycleMode() {
        modeSender.accept(MODEL.nextMode());
    }

    /** C2: what Enter does with a prompt. */
    public static void setSender(Consumer<String> s) {
        sender = s;
    }

    /** C2: what Shift+Tab does with the next mode. */
    public static void setModeSender(Consumer<String> s) {
        modeSender = s;
    }

    // ── key conflicts (21, *Keys*) ──────────────────────────────────────────────────────────────

    /**
     * One line per binding that shares a console key: the same key and the same modifier, in a
     * conflicting context, so one press fires both. (NeoForge's key-binding screen also marks a
     * modifier-less binding of the same key in game, such as {@code console_focus} against
     * {@code console_toggle}; its key lookup fires only the Shift binding while Shift is held, so that
     * pair isn't a conflict here.) Empty when there are none or a console key is unbound. Shown in the
     * transcript on joining (until the console's {@code /status}, C3, lists it) and logged.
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
        for (String line : keyConflicts()) {
            LOG.warn("Autosketch console: {}", line);
            MODEL.update("key-conflict:" + line, new PlainEntry("Key conflict: " + line + ". Rebind it in Options → Controls → Key Binds.", PlainEntry.WARN, "key-conflict:" + line));
        }
    }
}
