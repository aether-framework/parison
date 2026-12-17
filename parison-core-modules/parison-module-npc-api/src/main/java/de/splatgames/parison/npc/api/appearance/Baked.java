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
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A baked sheet: its pixels and the part sheets that could not be read and are left out.
 *
 * <p>Instances are immutable and thread-safe: {@link #image()} hands out a new image on every call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Baked {

    /**
     * The width in pixels.
     */
    private final int width;

    /**
     * The height in pixels.
     */
    private final int height;

    /**
     * The pixels, row by row, straight alpha highest; never handed out.
     */
    @NotNull
    private final int[] pixels;

    /**
     * The sheets that could not be read, in drawing order.
     */
    @NotNull
    @Unmodifiable
    private final List<AssetRef> missing;

    /**
     * Keeps a baked sheet.
     *
     * @param width   the width in pixels, at least 1
     * @param height  the height in pixels, at least 1
     * @param pixels  the pixels, owned by the new instance from now on
     * @param missing the sheets that could not be read
     */
    Baked(final int width, final int height, @NotNull final int[] pixels, @NotNull final List<AssetRef> missing) {
        this.width = width;
        this.height = height;
        this.pixels = Objects.requireNonNull(pixels, "pixels");
        this.missing = List.copyOf(missing);
    }

    /**
     * Returns a new image of the sheet, which belongs to the caller.
     *
     * @return the image, {@link BufferedImage#TYPE_INT_ARGB}
     */
    @NotNull
    public BufferedImage image() {
        final BufferedImage image = new BufferedImage(this.width, this.height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, this.width, this.height, this.pixels, 0, this.width);
        return image;
    }

    /**
     * Encodes the sheet as PNG; the same sheet always gives the same bytes.
     *
     * @return the PNG bytes
     * @throws UncheckedIOException if the platform cannot write PNG
     */
    @NotNull
    public byte[] png() {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(this.image(), "png", out)) {
                throw new IOException("No PNG writer is installed");
            }
        } catch (final IOException failure) {
            throw new UncheckedIOException("The baked sheet cannot be written as PNG", failure);
        }
        return out.toByteArray();
    }

    /**
     * Returns the sheets that could not be read and are left out.
     *
     * @return the sheets, in drawing order, each once
     */
    @NotNull
    @Unmodifiable
    public List<AssetRef> missing() {
        return this.missing;
    }
}
