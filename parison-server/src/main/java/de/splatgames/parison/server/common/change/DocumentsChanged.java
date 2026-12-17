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

package de.splatgames.parison.server.common.change;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Published in the transaction that changed documents outside the live channel; listeners react after it committed.
 *
 * @param documents the documents changed, deleted or brought back
 * @param keys      the part keys that changed, the head as {@code @head}; {@code null} when anything may have changed,
 *                  as for a deletion or a whole save
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentsChanged(@NotNull @Unmodifiable List<UUID> documents, @Nullable @Unmodifiable List<String> keys) {

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if {@code documents} or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentsChanged {
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        keys = keys == null ? null : List.copyOf(keys);
    }
}
