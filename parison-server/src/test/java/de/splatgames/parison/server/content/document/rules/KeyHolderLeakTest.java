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
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.keyed.KeyedModule;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * A key another document holds is refused, and the refusal names that document only to a writer who may read it: a
 * writer who cannot see the holder learns that the key is taken, never which document holds it or what it is called.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyHolderLeakTest extends KeyedServer {

    /**
     * The name of the card in the folder the editor does not see.
     */
    @NotNull
    private static final String HIDDEN_NAME = "Hidden heir of the crown";

    /**
     * The card in the restricted folder, holding the key {@code k1}.
     */
    private DocumentEntity hidden;

    /**
     * Creates the test; Spring and {@link #prepare()} set the fields.
     */
    KeyHolderLeakTest() {
        // The fields are set by Spring and by prepare().
    }

    /**
     * Starts a project with an editor and a card in a folder only the owner sees.
     */
    @BeforeEach
    void prepare() {
        this.start();
        final String project = "/api/v1/projects/" + this.projectId;
        assertThat(this.admin.createUser(this.port, "emil" + this.run)).isNotNull();
        assertThat(this.owner.send("PUT", project + "/members/emil" + this.run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final HttpTestClient.Answer folder = this.owner.send("POST", project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String folderId = folder.tree().get("id").stringValue();
        final String access = project + "/folders/" + folderId + "/access";
        final long version = this.owner.send("GET", access, null).tree().get("folder").get("version").longValue();
        final HttpTestClient.Answer restricted = this.owner.send("PUT", access, HttpTestClient.json(Map.of(
                "view", Map.of("restricted", true, "people", List.of("kira" + this.run)), "version", version)));
        assertThat(restricted.status()).as(restricted.body()).isEqualTo(200);
        this.hidden = this.documents.createWithContent(this.projectId, null, UUID.fromString(folderId),
                KeyedModule.ID.value(), KeyedModule.CARDS.name(), HIDDEN_NAME, 1,
                content(new KeyedModule.Card("k1", List.of(), "secret")), this.kira());
    }

    /**
     * Returns the editor who does not see the restricted folder.
     *
     * @return the editor
     */
    @NotNull
    private UserEntity emil() {
        return this.users.findByUsername("emil" + this.run).orElseThrow();
    }

    /**
     * A writer who cannot read the holder is refused without its id or name, in the message and in the listed keys.
     */
    @Test
    @DisplayName("a refusal never names a holder the writer cannot see")
    void aHiddenHolderStaysHidden() {
        final ApiException refused = catchThrowableOfType(ApiException.class, () -> this.documents.createWithContent(
                this.projectId, KeyedModule.ID.value(), KeyedModule.CARDS.name(), "Mine", 1,
                content(new KeyedModule.Card("k1", List.of(), "mine")), this.emil()));
        assertThat(refused).as("the key is taken").isNotNull();
        assertThat(refused.status()).isEqualTo(HttpStatus.CONFLICT);
        final String everything = refused.getMessage() + " " + refused.properties();
        assertThat(everything).as("the refusal reveals the hidden holder")
                .doesNotContain(HIDDEN_NAME)
                .doesNotContain(this.hidden.id().toString());
        assertThat(refused.properties()).containsKey(DocumentKeys.TAKEN);
        assertThat(refused.properties().get(DocumentKeys.TAKEN).toString()).contains("k1");
    }

    /**
     * The same refusal names the holder to a writer who may read it.
     */
    @Test
    @DisplayName("a refusal names a holder the writer sees")
    void aSeenHolderIsNamed() {
        final ApiException refused = refusedFor(() -> this.documents.createWithContent(this.projectId,
                KeyedModule.ID.value(), KeyedModule.CARDS.name(), "Mine", 1,
                content(new KeyedModule.Card("k1", List.of(), "mine")), this.kira()), HIDDEN_NAME);
        assertThat(refused.properties().get(DocumentKeys.TAKEN).toString())
                .contains(this.hidden.id().toString());
    }
}
