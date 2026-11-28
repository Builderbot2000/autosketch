package dev.autosketch.mod.prompt;

import dev.autosketch.mod.api.Bridge;
import dev.autosketch.mod.api.BridgeSession;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Each player's request mode (21, *Part A*, *Model*): a setting that lasts the server session. Kept
 * in memory only, by player UUID; a missing entry means {@code build}, and {@link #reset} (server
 * start) forgets every entry, so the mode is {@code build} again after a restart. Only the player
 * changes it ({@code /autosketch mode}, the console, a choice they pick): nothing the agent sends
 * reaches {@link #set} except a {@code choices.answered} naming the player's own pick.
 *
 * <p>Every change, and every join and link connection ({@link #sendTo}), hands the player's client
 * half the {@code mode <m>} client action (21, *Wire*), for the console's footer, its icon and the
 * HUD's request line.
 */
public final class PlayerModes {
    private PlayerModes() {}

    /** The client action's name: {@code mode <ask|plan|select|build>}. */
    public static final String ACTION = "mode";

    private static final Map<UUID, RequestMode> MODES = new ConcurrentHashMap<>();
    private static final List<BiConsumer<ServerPlayer, RequestMode>> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile BiPredicate<ServerPlayer, String> actions = (p, a) -> false;

    /** The result of {@link #set}: the mode in force afterwards, and the refusal when it didn't change ({@code unsupported_mode}, {@code no_link}). */
    public record Result(RequestMode mode, @Nullable String refusal) {
        public boolean ok() {
            return refusal == null;
        }
    }

    /** The player's mode; {@code build} when they never set one this session. */
    public static RequestMode get(ServerPlayer player) {
        return get(player.getUUID());
    }

    public static RequestMode get(UUID player) {
        return MODES.getOrDefault(player, RequestMode.BUILD);
    }

    /**
     * Sets the player's mode, if the connected MCP's hello lists it; otherwise refuses with
     * {@code unsupported_mode} ({@code no_link} without an MCP) and leaves the setting as it was. A
     * change (not a repeat) tells the listeners and sends the {@code mode} client action.
     */
    public static Result set(ServerPlayer player, RequestMode mode, Bridge bridge) {
        RequestMode now = get(player);
        BridgeSession session = bridge.connected() ? bridge.session() : null;
        if (session == null) return new Result(now, "no_link");
        if (!session.modes().contains(mode.id())) return new Result(now, "unsupported_mode");
        if (mode == RequestMode.BUILD) MODES.remove(player.getUUID());
        else MODES.put(player.getUUID(), mode);
        if (mode != now) {
            for (BiConsumer<ServerPlayer, RequestMode> l : LISTENERS) l.accept(player, mode);
            sendTo(player);
        }
        return new Result(mode, null);
    }

    /** The modes the connected MCP accepts, in protocol order (empty without one): what {@code /autosketch mode} suggests. */
    public static List<RequestMode> accepted(Bridge bridge) {
        BridgeSession session = bridge.connected() ? bridge.session() : null;
        if (session == null) return List.of();
        return java.util.Arrays.stream(RequestMode.values()).filter(m -> session.modes().contains(m.id())).toList();
    }

    /** Adds a listener told of every change, on the server thread (S1 confirms in the console). */
    public static void addListener(BiConsumer<ServerPlayer, RequestMode> listener) {
        LISTENERS.add(listener);
    }

    /** Installs how a client action reaches a player's client half (the loader's UI relay; tests). Returns the previous one. */
    public static BiPredicate<ServerPlayer, String> setActions(BiPredicate<ServerPlayer, String> a) {
        BiPredicate<ServerPlayer, String> prev = actions;
        actions = a;
        return prev;
    }

    /** The {@code mode} client action's text for a mode. */
    public static String action(RequestMode mode) {
        return ACTION + " " + mode.id();
    }

    /** Sends the player's mode to their client half (join, link connected, every change); false when their client lacks the channel. */
    public static boolean sendTo(ServerPlayer player) {
        return actions.test(player, action(get(player)));
    }

    /** {@link #sendTo} for every player online (the link connected). */
    public static void sendToAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) sendTo(p);
    }

    /** Server start: every player is back to {@code build}. */
    public static void reset() {
        MODES.clear();
    }
}
