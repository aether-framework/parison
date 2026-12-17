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

package de.splatgames.parison.translation.api;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The owner of a string another module keeps in Translation: the document, the place in it the string fills, and the
 * module that owns both.
 *
 * <p>A module that keeps its player-facing texts in Translation, such as the Characters module for a character's
 * name, owns the strings it made: Translation shows the owning document beside each one, and the owner decides when a
 * string is made, written and retired. The slot names the string's place in the owner, such as {@code name} or
 * {@code variant.<stable id>.caption}; one owner has at most one string per slot.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param document the owning document
 * @param slot     the place in the owner the string fills: segments of lower-case letters, digits, underscores and
 *                 hyphens separated by dots, the first starting with a letter, at most {@value #MAX_SLOT_LENGTH}
 *                 characters
 * @param module   the module that owns the document and the string
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StringRef
 */
public record OwnerRef(@NotNull DocumentRef document, @NotNull String slot, @NotNull ModuleId module) {

    /**
     * The longest slot.
     */
    public static final int MAX_SLOT_LENGTH = 128;

    /**
     * The form of a slot.
     */
    @NotNull
    private static final Pattern SLOT = Pattern.compile("[a-z][a-z0-9_-]*(\\.[a-z0-9][a-z0-9_-]*)*");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code slot} breaks the rules of a slot
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OwnerRef {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(module, "module");
        if (!isValidSlot(slot)) {
            throw new IllegalArgumentException("A slot is made of dot-separated lower-case segments and has at most "
                    + MAX_SLOT_LENGTH + " characters, unlike \"" + slot + "\"");
        }
    }

    /**
     * Returns the owner of a string.
     *
     * @param documentId the owning document's id
     * @param slot       the place in the owner
     * @param module     the owning module
     * @return the owner
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if an argument breaks the rules of the components
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static OwnerRef of(@NotNull final String documentId,
                              @NotNull final String slot,
                              @NotNull final ModuleId module) {
        return new OwnerRef(DocumentRef.of(Objects.requireNonNull(documentId, "documentId")), slot, module);
    }

    /**
     * Tells whether a text is a valid slot.
     *
     * @param slot the text
     * @return {@code true} if it is a valid slot
     * @throws NullPointerException if {@code slot} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidSlot(@NotNull final String slot) {
        Objects.requireNonNull(slot, "slot");
        return slot.length() <= MAX_SLOT_LENGTH && SLOT.matcher(slot).matches();
    }
}
