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

package de.splatgames.parison.translation.table.owned;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.document.write.RowCopy;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the rules of owned rows one by one: keys, source writes, the stored owner, whose rights govern a place, and
 * who sees a row.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedRowsTest {

    /**
     * The owner of the tests.
     */
    private static final OwnerRef MIRA = OwnerRef.of("019a0000-0000-7000-8000-0000000000aa", "name",
            ModuleId.of("test.cast"));

    @Test
    @DisplayName("a new key is <owner key>.<slot>, cleaned and made unique, retired rows included")
    void keys() {
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry first = OwnedRows.newRow(table, MIRA, OwnedRows.uniqueKey(table, "npc mira!",
                "name"), Optional.of("Mira"));
        assertThat(first.key()).isEqualTo("npc_mira_.name");
        final TranslationTable holding = table.withEntries(List.of(
                OwnedRows.withAside(first, AsideReason.OWNER_TRASHED, true)));
        assertThat(OwnedRows.uniqueKey(holding, "npc mira!", "name")).isEqualTo("npc_mira_.name_2");
        assertThat(OwnedRows.uniqueKey(table, "黒猫", "name")).isEqualTo("__.name");
        assertThat(OwnedRows.uniqueKey(table, "", "name")).isEqualTo(OwnedRows.FALLBACK_KEY + ".name");
        assertThat(OwnedRows.uniqueKey(table, "k".repeat(500), "name")).hasSizeLessThanOrEqualTo(
                TranslationTable.MAX_KEY_LENGTH - 8);
    }

    @Test
    @DisplayName("writing the source keeps every translation and what it was written from")
    void writingKeepsTranslations() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "de"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(table, MIRA, "npc.mira.name", Optional.of("Mira"))
                .withTexts(Map.of("en", TranslationTable.Text.of("Mira"), "de", TranslationTable.Text.of("Mira")));

        final TranslationTable.Entry renamed = OwnedRows.withSource(table, row, "Mirabel");

        assertThat(renamed.texts().get("en").text()).isEqualTo("Mirabel");
        assertThat(renamed.texts().get("de").text()).isEqualTo("Mira");
        assertThat(renamed.texts().get("de").basis()).hasValue(TextHash.of("Mira"));
        assertThat(renamed.earlierSources()).containsEntry(TextHash.of("Mira"), "Mira");
        assertThat(renamed.owner()).isEqualTo(row.owner());
        assertThat(OwnedRows.withSource(table, renamed, "Mirabel")).isSameAs(renamed);
        assertThat(OwnedRows.withSource(table, renamed, "").texts()).containsOnlyKeys("de");
    }

    @Test
    @DisplayName("an owner is stored with the row and read back with the reasons it is set aside")
    void ownerIsStored() {
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.withAside(
                OwnedRows.newRow(table, MIRA, "npc.mira.name", Optional.of("Mira")), AsideReason.OWNER_TRASHED, true);

        final JsonNode stored = TranslationTable.Entry.CODEC.encodeStart(JsonNodeOps.INSTANCE, row)
                .getOrThrow(AssertionError::new);

        assertThat(stored.get("owner").toString()).isEqualTo("{\"document\":\"" + MIRA.document().id()
                + "\",\"slot\":\"name\",\"module\":\"test.cast\",\"aside\":[\"owner-trashed\"]}");
        assertThat(TranslationTable.Entry.CODEC.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new))
                .isEqualTo(row);
        ((ObjectNode) stored).put("owner", "not an owner");
        assertThat(TranslationTable.Entry.CODEC.parse(JsonNodeOps.INSTANCE, stored).isError()).isTrue();
    }

    @Test
    @DisplayName("the owner's rights govern the source text and the note of its row, the table's everything else")
    void governedBy() {
        final TranslationTable empty = new TranslationTable("en", List.of("en", "de"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, MIRA, "npc.mira.name", Optional.of("Mira"));
        final TranslationTable.Entry own = TranslationTable.Entry.create("menu.start", Map.of(), Optional.empty());
        final TranslationTable table = empty.withEntries(List.of(row, own));
        final DocumentPath entry = DocumentPath.ROOT.property("entries").element(row.id());

        assertThat(OwnedRows.governedBy(table, entry.property("texts").property("en")))
                .hasValue(MIRA.document());
        assertThat(OwnedRows.governedBy(table, entry.property("note"))).hasValue(MIRA.document());
        assertThat(OwnedRows.governedBy(table, entry.property("texts").property("de"))).isEmpty();
        assertThat(OwnedRows.governedBy(table, entry.property("key"))).isEmpty();
        assertThat(OwnedRows.governedBy(table, DocumentPath.ROOT.property("entries").element(own.id())
                .property("texts").property("en"))).isEmpty();
        assertThat(OwnedRows.governedBy(table, DocumentPath.ROOT.property("review"))).isEmpty();
    }

    @Test
    @DisplayName("the owner's rights add a whole row of its own, never a value in one, a free row or one left over")
    void addedBy() {
        final TranslationTable empty = new TranslationTable("en", List.of("en", "de"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, MIRA, "npc.mira.name", Optional.of("Mira"));
        final TranslationTable.Entry own = TranslationTable.Entry.create("menu.start", Map.of(), Optional.empty());
        final TranslationTable table = empty.withEntries(List.of(row, own));
        final DocumentPath entries = DocumentPath.ROOT.property("entries");

        assertThat(new OwnedRowRights().addedBy(table, entries.element(row.id()))).hasValue(MIRA.document());
        assertThat(OwnedRows.addedBy(table, entries.element(own.id()))).isEmpty();
        assertThat(OwnedRows.addedBy(table, entries.element("gone"))).isEmpty();
        assertThat(OwnedRows.addedBy(table, entries.element(row.id()).property("texts"))).isEmpty();
        assertThat(OwnedRows.addedBy(table, DocumentPath.ROOT.property("languages").element(row.id()))).isEmpty();
        final TranslationTable left = empty.withEntries(List.of(OwnedRows.withAside(row, AsideReason.OWNER_REMOVED,
                true)));
        assertThat(OwnedRows.addedBy(left, entries.element(row.id()))).isEmpty();
    }

    @Test
    @DisplayName("a second table for a module's texts is refused with the typed text, other creations are not")
    void oneTablePerModule() {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable first = empty.withEntries(List.of(OwnedRows.newRow(empty, MIRA, "npc.mira.name",
                Optional.of("Mira"))));
        final OwnerRef other = new OwnerRef(DocumentRef.of("019a0000-0000-7000-8000-0000000000bb"), "name",
                MIRA.module());
        final TranslationTable second = empty.withEntries(List.of(OwnedRows.newRow(empty, other, "npc.bo.name",
                Optional.of("Bo"))));
        final ProjectDocuments project = ProjectDocuments.of(List.of(new ProjectDocument<>(TranslationModule.TABLE,
                "t1", "Cast", first)));

        assertThat(creation(second, project)).contains("\"Cast\"").contains("\"Bo\"");
        assertThat(creation(second, ProjectDocuments.none())).isNull();
        assertThat(creation(empty, project)).isNull();
        assertThat(OwnedRows.refusal(new GuardedEdit<>(DocumentRef.of("t2"), empty, second,
                EditSource.of(TranslationApi.ID), project))).as("rows for a table that exists").isNull();
    }

    /**
     * Asks the guard about a new table that Translation makes.
     *
     * @param table   the content of the new table
     * @param project the project
     * @return the refusal, or {@code null}
     */
    @Nullable
    private static String creation(@NotNull final TranslationTable table, @NotNull final ProjectDocuments project) {
        return OwnedRows.refusal(new GuardedEdit<>(DocumentRef.of("t2"), TranslationTable.empty(), table,
                EditSource.of(TranslationApi.ID), project, true));
    }

    @Test
    @DisplayName("a person sees an owned row only if they may read its owner, and every row of the table's own")
    void visibility() {
        final TranslationTable table = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(table, MIRA, "npc.mira.name", Optional.empty());
        final TranslationTable.Entry own = TranslationTable.Entry.create("menu.start", Map.of(), Optional.empty());

        assertThat(OwnedRows.ROWS_FOLLOW_OWNER_VISIBILITY).isTrue();
        assertThat(OwnedRows.visible(row, MIRA.document()::equals)).isTrue();
        assertThat(OwnedRows.visible(row, document -> false)).isFalse();
        assertThat(OwnedRows.visible(own, document -> false)).isTrue();
        assertThat(OwnedRows.visible(OwnedRows.withAside(row, AsideReason.OWNER_REMOVED, true), document -> false))
                .as("an owner that is gone lets nobody in").isFalse();
        assertThat(OwnedRows.visible(row, DocumentRef.of("019a0000-0000-7000-8000-0000000000bb")::equals))
                .isFalse();
    }

    @Test
    @DisplayName("the action may retire and add owned rows, but no write renames or removes one")
    void actionRules() {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, MIRA, "npc.mira.name", Optional.of("Mira"));
        final TranslationTable table = empty.withEntries(List.of(row));

        assertThat(OwnedRows.refusal(empty, table, true)).isNull();
        assertThat(OwnedRows.refusal(empty, table, false)).contains("npc.mira.name");
        final TranslationTable retired = table.withEntries(List.of(
                OwnedRows.withAside(row, AsideReason.OWNER_TRASHED, true)));
        assertThat(OwnedRows.refusal(table, retired, true)).isNull();
        assertThat(OwnedRows.refusal(table, retired, false)).contains("npc.mira.name");
        assertThat(OwnedRows.refusal(table, empty, true)).contains("npc.mira.name");
        assertThat(OwnedRows.refusal(table, table.withEntries(List.of(row.withKey("other"))), true))
                .contains("npc.mira.name").contains("other");
    }

    @Test
    @DisplayName("a second row for the same text is refused with both texts, and only Translation sets a context")
    void oneRowPerText() {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, MIRA, "npc.mira.name", Optional.of("Mira"));
        final TranslationTable table = empty.withEntries(List.of(row));
        final TranslationTable twice = empty.withEntries(List.of(row, OwnedRows.newRow(empty, MIRA,
                "npc.mira.name_2", Optional.of("Mirabel"))));

        assertThat(OwnedRows.refusal(table, twice, true)).contains("\"Mira\"").contains("\"Mirabel\"");
        assertThat(OwnedRows.refusal(table, twice, true)).as("the text, not its slot").doesNotContain(" name ");
        final TranslationTable described = empty.withEntries(List.of(row.withContext(Optional.of("At the gate"))));
        assertThat(OwnedRows.refusal(table, described, true)).isNull();
        assertThat(OwnedRows.refusal(table, described, false)).contains("npc.mira.name");
    }

    @Test
    @DisplayName("rows follow their owner into the trash, back out of it, and stay aside when it is gone for good")
    void followsOwners() {
        final OwnerRef other = OwnerRef.of("019a0000-0000-7000-8000-0000000000bb", "name", ModuleId.of("test.cast"));
        final TranslationTable empty = new TranslationTable("en", List.of("en", "de"), List.of());
        final TranslationTable.Entry mira = OwnedRows.newRow(empty, MIRA, "npc.mira.name", Optional.of("Mira"));
        final TranslationTable.Entry tom = OwnedRows.newRow(empty, other, "npc.tom.name", Optional.of("Tom"));
        final TranslationTable.Entry own = TranslationTable.Entry.create("menu.start", Map.of(), Optional.empty());
        final TranslationTable table = empty.withEntries(List.of(mira, tom, own));
        final Set<DocumentRef> owners = Set.of(MIRA.document());

        final TranslationTable trashed = OwnedRows.follow(table, new OwnerChange(owners, OwnerChange.Fate.TRASHED));
        assertThat(trashed.entries()).containsExactly(
                OwnedRows.withAside(mira, AsideReason.OWNER_TRASHED, true), tom, own);
        assertThat(OwnedRows.follow(trashed, new OwnerChange(owners, OwnerChange.Fate.TRASHED))).isSameAs(trashed);

        assertThat(OwnedRows.follow(trashed, new OwnerChange(owners, OwnerChange.Fate.RESTORED)).entries())
                .containsExactly(mira, tom, own);

        final TranslationTable removed = OwnedRows.follow(trashed, new OwnerChange(owners, OwnerChange.Fate.REMOVED));
        final TranslationTable.Entry released = removed.entries().getFirst();
        assertThat(released.owner().orElseThrow().aside())
                .containsExactly(AsideReason.OWNER_TRASHED, AsideReason.OWNER_REMOVED);
        assertThat(released.key()).isEqualTo("npc.mira.name");
        assertThat(OwnedRows.source(removed, released)).isEqualTo("Mira");
        assertThat(removed.entries().subList(1, 3)).containsExactly(tom, own);
        assertThat(OwnedRows.refusal(removed, removed.withEntries(List.of(tom, own)), false))
                .as("a row nothing owns any more may be removed").isNull();
        assertThat(OwnedRows.follow(table, new OwnerChange(Set.of(DocumentRef.of(
                "019a0000-0000-7000-8000-0000000000cc")), OwnerChange.Fate.REMOVED))).isSameAs(table);
    }

    @Test
    @DisplayName("a copy for another owner holds every language and note, and releases the row the owner had before")
    void copiesForAnotherOwner() {
        final OwnerRef tom = OwnerRef.of("019a0000-0000-7000-8000-0000000000bb", "name", ModuleId.of("test.cast"));
        final TranslationTable empty = new TranslationTable("en", List.of("en", "de"), List.of());
        final TranslationTable.Entry mira = OwnedRows.newRow(empty, MIRA, "mira.name", Optional.empty())
                .withTexts(Map.of("en", TranslationTable.Text.of("Keeper"), "de", TranslationTable.Text.of("Hüterin")))
                .withNote(Optional.of("A title"));
        final TranslationTable.Entry former = OwnedRows.newRow(empty, tom, "tom.name", Optional.of("Tom"));
        final TranslationTable table = empty.withEntries(List.of(mira, former));
        final String copy = "019a0000-0000-7000-8000-0000000000dd";
        final OwnedRowFollower follower = new OwnedRowFollower();

        final TranslationTable copied = follower.copy(table, List.of(new RowCopy(DocumentRef.of(
                "019a0000-0000-7000-8000-0000000000ee"), mira.id(), copy, tom.document(), tom.module(), "tom",
                "name")));

        assertThat(copied.entries()).hasSize(3).startsWith(mira, former.withOwner(Optional.empty()));
        final TranslationTable.Entry last = copied.entries().getLast();
        assertThat(last.id()).isEqualTo(copy);
        assertThat(last.key()).isEqualTo("tom.name_2");
        assertThat(last.texts()).isEqualTo(mira.texts());
        assertThat(last.note()).isEqualTo(mira.note());
        assertThat(OwnedRows.find(copied, tom)).hasValue(last);
        assertThat(follower.copy(table, List.of(new RowCopy(DocumentRef.of("019a0000-0000-7000-8000-0000000000ee"),
                "019a0000-0000-7000-8000-0000000000ff", copy, tom.document(), tom.module(), "tom", "name"))))
                .isSameAs(table);
    }
}
