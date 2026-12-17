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

package de.splatgames.parison.glazz2d.font;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The test fixtures of the font tests: a real pixel font and the dialog box settings it belongs to.
 *
 * @author Erik Pförtner
 */
public final class TestFonts {

    /**
     * Prevents instances.
     */
    private TestFonts() {
    }

    /**
     * Reads a fixture from the test resources.
     *
     * @param name the file name under {@code font/}
     * @return its bytes
     */
    @NotNull
    public static byte[] resource(@NotNull final String name) {
        try (InputStream in = Objects.requireNonNull(TestFonts.class.getResourceAsStream("/font/" + name),
                name)) {
            return in.readAllBytes();
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Reads the bytes of the pixel font fixture.
     *
     * @return its bytes
     */
    @NotNull
    public static byte[] starelyBytes() {
        return resource("starely-font.fnt");
    }

    /**
     * Reads the pixel font fixture.
     *
     * @return the font
     */
    @NotNull
    public static BmFont starely() {
        return BmFontReader.read("font.fnt", starelyBytes()).result().orElseThrow();
    }
}
