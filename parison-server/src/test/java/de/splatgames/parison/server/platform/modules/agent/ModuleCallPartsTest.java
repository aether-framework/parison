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
package de.splatgames.parison.server.platform.modules.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Reads the parts of a large board through the documents a call's module code sees, on a real database: more parts
 * than one index page and more than one read holds, of several layers, so the reader must page the index, read in
 * batches, and keep exactly one layer.
 *
 * <p>The reader stands on {@code DocumentService}, which needs the database, its transactions and the installed
 * modules, so this test runs the server; the narrowing by the actor's access is tested without it in
 * {@link CappedDocumentsTest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ModuleCallPartsTest {

    /**
     * The directory with the fixture module jars.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * The parts of the ground layer: more than one index page of 4,096 and than one read of 2,048 keys.
     */
    private static final int GROUND = 4500;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The opener of calls under test.
     */
    @Autowired
    private ModuleCallService calls;

    /**
     * Finds the test person.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads documents as a person may, to compare the head read with.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @Test
    @DisplayName("reads every part of one layer of a large board, page by page and batch by batch, and no other, and "
            + "its head alone")
    void readsALargeLayer() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String username = "pages" + UUID.randomUUID().toString().substring(0, 8);
        final HttpTestClient owner = admin.createUser(this.port, username);
        final String project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Pages " + username))).location();
        assertThat(owner.send("PUT", project + "/modules/" + ContributorFixture.ID, null).status()).isEqualTo(200);
        final HttpTestClient.Answer created = owner.send("POST", project + "/documents", HttpTestClient.json(Map.of(
                "module", ContributorFixture.ID, "type", "board", "name", "Large")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String board = created.location();
        final List<String> keys = new ArrayList<>();
        for (int index = 0; index < GROUND; index++) {
            keys.add("cells/ground/" + index);
        }
        keys.add("cells/groun/0");
        keys.add("cells/ground-x/0");
        keys.add("cells/groundwater/0");
        keys.add("cells/top/0");
        for (int start = 0; start < keys.size(); start += 1000) {
            final List<Map<String, Object>> changes = new ArrayList<>();
            for (final String key : keys.subList(start, Math.min(keys.size(), start + 1000))) {
                final Map<String, Object> change = new LinkedHashMap<>();
                change.put("key", key);
                change.put("content", Map.of("values", List.of(key.hashCode())));
                change.put("baseRevision", 0);
                changes.add(change);
            }
            final HttpTestClient.Answer saved = owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of(
                    "dataVersion", 2, "parts", changes)));
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        }
        final UserEntity person = this.users.findByUsername(username).orElseThrow();
        final UUID projectId = UUID.fromString(project.substring(project.lastIndexOf('/') + 1));
        final UUID boardId = UUID.fromString(board.substring(board.lastIndexOf('/') + 1));

        final List<Map.Entry<String, JsonNode>> ground = this.calls.personDocuments(projectId, person)
                .parts(boardId, "cells/ground/");

        assertThat(ground).hasSize(GROUND);
        assertThat(ground).extracting(Map.Entry::getKey).isSorted().allMatch(key -> key.startsWith("cells/ground/"));
        assertThat(ground).extracting(Map.Entry::getKey).doesNotHaveDuplicates();
        assertThat(ground.getFirst().getValue().get("values").get(0).intValue())
                .isEqualTo(ground.getFirst().getKey().hashCode());
        assertThat(this.calls.personDocuments(projectId, person).parts(boardId, "cells/top/"))
                .extracting(Map.Entry::getKey).containsExactly("cells/top/0");
        assertThat(this.calls.personDocuments(projectId, person).parts(boardId, "cells/none/")).isEmpty();
        final JsonNode head = this.calls.personDocuments(projectId, person).head(boardId);
        assertThat(head.isObject()).as(head.toString()).isTrue();
        assertThat(head.has("parts")).isFalse();
        assertThat(head).isEqualTo(PartedStorage.headOf(this.documents.read(projectId, boardId, person, true)
                .content()));
    }
}
