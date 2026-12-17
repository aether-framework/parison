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


package de.splatgames.parison.npc.agent;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;

/**
 * A small project for the agent tests: the archetype Villager, the character Mira inheriting from it with an own role,
 * and the Translation rows of their names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AgentProject {

    /**
     * The archetype's id.
     */
    static final String VILLAGER = "0190a1b2-c3d4-7e5f-8a9b-0000000000a1";

    /**
     * The character's id.
     */
    static final String MIRA = "0190a1b2-c3d4-7e5f-8a9b-0000000000a2";

    /**
     * The id of the table that holds the names.
     */
    static final String TABLE = "0190a1b2-c3d4-7e5f-8a9b-0000000000a3";

    /**
     * The row of the archetype's name.
     */
    static final StringRef VILLAGER_NAME = new StringRef(DocumentRef.of(TABLE), "0190a1b2-c3d4-7e5f-8a9b-0000000000a4");

    /**
     * The row of the character's name.
     */
    static final StringRef MIRA_NAME = new StringRef(DocumentRef.of(TABLE), "0190a1b2-c3d4-7e5f-8a9b-0000000000a5");

    /**
     * The source text of every row.
     */
    static final String TEXT = "Mira the trader";

    /**
     * Prevents instantiation.
     */
    private AgentProject() {
    }

    /**
     * Returns a character's or an archetype's content.
     *
     * @param key      the export key
     * @param inherits the archetype it inherits from, if any
     * @param values   the own values
     * @return the content
     */
    @NotNull
    static CharacterContent content(@NotNull final String key, @NotNull final Optional<String> inherits,
                                    @NotNull final CharacterValues values) {
        return new CharacterContent(key, List.of(), inherits.map(ArchetypeRef::of), values, List.of(), Map.of(),
                OptionalInt.empty());
    }

    /**
     * Returns the archetype: named, role farmer, walk speed 1.5.
     *
     * @return the document
     */
    @NotNull
    static ProjectDocument<CharacterContent> villager() {
        return new ProjectDocument<>(NpcApi.ARCHETYPE, VILLAGER, "Villager", content("villager", Optional.empty(),
                new CharacterValues(Optional.of(VILLAGER_NAME), Optional.empty(), Optional.of("farmer"),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.of(1.5))));
    }

    /**
     * Returns the character: inherits from the archetype, own name and own role merchant.
     *
     * @return the document
     */
    @NotNull
    static ProjectDocument<CharacterContent> mira() {
        return new ProjectDocument<>(NpcApi.CHARACTER, MIRA, "Mira", content("mira", Optional.of(VILLAGER),
                new CharacterValues(Optional.of(MIRA_NAME), Optional.empty(), Optional.of("merchant"),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty())));
    }

    /**
     * Returns the Translation service as a caller sees it.
     *
     * @param rows      whether the caller may read the rows
     * @param documents the documents the caller sees
     * @return the services
     */
    @NotNull
    static Services strings(final boolean rows, @NotNull final List<ProjectDocument<?>> documents) {
        final ServiceCall call = ServiceCall.of("project", new ServiceCaller("agent", NpcApi.ID),
                ProjectDocuments.of(documents));
        return Services.of(call, List.of(ServiceDefinition.of(TranslationApi.STRINGS, "1.0",
                opened -> new Strings(rows))));
    }

    /**
     * A translation service whose rows all hold {@link #TEXT}, or that hides every row.
     *
     * @param rows whether the caller may read the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Strings(boolean rows) implements TranslationStrings {

        /**
         * Finds no string by key.
         *
         * @param key the key
         * @return nothing
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            return List.of();
        }

        /**
         * Returns the row with {@link #TEXT}, or nothing when rows are hidden.
         *
         * @param table the table's id
         * @param entry the row's id
         * @return the row, if visible
         */
        @NotNull
        @Override
        public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
            if (!this.rows) {
                return Optional.empty();
            }
            return Optional.of(new StringInfo(table, "Names", entry, "npc.name", "en", Optional.of(TEXT),
                    Map.of("en", StringStatus.DONE)));
        }

        /**
         * Finds no payload.
         *
         * @param table the table's id
         * @param entry the row's id
         * @param type  the payload's type
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ContributedPayload> payload(@NotNull final String table, @NotNull final String entry,
                                                    @NotNull final PayloadType type) {
            return Optional.empty();
        }
    }
}
