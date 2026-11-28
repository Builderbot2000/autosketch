package dev.autosketch.mod.client.ui.console;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/**
 * One transcript entry (21, *Transcript*; the README's console-model contract): it wraps itself to
 * the panel's width and may carry a click. C1 ships {@link PlainEntry}; C2 adds the prompt, status,
 * reply, question and notice kinds. An entry with a {@link #key} can be replaced in place
 * ({@link ConsoleModel#update}), as a request's status row is.
 */
public interface ConsoleEntry {
    /** The entry's rows wrapped to {@code width} GUI pixels, top to bottom (at least one). */
    List<FormattedCharSequence> rows(Font font, int width);

    /** The entry as plain text (tests, the peek, copying). */
    String plain();

    /** The key {@link ConsoleModel#update} replaces this entry by, or null. */
    default @Nullable String key() {
        return null;
    }

    /** What a click on the entry does while focused, or null when it has none. */
    default @Nullable Runnable click() {
        return null;
    }

    /**
     * What a click on row {@code row} of the entry wrapped to {@code width} does while focused, or
     * null (a reply's action line, a question's choice: only their own rows are clickable). By
     * default the entry's {@link #click()}.
     */
    default @Nullable Runnable click(Font font, int width, int row) {
        return click();
    }

    /**
     * What a click {@code x} GUI pixels into row {@code row} does while focused, or null: for an
     * entry whose clickable part is a span of a row (a status row's buttons). By default the whole
     * row's {@link #click(Font, int, int)}.
     */
    default @Nullable Runnable click(Font font, int width, int row, int x) {
        return click(font, width, row);
    }
}
