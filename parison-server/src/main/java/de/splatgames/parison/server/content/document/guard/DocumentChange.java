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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.PartKey;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One change a write is about to store, as the guard checks it: a value of a whole document, or a part of a document
 * stored in parts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WriteGuard
 */
public sealed interface DocumentChange {

    /**
     * A changed value of a whole document, as the history names it.
     *
     * @param path the value's place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Leaf(@NotNull DocumentPath path) implements DocumentChange {

        /**
         * Validates the path.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leaf {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * A changed part, or one object in it.
     *
     * @param key      the part's key
     * @param objectId the object's id for a change of one object of an object set, or {@code null} for the part
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Part(@NotNull PartKey key, @Nullable String objectId) implements DocumentChange {

        /**
         * Validates the key.
         *
         * @throws NullPointerException if {@code key} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Part {
            Objects.requireNonNull(key, "key");
        }
    }
}
