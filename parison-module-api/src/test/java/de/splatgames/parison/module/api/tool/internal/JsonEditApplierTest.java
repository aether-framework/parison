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

package de.splatgames.parison.module.api.tool.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link JsonEditApplier} case by case: paths, objects, cells and documents, applied, already there and
 * refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonEditApplierTest {

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The glossary.
     */
    @NotNull
    private static final DocumentRef GLOSSARY = DocumentRef.of("g1");

    /**
     * The plot, stored in parts.
     */
    @NotNull
    private static final DocumentRef PLOT = DocumentRef.of("plot");

    /**
     * An object id.
     */
    @NotNull
    private static final String WELL = "019a0000-0000-7000-8000-000000000001";

    /**
     * Knows that {@link #PLOT} is stored in parts.
     */
    @NotNull
    private static final JsonEditApplier APPLIER = new JsonEditApplier(new PartedContext(PLOT, "new-"));

    /**
     * Parses JSON.
     *
     * @param text the JSON text
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return JSON.readTree(text);
    }

    /**
     * Returns a glossary with two terms.
     *
     * @return the glossary as JSON
     */
    @NotNull
    private static JsonNode glossary() {
        return json("""
                {"terms": [{"id": "sword", "translations": {"ja": "剣", "de": "Schwert"}},
                           {"id": "shield", "translations": {}}],
                 "count": 2, "tags": ["a", "b"]}""");
    }

    /**
     * Applies edits to one document.
     *
     * @param ref     the document
     * @param content its content
     * @param edits   the edits
     * @return what applying produced
     */
    @NotNull
    private static EditApplier.Applied apply(@NotNull final DocumentRef ref, @NotNull final JsonNode content,
                                             @NotNull final Edit... edits) {
        return APPLIER.apply(Map.of(ref, content), List.of(edits));
    }

    /**
     * Returns the kinds of the outcomes.
     *
     * @param applied what applying produced
     * @return the kinds in order
     */
    @NotNull
    private static List<EditApplier.Kind> kinds(@NotNull final EditApplier.Applied applied) {
        return applied.outcomes().stream().map(EditApplier.Outcome::kind).toList();
    }

    /**
     * Path edits on documents stored whole.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    final class Paths {

        @Test
        @DisplayName("sets a value whose base still holds, and leaves the input untouched")
        void setsAValue() {
            final JsonNode before = glossary();
            final JsonNode copy = before.deepCopy();
            final EditApplier.Applied applied = apply(GLOSSARY, before, new Edit.PathEdit(GLOSSARY,
                    DocumentPath.parse("/terms/{sword}/translations/ja"), json("\"剣\""), json("\"刀\"")));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.APPLIED);
            assertThat(applied.documents().get(GLOSSARY).at("/terms/0/translations/ja").stringValue())
                    .isEqualTo("刀");
            assertThat(applied.outcomes().getFirst().current()).isEqualTo(json("\"剣\""));
            assertThat(before).isEqualTo(copy);
        }

        @Test
        @DisplayName("refuses a value changed since it was read, and stores nothing of it")
        void refusesAStaleBase() {
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(), new Edit.PathEdit(GLOSSARY,
                    DocumentPath.parse("/terms/{sword}/translations/de"), json("\"Degen\""), json("\"Klinge\"")));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.REFUSED);
            assertThat(applied.outcomes().getFirst().current()).isEqualTo(json("\"Schwert\""));
            assertThat(applied.documents().get(GLOSSARY)).isEqualTo(glossary());
        }

        @Test
        @DisplayName("reports a value that is already there, and compares numbers by value")
        void reportsAlready() {
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/count"), json("1"), json("2.0")),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/count"), json("2.00"), json("3")));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.ALREADY, EditApplier.Kind.APPLIED);
            assertThat(applied.documents().get(GLOSSARY).get("count").intValue()).isEqualTo(3);
        }

        @Test
        @DisplayName("adds a missing value, removes one, and tells a JSON null from no value")
        void addsAndRemoves() {
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/terms/{shield}/translations/ja"), null,
                            json("\"盾\"")),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/terms/{sword}/translations/de"),
                            json("\"Schwert\""), null),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/note"), json("null"), json("\"x\"")),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/note"), null, json("null")));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.APPLIED, EditApplier.Kind.APPLIED,
                    EditApplier.Kind.REFUSED, EditApplier.Kind.APPLIED);
            final JsonNode after = applied.documents().get(GLOSSARY);
            assertThat(after.at("/terms/1/translations/ja").stringValue()).isEqualTo("盾");
            assertThat(after.at("/terms/0/translations").has("de")).isFalse();
            assertThat(after.get("note").isNull()).isTrue();
        }

        @Test
        @DisplayName("appends a new element with its id, replaces and removes elements by id")
        void editsElements() {
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/terms/{bow}"), null,
                            json("{\"id\": \"bow\", \"translations\": {}}")),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/terms/{sword}"),
                            json("{\"id\": \"sword\", \"translations\": {\"ja\": \"剣\", \"de\": \"Schwert\"}}"),
                            null),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/terms/{axe}"), null,
                            json("{\"id\": \"hammer\"}")));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.APPLIED, EditApplier.Kind.APPLIED,
                    EditApplier.Kind.REFUSED);
            assertThat(applied.documents().get(GLOSSARY).get("terms").valueStream()
                    .map(term -> term.get("id").stringValue())).containsExactly("shield", "bow");
        }

        @Test
        @DisplayName("refuses a path through a missing value, into an array without ids, or into a document's parts")
        void refusesImpossiblePaths() {
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/terms/{bow}/translations/ja"), null,
                            json("\"弓\"")),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/tags/{a}"), null, json("{\"id\": \"a\"}")),
                    new Edit.PathEdit(GLOSSARY, DocumentPath.parse("/count/inner"), null, json("1")),
                    new Edit.PathEdit(DocumentRef.of("missing"), DocumentPath.parse("/x"), null, json("1")));
            final EditApplier.Applied parted = apply(PLOT, plot(), new Edit.PathEdit(PLOT,
                    DocumentPath.parse("/parts/x"), null, json("1")), new Edit.PathEdit(PLOT,
                    DocumentPath.parse("/head/width"), json("64"), json("80")));

            assertThat(kinds(applied)).containsOnly(EditApplier.Kind.REFUSED);
            assertThat(kinds(parted)).containsExactly(EditApplier.Kind.REFUSED, EditApplier.Kind.APPLIED);
        }
    }

    /**
     * Returns a plot with one spot and two painted cells, in its whole JSON form.
     *
     * @return the plot as JSON
     */
    @NotNull
    private static JsonNode plot() {
        final Grid ground = new Grid();
        ground.set(1, 1, 7);
        ground.set(40, 2, 9);
        final ObjectSet<Plot.Spot> spots = new ObjectSet<>();
        spots.put(WELL, new Plot.Spot("Well", 10.0, 20.0));
        return Plot.PARTS.toJson(new Plot(new Plot.Head(64, 48), ground, spots)).getOrThrow(AssertionError::new);
    }

    /**
     * Reads the plot back from JSON.
     *
     * @param json the whole form
     * @return the plot
     */
    @NotNull
    private static Plot plot(@NotNull final JsonNode json) {
        return Plot.PARTS.fromJson(json).getOrThrow(AssertionError::new);
    }

    /**
     * Returns an object node.
     *
     * @param text the JSON text of an object
     * @return the node
     */
    @NotNull
    private static ObjectNode object(@NotNull final String text) {
        return (ObjectNode) json(text);
    }

    /**
     * Object and cell edits on documents stored in parts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    final class Parts {

        @Test
        @DisplayName("creates, updates, moves across buckets and deletes objects, keeping each in its anchor's bucket")
        void editsObjects() {
            final String gate = "019a0000-0000-7000-8000-000000000002";
            final EditApplier.Applied applied = apply(PLOT, plot(),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", gate, Edit.ObjectAction.CREATE,
                            object("{\"name\": \"Gate\", \"x\": 600.0, \"y\": 5.0}"), null),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", WELL, Edit.ObjectAction.UPDATE,
                            object("{\"name\": \"Old well\"}"), object("{\"name\": \"Well\"}")),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", WELL, Edit.ObjectAction.MOVE,
                            object("{\"x\": 1030.0, \"y\": 20.0}"), object("{\"x\": 10, \"y\": 20}")),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", gate, Edit.ObjectAction.DELETE, null,
                            object("{\"name\": \"Gate\", \"x\": 600, \"y\": 5}")));

            assertThat(kinds(applied)).containsOnly(EditApplier.Kind.APPLIED);
            final JsonNode parts = applied.documents().get(PLOT).get("parts");
            assertThat(parts.has("spots/spots/0,0")).isFalse();
            assertThat(parts.has("spots/spots/1,0")).isFalse();
            assertThat(parts.at("/spots~1spots~12,0/" + WELL + "/name").stringValue()).isEqualTo("Old well");
            assertThat(plot(applied.documents().get(PLOT)).spots().find(WELL))
                    .hasValue(new Plot.Spot("Old well", 1030.0, 20.0));
        }

        @Test
        @DisplayName("refuses a stale, a missing, a rule-breaking and an unknown object; deleting nothing is done")
        void refusesObjects() {
            final EditApplier.Applied applied = apply(PLOT, plot(),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", WELL, Edit.ObjectAction.UPDATE,
                            object("{\"name\": \"X\"}"), object("{\"name\": \"Pond\"}")),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", "019a0000-0000-7000-8000-000000000009",
                            Edit.ObjectAction.UPDATE, object("{\"name\": \"X\"}"), object("{\"name\": \"Y\"}")),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", WELL, Edit.ObjectAction.UPDATE,
                            object("{\"name\": \"A very long name\"}"), object("{\"name\": \"Well\"}")),
                    new Edit.ObjectEdit(PLOT, "tiles", "spots", WELL, Edit.ObjectAction.UPDATE,
                            object("{\"name\": \"X\"}"), object("{\"name\": \"Well\"}")),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", "019a0000-0000-7000-8000-000000000009",
                            Edit.ObjectAction.DELETE, null, object("{\"name\": \"Gone\"}")),
                    new Edit.ObjectEdit(PLOT, "spots", "spots", WELL, Edit.ObjectAction.CREATE,
                            object("{\"name\": \"Well\", \"x\": 10, \"y\": 20.0}"), null));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.REFUSED, EditApplier.Kind.REFUSED,
                    EditApplier.Kind.REFUSED, EditApplier.Kind.REFUSED, EditApplier.Kind.ALREADY,
                    EditApplier.Kind.ALREADY);
            assertThat(applied.documents().get(PLOT)).isEqualTo(plot());
        }

        @Test
        @DisplayName("paints cells whatever they hold, reports cells already painted, removes chunks left empty")
        void paintsCells() {
            final EditApplier.Applied applied = apply(PLOT, plot(),
                    new Edit.CellEdit(PLOT, "tiles", "ground", 1, 1, 3, 5),
                    new Edit.CellEdit(PLOT, "tiles", "ground", 40, 2, 9, 9),
                    new Edit.CellEdit(PLOT, "tiles", "ground", 40, 2, 9, 0),
                    new Edit.CellEdit(PLOT, "tiles", "ground", 63, 47, 0, 0xFFFF_FFFFL),
                    new Edit.CellEdit(PLOT, "tiles", "ground", 64, 0, 0, 1),
                    new Edit.CellEdit(PLOT, "tiles", "other", 0, 0, 0, 1));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.APPLIED, EditApplier.Kind.ALREADY,
                    EditApplier.Kind.APPLIED, EditApplier.Kind.APPLIED, EditApplier.Kind.REFUSED,
                    EditApplier.Kind.REFUSED);
            assertThat(applied.outcomes().getFirst().current().longValue()).isEqualTo(7);
            final Plot after = plot(applied.documents().get(PLOT));
            assertThat(after.ground().get(1, 1)).isEqualTo(5);
            assertThat(after.ground().get(63, 47)).isEqualTo(-1);
            assertThat(applied.documents().get(PLOT).get("parts").has("tiles/ground/1,0")).isFalse();
        }

        @Test
        @DisplayName("refuses objects and cells in a document stored whole")
        void refusesPartsOfWholeDocuments() {
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.CellEdit(GLOSSARY, "tiles", "ground", 1, 1, 0, 5),
                    new Edit.ObjectEdit(GLOSSARY, "spots", "spots", WELL, Edit.ObjectAction.DELETE, null,
                            object("{}")));

            assertThat(kinds(applied)).containsOnly(EditApplier.Kind.REFUSED);
        }
    }

    /**
     * Document edits.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    final class Documents {

        @Test
        @DisplayName("creates documents under the context's names, deletes, renames and moves existing ones")
        void editsDocuments() {
            final DocumentType<Notes> notes = DocumentType.of(ModuleId.of("test.notes"), "notes", Notes.class);
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.DocumentEdit(Edit.DocumentAction.CREATE, null, 0, notes, null, "First",
                            json("{\"lines\": []}")),
                    new Edit.DocumentEdit(Edit.DocumentAction.RENAME, GLOSSARY, 3, null, null, "Weapons", null),
                    new Edit.DocumentEdit(Edit.DocumentAction.MOVE, DocumentRef.of("missing"), 1, null, "f", null,
                            null),
                    new Edit.DocumentEdit(Edit.DocumentAction.DELETE, GLOSSARY, 3, null, null, null, null),
                    new Edit.DocumentEdit(Edit.DocumentAction.DELETE, GLOSSARY, 3, null, null, null, null));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.APPLIED, EditApplier.Kind.APPLIED,
                    EditApplier.Kind.REFUSED, EditApplier.Kind.APPLIED, EditApplier.Kind.ALREADY);
            assertThat(applied.documents()).containsOnlyKeys(DocumentRef.of("new-1"));
            assertThat(applied.documents().get(DocumentRef.of("new-1"))).isEqualTo(json("{\"lines\": []}"));
        }

        @Test
        @DisplayName("creates a document once under its id and leaves a document that is there as it is")
        void createsOnce() {
            final DocumentType<Notes> notes = DocumentType.of(ModuleId.of("test.notes"), "notes", Notes.class);
            final DocumentRef fresh = DocumentRef.of("fresh");
            final EditApplier.Applied applied = apply(GLOSSARY, glossary(),
                    new Edit.DocumentEdit(Edit.DocumentAction.CREATE_ONCE, fresh, 0, notes, null, "First",
                            json("{\"lines\": []}")),
                    new Edit.DocumentEdit(Edit.DocumentAction.CREATE_ONCE, fresh, 0, notes, null, "Second",
                            json("{\"lines\": [\"again\"]}")),
                    new Edit.DocumentEdit(Edit.DocumentAction.CREATE_ONCE, GLOSSARY, 0, notes, null, "Third",
                            json("{\"lines\": []}")));

            assertThat(kinds(applied)).containsExactly(EditApplier.Kind.APPLIED, EditApplier.Kind.ALREADY,
                    EditApplier.Kind.ALREADY);
            assertThat(applied.documents().get(fresh)).isEqualTo(json("{\"lines\": []}"));
            assertThat(applied.documents().get(GLOSSARY)).isEqualTo(glossary());
        }

        @Test
        @DisplayName("returns nothing it shares with its input")
        void sharesNothing() {
            final JsonNode before = glossary();
            final EditApplier.Applied applied = apply(GLOSSARY, before);
            ((ObjectNode) applied.documents().get(GLOSSARY)).put("count", 99);

            assertThat(before.get("count").intValue()).isEqualTo(2);
        }
    }
}
