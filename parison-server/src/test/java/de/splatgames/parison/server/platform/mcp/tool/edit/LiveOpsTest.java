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


package de.splatgames.parison.server.platform.mcp.tool.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link LiveOps}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveOpsTest {

    /**
     * Reads expected payloads.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The map.
     */
    @NotNull
    private static final DocumentRef MAP = DocumentRef.of("019a0000-0000-7000-8000-000000000001");

    @Test
    @DisplayName("object edits become the live object operations with their payloads, in order")
    void objects() {
        final List<LiveOps.Batch> ops = LiveOps.of(List.of(
                new Edit.ObjectEdit(MAP, "props", "deco", "o1", Edit.ObjectAction.CREATE,
                        JSON.readTree("{\"x\":1,\"y\":2,\"kind\":\"bush\"}"), null),
                new Edit.ObjectEdit(MAP, "props", "deco", "o2", Edit.ObjectAction.UPDATE,
                        JSON.readTree("{\"kind\":\"rose\"}"), JSON.readTree("{\"kind\":\"bush\"}")),
                new Edit.ObjectEdit(MAP, "props", "deco", "o3", Edit.ObjectAction.MOVE,
                        JSON.readTree("{\"x\":5,\"y\":6}"), JSON.readTree("{\"x\":1,\"y\":1}")),
                new Edit.ObjectEdit(MAP, "props", "deco", "o4", Edit.ObjectAction.DELETE, null,
                        JSON.readTree("{\"x\":0,\"y\":0,\"kind\":\"rock\"}"))));

        assertThat(ops).extracting(batch -> batch.op().kind())
                .containsExactly("objects.create", "objects.update", "objects.move", "objects.delete");
        assertThat(ops).allSatisfy(batch -> assertThat(batch.edits()).isEqualTo(1));
        assertThat(same(ops.get(0).op().data())).isEqualTo(JSON.readTree("{\"part\":\"props\",\"layer\":\"deco\","
                + "\"id\":\"o1\",\"object\":{\"x\":1,\"y\":2,\"kind\":\"bush\"}}"));
        assertThat(same(ops.get(1).op().data())).isEqualTo(JSON.readTree("{\"part\":\"props\",\"layer\":\"deco\","
                + "\"id\":\"o2\",\"changes\":{\"kind\":\"rose\"},\"base\":{\"kind\":\"bush\"}}"));
        assertThat(same(ops.get(2).op().data())).isEqualTo(JSON.readTree("{\"part\":\"props\",\"layer\":\"deco\","
                + "\"id\":\"o3\",\"x\":5,\"y\":6,\"base\":{\"x\":1,\"y\":1}}"));
        assertThat(same(ops.get(3).op().data())).isEqualTo(JSON.readTree("{\"part\":\"props\",\"layer\":\"deco\","
                + "\"id\":\"o4\",\"base\":{\"x\":0,\"y\":0,\"kind\":\"rock\"}}"));
    }

    @Test
    @DisplayName("cells become grid.set per kind and layer after the objects, each with its base to expect")
    void cells() {
        final List<LiveOps.Batch> ops = LiveOps.of(List.of(
                new Edit.CellEdit(MAP, "tiles", "ground", 1, 2, 7, 9),
                new Edit.ObjectEdit(MAP, "props", "deco", "o1", Edit.ObjectAction.CREATE,
                        JSON.readTree("{\"x\":1,\"y\":2}"), null),
                new Edit.CellEdit(MAP, "tiles", "deco", -1, 0, 0, 4294967295L),
                new Edit.CellEdit(MAP, "tiles", "ground", 3, 4, 0, 1)));

        assertThat(ops).extracting(batch -> batch.op().kind())
                .containsExactly("objects.create", "grid.set", "grid.set");
        assertThat(same(ops.get(1).op().data())).isEqualTo(JSON.readTree(
                "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[1,2,9,3,4,1],\"expect\":[7,0]}"));
        assertThat(ops.get(1).edits()).isEqualTo(2);
        assertThat(same(ops.get(2).op().data())).isEqualTo(JSON.readTree(
                "{\"part\":\"tiles\",\"layer\":\"deco\",\"cells\":[-1,0,4294967295],\"expect\":[0]}"));
    }

    @Test
    @DisplayName("a layer of 4096 cells is one operation, of 4097 two")
    void cellLimit() {
        final List<Edit> cells = new ArrayList<>();
        for (int index = 0; index < LiveOps.MAX_CELLS; index++) {
            cells.add(new Edit.CellEdit(MAP, "tiles", "ground", index, 0, 0, 1));
        }
        assertThat(LiveOps.of(cells)).hasSize(1);
        cells.add(new Edit.CellEdit(MAP, "tiles", "ground", -5, 0, 0, 1));
        assertThat(LiveOps.of(cells)).extracting(LiveOps.Batch::edits).containsExactly(4096, 1);
    }

    @Test
    @DisplayName("path and document edits do not travel live")
    void refusesOtherEdits() {
        assertThatThrownBy(() -> LiveOps.of(List.of(new Edit.PathEdit(MAP, DocumentPath.parse("/title"), null,
                JSON.readTree("\"a\""))))).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Reads a value back from its text, so numbers compare by value whatever node type holds them.
     *
     * @param value the value
     * @return the value as parsed from its text
     */
    @NotNull
    private static JsonNode same(@NotNull final JsonNode value) {
        return JSON.readTree(value.toString());
    }
}
