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

package de.splatgames.parison.server.content.document.rules;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.keyed.KeyedModule;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * A second document of a type a project holds once is refused through the real create endpoint with a typed problem
 * and a sentence for a person: the type's display name, never its id, and the name of the document the project has.
 * The module list tells clients which types a project holds once, so they can say so before anyone submits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OnePerProjectRefusalTest extends KeyedServer {

    /**
     * The problem type of the refusal.
     */
    @NotNull
    private static final String ONE_PER_PROJECT = "urn:parison:problem:one-per-project";

    /**
     * The project's documents path.
     */
    private String documentsPath;

    /**
     * Creates the test; Spring and {@link #prepare()} set the fields.
     */
    OnePerProjectRefusalTest() {
        // The fields are set by Spring and by prepare().
    }

    /**
     * Starts a project and lists its documents, which creates its one almanac.
     */
    @BeforeEach
    void prepare() {
        this.start();
        this.documentsPath = "/api/v1/projects/" + this.projectId + "/documents";
        assertThat(this.owner.send("GET", this.documentsPath, null).status()).isEqualTo(200);
        assertThat(this.live(KeyedModule.ALMANACS.name())).hasSize(1);
    }

    @Test
    @DisplayName("a second almanac is refused with the type's display name and the existing document's name")
    void aSecondOneIsRefusedInWords() {
        final UUID almanac = this.live(KeyedModule.ALMANACS.name()).getFirst();

        final HttpTestClient.Answer refused = this.createAlmanac("Second");

        assertThat(refused.status()).isEqualTo(409);
        final JsonNode problem = refused.tree();
        assertThat(problem.get("type").stringValue()).isEqualTo(ONE_PER_PROJECT);
        assertThat(refused.detail()).isEqualTo("A project has only one Almanac, and this project has one already: "
                + "\"Almanac\". Nothing was saved.");
        assertThat(refused.detail()).doesNotContain(KeyedModule.ID.value()).doesNotContain(":almanac");
        assertThat(problem.get(DocumentKeys.TAKEN)).hasSize(1);
        final JsonNode holder = problem.get(DocumentKeys.TAKEN).get(0);
        assertThat(holder.get("document").stringValue()).isEqualTo(almanac.toString());
        assertThat(holder.get("documentName").stringValue()).isEqualTo("Almanac");
        assertThat(holder.get("inTrash").booleanValue()).isFalse();
        assertThat(this.live(KeyedModule.ALMANACS.name())).containsExactly(almanac);
    }

    @Test
    @DisplayName("an almanac in the trash still holds the place, and the refusal says it is in the trash")
    void theTrashKeepsThePlaceInWords() {
        final UUID almanac = this.live(KeyedModule.ALMANACS.name()).getFirst();
        final DocumentEntity entity = this.documents.read(this.projectId, almanac, this.kira()).document();
        this.documents.delete(this.projectId, almanac, entity.version(), this.kira());

        final HttpTestClient.Answer refused = this.createAlmanac("Second");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo(ONE_PER_PROJECT);
        assertThat(refused.detail()).isEqualTo("A project has only one Almanac, and this project's is in the trash: "
                + "\"Almanac\". It keeps its place until the trash is emptied. Nothing was saved.");
        assertThat(refused.tree().get(DocumentKeys.TAKEN).get(0).get("inTrash").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("the module list marks the types a project holds once and those modules name, and only those")
    void theModuleListMarksOnePerProject() {
        final JsonNode modules = this.owner.send("GET", "/api/v1/modules", null).tree();
        JsonNode keyed = null;
        for (final JsonNode module : modules) {
            if (KeyedModule.ID.value().equals(module.path("id").asString(""))) {
                keyed = module;
            }
        }
        assertThat(keyed).as("the keyed module is listed").isNotNull();
        final Map<String, Boolean> once = new TreeMap<>();
        for (final JsonNode type : keyed.get("documents")) {
            once.put(type.get("name").stringValue(), type.path("onePerProject").asBoolean(false));
        }
        assertThat(once).containsEntry(KeyedModule.ALMANACS.name(), true)
                .containsEntry(KeyedModule.CARDS.name(), false)
                .containsEntry(KeyedModule.DECKS.name(), false);
        final Map<String, Boolean> after = new TreeMap<>();
        for (final JsonNode type : keyed.get("documents")) {
            after.put(type.get("name").stringValue(), type.path("namedAfterModules").asBoolean(false));
        }
        assertThat(after).containsEntry(KeyedModule.DECKS.name(), true)
                .containsEntry(KeyedModule.ALMANACS.name(), false)
                .containsEntry(KeyedModule.CARDS.name(), false);
    }

    /**
     * Asks the create endpoint for an almanac.
     *
     * @param name the new document's name
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer createAlmanac(@NotNull final String name) {
        return this.owner.send("POST", this.documentsPath, HttpTestClient.json(Map.of("module",
                KeyedModule.ID.value(), "type", KeyedModule.ALMANACS.name(), "name", name)));
    }
}
