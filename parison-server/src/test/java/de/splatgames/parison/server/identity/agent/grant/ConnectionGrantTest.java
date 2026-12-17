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

package de.splatgames.parison.server.identity.agent.grant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the stored form of a connection's grant: canonical records, the JSON its codec writes and reads back, and
 * the ids it refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConnectionGrantTest {

    /**
     * Reads JSON text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A project id.
     */
    private static final String PROJECT_A = "00000000-0000-0000-0000-00000000000a";

    /**
     * Another project id, sorting before {@link #PROJECT_A}.
     */
    private static final String PROJECT_B = "00000000-0000-0000-0000-000000000001";

    /**
     * A folder id.
     */
    private static final String FOLDER_1 = "00000000-0000-0000-0000-0000000000f1";

    /**
     * Another folder id.
     */
    private static final String FOLDER_2 = "00000000-0000-0000-0000-0000000000f2";

    @Test
    @DisplayName("encodes a grant as canonical JSON, whatever order its parts were given in")
    void encodesCanonically() {
        final ConnectionGrant grant = new ConnectionGrant(List.of(
                new ProjectGrant(PROJECT_A, Optional.of(List.of(FOLDER_2, FOLDER_1, FOLDER_2)), Optional.empty(),
                        Map.of("translation", new ModuleGrant(List.of("table", "glossary", "table"),
                                List.of(Action.CHANGE, Action.READ, Action.CHANGE),
                                Map.of("language", List.of("ja", "de")), true)), true),
                new ProjectGrant(PROJECT_B, Optional.empty(), Optional.empty(), Map.of(), false)));

        assertThat(encode(grant).toString()).isEqualTo("{\"projects\":["
                + "{\"projectId\":\"" + PROJECT_B + "\",\"modules\":{},\"newWriteTools\":false},"
                + "{\"projectId\":\"" + PROJECT_A + "\",\"folders\":[\"" + FOLDER_1 + "\",\"" + FOLDER_2 + "\"],"
                + "\"modules\":{\"translation\":{\"types\":[\"glossary\",\"table\"],\"actions\":[\"READ\",\"CHANGE\"],"
                + "\"scopes\":{\"language\":[\"de\",\"ja\"]},\"suggest\":true}},\"newWriteTools\":true}]}");
    }

    @Test
    @DisplayName("reads back what it writes, and reads absent folders and documents as everything")
    void roundTrips() {
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(PROJECT_A,
                Optional.of(List.of(FOLDER_1)), Optional.of(List.of()),
                Map.of("map", new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false)), false)));

        assertThat(decode(encode(grant))).isEqualTo(grant);
        final ConnectionGrant minimal = decode(MAPPER.readTree("{\"projects\":[{\"projectId\":\"" + PROJECT_A
                + "\",\"modules\":{},\"newWriteTools\":false}]}"));
        assertThat(minimal.projects().getFirst().folderIds()).isEmpty();
        assertThat(minimal.projects().getFirst().documentIds()).isEmpty();
        assertThat(decode(encode(ConnectionGrant.none()))).isEqualTo(ConnectionGrant.none());
    }

    @Test
    @DisplayName("offers ids and lookups typed")
    void typedViews() {
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(PROJECT_A,
                Optional.of(List.of(FOLDER_1)), Optional.empty(),
                Map.of("map", new ModuleGrant(List.of("tilemap"), List.of(Action.READ), Map.of(), false)), false)));

        final ProjectGrant project = grant.project(UUID.fromString(PROJECT_A)).orElseThrow();
        assertThat(project.project()).isEqualTo(UUID.fromString(PROJECT_A));
        assertThat(project.folderIds()).hasValue(Set.of(UUID.fromString(FOLDER_1)));
        assertThat(grant.project(UUID.fromString(PROJECT_B))).isEmpty();
        final ModuleGrant module = project.modules().get("map");
        assertThat(module.reaches("tilemap")).isTrue();
        assertThat(module.reaches("tileset")).isFalse();
        assertThat(module.allows(Action.READ)).isTrue();
        assertThat(module.allows(Action.DELETE)).isFalse();
        assertThat(new ModuleGrant(List.of(), List.of(), Map.of(), false).reaches("anything")).isTrue();
    }

    @Test
    @DisplayName("refuses ids that are not canonical and projects granted twice")
    void refusesBadIds() {
        assertThatThrownBy(() -> new ProjectGrant("not-an-id", Optional.empty(), Optional.empty(), Map.of(), false))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The project \"not-an-id\" is not an id");
        assertThatThrownBy(() -> new ProjectGrant(PROJECT_A.toUpperCase(Locale.ROOT), Optional.empty(),
                Optional.empty(), Map.of(), false)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not written as " + PROJECT_A);
        assertThatThrownBy(() -> new ProjectGrant(PROJECT_A, Optional.of(List.of("x")), Optional.empty(), Map.of(),
                false)).isInstanceOf(IllegalArgumentException.class).hasMessage("The folder \"x\" is not an id");
        final ProjectGrant project = new ProjectGrant(PROJECT_A, Optional.empty(), Optional.empty(), Map.of(), false);
        assertThatThrownBy(() -> new ConnectionGrant(List.of(project, project)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The project " + PROJECT_A
                        + " is granted twice");
        assertThat(ConnectionGrant.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree("{\"projects\":[{\"projectId\":"
                + "\"x\",\"modules\":{},\"newWriteTools\":false}]}")).error()).isPresent();
    }

    /**
     * Encodes a grant.
     *
     * @param grant the grant
     * @return its JSON
     */
    @NotNull
    private static JsonNode encode(@NotNull final ConnectionGrant grant) {
        return ConnectionGrant.CODEC.encodeStart(JsonNodeOps.INSTANCE, grant).getOrThrow(AssertionError::new);
    }

    /**
     * Decodes a grant.
     *
     * @param json its JSON
     * @return the grant
     */
    @NotNull
    private static ConnectionGrant decode(@NotNull final JsonNode json) {
        return ConnectionGrant.CODEC.parse(JsonNodeOps.INSTANCE, json).getOrThrow(AssertionError::new);
    }
}
