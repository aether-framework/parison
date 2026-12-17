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
package de.splatgames.parison.glazz2d.engine;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.lang.invoke.MethodHandles;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One of the engine's data files beside its maps, such as {@code seasons.json} (the season variants of the tileset
 * images, the season layers and the season collision) or {@code weather.json} (the overcast variants of the sprites),
 * kept exactly as it was brought in.
 *
 * <p>The file's text is stored as it is, every character and line break, so the export writes the bytes the file had.
 * An editor of the files comes later; until then the module keeps them so the engine's world exports complete.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param text the file's text, as read from UTF-8
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record EngineFile(@NotNull String text) {

    /**
     * The codec of the document.
     */
    @NotNull
    public static final Codec<EngineFile> CODEC = RecordCodecs.derive(MethodHandles.lookup(), EngineFile.class);

    /**
     * Checks the component.
     *
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EngineFile {
        Objects.requireNonNull(text, "text");
    }

    /**
     * Returns an empty file.
     *
     * @return the file of an empty JSON object
     */
    @NotNull
    public static EngineFile empty() {
        return new EngineFile("{}\n");
    }

    /**
     * Names the file by its size.
     *
     * @return for example {@code EngineFile[98669 characters]}
     */
    @NotNull
    @Override
    public String toString() {
        return "EngineFile[" + this.text.length() + " characters]";
    }
}
