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
package de.splatgames.parison.translation.api.speaker;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.translation.api.SpeakerRef;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Documents of another module that can speak the strings of a translation table, contributed to
 * {@link de.splatgames.parison.translation.api.TranslationApi#SPEAKERS}.
 *
 * <p>A module that defines characters, or anything else that talks, tells Translation which of its document types can
 * speak and how one of them is shown: its current name and portrait. An entry then names its speaker by a
 * {@link SpeakerRef} instead of a typed-in name.
 *
 * <h2>Usage</h2>
 * A cast module whose characters speak:
 * <pre>{@code
 * public final class CastSpeakers implements SpeakerSource {
 *
 *     public List<DocumentType<?>> types() {
 *         return List.of(Cast.CHARACTER);
 *     }
 *
 *     public Optional<Speaker> speaker(SpeakerRef ref, ProjectDocuments documents) {
 *         return documents.documents(Cast.CHARACTER).stream()
 *                 .filter(character -> character.id().equals(ref.target()))
 *                 .findFirst()
 *                 .map(character -> new Speaker(character.content().name(), character.content().portrait()));
 *     }
 * }
 * }</pre>
 * and contributes it from its integration with Translation.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>Types.</b> {@link #types()} names document types of the contributing module. Translation offers documents
 *       of these types when a person picks a speaker.</li>
 *   <li><b>Answer.</b> Translation asks the sources of the modules enabled in the project in turn, ordered by module
 *       id; the first that answers names the speaker. A source answers empty for a reference to a document it does not
 *       define or cannot find.</li>
 *   <li><b>Failure.</b> A source that throws a {@link RuntimeException} or a {@link LinkageError}, or returns
 *       {@code null}, counts as empty. When no source answers, Translation shows the speaker's name the entry keeps as
 *       text; a reference never hides who says a line.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Translation may ask from several threads at once, so an implementation must be thread-safe; a stateless one is. It
 * must not keep the documents beyond the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Speaker
 * @see SpeakerRef
 */
public interface SpeakerSource {

    /**
     * Returns the document types of the contributing module whose documents can speak.
     *
     * @return the types, for example the module's characters
     */
    @NotNull
    @Unmodifiable
    List<DocumentType<?>> types();

    /**
     * Describes the speaker a reference names.
     *
     * @param ref       the reference of an entry
     * @param documents the project's documents, among them the contributing module's own
     * @return the speaker's current name and portrait, or empty if the source does not know the document
     */
    @NotNull
    Optional<Speaker> speaker(@NotNull final SpeakerRef ref, @NotNull final ProjectDocuments documents);
}
