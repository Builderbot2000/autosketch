package dev.autosketch.mod.client.ui.console;

import dev.autosketch.mod.client.ui.LinkState;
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
 * nothing. Esc leaves focus and keeps the draft and the expansion. It closes itself when the link
 * drops or a replay opens.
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
        if (!LinkState.connected() || ReplayClient.isOpen()) onClose();
    }

    @Override
    public void removed() {
        model().unfocus();
    }

    private int inputWidth() {
        return ConsoleHud.inputWidth(ConsoleHud.panelWidth(width));
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scanCode, mods);
        ConsoleModel m = model();
        ConsoleInput in = m.input();
        ConsoleInput.Wrapper w = ConsoleHud.wrapper(font);
        int iw = inputWidth();
        boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0, ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
        switch (key) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (shift) in.newline();
                else ConsoleClient.submit();
            }
            case GLFW.GLFW_KEY_TAB -> {
                if (shift) ConsoleClient.cycleMode();
            }
            case GLFW.GLFW_KEY_UP -> {
                if (!in.up(w, iw)) m.historyBack();
            }
            case GLFW.GLFW_KEY_DOWN -> {
                if (!in.down(w, iw)) m.historyForward();
            }
            case GLFW.GLFW_KEY_LEFT -> in.left();
            case GLFW.GLFW_KEY_RIGHT -> in.right();
            case GLFW.GLFW_KEY_HOME -> in.home(w, iw);
            case GLFW.GLFW_KEY_END -> in.end(w, iw);
            case GLFW.GLFW_KEY_BACKSPACE -> in.backspace();
            case GLFW.GLFW_KEY_DELETE -> in.delete();
            case GLFW.GLFW_KEY_PAGE_UP -> m.scrollBy(ConsoleHud.lastVisible());
            case GLFW.GLFW_KEY_PAGE_DOWN -> m.scrollBy(-ConsoleHud.lastVisible());
            case GLFW.GLFW_KEY_V -> {
                if (ctrl && minecraft != null) in.insert(minecraft.keyboardHandler.getClipboard());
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
        model().input().insert(String.valueOf(c));
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy != 0) model().scrollBy(dy > 0 ? 1 : -1);
        return true;
    }
}
