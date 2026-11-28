package dev.autosketch.mod.client.ui.console;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import dev.autosketch.mod.client.ui.AutosketchKeys;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.UiClient;
import dev.autosketch.mod.command.AutosketchCommand;
import dev.autosketch.mod.ui.relay.ConsoleRequests;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.SharedSuggestionProvider;
import org.jetbrains.annotations.Nullable;

/**
 * The console's slash commands (21, *Slash commands*; briefs/console/C, C3). A line starting with
 * {@code /} is a command, not a prompt:
 *
 * <ul>
 *   <li>{@code /help} and {@code /cls} are the console's own: the keys and commands, and clearing the
 *       panel's view of the transcript (nothing on the MCP or in the world changes);
 *   <li>a child of {@code /autosketch} in the command tree the server sent this client runs as
 *       {@code /autosketch <line>} through {@code console.command} (S1), so permissions and results are
 *       the command's, and its feedback comes back into the transcript, not chat; {@code /status}
 *       adds this client's key conflicts ({@link ConsoleClient#keyConflicts});
 *   <li>anything else is a game command, refused here with "game commands go in chat" and never sent.
 * </ul>
 *
 * Completion ({@link #refresh}) asks the same suggestions chat's input does (Brigadier over the
 * client's copy of the server's tree, with {@code ask_server} nodes going to the server through
 * {@code ClientSuggestionProvider}), rooted at {@code /autosketch}, plus {@code help} and {@code cls}
 * for the first word; the panel lists them above the input and Tab accepts the selected one. Client
 * thread.
 */
public final class ConsoleCommands {
    private ConsoleCommands() {}

    /** The console's own commands. */
    public static final String HELP = "help", CLS = "cls";
    /** The line for a game command typed in the console (21: nothing is run). */
    public static final String GAME_COMMAND = "game commands go in chat";
    /** Completions listed at once above the input (a window around the selected one). */
    public static final int SHOWN = 8;

    /** One completion in the input's own coordinates: replace {@code [start, end)} with {@code text}. */
    public record Item(int start, int end, String text) {}

    private static List<Item> items = List.of();
    private static int selected;
    private static @Nullable String forText;
    private static int forCursor = -1, generation;

    // ── running ───────────────────────────────────────────────────────────────────────────────

    /** Whether a line is a command (starts with {@code /}). */
    public static boolean isCommand(String text) {
        return text.startsWith("/");
    }

    /** Runs a {@code /} line from the input: the console's own, an {@code /autosketch} subcommand, or a refused game command. */
    public static void run(String text) {
        // Commands are one line, as chat's: line breaks are spaces, the ends trimmed.
        String line = text.substring(1).replace('\n', ' ').strip();
        String first = line.split("\\s+", 2)[0];
        ConsoleModel m = ConsoleClient.model();
        if (first.equals(CLS)) {
            m.clearTranscript();
            return;
        }
        m.add(new PlainEntry("/" + line));
        if (first.isEmpty()) {
            m.add(PlainEntry.dim("Type a command after the /; /help lists them"));
            return;
        }
        if (first.equals(HELP)) {
            for (String l : help()) m.add(PlainEntry.dim(l));
            return;
        }
        if (!isSubcommand(first)) {
            m.add(PlainEntry.dim("/" + first + " isn't an /autosketch subcommand: " + GAME_COMMAND));
            return;
        }
        send(line, first.equals("status"));
    }

    /** {@code console.command {line}}: the command's lines into the transcript ({@code /status} with the key conflicts after them). */
    static void send(String line, boolean status) {
        JsonObject args = new JsonObject();
        args.addProperty("line", line);
        UiClient.request(ConsoleRequests.COMMAND, args, r -> {
            ConsoleModel m = ConsoleClient.model();
            if (!r.ok() || r.result() == null) {
                m.add(PlainEntry.dim("Not run: " + (r.message() == null ? r.error() : r.message())));
                return;
            }
            JsonElement ls = r.result().get("lines");
            if (ls instanceof JsonArray a) addLines(m, a, r.result().get("colours"));
            if (status) for (String c : ConsoleClient.keyConflicts()) m.add(new PlainEntry("Key conflict: " + c + ". Rebind it in Options → Controls → Key Binds.", PlainEntry.WARN, null));
        });
    }

    /** A command's {@code lines} into the transcript, each in its own style colour from {@code colours} (status green, ...), dim when it has none. */
    private static void addLines(ConsoleModel m, JsonArray lines, @Nullable JsonElement colours) {
        JsonArray cs = colours instanceof JsonArray c ? c : null;
        for (int i = 0; i < lines.size(); i++) {
            JsonElement l = lines.get(i);
            if (!l.isJsonPrimitive()) continue;
            String text = ConsoleTranscript.bare(l.getAsString());
            JsonElement c = cs != null && i < cs.size() ? cs.get(i) : null;
            m.add(c != null && c.isJsonPrimitive() ? new PlainEntry(text, 0xFF000000 | c.getAsInt(), null) : PlainEntry.dim(text));
        }
    }

    /** {@code /autosketch action <n>} for a clickable reply line (17, piece 3): no echo, only what the command says back. */
    public static void action(long actionId) {
        JsonObject args = new JsonObject();
        args.addProperty("line", "action " + actionId);
        UiClient.request(ConsoleRequests.COMMAND, args, r -> {
            if (r.ok() && r.result() != null && r.result().get("lines") instanceof JsonArray a) addLines(ConsoleClient.model(), a, r.result().get("colours"));
        });
    }

