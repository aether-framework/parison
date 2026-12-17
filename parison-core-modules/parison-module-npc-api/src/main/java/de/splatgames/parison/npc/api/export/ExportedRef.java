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

package de.splatgames.parison.npc.api.export;

import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Something an exported character points at, by its stable id, with the key and the name it has at export time.
 *
 * <p>The id is the identity a format should write when it links to the target: it never changes. The key is the
 * name a game reads (the export key of a character or archetype, the key of an activity or expression) and is empty
 * when the target is missing from the project, for example a character that was deleted. The name is the readable
 * name a person gave it, for a character sheet or a comment in a generated file.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id   the target's stable id: a document id, or the id of an element of a document
 * @param key  the target's key, or empty if the target is missing
 * @param name the target's readable name, or empty if the target is missing
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedRef(@NotNull String id, @NotNull Optional<String> key, @NotNull Optional<String> name) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedRef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
    }
}
