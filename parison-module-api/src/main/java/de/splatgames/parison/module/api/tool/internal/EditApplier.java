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
package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Applies a call's edits to documents' JSON: the one function both the server and the module test kit apply edits
 * with, so a tool's test can never disagree with what the server stores.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The function is pure: it reads the given documents and returns new ones, and changes neither its arguments
 *       nor anything else.</li>
 *   <li>Each edit is applied when the current value equals its base, reported {@link Kind#ALREADY} when the current
 *       value already equals its new value, and refused otherwise. Cells are painted whatever they hold, and report
 *       {@link Kind#REFUSED} only for a document that is missing.</li>
 *   <li>Numbers are compared by value, so {@code 100} equals {@code 100.0}, as the live object operations compare
 *       them.</li>
 *   <li>The outcomes are in the order of the edits. Whether a refused edit stops the whole call is the caller's
 *       decision: the host applies a call all or nothing.</li>
 * </ul>
 *
 * <p>The interface is internal to Parison and not for modules. Implementations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
@FunctionalInterface
public interface EditApplier {

    /**
     * Applies edits.
     *
     * @param documents the documents the edits may touch, as JSON by reference: the whole content of a document
     *                  stored whole, the {@code {"head": ..., "parts": {...}}} form of one stored in parts
     * @param edits     the edits in order
     * @return the documents after the edits and the outcome of each edit
     */
    @NotNull
    Applied apply(@NotNull final Map<DocumentRef, JsonNode> documents, @NotNull final List<Edit> edits);

    /**
     * What applying a call's edits produced.
     *
     * @param documents the documents after the edits, those created included, by reference
     * @param outcomes  the outcome of every edit, in the order of the edits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Applied(@NotNull @Unmodifiable Map<DocumentRef, JsonNode> documents,
                   @NotNull @Unmodifiable List<Outcome> outcomes) {

        /**
         * Copies the components.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Applied {
            documents = Map.copyOf(documents);
            outcomes = List.copyOf(outcomes);
        }
    }

    /**
     * The outcome of one edit.
     *
     * @param edit    the edit
     * @param kind    what happened
     * @param current what the place held before the edit; {@code null} if it held nothing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull Edit edit, @NotNull Kind kind, @Nullable JsonNode current) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code edit} or {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Outcome {
            Objects.requireNonNull(edit, "edit");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * What happened to one edit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {

        /**
         * The edit was applied.
         */
        APPLIED,

        /**
         * The place already held the edit's new value.
         */
        ALREADY,

        /**
         * The place held neither the base nor the new value, or the document is missing.
         */
        REFUSED
    }
}
