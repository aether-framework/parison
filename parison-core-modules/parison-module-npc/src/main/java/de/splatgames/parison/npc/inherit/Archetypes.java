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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Finds the archetypes of a project by id, for {@link Inheritance}.
 *
 * <p>Only archetypes are found: an id of a character, of a document of another type, or of an archetype in the trash
 * answers empty, which resolution reports as a {@link Break.Kind#MISSING missing} archetype.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface Archetypes {

    /**
     * Finds an archetype.
     *
     * @param id the document id
     * @return the archetype's content, or empty if there is no such archetype
     */
    @NotNull
    Optional<CharacterContent> find(@NotNull final String id);

    /**
     * Returns the archetypes of a map.
     *
     * @param archetypes the archetypes by document id; copied
     * @return a lookup in the copy
     * @throws NullPointerException if {@code archetypes} is {@code null} or holds {@code null}
     */
    @NotNull
    static Archetypes of(@NotNull final Map<String, CharacterContent> archetypes) {
        final Map<String, CharacterContent> copy = Map.copyOf(archetypes);
        return id -> Optional.ofNullable(copy.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Returns the archetypes of a project, as a check or a format reads them.
     *
     * @param documents the project's documents
     * @return a lookup in the archetypes listed now
     * @throws NullPointerException if {@code documents} is {@code null}
     */
    @NotNull
    static Archetypes of(@NotNull final ProjectDocuments documents) {
        final Map<String, CharacterContent> archetypes = new LinkedHashMap<>();
        for (final ProjectDocument<CharacterContent> archetype : documents.documents(NpcApi.ARCHETYPE)) {
            archetypes.put(archetype.id(), archetype.content());
        }
        return of(archetypes);
    }
}
