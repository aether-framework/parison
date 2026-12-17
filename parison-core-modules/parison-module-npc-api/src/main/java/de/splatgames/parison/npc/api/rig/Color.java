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

package de.splatgames.parison.npc.api.rig;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.result.DataResult;
import java.util.HexFormat;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An opaque color of a palette, such as the mid tone of a skin ramp, stored as {@code "#rrggbb"}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param rgb the red, green and blue bytes, red highest, in {@code 0x000000..0xffffff}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Color(int rgb) {

    /**
     * The stored form, {@code "#rrggbb"} with lower-case digits; reading also accepts upper-case digits.
     */
    @NotNull
    public static final Codec<Color> CODEC = Codecs.STRING.flatXmap(
            text -> {
                final Color color = parse(text);
                return color == null
                        ? DataResult.error("A color is written #rrggbb, not \"" + text + "\"")
                        : DataResult.success(color);
            },
            color -> DataResult.success(color.hex()));

    /**
     * Validates the component.
     *
     * @throws IllegalArgumentException if {@code rgb} is outside {@code 0x000000..0xffffff}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Color {
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("A color is in 0x000000..0xffffff, not 0x" + Integer.toHexString(rgb));
        }
    }

    /**
     * Reads a color written {@code "#rrggbb"}.
     *
     * @param text the text
     * @return the color, or {@code null} if the text is not a color
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Color parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.length() != 7 || text.charAt(0) != '#') {
            return null;
        }
        for (int index = 1; index < 7; index++) {
            if (!HexFormat.isHexDigit(text.charAt(index))) {
                return null;
            }
        }
        return new Color(HexFormat.fromHexDigits(text, 1, 7));
    }

    /**
     * Returns the stored form of the color.
     *
     * @return {@code "#rrggbb"} with lower-case digits
     */
    @NotNull
    @Contract(pure = true)
    public String hex() {
        return "#" + HexFormat.of().toHexDigits(this.rgb).substring(2);
    }
}
