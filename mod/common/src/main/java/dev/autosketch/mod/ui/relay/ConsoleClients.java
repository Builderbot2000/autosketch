package dev.autosketch.mod.ui.relay;

import dev.autosketch.mod.link.Link;
import dev.autosketch.mod.link.LinkStatus;
import dev.autosketch.mod.protocol.Frame;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.server.level.ServerPlayer;

/**
 * Which players' clients run the console (21, *Output routing*): those whose client registered
 * {@code autosketch:ui} and listed {@link #FEATURE_CONSOLE} in the client half's hello
 * ({@link UiPayload#HELLO}), kept per player until they leave. While the link is {@code connected},
 * every agent frame for such a player goes whole to their client half ({@link #relay}) and nothing
 * of it is printed in their chat or on their action bar; everyone else gets chat as before.
 *
 * <p>The hello is the UI channel's own: NeoForge's payload version must be equal on both sides, so
 * it can't carry a marker. The client half sends it (C2); until it does, every client gets chat.
 * Server thread only, except the map, which is concurrent.
 */
public final class ConsoleClients {
    private ConsoleClients() {}

    /** The client half's feature for the console. */
    public static final String FEATURE_CONSOLE = "console";

    private static final Map<UUID, Set<String>> FEATURES = new ConcurrentHashMap<>();
    private static volatile Predicate<ServerPlayer> channel = p -> false;
    private static volatile BiPredicate<ServerPlayer, Frame> relay = (p, f) -> false;

    /** The client half's hello: its features, separated by spaces. Replaces any earlier one. */
    public static void hello(ServerPlayer player, String features) {
        FEATURES.put(player.getUUID(), Arrays.stream(features.trim().split("\\s+")).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet()));
    }

    /** The player left: their client's features are forgotten. */
    public static void left(ServerPlayer player) {
        FEATURES.remove(player.getUUID());
    }

    /** The features the player's client half listed, empty without a hello. */
    public static Set<String> features(ServerPlayer player) {
        return FEATURES.getOrDefault(player.getUUID(), Set.of());
    }

    /**
     * Whether the player's agent output goes to their console: their client has the channel, listed
     * {@code console}, and the link is {@code connected} (16, *Mod side*).
     */
    public static boolean console(ServerPlayer player) {
        return features(player).contains(FEATURE_CONSOLE) && channel.test(player) && Link.status() == LinkStatus.CONNECTED;
    }

    /** Hands a frame whole to a console client (relay op 0); false, with nothing sent, for anyone else. */
    public static boolean relay(ServerPlayer player, Frame frame) {
        return console(player) && relay.test(player, frame);
    }

    /** Installs the channel check (the loader's; tests). Returns the previous one. */
    public static Predicate<ServerPlayer> setChannel(Predicate<ServerPlayer> c) {
        Predicate<ServerPlayer> prev = channel;
        channel = c;
        return prev;
    }

    /** Installs how a frame reaches a client half (the UI relay; tests). Returns the previous one. */
    public static BiPredicate<ServerPlayer, Frame> setRelay(BiPredicate<ServerPlayer, Frame> r) {
        BiPredicate<ServerPlayer, Frame> prev = relay;
        relay = r;
        return prev;
    }
}
