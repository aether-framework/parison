/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.glazz2d.font.layout;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.glazz2d.font.BmFont;
import java.util.Objects;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The dialog box of a Glazz2D game, as its UI settings file ({@code ui/ui.json}) describes it: how far the box keeps
 * from the screen's edges, how tall it is, its inner padding, its line height and the font its text is set in.
 *
 * <p>The box spans the view's width less the margin on both sides; its text area is that less the padding on both
 * sides. It holds as many lines as fit into its height less the padding above and below. A game with a view 480
 * pixels wide, a margin of 6, a padding of 12 by 10, a height of 64 and lines of 13 pixels has a text area 444 pixels
 * wide that holds 3 lines.
 * {@snippet lang=java :
 * UiSettings ui = UiSettings.read("ui/ui.json", bytes).result().orElseThrow();
 * TextBox box = ui.box(font);   // 444 pixels wide, 3 lines
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param viewWidth  the width of the game's view
 * @param margin     the space between the box and the view's edges
 * @param paddingX   the space between the box's left and right edges and the text
 * @param paddingY   the space between the box's top and bottom edges and the text
 * @param height     the box's height
 * @param lineHeight the distance between two lines, or empty to take the font's
 * @param font       the font file, relative to the settings' folder, such as {@code font.fnt}
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record UiSettings(int viewWidth, int margin, int paddingX, int paddingY, int height,
                         @NotNull OptionalInt lineHeight, @NotNull String font) {

    /**
     * The view width of a Glazz2D game that does not say otherwise.
     */
    public static final int DEFAULT_VIEW_WIDTH = 480;

    /**
     * The largest distance any setting may have.
     */
    private static final int MAX = 16_384;

    /**
     * Reads the settings files.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Checks the settings.
     *
     * @param viewWidth  the width of the game's view
     * @param margin     the space between the box and the view's edges
     * @param paddingX   the space between the box's left and right edges and the text
     * @param paddingY   the space between the box's top and bottom edges and the text
     * @param height     the box's height
     * @param lineHeight the distance between two lines, or empty to take the font's
     * @param font       the font file
     * @throws NullPointerException     if {@code lineHeight} or {@code font} is {@code null}
     * @throws IllegalArgumentException if a distance is negative or the line height is below 1
     */
    public UiSettings {
        Objects.requireNonNull(lineHeight, "lineHeight");
        Objects.requireNonNull(font, "font");
        if (viewWidth < 0 || margin < 0 || paddingX < 0 || paddingY < 0 || height < 0) {
            throw new IllegalArgumentException("Distances are never negative");
        }
        if (lineHeight.isPresent() && lineHeight.getAsInt() < 1) {
            throw new IllegalArgumentException("A line is at least 1 pixel high");
        }
    }

    /**
     * Reads the settings from a {@code ui.json} file: the {@code dialog} object's {@code margin}, {@code height},
     * {@code padding} ({@code [x, y]}) and {@code line_height}, and the {@code font} object's {@code file}. The view
     * width is {@value #DEFAULT_VIEW_WIDTH}; {@link #withViewWidth(int)} sets another.
     *
     * @param file  the file's name, for the problems
     * @param bytes the file's bytes
     * @return the settings, or an error naming the file and what is wrong
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static DataResult<UiSettings> read(@NotNull final String file, @NotNull final byte[] bytes) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(bytes, "bytes");
        final JsonNode root;
        try {
            root = JSON.readTree(bytes);
        } catch (final JacksonException failure) {
            return DataResult.error(file + " is not valid JSON");
        }
        if (root == null || !root.isObject()) {
            return DataResult.error(file + " is no JSON object");
        }
        final JsonNode dialog = root.path("dialog");
        if (!dialog.isObject()) {
            return DataResult.error(file + " has no dialog settings");
        }
        final JsonNode padding = dialog.path("padding");
        @NotNull final int[] values = new int[5];
        final String[] names = {"margin", "height", "padding[0]", "padding[1]", "line_height"};
        final JsonNode[] nodes = {dialog.path("margin"), dialog.path("height"), padding.path(0), padding.path(1),
            dialog.path("line_height")};
        for (int index = 0; index < nodes.length; index++) {
            if (nodes[index].isMissingNode() && index != 1) {
                continue;
            }
            if (!nodes[index].isIntegralNumber() || !nodes[index].canConvertToInt()
                    || nodes[index].asInt() < (index == 4 ? 1 : 0) || nodes[index].asInt() > MAX) {
                return DataResult.error(file + ": dialog " + names[index] + " is not a whole number from "
                        + (index == 4 ? 1 : 0) + " to " + MAX);
            }
            values[index] = nodes[index].asInt();
        }
        final JsonNode font = root.path("font").path("file");
        if (!font.isString() || font.asString().isBlank()) {
            return DataResult.error(file + " names no font file");
        }
        return DataResult.success(new UiSettings(DEFAULT_VIEW_WIDTH, values[0], values[2], values[3], values[1],
                values[4] == 0 ? OptionalInt.empty() : OptionalInt.of(values[4]), font.asString()));
    }

    /**
     * Returns the settings for a view of another width.
     *
     * @param width the view's width, not negative
     * @return the settings with that width
     * @throws IllegalArgumentException if {@code width} is negative
     */
    @NotNull
    public UiSettings withViewWidth(final int width) {
        return new UiSettings(width, this.margin, this.paddingX, this.paddingY, this.height, this.lineHeight,
                this.font);
    }

    /**
     * Returns the box a text is set in with a font.
     *
     * @param font the font, whose line height counts when the settings give none
     * @return the box, never negative in size
     * @throws NullPointerException if {@code font} is {@code null}
     */
    @NotNull
    public TextBox box(@NotNull final BmFont font) {
        Objects.requireNonNull(font, "font");
        final int width = Math.max(0, this.viewWidth - 2 * this.margin - 2 * this.paddingX);
        final int line = this.lineHeight.orElse(font.lineHeight());
        final int lines = Math.max(0, (this.height - 2 * this.paddingY) / line);
        return new TextBox(width, lines);
    }
}
