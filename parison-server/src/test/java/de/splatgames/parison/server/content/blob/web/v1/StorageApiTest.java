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

package de.splatgames.parison.server.content.blob.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Tells owners and administrators of a project how much stored content it uses, over real HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class StorageApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Stores content and records its use, as the files of a project will.
     */
    @Autowired
    private BlobService blobs;

    @Test
    @DisplayName("the owner sees the usage of the project; an editor is refused and somebody else finds nothing")
    void reportsUsage() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient owner = admin.createUser(this.port, "ines" + run);
        final HttpTestClient editor = admin.createUser(this.port, "emil" + run);
        final HttpTestClient stranger = admin.createUser(this.port, "sami" + run);
        final String project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Usage")))
                .location();
        owner.send("PUT", project + "/members/emil" + run, HttpTestClient.json(Map.of("role", "EDITOR")));
        final UUID projectId = UUID.fromString(project.substring(project.lastIndexOf('/') + 1));

        assertThat(owner.send("GET", project + "/storage", null).body()).isEqualTo("{\"bytes\":0,\"contents\":0}");
        final BlobService.Blob blob = this.blobs.store(new ByteArrayInputStream(("sheet " + run)
                .getBytes(StandardCharsets.UTF_8)));
        this.blobs.use(projectId, "file-revision", UUID.randomUUID(), blob.hash());

        assertThat(owner.send("GET", project + "/storage", null).body()).isEqualTo("{\"bytes\":12,\"contents\":1}");
        assertThat(admin.send("GET", project + "/storage", null).status()).isEqualTo(200);
        assertThat(editor.send("GET", project + "/storage", null).status()).isEqualTo(403);
        assertThat(stranger.send("GET", project + "/storage", null).status()).isEqualTo(404);
    }
}