    /** The {@code /autosketch} node of the command tree the server sent, or null (no connection, or not permitted). */
    static @Nullable CommandNode<SharedSuggestionProvider> root() {
        ClientPacketListener c = Minecraft.getInstance().getConnection();
        return c == null ? null : c.getCommands().getRoot().getChild(AutosketchCommand.ROOT);
    }

    /**
     * Whether {@code first} is a child of {@code /autosketch} in the client's command tree. Without
     * that node (a tree the player may not use it in) the server half's own guard decides, so the line
     * is sent.
     */
    static boolean isSubcommand(String first) {
        CommandNode<SharedSuggestionProvider> root = root();
        return root == null || root.getChild(first) != null;
    }

    /** {@code /help}: the keys, then the commands. */
    public static List<String> help() {
        List<String> out = new ArrayList<>();
        out.add("Keys: " + key(AutosketchKeys.CONSOLE_FOCUS) + " type here · " + key(AutosketchKeys.CONSOLE_TOGGLE) + " expand or collapse · Enter send"
                + " · Shift+Enter new line · Shift+Tab mode · ↑/↓ earlier prompts · Tab complete · Ctrl+C copy or stop · Ctrl+O activity"
                + " · PgUp/PgDn scroll · Esc back to the game");
        List<String> subs = new ArrayList<>();
        CommandNode<SharedSuggestionProvider> root = root();
        if (root != null) for (CommandNode<SharedSuggestionProvider> c : root.getChildren()) subs.add("/" + c.getName());
        subs.sort(Comparator.naturalOrder());
        out.add("Commands: /help, /cls (clears this view)" + (subs.isEmpty() ? "" : ", and every /autosketch subcommand without its prefix: " + String.join(" ", subs)));
        out.add("A line without / is a prompt to the agent in the current mode; " + GAME_COMMAND);
        return out;
    }

    private static String key(KeyMapping k) {
        return k.isUnbound() ? "(unbound)" : k.getTranslatedKeyMessage().getString();
    }

    // ── completion ────────────────────────────────────────────────────────────────────────────

    /** Every completion for the input now, sorted. */
    public static List<Item> items() {
        return items;
    }

    /** The first of the {@link #SHOWN} completions listed: the window keeps the selected one in view. */
    public static int first() {
        return Math.max(0, Math.min(selected - SHOWN + 1, items.size() - SHOWN));
    }

    /** The completion Tab takes, an index into {@link #items}. */
    public static int selected() {
        return selected;
    }

    /** Whether a list shows (↑/↓ move in it, Tab accepts). */
    public static boolean showing() {
        return !items.isEmpty();
    }

    /** ↑/↓ while the list shows. */
    public static void move(int by) {
        if (!items.isEmpty()) selected = Math.floorMod(selected + by, items.size());
    }

    /** Tab: replaces the word being completed with the selected completion; false when none shows. */
    public static boolean accept(ConsoleInput in) {
        if (items.isEmpty()) return false;
        Item it = items.get(Math.min(selected, items.size() - 1));
        boolean atEnd = in.cursor() == in.text().length();
        // A trailing space after a whole word at the end, so the next argument's completions follow (as Claude Code's commands do).
        in.replace(it.start(), it.end(), it.text() + (atEnd ? " " : ""));
        refresh(in);
        return true;
    }

    /** Forgets the list (sent, cleared, leaving focus). */
    public static void clear() {
        items = List.of();
        selected = 0;
        forText = null;
        forCursor = -1;
        generation++;
    }

    /**
     * Asks for completions when the input changed: only for a one-line {@code /} input, up to the
     * cursor. {@code /<rest>} is asked as {@code autosketch <rest>}, and the answers' ranges shifted
     * back into the input. The answer may come later (a server-side suggestion); an older answer than
     * the latest question is dropped.
     */
    public static void refresh(ConsoleInput in) {
        String text = in.text();
        int cur = in.cursor();
        if (text.equals(forText) && cur == forCursor) return;
        forText = text;
        forCursor = cur;
        int gen = ++generation;
        items = List.of();
        selected = 0;
        if (!isCommand(text) || text.indexOf('\n') >= 0 || cur < 1) return;
        String before = text.substring(0, cur);
        List<Item> own = new ArrayList<>();
        if (before.indexOf(' ') < 0) {
            String word = before.substring(1).toLowerCase(Locale.ROOT);
            for (String c : List.of(HELP, CLS)) if (c.startsWith(word)) own.add(new Item(1, cur, c));
        }
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        if (conn == null || root() == null) {
            items = List.copyOf(own);
            return;
        }
        String cmd = AutosketchCommand.ROOT + " " + before.substring(1);
        int shift = cmd.length() - before.length();
        CommandDispatcher<SharedSuggestionProvider> d = conn.getCommands();
        ParseResults<SharedSuggestionProvider> parse = d.parse(new StringReader(cmd), conn.getSuggestionsProvider());
        d.getCompletionSuggestions(parse, cmd.length()).thenAcceptAsync(sugs -> {
            if (gen != generation) return;
            List<Item> out = new ArrayList<>(own);
            for (Suggestion s : sugs.getList()) {
                int start = s.getRange().getStart() - shift, end = s.getRange().getEnd() - shift;
                if (start < 1 || end > text.length()) continue; // the root word itself, never shown
                if (out.stream().noneMatch(i -> i.text().equals(s.getText()) && i.start() == start)) out.add(new Item(start, end, s.getText()));
            }
            out.sort(Comparator.comparing(Item::text));
            items = List.copyOf(out);
            selected = 0;
        }, mc);
    }

    /** Whether prompts are locked: no MCP, or one too old for the in-game UI (16, *Mod side*). */
    public static boolean locked() {
        return !LinkState.connected();
    }
}
