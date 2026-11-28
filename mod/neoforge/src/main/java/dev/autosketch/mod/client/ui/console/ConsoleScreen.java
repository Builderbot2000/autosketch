package dev.autosketch.mod.client.ui.console;

import dev.autosketch.mod.client.ui.replay.ReplayClient;
import net.minecraft.util.StringUtil;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The focused console (21, *Three states*, *Keys*): a {@code Screen}, because that is how chat takes
 * input (the mouse is free, movement keys type, other key mappings don't fire), but one that draws
 * nothing except the panel: no background, no blur, no widgets, and it doesn't pause the game, so the
 * world stays in front (21, principle 4). Its keys edit {@link ConsoleModel}'s input, which holds the
 * draft, the history and the scroll, so they survive every state change; the screen itself holds
 * nothing. Esc leaves focus and keeps the draft and the expansion. It closes itself when a replay
 * opens; it stays open in the locked states, whose footer says why prompts can't go (21, *Slash
 * commands*). Ctrl+C copies a selection or stops the running request, Ctrl+O shows or folds
 * activity, and with an open question and an empty input ↑/↓ or a digit select a choice that Enter
 * sends ({@link ConsoleTranscript}). A {@code /} input lists its completions above the input
 * ({@link ConsoleCommands}): ↑/↓ move in the list and Tab accepts. A click on a clickable transcript
 * line (a reply's action line, a question's choice) runs it.
 *
 * <p>1.21.x: {@code Screen.renderBackground} (blur since 1.20.5), {@code mouseScrolled}'s two deltas
 * and {@code charTyped}'s signature are where a port looks first.
 */
public final class ConsoleScreen extends Screen {
    public ConsoleScreen() {
        super(Component.translatable("autosketch.console.title"));
    }

    private ConsoleModel model() {
        return ConsoleClient.model();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Nothing: the world stays in view (as chat draws no background).
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ConsoleHud.drawPanel(g, font, model(), true, width, height, Util.getMillis());
    }

    @Override
    public void tick() {
        if (ReplayClient.isOpen() || minecraft == null || minecraft.player == null) {
            onClose();
            return;
        }
        ConsoleCommands.refresh(model().input());
    }

    @Override
    public void removed() {
        model().unfocus();
        ConsoleCommands.clear();
    }

    private int inputWidth() {
        return ConsoleHud.inputWidth(ConsoleHud.panelWidth(width));
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scanCode, mods);
        boolean done = keys(key, scanCode, mods);
        if (minecraft != null && minecraft.screen == this) ConsoleCommands.refresh(model().input());
        return done;
    }

    private boolean keys(int key, int scanCode, int mods) {
        ConsoleModel m = model();
        ConsoleInput in = m.input();
        ConsoleInput.Wrapper w = ConsoleHud.wrapper(font);
        int iw = inputWidth();
        boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0, ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
        boolean question = in.isEmpty() && ConsoleTranscript.openQuestion() != null;
        boolean completing = ConsoleCommands.showing();
        switch (key) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (shift) in.newline();
                else ConsoleClient.submit();
            }
            case GLFW.GLFW_KEY_TAB -> {
                if (shift) ConsoleClient.cycleMode();
                else ConsoleCommands.accept(in);
            }
            case GLFW.GLFW_KEY_UP -> {
                if (completing && !shift) ConsoleCommands.move(-1);
                else if (question) ConsoleTranscript.moveChoice(-1);
                else {
                    in.mark(shift);
                    if (!in.up(w, iw) && !shift) m.historyBack();
                }
            }
            case GLFW.GLFW_KEY_DOWN -> {
                if (completing && !shift) ConsoleCommands.move(1);
                else if (question) ConsoleTranscript.moveChoice(1);
                else {
                    in.mark(shift);
                    if (!in.down(w, iw) && !shift) m.historyForward();
                }
            }
            case GLFW.GLFW_KEY_LEFT -> {
                in.mark(shift);
                in.left();
            }
            case GLFW.GLFW_KEY_RIGHT -> {
                in.mark(shift);
                in.right();
            }
            case GLFW.GLFW_KEY_HOME -> {
                in.mark(shift);
                in.home(w, iw);
            }
            case GLFW.GLFW_KEY_END -> {
                in.mark(shift);
                in.end(w, iw);
            }
            case GLFW.GLFW_KEY_BACKSPACE -> in.backspace();
            case GLFW.GLFW_KEY_DELETE -> in.delete();
            case GLFW.GLFW_KEY_PAGE_UP -> m.scrollBy(ConsoleHud.lastVisible());
            case GLFW.GLFW_KEY_PAGE_DOWN -> m.scrollBy(-ConsoleHud.lastVisible());
            case GLFW.GLFW_KEY_V -> {
                if (ctrl && minecraft != null) in.insert(minecraft.keyboardHandler.getClipboard());
                else return super.keyPressed(key, scanCode, mods);
            }
            case GLFW.GLFW_KEY_A -> {
                if (ctrl) in.selectAll();
                else return super.keyPressed(key, scanCode, mods);
            }
            case GLFW.GLFW_KEY_C -> {
                // 21, *Keys*: with text selected, copies; otherwise stops the running request (19, *Stop*).
                if (!ctrl) return super.keyPressed(key, scanCode, mods);
                if (in.hasSelection()) {
                    if (minecraft != null) minecraft.keyboardHandler.setClipboard(in.selected());
                } else ConsoleTranscript.stop();
            }
            case GLFW.GLFW_KEY_O -> {
                if (ctrl) ConsoleTranscript.toggleDetail();
                else return super.keyPressed(key, scanCode, mods);
            }
            default -> {
                return super.keyPressed(key, scanCode, mods);
            }
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (!StringUtil.isAllowedChatCharacter(c)) return false;
        // 21, *Questions*: with an open question and nothing typed, its digit selects that choice.
        if (c >= '1' && c <= '9' && model().input().isEmpty() && ConsoleTranscript.openQuestion() != null && ConsoleTranscript.selectChoice(c - '0')) return true;
        model().input().insert(String.valueOf(c));
        ConsoleCommands.refresh(model().input());
        return true;
    }

    /** A click on a clickable transcript line runs it (21, *Transcript*: clickable while focused). */
    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            Runnable click = ConsoleHud.clickAt(font, (int) x, (int) y);
            if (click != null) {
                click.run();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy != 0) model().scrollBy(dy > 0 ? 1 : -1);
        return true;
    }
}
