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

package de.splatgames.parison.module.api.reference;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Finds the references of a document that no codec can mark, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#findsReferences(ReferenceFinder)}.
 *
 * <p>A value counts as a reference because its codec is {@linkplain ReferenceKind#codec marked}, and that is how a
 * module says it wherever a record has a field for it. Some documents hold values whose meaning only a contribution
 * knows: a map's object has properties of text, and that {@code character} names a character is written in the schema
 * of the object kind another module contributed. A finder reads those contributions and says where the references are.
 * Parison then treats them like marked ones: they answer "used in", keep their targets from being deleted by accident,
 * are reported as broken when the target is gone, and follow their targets to new ids on an import.
 *
 * {@snippet lang=java id=referenceFinder :
 * @NotNull
 * static List<FoundReference> find(@NotNull final Optional<PartKey> part,
 *                                  @NotNull final JsonNode content,
 *                                  @NotNull final Extensions modules) {
 *     final List<FoundReference> found = new ArrayList<>();
 *     for (final Contributed<SlotKind> slot : modules.of(SLOTS)) {
 *         final String target = content.path("slots").path(slot.extension().name()).asString("");
 *         if (!target.isEmpty()) {
 *             found.add(new FoundReference(slot.extension().reference().id(), target, null,
 *                     "/slots/" + slot.extension().name()));
 *         }
 *     }
 *     return found;
 * }
 * }
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The finder is called once for each piece of content, with the piece as it is stored: for a document stored
 *       whole with its content, for one stored in parts with the head, and with each part and its key.</li>
 *   <li>A path names a text that is the target id, or a map or list that holds the target id or the target's
 *       document id as a text somewhere inside. An import replaces exactly those texts. A reference without a value
 *       at its path, and one whose target is blank or longer than {@value ReferenceKind#MAX_TARGET_LENGTH}
 *       characters, is left out.</li>
 *   <li>A reference found at the same path as a marked value takes its place: the contribution knows better what the
 *       value means.</li>
 *   <li>{@code extensions} holds the contributions of every installed module, also of those not enabled in the
 *       document's project, so the index does not change when a module is switched on or off. Parison indexes every
 *       document of the type again when a module that contributes to an extension point of the declaring module is
 *       installed, removed or updated.</li>
 *   <li>The finder is pure and fast, and called from any thread on every save. One {@code extensions} serves every
 *       piece of a document, so what a finder reads from it may be kept for that instance.</li>
 *   <li>A finder that throws, or that calls a contribution which fails, never fails the save. The references it found
 *       before stay known while the content still names them at the same place, the server log says what failed, and
 *       the document is indexed again at the next start. An import that meets such a finder takes along the texts
 *       that are exactly a renamed id, or a renamed document's id with an element id, and tells the importer which
 *       documents and files the content still names by their old ids.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceKind#codec(de.splatgames.aether.datafixers.api.codec.Codec, java.util.function.Function)
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ReferenceFinder {

    /**
     * Finds the references in one piece of a document's content.
     *
     * @param part       the key of the part, or empty for the head and for the content of a document stored whole
     * @param content    the piece, as it is stored; it must not be changed
     * @param extensions the contributions of every installed module
     * @return the references, with the paths of their values in {@code content}; empty if there are none
     */
    @NotNull
    @Unmodifiable
    List<FoundReference> find(@NotNull final Optional<PartKey> part,
                              @NotNull final JsonNode content,
                              @NotNull final Extensions extensions);
}
