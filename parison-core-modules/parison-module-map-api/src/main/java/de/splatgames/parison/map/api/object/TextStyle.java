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

package de.splatgames.parison.map.api.object;

import de.splatgames.parison.map.api.form.SourceForm;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The text of a text object and how Tiled draws it.
 *
 * <p>An absent font, size, color or alignment is Tiled's default: {@code sans-serif}, 16 pixels, black, left and
 * top. Kerning is on unless turned off.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param text       the text, line breaks included
 * @param fontFamily the font family, if one is set
 * @param pixelSize  the size in pixels, if one is set
 * @param wrap       whether lines wrap at the object's width
 * @param color      the color as {@code #AARRGGBB} or {@code #RRGGBB}, if one is set
 * @param bold       whether the text is bold
 * @param italic     whether the text is italic
 * @param underline  whether the text is underlined
 * @param strikeout  whether the text is struck out
 * @param kerning    whether kerning is used
 * @param hAlign     the horizontal alignment ({@code left}, {@code center}, {@code right}, {@code justify}), if set
 * @param vAlign     the vertical alignment ({@code top}, {@code center}, {@code bottom}), if set
 * @param form       how the file wrote the text element, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapObject#text()
 */
public record TextStyle(@NotNull String text,
                        @NotNull Optional<String> fontFamily,
                        @NotNull Optional<Integer> pixelSize,
                        boolean wrap,
                        @NotNull Optional<String> color,
                        boolean bold,
                        boolean italic,
                        boolean underline,
                        boolean strikeout,
                        boolean kerning,
                        @NotNull Optional<String> hAlign,
                        @NotNull Optional<String> vAlign,
                        @NotNull Optional<SourceForm> form) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TextStyle {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(fontFamily, "fontFamily");
        Objects.requireNonNull(pixelSize, "pixelSize");
        Objects.requireNonNull(color, "color");
        Objects.requireNonNull(hAlign, "hAlign");
        Objects.requireNonNull(vAlign, "vAlign");
        Objects.requireNonNull(form, "form");
    }
}
