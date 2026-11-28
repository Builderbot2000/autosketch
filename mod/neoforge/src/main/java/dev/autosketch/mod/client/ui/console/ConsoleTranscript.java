package dev.autosketch.mod.client.ui.console;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.UiClient;
import dev.autosketch.mod.prompt.ChatRules;
import dev.autosketch.mod.prompt.ChoiceLines;
import dev.autosketch.mod.prompt.RequestMode;
import dev.autosketch.mod.protocol.Frame;
import dev.autosketch.mod.protocol.Messages;
import dev.autosketch.mod.protocol.RequestMessages.Status;
import dev.autosketch.mod.protocol.RequestMessages.StatusAction;
import dev.autosketch.mod.protocol.UiMessages.UiResult;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * The console's transcript and what it sends (21, Part B, *Transcript*, *Keys*; briefs/console/C,
 * C2). For a console client ({@link #active}: the client half sent the {@code console} marker and
 * the link is {@code connected}, which is when the server half relays every agent frame here and
 * prints nothing in chat, 21 *Output routing*), each relayed frame becomes an entry:
 *
 * <ul>
 *   <li>a {@code chat} status line: the request's row, replaced in place (19, *Status line*), which
 *       also drives the icon's spinner and queue badge and the footer;
 *   <li>a {@code chat} activity line: folded into its request's row ({@link ConsoleEntries.Request});
 *   <li>a {@code chat} reply: one {@link ConsoleEntries.Reply}, with the peek while collapsed;
 *   <li>a {@code chat} tagged with a question: its choices, one {@link ConsoleEntries.Question},
 *       folded on {@code choices.answered};
 *   <li>{@code notice}, and a {@code prompt.result} relayed for a prompt sent by command: a dim line.
 * </ul>
 *
 * Sending: Enter's prompt goes as {@code console.prompt} in the player's mode and its answer becomes
 * the prompt's {@code delivered}, {@code queued #n} or refusal; Shift+Tab's mode as
 * {@code console.mode}; Ctrl+C sends the running request's {@code request.stop}; a picked choice its
 * {@code choices.pick}. Refusals arrive as {@code ui.result} error {@code refused} whose message is the
 * reason's wire name, worded with {@link ChatRules#resultText}. Client thread.
 */
public final class ConsoleTranscript {
    private ConsoleTranscript() {}

    /** Activity lines kept per request row. */
    static final int ACTIVITY_KEPT = 200;
    /** Requests and questions kept for in-place updates; older rows stay as they are. */
    static final int KEPT = 64;

    /** What a request row holds: its latest status and its activity. */
    private static final class Row {
        @Nullable Status status;
        /** The server half's {@code /autosketch action} number for each of the status's buttons. */
        List<Long> actionIds = List.of();
        final List<String> activity = new ArrayList<>();
    }

    private static final Map<Long, Row> ROWS = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Row> e) {
            return size() > KEPT;
        }
    };
    private static final Map<String, ConsoleEntries.Question> QUESTIONS = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ConsoleEntries.Question> e) {
            return size() > KEPT;
        }
    };
    /** The prompt rows showing {@code queued #n}, oldest first. */
    private static final ArrayDeque<String> QUEUED_PROMPTS = new ArrayDeque<>();
    /** Modes the MCP refused as {@code unsupported_mode}: Shift+Tab skips them. */
    private static final Set<String> REFUSED_MODES = new HashSet<>();
    private static long prompts;

    static ConsoleModel model() {
        return ConsoleClient.model();
    }

    static void init() {
        UiClient.register("chat", ConsoleTranscript::onChat);
        UiClient.register("notice", ConsoleTranscript::onNotice);
        UiClient.register("prompt.result", ConsoleTranscript::onPromptResult);
        UiClient.register("choices.answered", ConsoleTranscript::onAnswered);
        LinkState.addListener(s -> {
            if (s != LinkState.State.CONNECTED) forgetRequests();
        });
    }

    /** Whether agent output comes here and not to chat: the marker is on and the link connected. */
    public static boolean active() {
        return ConsoleClient.marker() && LinkState.connected();
    }

    // ── frames in ─────────────────────────────────────────────────────────────────────────────

    static void onChat(Frame f, Record m) {
        if (!active()) return;
        if (m instanceof Status s) status(s, dev.autosketch.mod.client.ui.chat.StatusLineClient.actionIds(f));
        else if (m instanceof Messages.Chat c) chat(c, actionId(f));
    }

    static long actionId(Frame f) {
        JsonElement id = f.header().get(ChoiceLines.ACTION_ID);
        return id != null && id.isJsonPrimitive() && id.getAsJsonPrimitive().isNumber() ? id.getAsLong() : 0;
    }

    /** A request's status: its row in place, then the spinner, queue badge and queued prompts. */
    public static void status(Status s) {
        status(s, List.of());
    }

    /**
     * A request's status with its buttons' action numbers (19, *Status line*: {@code actionIds}), which make them clickable.
     * A request that had ended and works again (an answered question resumes it, `prompt.ts` {@code resume}) moves its row
     * to the end, under the question and the answer, so the player sees it working where they are reading.
     */
    public static void status(Status s, List<Long> actionIds) {
        Row r = ROWS.computeIfAbsent(s.request(), k -> new Row());
        boolean resumed = r.status != null && !live(r.status) && live(s);
        r.status = s;
        r.actionIds = List.copyOf(actionIds);
        if (resumed) model().moveToEnd(ConsoleEntries.Request.key(s.request()), entry(s.request(), r));
        else show(s.request(), r);
        recount();
    }

    private static boolean live(Status s) {
        return s.state().equals("working") || s.state().equals("stopping");
    }

    /** Any chat but a status line: activity into its row, a reply, or a question's part. */
    public static void chat(Messages.Chat c, long actionId) {
        if (c.question() != null) questionPart(c);
        else if (c.reply()) reply(c, actionId);
        else activity(c);
    }

    static void activity(Messages.Chat c) {
        if (c.request() == null) {
            for (String l : c.lines()) model().add(new PlainEntry("· " + l, PlainEntry.DIM, null));
            return;
        }
        Row r = ROWS.computeIfAbsent(c.request(), k -> new Row());
        r.activity.addAll(c.lines());
        while (r.activity.size() > ACTIVITY_KEPT) r.activity.remove(0);
        show(c.request(), r);
    }

    static void reply(Messages.Chat c, long actionId) {
        Messages.ChatAction a = c.action();
        ConsoleEntries.Reply e = new ConsoleEntries.Reply(c.lines(), a == null ? -1 : a.line(), actionId);
        boolean collapsed = model().state() == ConsoleModel.State.COLLAPSED;
        model().add(e);
        if (collapsed) model().peek(e.firstLine(), Util.getMillis());
    }

    static void questionPart(Messages.Chat c) {
        String id = c.question();
        ConsoleEntries.Question q = QUESTIONS.get(id);
        if (q == null) q = new ConsoleEntries.Question(id, List.of(), null, -1, -1);
        Messages.ChatAction a = c.action();
        String text = String.join(" ", c.lines());
        List<ConsoleEntries.Choice> choices = new ArrayList<>(q.choices());
        String closing = q.closing();
        if (a != null && a.kind().equals("choices.pick")) {
            JsonElement i = a.args().get("index");
            int index = i != null && i.isJsonPrimitive() && i.getAsJsonPrimitive().isNumber() ? i.getAsInt() : choices.size();
            choices.add(new ConsoleEntries.Choice(index, text, a.kind(), a.args().deepCopy()));
        } else closing = closing == null ? text : closing + " " + text;
        put(q.with(choices, closing, q.selected(), q.answered()));
    }

    static void onAnswered(Frame f, Record m) {
        if (!(m instanceof Messages.ChoicesAnswered a)) return;
        ConsoleEntries.Question q = QUESTIONS.get(a.question());
        if (q == null) return;
        put(q.with(q.choices(), q.closing(), -1, a.index()));
    }

    static void onNotice(Frame f, Record m) {
        if (active() && m instanceof Messages.Notice n) model().add(PlainEntry.dim(bare(n.text())));
    }

    /** A prompt sent by command ({@code /autosketch plan …}) gets its {@code prompt.result} relayed whole: a dim line. */
    static void onPromptResult(Frame f, Record m) {
        if (!active() || !(m instanceof Messages.PromptResult r)) return;
        if (r.queued()) model().add(PlainEntry.dim(queuedNote(r.position())));
        else model().add(PlainEntry.dim(bare(ChatRules.resultText(r.delivered(), r.reason()))));
    }

    /** The {@code mode} client action, or {@code console.mode}'s answer: a line only when the mode really changed. */
    public static void mode(String m) {
        String before = model().knownMode();
        if (!model().setMode(m)) return;
        String now = model().mode();
        if (before != null && !before.equals(now)) {
            RequestMode rm = RequestMode.parse(now);
            model().add(PlainEntry.dim(rm == null ? "Mode: " + now : rm.line()));
        }
    }

    // ── sending ───────────────────────────────────────────────────────────────────────────────

    /** Enter: the prompt as {@code console.prompt}, its row showing the mode it goes in; the answer follows on it. */
    public static void prompt(String text) {
        String key = "prompt:" + (++prompts);
        ConsoleEntries.Prompt row = new ConsoleEntries.Prompt(key, text, model().mode(), null);
        model().add(row);
        JsonObject args = new JsonObject();
        args.addProperty("text", text);
        UiClient.request("console.prompt", args, r -> {
            if (r.ok() && r.result() != null && bool(r.result(), "queued")) {
                Integer pos = r.result().has("position") ? r.result().get("position").getAsInt() : null;
                String note = pos == null ? "queued" : "queued #" + pos;
                model().update(key, row.withNote(note));
                QUEUED_PROMPTS.add(key);
                model().add(PlainEntry.dim(note));
            } else if (r.ok()) model().add(PlainEntry.dim("delivered"));
            else model().add(PlainEntry.dim(refusal(r)));
        });
    }

    /** Shift+Tab: the next mode as {@code console.mode}; a mode the MCP refuses is skipped, and the next one tried. */
    public static void cycleMode() {
        sendMode(nextMode(model().mode()), model().mode());
    }

    private static @Nullable String nextMode(String from) {
        List<String> modes = model().modes();
        int i = modes.indexOf(from);
        for (int k = 1; k < modes.size(); k++) {
            String m = modes.get(Math.floorMod(i + k, modes.size()));
            if (!REFUSED_MODES.contains(m)) return m;
        }
        return null;
    }

    private static void sendMode(@Nullable String mode, String from) {
        if (mode == null || mode.equals(from)) {
            model().add(PlainEntry.dim("No other mode: the Autosketch MCP server accepts only " + from));
            return;
        }
        JsonObject args = new JsonObject();
        args.addProperty("mode", mode);
        UiClient.request("console.mode", args, r -> {
            if (r.ok() && r.result() != null && r.result().has("mode")) mode(r.result().get("mode").getAsString());
            else if ("unsupported_mode".equals(r.message())) {
                REFUSED_MODES.add(mode);
                String next = nextMode(mode);
                sendMode(next, from);
            } else model().add(PlainEntry.dim(refusal(r)));
        });
    }

    /** Ctrl+C with nothing selected: stops the running request with its own {@code [Stop]} (19, *Stop*), else a line. */
    public static void stop() {
        Status running = running();
        if (running == null) {
            model().add(PlainEntry.dim("Nothing running to stop"));
            return;
        }
        StatusAction stop = running.actions().stream().filter(a -> a.kind().equals("request.stop")).findFirst().orElse(null);
        if (stop == null) {
            model().add(PlainEntry.dim("Already stopping: the agent ends its turn at its next call"));
            return;
        }
        UiClient.request(stop.kind(), stop.args().deepCopy(), r -> {
            if (!r.ok()) model().add(PlainEntry.dim("Not stopped: " + (r.message() == null ? r.error() : r.message())));
        });
    }

    /** The open question the keys answer: the newest one not yet answered, or null. */
    public static ConsoleEntries.@Nullable Question openQuestion() {
        ConsoleEntries.Question last = null;
        for (ConsoleEntries.Question q : QUESTIONS.values()) if (q.open() && !q.choices().isEmpty()) last = q;
        return last;
    }

    /** ↑/↓ on the open question: moves the selection by {@code by} choices (from none: the first or last). */
    public static void moveChoice(int by) {
        ConsoleEntries.Question q = openQuestion();
        if (q == null) return;
        List<ConsoleEntries.Choice> cs = q.choices();
        int at = -1;
        for (int i = 0; i < cs.size(); i++) if (cs.get(i).index() == q.selected()) at = i;
        int to = at < 0 ? (by > 0 ? 0 : cs.size() - 1) : Math.floorMod(at + by, cs.size());
        put(q.with(cs, q.closing(), cs.get(to).index(), q.answered()));
    }

    /** A digit on the open question: selects choice {@code n} (1-based); false when there is none. */
    public static boolean selectChoice(int n) {
        ConsoleEntries.Question q = openQuestion();
        if (q == null || n < 1 || n > q.choices().size()) return false;
        put(q.with(q.choices(), q.closing(), q.choices().get(n - 1).index(), q.answered()));
        return true;
    }

    /** Enter on the open question with a choice selected: sends its pick; false when nothing is selected. */
    public static boolean answerSelected() {
        ConsoleEntries.Question q = openQuestion();
        ConsoleEntries.Choice c = q == null ? null : q.choice(q.selected());
        if (c == null) return false;
        send(c);
        return true;
    }

    /** A click on a choice of an open question: marks it and sends its pick. */
    public static void pick(ConsoleEntries.Question q, ConsoleEntries.Choice c) {
        ConsoleEntries.Question now = QUESTIONS.get(q.id());
        if (now == null || !now.open()) return;
        put(now.with(now.choices(), now.closing(), c.index(), now.answered()));
        send(c);
    }

    private static void send(ConsoleEntries.Choice c) {
        UiClient.request(c.kind(), c.args().deepCopy(), r -> {
            if (r.ok()) model().add(PlainEntry.dim("Answer sent to the agent"));
            else model().add(PlainEntry.dim(r.message() == null ? "Not sent: " + r.error() : bare(r.message())));
        });
    }

    /** Ctrl+O: activity in full under each row, or folded to the latest line. */
    public static void toggleDetail() {
        model().toggleDetail();
        for (Map.Entry<Long, Row> e : ROWS.entrySet()) show(e.getKey(), e.getValue());
    }

    // ── helpers ───────────────────────────────────────────────────────────────────────────────

    private static void show(long request, Row r) {
        model().update(ConsoleEntries.Request.key(request), entry(request, r));
    }

    private static ConsoleEntries.Request entry(long request, Row r) {
        return new ConsoleEntries.Request(request, r.status, r.actionIds, r.activity, model().detail());
    }

    private static void put(ConsoleEntries.Question q) {
        QUESTIONS.put(q.id(), q);
        model().update(q.key(), q);
        model().setQuestion(openQuestion() != null);
    }

    /** The player's latest {@code working} or {@code stopping} request, or null. */
    static @Nullable Status running() {
        UUID me = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
        Status best = null;
        for (Row r : ROWS.values()) {
            Status s = r.status;
            if (s == null || (me != null && !me.equals(s.player()))) continue;
            if (s.state().equals("working") || s.state().equals("stopping")) best = s;
        }
        return best;
    }

    /** The spinner, the queue badge, and the queued prompts whose turn came (first in, first out). */
    private static void recount() {
        UUID me = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
        int queued = 0;
        for (Row r : ROWS.values())
            if (r.status != null && r.status.state().equals("queued") && (me == null || me.equals(r.status.player()))) queued++;
        model().setWorking(running() != null);
        model().setQueued(queued);
        while (QUEUED_PROMPTS.size() > queued) {
            String key = QUEUED_PROMPTS.poll();
            for (ConsoleEntry e : model().transcript())
                if (e instanceof ConsoleEntries.Prompt p && key.equals(p.key())) model().update(key, p.withNote(null));
        }
    }

    /** A refused answer in words: {@code refused} carries the reason's wire name ({@link ChatRules#resultText}). */
    static String refusal(UiResult r) {
        if ("refused".equals(r.error())) {
            if ("unsupported_mode".equals(r.message())) return "Not delivered: the Autosketch MCP server doesn't accept " + model().mode() + " requests";
            return bare(ChatRules.resultText(false, r.message()));
        }
        return "Not delivered: " + (r.message() == null ? r.error() : r.message());
    }

    static String queuedNote(@Nullable Integer position) {
        return position == null ? "queued" : "queued #" + position;
    }

    /** A line without the {@code Autosketch: } prefix chat needs and the console doesn't, capitalised. */
    static String bare(String s) {
        String t = s.startsWith("Autosketch: ") ? s.substring("Autosketch: ".length()) : s;
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    /** Forgets the requests and questions (the MCP numbers them per connection); their rows stay as they are. */
    static void forgetRequests() {
        ROWS.clear();
        QUESTIONS.clear();
        QUEUED_PROMPTS.clear();
        REFUSED_MODES.clear();
        model().setWorking(false);
        model().setQueued(0);
        model().setQuestion(false);
    }

    /** Leaving the world (the model resets itself), or a test starting fresh: every request, question and prompt number. */
    public static void reset() {
        forgetRequests();
        prompts = 0;
    }
}
