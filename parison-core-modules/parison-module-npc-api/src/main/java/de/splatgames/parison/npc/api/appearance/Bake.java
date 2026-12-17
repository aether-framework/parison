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

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * Bakes a look into one finished sheet for an export, such as a game engine's character sheet.
 *
 * <p>The baked sheet is made when it is needed and handed to the caller; nothing is stored, so a changed part, rig
 * or look is in the next export without anything to bring up to date. It is laid out like the rig's frames, as wide
 * as {@link RigContent#sheetWidth()} and as high as {@link RigContent#sheetHeight()}; each layer of
 * {@link Composition#layers(RigContent, Look)} is recolored and laid over the ones below with {@link Pixels}, from
 * the top left corner of its sheet, and whatever of a sheet lies outside is cut off.
 *
 * {@snippet lang=java :
 * Baked baked = Bake.sheet(rig, look, ref -> files.image(ref));
 * if (!baked.missing().isEmpty()) {
 *     problems.add("Some part sheets could not be read: " + baked.missing());
 * }
 * output.write("characters/" + key + ".png", baked.png());
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Bake {

    /**
     * The most pixels a baked sheet may have.
     */
    public static final long MAX_PIXELS = 64L * 1024 * 1024;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Bake() {
    }

    /**
     * Bakes a look into a sheet. The function reading the sheets is called at most once per sheet; it reads, and the
     * images it returns are not changed.
     *
     * @param rig    the content of the look's rig
     * @param look   the look, a variant already merged in
     * @param sheets reads a sheet image, or returns empty if it cannot be read
     * @return the baked sheet and the sheets that could not be read
     * @throws NullPointerException     if an argument is {@code null}, or the reader returns {@code null}
     * @throws IllegalArgumentException if the rig's sheet has more than {@link #MAX_PIXELS} pixels
     */
    @NotNull
    public static Baked sheet(@NotNull final RigContent rig, @NotNull final Look look,
                              @NotNull final Function<AssetRef, Optional<BufferedImage>> sheets) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(look, "look");
        Objects.requireNonNull(sheets, "sheets");
        final long width = rig.sheetWidth();
        final long height = rig.sheetHeight();
        if (width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("A baked sheet has at most " + MAX_PIXELS + " pixels, not " + width
                    + " by " + height);
        }
        final int columns = (int) width;
        final int rows = (int) height;
        final int[] canvas = new int[columns * rows];
        final Map<AssetRef, Optional<BufferedImage>> read = new HashMap<>();
        final List<AssetRef> missing = new ArrayList<>();
        for (final Layer layer : Composition.layers(rig, look)) {
            final Optional<BufferedImage> image = read.computeIfAbsent(layer.sheet(),
                    ref -> Objects.requireNonNull(sheets.apply(ref), "sheet"));
            if (image.isEmpty()) {
                if (!missing.contains(layer.sheet())) {
                    missing.add(layer.sheet());
                }
                continue;
            }
            final BufferedImage source = image.get();
            final int cutWidth = Math.min(columns, source.getWidth());
            final int cutHeight = Math.min(rows, source.getHeight());
            if (cutWidth <= 0 || cutHeight <= 0) {
                continue;
            }
            final int[] pixels = source.getRGB(0, 0, cutWidth, cutHeight, null, 0, cutWidth);
            Pixels.recolor(pixels, layer.recolor());
            for (int y = 0; y < cutHeight; y++) {
                for (int x = 0; x < cutWidth; x++) {
                    final int at = y * columns + x;
                    canvas[at] = Pixels.over(canvas[at], pixels[y * cutWidth + x]);
                }
            }
        }
        return new Baked(columns, rows, canvas, missing);
    }
}
