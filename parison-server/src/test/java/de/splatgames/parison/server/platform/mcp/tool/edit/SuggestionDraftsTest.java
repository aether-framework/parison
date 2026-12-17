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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.content.document.guard.EditSources;
import de.splatgames.parison.server.content.suggestion.kind.SuggestionShapes;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.identity.agent.policy.Routing;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

/**
 * Tests {@link SuggestionDrafts}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SuggestionDraftsTest {

    /**
     * Reads expected values.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The project.
     */
    @NotNull
    private static final UUID PROJECT = UUID.fromString("019a0000-0000-7000-8000-00000000000a");

    /**
     * The document.
     */
    @NotNull
    private static final UUID DOCUMENT = UUID.fromString("019a0000-0000-7000-8000-00000000000b");

    @Test
    @DisplayName("a path edit proposes its value against its base; a removal proposes no value, not JSON null")
    void paths() {
        final List<SuggestionDraft> drafts = SuggestionDrafts.of(PROJECT, List.of(
                routed(new Edit.PathEdit(ref(), DocumentPath.parse("/title"), JSON.readTree("\"Old\""),
                        JSON.readTree("\"New\""))),
                routed(new Edit.PathEdit(ref(), DocumentPath.parse("/note"), JSON.readTree("\"x\""), null))));

        assertThat(drafts).hasSize(2);
        assertThat(drafts.get(0).kind()).isEqualTo(SuggestionKind.PATH);
        assertThat(drafts.get(0).documentId()).isEqualTo(DOCUMENT);
        assertThat(same(drafts.get(0).target())).isEqualTo(JSON.readTree("{\"path\":\"/title\"}"));
        assertThat(same(drafts.get(0).base())).isEqualTo(JSON.readTree("\"Old\""));
        assertThat(same(drafts.get(0).proposed())).isEqualTo(JSON.readTree("\"New\""));
        assertThat(drafts.get(1).proposed()).isEqualTo(MissingNode.getInstance());
        assertThat(drafts.get(1).proposed().isNull()).isFalse();
    }

    @Test
    @DisplayName("an object edit proposes its live operation and names the object")
    void objects() {
        final SuggestionDraft draft = SuggestionDrafts.of(PROJECT, List.of(routed(new Edit.ObjectEdit(ref(), "props",
                "deco", "o2", Edit.ObjectAction.UPDATE, JSON.readTree("{\"kind\":\"rose\"}"),
                JSON.readTree("{\"kind\":\"bush\"}"))))).getFirst();

        assertThat(draft.kind()).isEqualTo(SuggestionKind.OBJECT);
        assertThat(same(draft.target()))
                .isEqualTo(JSON.readTree("{\"part\":\"props\",\"layer\":\"deco\",\"id\":\"o2\"}"));
        assertThat(same(draft.base())).isEqualTo(JSON.readTree("{\"kind\":\"bush\"}"));
        assertThat(same(draft.proposed())).isEqualTo(JSON.readTree("{\"kind\":\"objects.update\",\"data\":{\"part\":"
                + "\"props\",\"layer\":\"deco\",\"id\":\"o2\",\"changes\":{\"kind\":\"rose\"},\"base\":{\"kind\":"
                + "\"bush\"}}}"));
    }

    @Test
    @DisplayName("every draft of a call carries its reason, and an object draft names the object Parison knows")
    void reasonAndName() {
        final List<SuggestionDraft> drafts = SuggestionDrafts.of(PROJECT, List.of(
                routed(new Edit.PathEdit(ref(), DocumentPath.parse("/title"), JSON.readTree("\"Old\""),
                        JSON.readTree("\"New\""))),
                routed(new Edit.ObjectEdit(ref(), "objects", "deco", "o2", Edit.ObjectAction.MOVE,
                        JSON.readTree("{\"x\":5,\"y\":6}"), JSON.readTree("{\"x\":1,\"y\":2}"))),
                routed(new Edit.ObjectEdit(ref(), "objects", "deco", "o3", Edit.ObjectAction.MOVE,
                        JSON.readTree("{\"x\":5,\"y\":6}"), JSON.readTree("{\"x\":1,\"y\":2}"))),
                routed(new Edit.CellEdit(ref(), "tiles", "ground", 3, 5, 0, 7)),
                routed(new Edit.DocumentEdit(Edit.DocumentAction.RENAME, ref(), 3, null, null, "Verse", null))),
                "Typos in the German greeting", Map.of(SuggestionDrafts.objectKey(DOCUMENT, "objects", "deco", "o2"),
                        "House B"));

        assertThat(drafts).hasSize(5).allSatisfy(draft -> assertThat(draft.reason())
                .isEqualTo("Typos in the German greeting"));
        assertThat(drafts.get(1).target().path("name").asString()).isEqualTo("House B");
        assertThat(drafts.get(2).target().has("name")).as("an object the index does not name").isFalse();
        assertThat(SuggestionDrafts.of(PROJECT, List.of(routed(new Edit.PathEdit(ref(), DocumentPath.parse("/a"),
                null, JSON.readTree("1"))))).getFirst().reason()).isNull();
    }

    @Test
    @DisplayName("cells become one suggestion per 32 by 32 chunk in chunk-local coordinates, negatives included")
    void cellsPerChunk() {
        final List<SuggestionDraft> drafts = SuggestionDrafts.of(PROJECT, List.of(
                routed(new Edit.CellEdit(ref(), "tiles", "ground", 31, 0, 0, 5)),
                routed(new Edit.CellEdit(ref(), "tiles", "ground", 32, 0, 1, 6)),
                routed(new Edit.CellEdit(ref(), "tiles", "ground", 0, 31, 2, 7)),
                routed(new Edit.CellEdit(ref(), "tiles", "ground", -1, -33, 3, 8))));

        assertThat(drafts).extracting(SuggestionDraft::target).containsExactly(
                JSON.readTree("{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":0,\"y\":0}"),
                JSON.readTree("{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":1,\"y\":0}"),
                JSON.readTree("{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":-1,\"y\":-2}"));
        assertThat(same(drafts.get(0).base())).isEqualTo(JSON.readTree("[31,0,0,0,31,2]"));
        assertThat(same(drafts.get(0).proposed())).isEqualTo(JSON.readTree("[31,0,5,0,31,7]"));
        assertThat(same(drafts.get(1).proposed())).isEqualTo(JSON.readTree("[0,0,6]"));
        assertThat(same(drafts.get(2).base())).isEqualTo(JSON.readTree("[31,31,3]"));
        assertThat(drafts).allSatisfy(draft -> assertThat(draft.kind()).isEqualTo(SuggestionKind.CELLS));
    }

    @Test
    @DisplayName("document edits propose their action; a creation names no document and no version")
    void documents() {
        final DocumentType<String> type = DocumentType.of(ModuleId.of("acme.shelf"), "notes", String.class);
        final List<SuggestionDraft> drafts = SuggestionDrafts.of(PROJECT, List.of(
                routed(new Edit.DocumentEdit(Edit.DocumentAction.CREATE, null, 0, type, null, "Lines",
                        JSON.readTree("{\"lines\":[]}"))),
                routed(new Edit.DocumentEdit(Edit.DocumentAction.RENAME, ref(), 3, null, null, "Verse", null)),
                routed(new Edit.DocumentEdit(Edit.DocumentAction.DELETE, ref(), 4, null, null, null, null))));

        assertThat(drafts.get(0).documentId()).isNull();
        assertThat(drafts.get(0).base()).isNull();
        assertThat(same(drafts.get(0).target())).isEqualTo(JSON.readTree("{\"action\":\"create\"}"));
        assertThat(same(drafts.get(0).proposed())).isEqualTo(JSON.readTree(
                "{\"type\":\"acme.shelf:notes\",\"folder\":null,\"name\":\"Lines\",\"content\":{\"lines\":[]}}"));
        assertThat(same(drafts.get(1).base())).isEqualTo(JSON.readTree("{\"version\":3}"));
        assertThat(same(drafts.get(1).proposed())).isEqualTo(JSON.readTree("{\"name\":\"Verse\"}"));
        assertThat(same(drafts.get(2).proposed())).isEqualTo(JSON.readTree("{}"));
        assertThat(drafts.get(2).documentId()).isEqualTo(DOCUMENT);
    }

    @Test
    @DisplayName("a creation with an id the module chose proposes that id, so the accepted document keeps it")
    void chosenId() {
        final DocumentType<String> type = DocumentType.of(ModuleId.of("acme.shelf"), "notes", String.class);
        final SuggestionDraft draft = SuggestionDrafts.of(PROJECT, List.of(routed(new Edit.DocumentEdit(
                Edit.DocumentAction.CREATE, ref(), 0, type, null, "Lines", JSON.readTree("{\"lines\":[]}")))))
                .getFirst();

        assertThat(draft.documentId()).isNull();
        assertThat(draft.proposed().path("id").asString()).isEqualTo(DOCUMENT.toString());
    }

    @Test
    @DisplayName("a value suggestion names the module whose action made it, to judge its acceptance as that module's")
    void producingModule() {
        final SuggestionDraft made = EditSources.call(EditSource.of(ModuleId.of("acme.shelf")), () ->
                SuggestionDrafts.of(PROJECT, List.of(routed(new Edit.PathEdit(ref(), DocumentPath.parse("/a"),
                        null, JSON.readTree("1"))))).getFirst());
        final SuggestionDraft direct = SuggestionDrafts.of(PROJECT, List.of(routed(new Edit.PathEdit(ref(),
                DocumentPath.parse("/a"), null, JSON.readTree("1"))))).getFirst();

        assertThat(made.target().path("module").asString()).isEqualTo("acme.shelf");
        assertThat(direct.target().has("module")).isFalse();
    }

    @Test
    @DisplayName("the chosen id and the producing module survive the canonical shape every suggestion is stored in")
    void canonicalKeepsIdAndModule() {
        final DocumentType<String> type = DocumentType.of(ModuleId.of("acme.shelf"), "notes", String.class);
        final SuggestionDraft created = SuggestionShapes.canonical(SuggestionDrafts.of(PROJECT, List.of(routed(
                new Edit.DocumentEdit(Edit.DocumentAction.CREATE, ref(), 0, type, null, "Lines",
                        JSON.readTree("{\"lines\":[]}"))))).getFirst());
        final SuggestionDraft made = SuggestionShapes.canonical(EditSources.call(EditSource.of(ModuleId.of(
                "acme.shelf")), () -> SuggestionDrafts.of(PROJECT, List.of(routed(new Edit.PathEdit(ref(),
                DocumentPath.parse("/a"), null, JSON.readTree("1"))))).getFirst()));
        final SuggestionDraft direct = SuggestionShapes.canonical(SuggestionDrafts.of(PROJECT, List.of(routed(
                new Edit.PathEdit(ref(), DocumentPath.parse("/a"), null, JSON.readTree("1"))))).getFirst());

        assertThat(created.proposed().path("id").asString()).isEqualTo(DOCUMENT.toString());
        assertThat(made.target().path("module").asString()).isEqualTo("acme.shelf");
        assertThat(direct.target().has("module")).isFalse();
    }

    @Test
    @DisplayName("a chosen id that is no id, or a module that is no module id, is refused by the canonical shape")
    void canonicalRefusesBadIdAndModule() {
        final SuggestionDraft badId = new SuggestionDraft(PROJECT, null, SuggestionKind.DOCUMENT,
                JSON.readTree("{\"action\":\"create\"}"), null, JSON.readTree(
                "{\"type\":\"acme.shelf:notes\",\"name\":\"L\",\"content\":{},\"id\":\"not-an-id\"}"), null);
        final SuggestionDraft badModule = new SuggestionDraft(PROJECT, DOCUMENT, SuggestionKind.PATH,
                JSON.readTree("{\"path\":\"/a\",\"module\":\"Not A Module\"}"), null, JSON.readTree("1"), null);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SuggestionShapes.canonical(badId));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SuggestionShapes.canonical(badModule));
    }

    /**
     * Returns the document's reference.
     *
     * @return the reference
     */
    @NotNull
    private static DocumentRef ref() {
        return DocumentRef.of(DOCUMENT.toString());
    }

    /**
     * Routes an edit to be suggested on the document.
     *
     * @param edit the edit
     * @return the routed edit
     */
    @NotNull
    private static RoutedEdit routed(@NotNull final Edit edit) {
        return new RoutedEdit(edit, new DocumentPlace(PROJECT, DOCUMENT, "acme.shelf", "notes", null),
                Action.CHANGE, Routing.SUGGEST);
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
