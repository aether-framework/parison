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

package de.splatgames.parison.map.api.tilemap;

import de.splatgames.parison.map.api.form.SourceForm;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Tiled's editor settings of a map: the chunk size of an infinite map and the last export, Tiled's
 * {@code <editorsettings>}.
 *
 * <p>The chunk size is the size of the chunks an infinite map writes new cells in; Tiled's default is 16 by 16.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param chunkWidth     the chunk width, or 0 if not written
 * @param chunkHeight    the chunk height, or 0 if not written
 * @param exportTarget   the file the map was last exported to, if written
 * @param exportFormat   the format it was last exported in, if written
 * @param form           how the file wrote {@code <editorsettings>}, where that is not Tiled's way
 * @param chunkSizeForm  how the file wrote {@code <chunksize>}, where that is not Tiled's way
 * @param exportForm     how the file wrote {@code <export>}, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapHead#editorSettings()
 */
public record EditorSettings(int chunkWidth,
                             int chunkHeight,
                             @NotNull Optional<String> exportTarget,
                             @NotNull Optional<String> exportFormat,
                             @NotNull Optional<SourceForm> form,
                             @NotNull Optional<SourceForm> chunkSizeForm,
                             @NotNull Optional<SourceForm> exportForm) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if a chunk size is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EditorSettings {
        Objects.requireNonNull(exportTarget, "exportTarget");
        Objects.requireNonNull(exportFormat, "exportFormat");
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(chunkSizeForm, "chunkSizeForm");
        Objects.requireNonNull(exportForm, "exportForm");
        if (chunkWidth < 0 || chunkHeight < 0) {
            throw new IllegalArgumentException("A chunk size is at least 0");
        }
    }
}
