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
package de.splatgames.parison.module.api.tool.edit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.Anchored;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Tests the cases of {@link Edit} and how {@link RecordedEdits} builds them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditTest {

    /**
     * The document of the edits.
     */
    private static final DocumentRef DOCUMENT = DocumentRef.of("doc");

    @Test
    @DisplayName("a path edit adds, changes or removes, and never targets the root or removes nothing")
    void pathEdits() {
        final DocumentPath path = DocumentPath.parse("/a");
        final StringNode text = StringNode.valueOf("x");

        assertThat(new Edit.PathEdit(DOCUMENT, path, null, text).intent()).isEqualTo(ToolIntent.ADD);
        assertThat(new Edit.PathEdit(DOCUMENT, path, text, text).intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(new Edit.PathEdit(DOCUMENT, path, text, null).intent()).isEqualTo(ToolIntent.DELETE);
        assertThatThrownBy(() -> new Edit.PathEdit(DOCUMENT, DocumentPath.ROOT, null, text))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Edit.PathEdit(DOCUMENT, path, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("A path edit at /a removes a value that was "
                        + "not there");
    }

    @Test
    @DisplayName("object edits carry the live operation's fields, copied, with a base wherever they replace")
    void objectEdits() {
        final RecordedEdits edits = new RecordedEdits();
        final ObjectNode changes = JsonNodeFactory.instance.objectNode().put("name", "Gate");
        final ObjectNode base = JsonNodeFactory.instance.objectNode().putNull("name");
        edits.objects(DOCUMENT, ObjectSet.kind("spawns", Spawn.class), "objects")
                .update("o1", changes, base)
                .move("o1", 3.5, 4, JsonNodeFactory.instance.objectNode().put("x", 1).put("y", 2))
                .delete("o1", base);
        changes.put("name", "changed afterwards");

        final Edit.ObjectEdit update = (Edit.ObjectEdit) edits.edits().getFirst();
        assertThat(update.content()).isEqualTo(JsonNodeFactory.instance.objectNode().put("name", "Gate"));
        assertThat(update.action().liveKind()).isEqualTo("objects.update");
        assertThat(edits.edits()).extracting(Edit::intent)
                .containsExactly(ToolIntent.CHANGE, ToolIntent.CHANGE, ToolIntent.DELETE);
        assertThat(((Edit.ObjectEdit) edits.edits().get(1)).content())
                .isEqualTo(JsonNodeFactory.instance.objectNode().put("x", 3.5).put("y", 4.0));
        assertThatThrownBy(() -> new Edit.ObjectEdit(DOCUMENT, "spawns", "objects", "o1", Edit.ObjectAction.CREATE,
                changes, base)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an update or move whose base does not name a property it sets is refused")
    void objectBaseNamesEveryWrittenProperty() {
        final ObjectNode changes = JsonNodeFactory.instance.objectNode().put("name", "Bot well");
        final ObjectNode other = JsonNodeFactory.instance.objectNode().put("x", 10);
        final RecordedEdits edits = new RecordedEdits();

        assertThatThrownBy(() -> new Edit.ObjectEdit(DOCUMENT, "spawns", "objects", "o1", Edit.ObjectAction.UPDATE,
                changes, other)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("\"name\"");
        assertThatThrownBy(() -> new Edit.ObjectEdit(DOCUMENT, "spawns", "objects", "o1", Edit.ObjectAction.UPDATE,
                changes, JsonNodeFactory.instance.objectNode())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> edits.objects(DOCUMENT, ObjectSet.kind("spawns", Spawn.class), "objects")
                .move("o1", 1, 2, other)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("\"y\"");
        assertThat(new Edit.ObjectEdit(DOCUMENT, "spawns", "objects", "o1", Edit.ObjectAction.UPDATE, changes,
                JsonNodeFactory.instance.objectNode().putNull("name")).base()).as("a property that was not set is "
                + "named with null").isNotNull();
    }

    @Test
    @DisplayName("cell edits hold unsigned 32-bit values and name their intent by base and value")
    void cellEdits() {
        final RecordedEdits edits = new RecordedEdits();
        edits.cells(DOCUMENT, Grid.kind("tiles"), "ground").paint(1, 2, 0, 7).paint(1, 2, 7, 0)
                .paint(-3, 4, 7, Edit.CellEdit.MAX_VALUE);

        assertThat(edits.edits()).extracting(Edit::intent)
                .containsExactly(ToolIntent.ADD, ToolIntent.DELETE, ToolIntent.CHANGE);
        assertThatThrownBy(() -> new Edit.CellEdit(DOCUMENT, "tiles", "ground", 0, 0, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Edit.CellEdit(DOCUMENT, "tiles", "ground", 0, 0, 0, 1L << 32))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("document edits fit their action")
    void documentEdits() {
        final RecordedEdits edits = new RecordedEdits();
        final DocumentType<String> type = DocumentType.of(ModuleId.of("acme.notes"), "note", String.class);
        edits.createDocument(type, null, "New", StringNode.valueOf("text")).renameDocument(DOCUMENT, 3, "Old")
                .moveDocument(DOCUMENT, 3, "f1").deleteDocument(DOCUMENT, 3)
                .createDocumentOnce(DOCUMENT, type, "f1", "Once", StringNode.valueOf("text"));

        assertThat(edits.edits()).extracting(Edit::intent).containsExactly(ToolIntent.ADD, ToolIntent.CHANGE,
                ToolIntent.CHANGE, ToolIntent.DELETE, ToolIntent.ADD);
        assertThatThrownBy(() -> new Edit.DocumentEdit(Edit.DocumentAction.CREATE_ONCE, null, 0, type, null, "x",
                StringNode.valueOf("text"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> edits.deleteDocument(DOCUMENT, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Edit.DocumentEdit(Edit.DocumentAction.DELETE, DOCUMENT, 2, null, null, "x",
                null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Edit.DocumentEdit(Edit.DocumentAction.RENAME, DOCUMENT, 2, null, "f", "x",
                null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(edits.suggested()).isFalse();
    }

    /**
     * An object of the test's object kind.
     *
     * @param x the horizontal position
     * @param y the vertical position
     */
    public record Spawn(double x, double y) implements Anchored {
    }

    @Test
    @DisplayName("a document to follow is no edit: it is kept apart, once, and cannot be changed afterwards")
    void follows() {
        final RecordedEdits edits = new RecordedEdits();
        final DocumentRef owner = DocumentRef.of("owner");
        assertThat(edits.follow(owner).follow(owner)).isSameAs(edits);
        assertThat(edits.followed()).containsExactly(owner);
        assertThat(edits.edits()).isEmpty();
        assertThatThrownBy(() -> edits.followed().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> edits.follow(null)).isInstanceOf(NullPointerException.class);
    }
}
