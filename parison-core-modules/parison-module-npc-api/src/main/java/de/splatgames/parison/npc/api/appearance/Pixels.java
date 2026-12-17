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


package de.splatgames.parison.npc.api.appearance;

import de.splatgames.parison.npc.api.rig.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The pixel arithmetic of composing a character's sheet, spelled out so that the export's bake and the browser's
 * preview produce the same pixels.
 *
 * <p>Pixels are {@code int}s with straight (not premultiplied) alpha in the highest byte, then red, green and blue,
 * as {@link java.awt.image.BufferedImage#TYPE_INT_ARGB} keeps them. Laying pixel {@code a} (alpha {@code sa}) over
 * pixel {@code b} (alpha {@code da}) computes, in integers, {@code rest = da * (255 - sa)} and
 * {@code total = sa * 255 + rest}; the result is transparent black when {@code total} is 0, else its alpha is
 * {@code (total + 127) / 255} and each channel {@code (ca * sa * 255 + cb * rest + total / 2) / total}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Pixels {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Pixels() {
    }

    /**
     * Replaces colors in place: every pixel that is not fully transparent and whose color is a key of the recolor
     * takes the mapped color and keeps its alpha.
     *
     * @param pixels  the pixels, changed in place
     * @param recolor source color to new color
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void recolor(@NotNull final int[] pixels, @NotNull final Map<Color, Color> recolor) {
        Objects.requireNonNull(pixels, "pixels");
        if (Objects.requireNonNull(recolor, "recolor").isEmpty()) {
            return;
        }
        final Map<Integer, Integer> map = new HashMap<>();
        recolor.forEach((from, to) -> map.put(from.rgb(), to.rgb()));
        for (int index = 0; index < pixels.length; index++) {
            final int pixel = pixels[index];
            if (pixel >>> 24 == 0) {
                continue;
            }
            final Integer to = map.get(pixel & 0xFFFFFF);
            if (to != null) {
                pixels[index] = (pixel & 0xFF000000) | to;
            }
        }
    }

    /**
     * Lays pixels over others in place, pixel by pixel.
     *
     * @param below the pixels below, changed in place
     * @param above the pixels laid over them, as many as {@code below}
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the arrays differ in length
     */
    public static void over(@NotNull final int[] below, @NotNull final int[] above) {
        if (Objects.requireNonNull(below, "below").length != Objects.requireNonNull(above, "above").length) {
            throw new IllegalArgumentException("Pixels are laid over as many pixels: " + above.length + " over "
                    + below.length);
        }
        for (int index = 0; index < below.length; index++) {
            below[index] = over(below[index], above[index]);
        }
    }

    /**
     * Lays one pixel over another.
     *
     * @param below the pixel below
     * @param above the pixel laid over it
     * @return the result
     */
    public static int over(final int below, final int above) {
        final int sa = above >>> 24;
        if (sa == 255) {
            return above;
        }
        final int da = below >>> 24;
        final int rest = da * (255 - sa);
        final int total = sa * 255 + rest;
        if (total == 0) {
            return 0;
        }
        int result = ((total + 127) / 255) << 24;
        for (int shift = 16; shift >= 0; shift -= 8) {
            final int channel = (((above >>> shift) & 0xFF) * sa * 255 + ((below >>> shift) & 0xFF) * rest + total / 2)
                    / total;
            result |= channel << shift;
        }
        return result;
    }
}
