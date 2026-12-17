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

package de.splatgames.parison.npc.api.reference;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A reference to an archetype document, which characters inherit their values from.
 *
 * <p>Its target is the document's id. Its codec marks the reference with {@link NpcApi#ARCHETYPE_KIND}, so
 * the platform tracks it: the document shows where it is used and cannot be deleted while it is.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param archetype the document
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ArchetypeRef(@NotNull DocumentRef archetype) {

    /**
     * The codec, which writes {@code {"archetype": {"document": ...}}} and marks the reference.
     */
    @NotNull
    public static final Codec<ArchetypeRef> CODEC = NpcApi.ARCHETYPE_KIND.codec(
            RecordCodecs.derive(ArchetypeRef.class), ArchetypeRef::target);

    /**
     * Validates the component.
     *
     * @throws NullPointerException if {@code archetype} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ArchetypeRef {
        Objects.requireNonNull(archetype, "archetype");
    }

    /**
     * Creates a reference from the document's id.
     *
     * @param documentId the document's id
     * @return the reference
     * @throws NullPointerException     if {@code documentId} is {@code null}
     * @throws IllegalArgumentException if the id is not a valid document id
     */
    @NotNull
    @Contract("_ -> new")
    public static ArchetypeRef of(@NotNull final String documentId) {
        return new ArchetypeRef(DocumentRef.of(documentId));
    }

    /**
     * Returns the reference's target, the document's id.
     *
     * @return the target
     */
    @NotNull
    @Contract(pure = true)
    public String target() {
        return this.archetype.id();
    }

    /**
     * Returns the target.
     *
     * @return the target
     */
    @NotNull
    @Override
    public String toString() {
        return this.target();
    }
}
