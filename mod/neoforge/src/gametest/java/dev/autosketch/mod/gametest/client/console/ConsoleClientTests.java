package dev.autosketch.mod.gametest.client.console;

import static dev.autosketch.mod.gametest.client.ClientTestSuite.check;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.autosketch.mod.client.ui.AutosketchKeys;
import dev.autosketch.mod.client.ui.LinkState;
import dev.autosketch.mod.client.ui.UiToggles;
import dev.autosketch.mod.client.ui.console.ConsoleClient;
import dev.autosketch.mod.client.ui.console.ConsoleHud;
import dev.autosketch.mod.client.ui.console.ConsoleHud.Rect;
import dev.autosketch.mod.client.ui.console.ConsoleHud.Shown;
import dev.autosketch.mod.client.ui.console.ConsoleInput;
import dev.autosketch.mod.client.ui.console.ConsoleModel;
import dev.autosketch.mod.client.ui.console.ConsoleScreen;
import dev.autosketch.mod.client.ui.console.ConsoleSettings;
import dev.autosketch.mod.client.ui.console.PlainEntry;
import dev.autosketch.mod.client.ui.hud.HudOverlay;
import dev.autosketch.mod.gametest.client.ClientTest;
import dev.autosketch.mod.gametest.client.ClientTestSuite;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * The console's shell (21, Part B; briefs/console/C, C1): focus and toggle independently through the
 * real key mappings, Esc keeping the draft and the expansion, history on the input's first and last
 * rows, input growth to 6 rows, the icon's and footer's states from a fed model (the {@code mode}
 * client action as M1's server half sends it), the HUD's request line reading the mode, hidden under
 * F1 and behind another screen, and the panel's bounds clear of the crosshair at GUI scale 2 and 4
 * (state, then a screenshot pair whose changed pixels must lie inside the drawn bounds).
 */
public final class ConsoleClientTests {
    private ConsoleClientTests() {}

    static ConsoleModel model() {
        return ConsoleClient.model();
    }

    static ConsoleScreen screen() {
        check(Minecraft.getInstance().screen instanceof ConsoleScreen, "screen is " + Minecraft.getInstance().screen);
        return (ConsoleScreen) Minecraft.getInstance().screen;
    }

    static void key(int key, int mods) {
        screen().keyPressed(key, 0, mods);
    }

    static void type(String text) {
        for (char c : text.toCharArray()) screen().charTyped(c, 0);
    }

    /** Every test starts connected, collapsed, unfocused, with an empty model and the toggle on a free key. */
    static void start(ClientTestSuite s) {
        s.waitUntil("connected", () -> {
            check(LinkState.connected(), "link state " + LinkState.get());
            return true;
        }, 400);
        s.step("a fresh console; the toggle on keypad 5", () -> {
            s.mc().setScreen(null);
            model().reset();
            dev.autosketch.mod.client.ui.console.ConsoleTranscript.reset();
            AutosketchKeys.CONSOLE_TOGGLE.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_KP_5));
            net.minecraft.client.KeyMapping.resetMapping();
        });
    }

    static void end(ClientTestSuite s) {
        s.cleanup("close, forget the console, the toggle back on Shift+'", () -> {
            s.mc().setScreen(null);
            s.hideGui(false);
            model().reset();
            AutosketchKeys.CONSOLE_TOGGLE.setKeyModifierAndCode(KeyModifier.SHIFT, InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_APOSTROPHE));
            net.minecraft.client.KeyMapping.resetMapping();
        });
    }

    static ClientTestSuite.Condition state(ConsoleModel.State want, Shown shown) {
        return () -> {
            check(model().state() == want, "state " + model().state() + ", want " + want);
            check(ConsoleHud.shown() == shown, "shown " + ConsoleHud.shown() + ", want " + shown);
            return true;
        };
    }

    @ClientTest("console")
    public static void focusAndToggleAreIndependent(ClientTestSuite s) {
        start(s);
        s.step("collapsed: the icon", () -> {
            check(model().state() == ConsoleModel.State.COLLAPSED, "state " + model().state());
            check(ConsoleHud.shown() == Shown.ICON, "shown " + ConsoleHud.shown());
            check(AutosketchKeys.CONSOLE_FOCUS.getKey().getValue() == GLFW.GLFW_KEY_APOSTROPHE && AutosketchKeys.CONSOLE_FOCUS.getKeyModifier() == KeyModifier.NONE, "console_focus defaults to '");
            check(AutosketchKeys.CONSOLE_TOGGLE.getDefaultKey().getValue() == GLFW.GLFW_KEY_APOSTROPHE && AutosketchKeys.CONSOLE_TOGGLE.getDefaultKeyModifier() == KeyModifier.SHIFT, "console_toggle defaults to Shift+'");
        });
        s.step("press console_focus (')", () -> s.click(AutosketchKeys.CONSOLE_FOCUS));
        s.waitUntil("focused, the panel over the world, expansion unchanged", () -> {
            state(ConsoleModel.State.FOCUSED, Shown.FOCUSED).test();
            check(!model().expanded(), "focusing doesn't change the expansion");
            check(!s.mc().isPaused(), "the game isn't paused");
            return true;
        }, 100);
        s.step("Esc", () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        s.waitUntil("back to collapsed", state(ConsoleModel.State.COLLAPSED, Shown.ICON), 100);
        s.step("press console_toggle", () -> s.click(AutosketchKeys.CONSOLE_TOGGLE));
        s.waitUntil("expanded, not focused", () -> {
            state(ConsoleModel.State.EXPANDED, Shown.PANEL).test();
            check(s.mc().screen == null, "no screen: the game keeps the input");
            return true;
        }, 100);
        s.step("press console_focus", () -> s.click(AutosketchKeys.CONSOLE_FOCUS));
        s.waitUntil("focused", state(ConsoleModel.State.FOCUSED, Shown.FOCUSED), 100);
        s.step("Esc", () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        s.waitUntil("back to expanded", state(ConsoleModel.State.EXPANDED, Shown.PANEL), 100);
        s.step("press console_toggle", () -> s.click(AutosketchKeys.CONSOLE_TOGGLE));
        s.waitUntil("collapsed", state(ConsoleModel.State.COLLAPSED, Shown.ICON), 100);
        end(s);
    }

    @ClientTest("console")
    public static void escKeepsTheDraftTheScrollAndTheExpansion(ClientTestSuite s) {
        start(s);
        s.step("expand, 40 entries, focus", () -> {
            model().setExpanded(true);
            for (int i = 1; i <= 40; i++) model().add(new PlainEntry("entry " + i));
            ConsoleClient.focus();
        });
        s.waitFrames("a focused frame", 2);
        s.step("type, with an apostrophe; scroll up 3", () -> {
            type("it's a draft");
            check(model().input().text().equals("it's a draft"), "text " + model().input().text());
            screen().mouseScrolled(0, 0, 0, 1);
            screen().mouseScrolled(0, 0, 0, 1);
            screen().mouseScrolled(0, 0, 0, 1);
            check(model().scroll() == 3, "scroll " + model().scroll());
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        s.waitUntil("expanded, the draft and scroll kept", () -> {
            state(ConsoleModel.State.EXPANDED, Shown.PANEL).test();
            check(model().input().text().equals("it's a draft"), "draft " + model().input().text());
            check(model().scroll() == 3, "scroll " + model().scroll());
            return true;
        }, 100);
        s.step("collapse and focus again", () -> {
            model().toggle();
            ConsoleClient.focus();
        });
        s.waitUntil("focused with the draft", () -> {
            state(ConsoleModel.State.FOCUSED, Shown.FOCUSED).test();
            check(model().input().text().equals("it's a draft") && !model().expanded(), "draft " + model().input().text() + ", expanded " + model().expanded());
            return true;
        }, 100);
        s.step("PgUp scrolls a page; PgDn back", () -> {
            int before = model().scroll();
            key(GLFW.GLFW_KEY_PAGE_UP, 0);
            check(model().scroll() > before, "PgUp: scroll " + model().scroll());
            key(GLFW.GLFW_KEY_PAGE_DOWN, 0);
            check(model().scroll() == before, "PgDn: scroll " + model().scroll());
        });
        s.step("Esc, then leaving the world forgets it (reset)", () -> {
            key(GLFW.GLFW_KEY_ESCAPE, 0);
            check(model().state() == ConsoleModel.State.COLLAPSED, "collapsed again");
            model().reset();
            check(model().input().isEmpty() && model().transcript().isEmpty() && model().history().isEmpty(), "reset keeps nothing");
        });
        end(s);
    }

    @ClientTest("console")
    public static void historyOnTheFirstAndLastRows(ClientTestSuite s) {
        start(s);
        s.step("send two prompts (kept in the history, Enter leaves focus)", () -> {
            ConsoleClient.focus();
            type("first");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(s.mc().screen == null && model().state() == ConsoleModel.State.EXPANDED, "Enter left focus, the panel expanded to watch the reply");
            ConsoleClient.focus();
            type("second");
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(model().history().equals(List.of("first", "second")), "history " + model().history());
            check(model().transcript().stream().anyMatch(e -> e.plain().startsWith("[build] second")), "the prompt in the transcript");
        });
        s.step("Enter on an empty input does nothing", () -> {
            ConsoleClient.focus();
            key(GLFW.GLFW_KEY_ENTER, 0);
            check(s.mc().screen instanceof ConsoleScreen && model().history().size() == 2, "empty Enter: no prompt, focus kept");
        });
        s.step("a two-line draft: ↑ moves the cursor first, then reaches the history", () -> {
            ConsoleClient.focus();
            type("a");
            key(GLFW.GLFW_KEY_ENTER, GLFW.GLFW_MOD_SHIFT);
            type("b");
            check(model().input().text().equals("a\nb"), "Shift+Enter: text " + model().input().text().replace("\n", "\\n"));
            key(GLFW.GLFW_KEY_UP, 0);
            check(model().input().text().equals("a\nb") && model().historyIndex() == -1, "↑ on the last row moves up a row");
            key(GLFW.GLFW_KEY_UP, 0);
            check(model().input().text().equals("second"), "↑ on the first row: the latest prompt, got " + model().input().text());
            key(GLFW.GLFW_KEY_UP, 0);
            check(model().input().text().equals("first"), "↑ again: the one before");
            key(GLFW.GLFW_KEY_UP, 0);
            check(model().input().text().equals("first"), "↑ past the oldest stays");
            key(GLFW.GLFW_KEY_DOWN, 0);
            check(model().input().text().equals("second"), "↓: later");
            key(GLFW.GLFW_KEY_DOWN, 0);
            check(model().input().text().equals("a\nb"), "↓ past the latest: the draft back, got " + model().input().text().replace("\n", "\\n"));
        });
        s.step("at most 50 prompts kept", () -> {
            for (int i = 0; i < 60; i++) model().remember("p" + i);
            check(model().history().size() == ConsoleModel.HISTORY && model().history().get(0).equals("p10"), "history " + model().history().size() + " from " + model().history().get(0));
        });
        end(s);
    }

    @ClientTest("console")
    public static void inputGrowsToSixRows(ClientTestSuite s) {
        start(s);
        int[] h = new int[2];
        s.step("focus with one short line", () -> {
            ConsoleClient.focus();
            type("x");
        });
        s.waitFrames("a frame", 2);
        s.step("measure; type a long text", () -> {
            Rect r = ConsoleHud.lastBounds();
            check(r != null && ConsoleHud.lastDrawn() == Shown.FOCUSED, "drawn " + ConsoleHud.lastDrawn());
            h[0] = r.y1() - r.y0();
            type(" " + "word ".repeat(400));
        });
        s.waitFrames("a frame", 2);
        s.step("the input shows 6 rows and no more", () -> {
            Rect r = ConsoleHud.lastBounds();
            int lh = s.mc().font.lineHeight + 1;
            h[1] = r.y1() - r.y0();
            int rows = model().input().lines(ConsoleInput.CHARS, 1).size();
            check(rows > ConsoleInput.MAX_ROWS, "the text wraps to more than 6 rows");
            check(h[1] - h[0] == (ConsoleInput.MAX_ROWS - 1) * lh, "height grew by " + (h[1] - h[0]) + ", want " + (ConsoleInput.MAX_ROWS - 1) * lh);
            check(model().input().text().length() > 255, "longer than chat's limit: " + model().input().text().length());
        });
        end(s);
    }

    @ClientTest("console")
    public static void iconFooterAndHudFollowTheModel(ClientTestSuite s) {
        start(s);
        s.step("the mode action sets the mode; the icon shows its letter", () -> {
            check(model().knownMode() == null && ConsoleHud.icon(model(), 0).letter() == 'B', "no action yet: B (build)");
            ConsoleClient.onModeAction("plan");
            ConsoleHud.Icon i = ConsoleHud.icon(model(), Util.getMillis());
            check(i.letter() == 'P' && !i.spinner() && i.queued() == 0 && !i.dot() && !i.question() && i.peek() == null, "icon " + i);
            check(ConsoleHud.footer(model()).equals("⏸ plan mode — look and propose only · shift+tab to cycle"), "footer " + ConsoleHud.footer(model()));
            ConsoleClient.onModeAction("nonsense");
            check(model().mode().equals("plan"), "an unknown mode is ignored");
        });
        s.step("working, 2 queued, a new entry, a question, a peek", () -> {
            model().setWorking(true);
            model().setQueued(2);
            model().add(new PlainEntry("Agent: the tower is 24 blocks tall"));
            model().setQuestion(true);
            model().peek("Agent: the tower is 24 blocks tall\nand more", Util.getMillis());
            ConsoleHud.Icon i = ConsoleHud.icon(model(), Util.getMillis());
            check(i.spinner() && i.queued() == 2 && i.dot() && i.question() && "Agent: the tower is 24 blocks tall".equals(i.peek()), "icon " + i);
            check(ConsoleHud.icon(model(), Util.getMillis() + ConsoleModel.PEEK_MS + 1).peek() == null, "the peek is gone after 5 s");
            check(ConsoleHud.footer(model()).equals("⏸ plan mode — look and propose only · shift+tab to cycle · 2 queued · ctrl+c to stop"), "footer " + ConsoleHud.footer(model()));
        });
        s.waitFrames("an icon frame", 2);
        s.step("the icon drew; expanding clears the dot and the peek", () -> {
            check(ConsoleHud.lastDrawn() == Shown.ICON, "drawn " + ConsoleHud.lastDrawn());
            model().toggle();
            ConsoleHud.Icon i = ConsoleHud.icon(model(), Util.getMillis());
            check(!i.dot() && i.peek() == null, "icon " + i);
        });
        s.step("the HUD's request line reads the mode", () -> {
            UiToggles.hud = true;
            HudOverlay.setCollapsed(false);
            List<String> lines = HudOverlay.lines();
            check(lines.stream().anyMatch(l -> l.startsWith("plan mode · Request: ")), "HUD " + lines);
            HudOverlay.setCollapsed(true);
            check(HudOverlay.lines().get(0).endsWith(" · plan mode"), "collapsed HUD " + HudOverlay.lines());
            HudOverlay.setCollapsed(false);
        });
        s.step("the server's mode to plan; focus", () -> {
            model().setWorking(false);
            model().setQueued(0);
            check(s.onServer(server -> dev.autosketch.mod.prompt.PlayerModes.set(s.serverPlayer(server), dev.autosketch.mod.prompt.RequestMode.PLAN, dev.autosketch.mod.api.Autosketch.bridge()).ok()), "plan set");
            ConsoleClient.focus();
        });
        s.waitUntil("plan", () -> model().mode().equals("plan"), 100);
        s.step("Shift+Tab", () -> key(GLFW.GLFW_KEY_TAB, GLFW.GLFW_MOD_SHIFT));
        s.waitUntil("plan → select, the footer following the server's answer", () -> {
            check(model().mode().equals("select") && ConsoleHud.footer(model()).startsWith("⏸ select mode"), "mode " + model().mode());
            return true;
        }, 100);
        s.step("Shift+Tab", () -> key(GLFW.GLFW_KEY_TAB, GLFW.GLFW_MOD_SHIFT));
        s.waitUntil("select → build", () -> {
            check(model().mode().equals("build") && ConsoleHud.footer(model()).startsWith("⏵⏵ build mode"), "mode " + model().mode());
            return true;
        }, 100);
        s.step("Shift+Tab, then Tab alone", () -> {
            key(GLFW.GLFW_KEY_TAB, GLFW.GLFW_MOD_SHIFT);
            key(GLFW.GLFW_KEY_TAB, 0);
        });
        s.waitUntil("build → ask, and Tab alone doesn't cycle", () -> {
            check(model().mode().equals("ask"), "mode " + model().mode());
            check(s.onServer(server -> dev.autosketch.mod.prompt.PlayerModes.get(s.serverPlayer(server))) == dev.autosketch.mod.prompt.RequestMode.ASK, "the server's setting");
            return true;
        }, 100);
        end(s);
    }

    @ClientTest("console")
    public static void hiddenUnderF1BehindAScreenAndOffline(ClientTestSuite s) {
        start(s);
        long[] frames = new long[1];
        s.step("expand", () -> model().setExpanded(true));
        s.waitUntil("the panel draws", () -> {
            check(ConsoleHud.lastDrawn() == Shown.PANEL, "drawn " + ConsoleHud.lastDrawn());
            return true;
        }, 100);
        s.step("F1", () -> s.hideGui(true));
        s.waitUntil("nothing shown or drawn", () -> {
            check(ConsoleHud.shown() == Shown.NONE && ConsoleHud.lastDrawn() == Shown.NONE, "shown " + ConsoleHud.shown() + ", drawn " + ConsoleHud.lastDrawn());
            frames[0] = ConsoleHud.drawnFrames();
            return true;
        }, 100);
        s.waitFrames("frames under F1", 3);
        s.step("no frame drew; F1 off, chat open", () -> {
            check(ConsoleHud.drawnFrames() == frames[0], "drew under F1");
            s.hideGui(false);
            s.mc().setScreen(new ChatScreen(""));
        });
        s.waitUntil("hidden behind chat", () -> {
            check(ConsoleHud.shown() == Shown.NONE && ConsoleHud.lastDrawn() == Shown.NONE, "shown " + ConsoleHud.shown() + ", drawn " + ConsoleHud.lastDrawn());
            return true;
        }, 100);
        s.step("console_focus doesn't fire while a screen is open", () -> {
            check(!AutosketchKeys.CONSOLE_FOCUS.getKeyConflictContext().isActive(), "the in-game context is inactive behind a screen");
            s.mc().setScreen(null);
        });
        s.waitUntil("the panel again", () -> {
            check(ConsoleHud.lastDrawn() == Shown.PANEL, "drawn " + ConsoleHud.lastDrawn());
            return true;
        }, 100);
        s.step("offline: nothing", () -> {
            LinkState.set(LinkState.State.OFFLINE);
            check(ConsoleHud.shown() == Shown.NONE, "shown offline " + ConsoleHud.shown());
            LinkState.set(LinkState.State.CONNECTED);
        });
        end(s);
    }

    @ClientTest("console")
    public static void neverCoversTheCrosshair(ClientTestSuite s) {
        start(s);
        for (int scale : new int[] {2, 4}) {
            NativeImage[] shots = new NativeImage[2];
            s.step("GUI scale " + scale + ", look at the ground, clouds off, 60 entries", () -> {
                s.mc().options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
                s.mc().getWindow().setGuiScale(scale);
                s.player().setYRot(0f);
                s.player().setXRot(90f);
                model().reset();
                for (int i = 1; i <= 60; i++) model().add(new PlainEntry("line " + i + " of a transcript long enough to fill the focused panel"));
                model().setExpanded(false);
                s.mc().gui.getChat().clearMessages(false);
                s.mc().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                s.mc().getToasts().clear();
                // The held item's equip animation would differ between the two shots.
                s.mc().gameRenderer.setRenderHand(false);
            });
            s.waitFrames("collapsed frames", 3);
            s.step("screenshot collapsed", () -> shots[0] = s.screenshot("console-collapsed-" + scale));
            s.step("focus", () -> {
                ConsoleClient.focus();
                type("a draft");
            });
            s.waitFrames("focused frames", 3);
            s.step("screenshot focused; bounds and changed pixels clear of the crosshair", () -> {
                shots[1] = s.screenshot("console-focused-" + scale);
                var w = s.mc().getWindow();
                int gw = w.getGuiScaledWidth(), gh = w.getGuiScaledHeight();
                check(w.getGuiScale() == scale, "gui scale " + w.getGuiScale());
                Rect r = ConsoleHud.lastBounds();
                check(r != null && ConsoleHud.lastDrawn() == Shown.FOCUSED, "drawn " + ConsoleHud.lastDrawn());
                Rect crosshair = new Rect(gw / 2 - 8, gh / 2 - 8, gw / 2 + 8, gh / 2 + 8);
                check(!r.intersects(crosshair), "panel " + r + " meets the crosshair " + crosshair + " on " + gw + "x" + gh);
                check(r.y1() - r.y0() <= gh / 2 && r.x1() - r.x0() <= gw * 40 / 100 + 1, "panel " + r + " larger than 40% × 50%");
                check(r.y1() <= gh - 22, "panel " + r + " reaches the hotbar's height on " + gh);
                // The pixels that changed lie inside the drawn bounds (window pixels, a pixel of slack): none
                // in the crosshair's box, and almost none elsewhere (a fading item name or chat line may).
                NativeImage a = shots[0], b = shots[1];
                Rect allowed = new Rect(r.x0() * scale - 1, r.y0() * scale - 1, r.x1() * scale + 1, r.y1() * scale + 1);
                Rect cross = new Rect(crosshair.x0() * scale, crosshair.y0() * scale, crosshair.x1() * scale, crosshair.y1() * scale);
                long inside = 0, outside = 0, atCrosshair = 0;
                for (int y = 0; y < a.getHeight(); y++)
                    for (int x = 0; x < a.getWidth(); x++) {
                        int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                        boolean differs = false;
                        for (int sh = 0; sh < 24; sh += 8) differs |= Math.abs(((p >> sh) & 0xFF) - ((q >> sh) & 0xFF)) > 8;
                        if (!differs) continue;
                        if (allowed.contains(x, y)) inside++;
                        else outside++;
                        if (cross.contains(x, y)) atCrosshair++;
                    }
                check(inside > 0, "focusing changed no pixels in the panel");
                check(atCrosshair == 0, atCrosshair + " pixels changed at the crosshair");
                check(outside <= (long) a.getWidth() * a.getHeight() / 200, outside + " pixels changed outside the panel " + allowed);
                if (outside > 0) s.warn(outside + " pixels changed outside the console panel at scale " + scale + " (fading HUD text)");
            });
            s.cleanup("close the screenshots, unfocus", () -> {
                for (NativeImage i : shots)
                    if (i != null) i.close();
                s.mc().setScreen(null);
            });
        }
        s.cleanup("the window's own GUI scale, the hand drawn", () -> {
            s.mc().resizeDisplay();
            s.mc().gameRenderer.setRenderHand(true);
        });
        end(s);
    }

    @ClientTest("console")
    public static void settingsAndKeyConflicts(ClientTestSuite s) {
        start(s);
        s.step("console settings: defaults, a saved value, a refusal, reset", () -> {
            java.nio.file.Path tmp = java.nio.file.Files.createTempFile("autosketch-console", ".properties");
            java.nio.file.Files.delete(tmp);
            ConsoleSettings.usePath(tmp);
            try {
                check(ConsoleSettings.number(ConsoleSettings.WIDTH) == 40 && ConsoleSettings.number(ConsoleSettings.LINES) == 8 && ConsoleSettings.number(ConsoleSettings.OPACITY) == 40, "defaults");
                check(ConsoleSettings.bool(ConsoleSettings.PEEK) && !ConsoleSettings.bool(ConsoleSettings.KEEP_FOCUS) && !ConsoleSettings.left(), "default toggles and side");
                check(ConsoleSettings.set("console.width", "30") == null && ConsoleSettings.number(ConsoleSettings.WIDTH) == 30, "width saved");
                String refused = ConsoleSettings.set("console.width", "60");
                check(refused != null && refused.contains("20..40"), "60% refused: " + refused);
                check(ConsoleSettings.set("console.side", "left") == null && ConsoleSettings.left(), "side saved");
                check(ConsoleSettings.rows().size() == 6, "six rows");
                var row = ConsoleSettings.rows().get(1).getAsJsonObject();
                check(row.get("key").getAsString().equals("console.width") && row.get("value").getAsInt() == 30 && row.getAsJsonObject("source").get("kind").getAsString().equals("config"), "width row " + row);
                ConsoleSettings.usePath(tmp);
                check(ConsoleSettings.number(ConsoleSettings.WIDTH) == 30, "read back from the file");
                check(ConsoleSettings.unset("console.width") == null && ConsoleSettings.number(ConsoleSettings.WIDTH) == 40, "reset to the default");
                ConsoleSettings.set("console.keepFocus", "true");
                ConsoleClient.focus();
                type("kept");
                key(GLFW.GLFW_KEY_ENTER, 0);
                check(s.mc().screen instanceof ConsoleScreen, "console.keepFocus keeps focus after Enter");
                key(GLFW.GLFW_KEY_ESCAPE, 0);
            } finally {
                ConsoleSettings.usePath(null);
                java.nio.file.Files.deleteIfExists(tmp);
            }
        });
        s.step("a binding on ' is a conflict of console_focus; the console pair isn't", () -> {
            AutosketchKeys.CONSOLE_TOGGLE.setKeyModifierAndCode(KeyModifier.SHIFT, InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_APOSTROPHE));
            net.minecraft.client.KeyMapping.resetMapping();
            check(ConsoleClient.keyConflicts().isEmpty(), "conflicts with the defaults " + ConsoleClient.keyConflicts());
            var chat = s.mc().options.keyChat;
            InputConstants.Key was = chat.getKey();
            chat.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_APOSTROPHE));
            net.minecraft.client.KeyMapping.resetMapping();
            try {
                List<String> c = ConsoleClient.keyConflicts();
                check(c.size() == 1 && c.get(0).startsWith("Type in the console (") && c.get(0).endsWith("shares its key with Open Chat"), "conflicts " + c);
            } finally {
                chat.setKey(was);
                net.minecraft.client.KeyMapping.resetMapping();
            }
        });
        end(s);
    }
}
