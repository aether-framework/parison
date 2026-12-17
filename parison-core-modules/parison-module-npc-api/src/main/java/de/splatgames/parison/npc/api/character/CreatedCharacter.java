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
package de.splatgames.parison.npc.api.character;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The answer of {@link CreateCharacter#ACTION}: the character or archetype that was made.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id  the new document's id; it is stored together with the edits of the call that made it
 * @param key its export key, unique among the keys the person can see
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CreatedCharacter(@NotNull String id, @NotNull String key) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CreatedCharacter {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
    }
}
