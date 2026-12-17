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

package de.splatgames.parison.server.content.document.patch;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a patch did: all of it or nothing.
 *
 * @param applied  {@code true} if every value was applied or already held its new value, and the documents were saved
 * @param leaves   one outcome per edit, in the order of the edits
 * @param versions the version of each patched document after the patch, by document id; the version it had when
 *                 nothing was saved
 * @param refusal  why the writer may not make the refused edits, when the rules of who may change what refused them
 *                 rather than a change by someone else; {@code null} otherwise
 * @param forAgent the same refusal as an agent that wrote reads it, in its own terms, or {@code null} for a person's
 *                 patch and a patch no rule refused
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentPatches
 */
public record PatchResult(boolean applied,
                          @NotNull @Unmodifiable List<LeafOutcome> leaves,
                          @NotNull @Unmodifiable Map<UUID, Long> versions,
                          @Nullable String refusal,
                          @Nullable String forAgent) {

    /**
     * Copies the outcomes and versions.
     *
     * @throws NullPointerException     if a component other than {@code refusal} and {@code forAgent}, an outcome, a
     *                                  key or a value is {@code null}
     * @throws IllegalArgumentException if an applied patch names a refusal
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PatchResult {
        leaves = List.copyOf(leaves);
        versions = Map.copyOf(versions);
        if (applied && refusal != null) {
            throw new IllegalArgumentException("An applied patch was refused by nothing");
        }
    }

    /**
     * Creates the result of a patch, with no sentence for an agent.
     *
     * @param applied  {@code true} if every value was applied or already held its new value
     * @param leaves   one outcome per edit, in the order of the edits
     * @param versions the version of each patched document after the patch, by document id
     * @param refusal  why the writer may not make the refused edits, or {@code null}
     * @throws NullPointerException     if an argument other than {@code refusal}, an outcome, a key or a value is
     *                                  {@code null}
     * @throws IllegalArgumentException if an applied patch names a refusal
     */
    public PatchResult(final boolean applied,
                       @NotNull final List<LeafOutcome> leaves,
                       @NotNull final Map<UUID, Long> versions,
                       @Nullable final String refusal) {
        this(applied, leaves, versions, refusal, null);
    }

    /**
     * Creates the result of a patch that no rule refused: applied, or refused because values changed meanwhile.
     *
     * @param applied  {@code true} if every value was applied or already held its new value
     * @param leaves   one outcome per edit, in the order of the edits
     * @param versions the version of each patched document after the patch, by document id
     * @throws NullPointerException if an argument, an outcome, a key or a value is {@code null}
     */
    public PatchResult(final boolean applied,
                       @NotNull final List<LeafOutcome> leaves,
                       @NotNull final Map<UUID, Long> versions) {
        this(applied, leaves, versions, null, null);
    }
}
