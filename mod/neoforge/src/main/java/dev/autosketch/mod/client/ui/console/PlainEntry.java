package dev.autosketch.mod.client.ui.console;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** A plain-text transcript entry in one colour, wrapped by words (21, *Transcript*; C1's only kind). */
public record PlainEntry(String text, int colour, @Nullable String key) implements ConsoleEntry {
    public static final int TEXT = 0xFFFFFFFF, DIM = 0xFFA0A0A0, WARN = 0xFFFFD060;

    public PlainEntry(String text) {
        this(text, TEXT, null);
    }

    public static PlainEntry dim(String text) {
        return new PlainEntry(text, DIM, null);
    }

    @Override
    public List<FormattedCharSequence> rows(Font font, int width) {
        List<FormattedCharSequence> out = new ArrayList<>(font.split(Component.literal(text).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(colour & 0xFFFFFF))), Math.max(1, width)));
        if (out.isEmpty()) out.add(FormattedCharSequence.EMPTY);
        return out;
    }

    @Override
    public String plain() {
        return text;
    }
}
