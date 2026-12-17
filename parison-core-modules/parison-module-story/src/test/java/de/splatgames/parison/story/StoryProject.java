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
package de.splatgames.parison.story;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.StoryService;
import de.splatgames.parison.story.reading.StoryChecks;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.world.WorldModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;

/**
 * A project as the Story module meets it: its documents, with the real services of Characters and World while those
 * modules are on, and the texts of Translation that can be read.
 *
 * @param documents  the documents somebody may see
 * @param characters whether the Characters module is on
 * @param world      whether the World module is on
 * @param texts      the rows of Translation that can be read
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StoryProject(@NotNull List<ProjectDocument<?>> documents,
                           boolean characters,
                           boolean world,
                           @NotNull List<StringInfo> texts) {

    /**
     * Returns the content of a character.
     *
     * @param key    the export key
     * @param values the own values
     * @return the content
     */
    @NotNull
    public static CharacterContent character(@NotNull final String key, @NotNull final CharacterValues values) {
        return new CharacterContent(key, List.of(), Optional.empty(), values, List.of(), Map.of(),
                OptionalInt.empty());
    }

    /**
     * Returns the same project without some documents, as somebody sees it who may not read them.
     *
     * @param ids the hidden documents
     * @return the project
     */
    @NotNull
    public StoryProject hiding(@NotNull final String... ids) {
        return new StoryProject(this.documents.stream().filter(document -> !List.of(ids).contains(document.id()))
                .<ProjectDocument<?>>map(document -> document).toList(), this.characters, this.world, this.texts);
    }

    /**
     * Returns the documents as the module API hands them over.
     *
     * @return the documents
     */
    @NotNull
    public ProjectDocuments held() {
        return ProjectDocuments.of(this.documents);
    }

    /**
     * Returns the characters as the module API lists them.
     *
     * @return the id and the name of each
     */
    @NotNull
    public List<ListedDocument> listedCharacters() {
        return this.held().documents(NpcApi.CHARACTER).stream()
                .map(character -> new ListedDocument(NpcApi.CHARACTER, character.id(), character.name())).toList();
    }

    /**
     * Returns the services of the modules that are on.
     *
     * @return the services
     */
    @NotNull
    public Services services() {
        return Services.of(this.call(), this.definitions());
    }

    /**
     * Returns the services the modules that are on declare.
     *
     * @return the definitions, as a list of its own
     */
    @NotNull
    private List<ServiceDefinition<?>> definitions() {
        final List<ServiceDefinition<?>> definitions = new ArrayList<>();
        if (this.characters) {
            definitions.addAll(ModuleTester.of(NpcModule.class).definition().services());
            definitions.add(ServiceDefinition.of(TranslationApi.STRINGS, "1.0", call -> new Texts(this.texts)));
        }
        if (this.world) {
            definitions.addAll(ModuleTester.of(WorldModule.class).definition().services());
        }
        return definitions;
    }

    /**
     * Opens the story's service through the module's declaration.
     *
     * @return the service
     */
    @NotNull
    public StoryService story() {
        final List<ServiceDefinition<?>> definitions = this.definitions();
        definitions.addAll(ModuleTester.of(StoryModule.class).definition().services());
        return Services.of(this.call(), definitions).find(StoryApi.STORY_SERVICE).orElseThrow();
    }

    /**
     * Runs the module's check.
     *
     * @return the problems, in the order they are reported
     */
    @NotNull
    public List<Problem> problems() {
        final List<Problem> problems = new ArrayList<>();
        new StoryChecks().check(CheckContext.of("project", this.held(), this.services(), Extensions.none(),
                problems::add));
        return problems;
    }

    /**
     * Returns a call to a service.
     *
     * @return the call
     */
    @NotNull
    private ServiceCall call() {
        return ServiceCall.of("project", new ServiceCaller("person", StoryApi.ID), this.held());
    }

    /**
     * The rows of Translation somebody may read.
     *
     * @param rows the rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Texts(@NotNull List<StringInfo> rows) implements TranslationStrings {

        /**
         * Finds the rows with a key.
         *
         * @param key the key
         * @return the rows
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            return this.rows.stream().filter(row -> row.key().equals(key)).toList();
        }

        /**
         * Finds a row.
         *
         * @param table the table's id
         * @param entry the row's id
         * @return the row, if it can be read
         */
        @NotNull
        @Override
        public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
            return this.rows.stream().filter(row -> row.table().equals(table) && row.entry().equals(entry))
                    .findFirst();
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
