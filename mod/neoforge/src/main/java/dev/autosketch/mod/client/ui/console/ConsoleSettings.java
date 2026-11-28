package dev.autosketch.mod.client.ui.console;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The console's settings (21, *Size and place*, *Keys*; 16, *Settings*): {@code console.side},
 * {@code console.width}, {@code console.lines}, {@code console.opacity}, {@code console.peek} and
 * {@code console.keepFocus}. They are this client's layout, read every frame, so they live in the
 * client half, in {@code config/autosketch-console.properties} of the game folder, not in the MCP's
 * {@code config.toml} (21, *Implementation status*, C1). The settings screen shows them as its
 * {@code Console} group, as rows of the same shape as {@code settings.list}'s ({@link #rows}), and
 * saves them here ({@link #set}, {@link #unset}). Client thread.
 */
public final class ConsoleSettings {
    private ConsoleSettings() {}

    private static final Logger LOG = LogUtils.getLogger();

    public static final String FILE = "autosketch-console.properties";
    public static final String PREFIX = "console.";

    /** One setting: its key, default, summary and control (a toggle, a select or a bounded number). */
    public record Def(String key, String def, String summary, @Nullable List<String> options, int min, int max, boolean bool) {
        static Def select(String key, String def, String summary, List<String> options) {
            return new Def(key, def, summary, options, 0, 0, false);
        }

        static Def number(String key, int def, String summary, int min, int max) {
            return new Def(key, Integer.toString(def), summary, null, min, max, false);
        }

        static Def toggle(String key, boolean def, String summary) {
            return new Def(key, Boolean.toString(def), summary, null, 0, 0, true);
        }

        String accepts() {
            if (bool) return "true or false";
            if (options != null) return String.join(", ", options);
            return "an integer " + min + ".." + max;
        }

        /** The value in canonical text, or null when {@code raw} isn't one. */
        @Nullable String parse(String raw) {
            String s = raw.trim().toLowerCase(Locale.ROOT);
            if (bool) return switch (s) {
                case "true", "on", "yes", "1" -> "true";
                case "false", "off", "no", "0" -> "false";
                default -> null;
            };
            if (options != null) return options.contains(s) ? s : null;
            try {
                int n = Integer.parseInt(s);
                return n >= min && n <= max ? Integer.toString(n) : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    public static final Def SIDE = Def.select("console.side", "right", "The corner the console sits in, above the hotbar's height.", List.of("right", "left"));
    public static final Def WIDTH = Def.number("console.width", 40, "Widest the panel gets, in percent of the screen's width.", 20, 40);
    public static final Def LINES = Def.number("console.lines", 8, "Transcript lines shown while the console is expanded.", 2, 20);
    public static final Def OPACITY = Def.number("console.opacity", 40, "Background opacity of the expanded panel, in percent (focused is a little darker).", 0, 100);
    public static final Def PEEK = Def.toggle("console.peek", true, "Show a reply's first line beside the collapsed icon for 5 seconds.");
    public static final Def KEEP_FOCUS = Def.toggle("console.keepFocus", false, "Keep typing in the console after Enter sends.");
    public static final List<Def> ALL = List.of(SIDE, WIDTH, LINES, OPACITY, PEEK, KEEP_FOCUS);

    private static final Properties saved = new Properties();
    private static boolean loaded;
    private static @Nullable Path pathOverride;

    /** Tests: reads and writes another file (null: the game's config folder). */
    public static void usePath(@Nullable Path p) {
        pathOverride = p;
        loaded = false;
    }

    public static Path path() {
        return pathOverride != null ? pathOverride : FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        saved.clear();
        Path p = path();
        if (!Files.isRegularFile(p)) return;
        try (Reader r = Files.newBufferedReader(p)) {
            saved.load(r);
        } catch (IOException e) {
            LOG.warn("Autosketch console: couldn't read {}: {}", p, e.getMessage());
        }
    }

    private static void write() throws IOException {
        Path p = path();
        Files.createDirectories(p.getParent());
        try (Writer w = Files.newBufferedWriter(p)) {
            saved.store(w, "Autosketch console layout (21-console.md, Size and place). Edited from the Autosketch settings screen.");
        }
    }

    public static @Nullable Def def(String key) {
        for (Def d : ALL) if (d.key.equals(key)) return d;
        return null;
    }

    /** A saved value that parses, else null (an invalid saved value falls back to the default). */
    private static @Nullable String savedValue(Def d) {
        load();
        String raw = saved.getProperty(d.key);
        return raw == null ? null : d.parse(raw);
    }

    /** The value in force, as text. */
    public static String text(Def d) {
        String v = savedValue(d);
        return v == null ? d.def : v;
    }

    public static int number(Def d) {
        return Integer.parseInt(text(d));
    }

    public static boolean bool(Def d) {
        return Boolean.parseBoolean(text(d));
    }

    public static boolean left() {
        return "left".equals(text(SIDE));
    }

    /** Saves a value; returns null on success, else why it was refused (shown on the row). */
    public static @Nullable String set(String key, String raw) {
        Def d = def(key);
        if (d == null) return "unknown console setting " + key;
        String v = d.parse(raw);
        if (v == null) return key + " takes " + d.accepts() + " (got \"" + raw.trim() + "\")";
        load();
        saved.setProperty(key, v);
        try {
            write();
        } catch (IOException e) {
            return "couldn't write " + path() + ": " + e.getMessage();
        }
        return null;
    }

    /** Removes a saved value (back to the default); returns null on success, else why not. */
    public static @Nullable String unset(String key) {
        if (def(key) == null) return "unknown console setting " + key;
        load();
        saved.remove(key);
        try {
            write();
        } catch (IOException e) {
            return "couldn't write " + path() + ": " + e.getMessage();
        }
        return null;
    }

    /** The settings as {@code settings.list} rows (group {@code Console}), for the settings screen. */
    public static JsonArray rows() {
        JsonArray out = new JsonArray();
        for (Def d : ALL) {
            JsonObject r = new JsonObject();
            r.addProperty("key", d.key);
            r.addProperty("group", "Console");
            r.addProperty("summary", d.summary);
            r.addProperty("applies", "live");
            r.addProperty("accepts", d.accepts());
            JsonObject c = new JsonObject();
            if (d.bool) c.addProperty("type", "toggle");
            else if (d.options != null) {
                c.addProperty("type", "select");
                JsonArray o = new JsonArray();
                d.options.forEach(o::add);
                c.add("options", o);
            } else {
                c.addProperty("type", "number");
                c.addProperty("min", d.min);
                c.addProperty("max", d.max);
            }
            r.add("control", c);
            r.add("default", json(d, d.def));
            String v = text(d);
            r.add("value", json(d, v));
            r.addProperty("text", v);
            JsonObject src = new JsonObject();
            boolean fromFile = savedValue(d) != null;
            src.addProperty("kind", fromFile ? "config" : "default");
            src.addProperty("label", fromFile ? FILE : "default");
            r.add("source", src);
            r.addProperty("restartNeeded", false);
            out.add(r);
        }
        return out;
    }

    private static JsonPrimitive json(Def d, String v) {
        if (d.bool) return new JsonPrimitive(Boolean.parseBoolean(v));
        if (d.options != null) return new JsonPrimitive(v);
        return new JsonPrimitive(Integer.parseInt(v));
    }
}
