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
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A reference to an activity a character does at a stop, such as fishing:
 * the cast document that declares it and the element's stable id.
 *
 * <p>Its target is {@code <cast id>#<activity id>}. Its codec marks the reference with
 * {@link NpcApi#ACTIVITY_KIND}, so the platform tracks it: the document shows where the element is used.
 * A rename never breaks the reference, because it holds the id, not the key.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param cast the cast document that declares the element
 * @param activity the element's stable id
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ActivityRef(@NotNull DocumentRef cast, @NotNull String activity) {

    /**
     * The codec, which writes {@code {"cast": {"document": ...}, "activity": ...}} and marks the reference.
     */
    @NotNull
    public static final Codec<ActivityRef> CODEC = NpcApi.ACTIVITY_KIND.codec(
            RecordCodecs.derive(ActivityRef.class), ActivityRef::target);

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the element id is not a stable id, the document id holds a number sign,
     *                                  or the target is longer than {@link ReferenceKind#MAX_TARGET_LENGTH}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ActivityRef {
        Objects.requireNonNull(cast, "cast");
        Objects.requireNonNull(activity, "activity");
        if (!StableIds.isValid(activity)) {
            throw new IllegalArgumentException("An activity is named by a stable id, unlike \"" + activity + "\"");
        }
        if (cast.id().indexOf(ReferenceKind.ELEMENT_SEPARATOR) >= 0) {
            throw new IllegalArgumentException("A document id holds no number sign, unlike \"" + cast.id() + "\"");
        }
        if (cast.id().length() + 1 + activity.length() > ReferenceKind.MAX_TARGET_LENGTH) {
            throw new IllegalArgumentException("A reference's target has at most "
                    + ReferenceKind.MAX_TARGET_LENGTH + " characters");
        }
    }

    /**
     * Creates a reference from the two ids.
     *
     * @param documentId the id of the cast document
     * @param elementId  the element's stable id
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if an id is not valid
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ActivityRef of(@NotNull final String documentId, @NotNull final String elementId) {
        return new ActivityRef(DocumentRef.of(Objects.requireNonNull(documentId, "documentId")), elementId);
    }

    /**
     * Reads a reference from its target, {@code <cast id>#<activity id>}.
     *
     * @param target the target
     * @return the reference, or empty if the target does not have that form
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    public static Optional<ActivityRef> parse(@NotNull final String target) {
        final int hash = Objects.requireNonNull(target, "target").indexOf(ReferenceKind.ELEMENT_SEPARATOR);
        if (hash <= 0 || hash == target.length() - 1) {
            return Optional.empty();
        }
        try {
            return Optional.of(of(target.substring(0, hash), target.substring(hash + 1)));
        } catch (final IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    /**
     * Returns the reference's target, {@code <cast id>#<activity id>}.
     *
     * @return the target
     */
    @NotNull
    @Contract(pure = true)
    public String target() {
        return this.cast.id() + ReferenceKind.ELEMENT_SEPARATOR + this.activity;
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
