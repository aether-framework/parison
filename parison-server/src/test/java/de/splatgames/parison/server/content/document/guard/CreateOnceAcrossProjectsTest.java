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

package de.splatgames.parison.server.content.document.guard;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.document.guard.lingo.LingoModule;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A creation under an id that another project's document has answers like any creation and makes nothing, so it tells
 * a person nothing about the other project and cannot touch its document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CreateOnceAcrossProjectsTest extends LingoServer {

    /**
     * The document service.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Creates the test class.
     */
    CreateOnceAcrossProjectsTest() {
        // JUnit instantiates it.
    }

    @Test
    @DisplayName("an id of a document in another project is no error, makes no document and leaves the other alone")
    void answersLikeAnyCreation() {
        this.start();
        final String path = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Elsewhere " + this.run))).location();
        this.owner.send("PUT", path + "/modules/" + LingoModule.ID.value(), null);
        final UUID elsewhere = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        final DocumentEntity theirs = this.documents.create(elsewhere, LingoModule.ID.value(), "table", "Theirs",
                this.olga());

        this.documents.createOnce(this.projectId, theirs.id(), null, LingoModule.ID.value(), "table", "Mine",
                content(table("Mine")), this.olga());

        assertThat(this.documents.list(this.projectId, this.olga())).extracting(DocumentEntity::id)
                .doesNotContain(theirs.id());
        assertThat(this.documents.list(elsewhere, this.olga())).extracting(DocumentEntity::id)
                .containsExactly(theirs.id());
        assertThat(this.documents.list(elsewhere, this.olga())).extracting(DocumentEntity::name)
                .containsExactly("Theirs");
    }
}
