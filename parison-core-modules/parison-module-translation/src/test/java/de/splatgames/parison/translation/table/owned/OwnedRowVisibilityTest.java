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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that owned rows follow their owner's visibility without ever being lost: a reader sees exactly the rows of
 * owners they may read, and a writer who saw only part of a table gets every hidden row back as it was stored, in its
 * place, whatever they send.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedRowVisibilityTest {

    /**
     * The owners of the tests.
     */
    private static final List<DocumentRef> OWNERS = List.of(
            DocumentRef.of("019a0000-0000-7000-8000-0000000000a1"),
            DocumentRef.of("019a0000-0000-7000-8000-0000000000a2"),
            DocumentRef.of("019a0000-0000-7000-8000-0000000000a3"));

    /**
     * The module of the owners.
     */
    private static final ModuleId CAST = ModuleId.of("test.cast");

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(8, LongStream.range(1, 301).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("no hidden row is shown, and every save by a writer who saw part of the table keeps every hidden row")
    void hiddenRowsAreNeitherShownNorLost(final long seed) {
        final Random random = new Random(seed);
        final RowVisibility<TranslationTable> visibility = new OwnedRowVisibility();
        TranslationTable stored = new TranslationTable("en", List.of("en", "de"), List.of());
        int made = 0;
        for (int step = 0; step < 40; step++) {
            final Set<DocumentRef> readable = new HashSet<>();
            for (final DocumentRef owner : OWNERS) {
                if (random.nextBoolean()) {
                    readable.add(owner);
                }
            }
            final Predicate<DocumentRef> mayRead = readable::contains;
            final TranslationTable shown = visibility.shown(stored, mayRead);
            for (final TranslationTable.Entry entry : shown.entries()) {
                assertThat(OwnedRows.visible(entry, mayRead)).as("a shown row is visible").isTrue();
            }
            final List<TranslationTable.Entry> hidden = stored.entries().stream()
                    .filter(entry -> !OwnedRows.visible(entry, mayRead)).toList();
            assertThat(shown.entries().size() + hidden.size()).isEqualTo(stored.entries().size());

            final List<TranslationTable.Entry> written = new ArrayList<>(shown.entries());
            final int changes = 1 + random.nextInt(4);
            for (int change = 0; change < changes; change++) {
                final int kind = random.nextInt(6);
                if (kind == 0 || written.isEmpty()) {
                    made++;
                    final TranslationTable.Entry row = random.nextBoolean()
                            ? TranslationTable.Entry.create("own." + made, Map.of(), Optional.empty())
                            : OwnedRows.newRow(stored, OwnerRef.of(OWNERS.get(random.nextInt(OWNERS.size())).id(),
                                    "slot" + made, CAST), "owned." + made, Optional.of("text " + made));
                    written.add(random.nextInt(written.size() + 1), row);
                } else if (kind == 1) {
                    written.remove(random.nextInt(written.size()));
                } else if (kind == 2) {
                    final int at = random.nextInt(written.size());
                    written.set(at, written.get(at).withNote(Optional.of("note " + seed + "/" + step)));
                } else if (kind == 3) {
                    written.add(written.remove(random.nextInt(written.size())));
                } else if (kind == 4 && !hidden.isEmpty()) {
                    // A forged row that claims a hidden row's id is ignored.
                    final TranslationTable.Entry victim = hidden.get(random.nextInt(hidden.size()));
                    written.add(new TranslationTable.Entry(victim.id(), "forged." + step, Map.of(), Optional.empty()));
                } else {
                    final int at = random.nextInt(written.size());
                    written.set(at, written.get(at).withTexts(Map.of("de", TranslationTable.Text.of("Text " + step))));
                }
            }
            final TranslationTable writtenTable;
            try {
                writtenTable = shown.withEntries(written);
            } catch (final IllegalArgumentException duplicate) {
                continue;
            }
            final TranslationTable kept;
            try {
                kept = visibility.kept(stored, writtenTable, mayRead);
            } catch (final IllegalArgumentException taken) {
                // A key of a hidden row was taken by a new row; the write is refused and nothing changes.
                assertThat(taken.getMessage()).contains("you do not see");
                continue;
            }
            for (final TranslationTable.Entry entry : hidden) {
                assertThat(kept.entries()).as("seed %d step %d: the hidden row %s is kept as stored", seed, step,
                        entry.key()).contains(entry);
            }
            final List<String> hiddenOrder = kept.entries().stream().filter(hidden::contains)
                    .map(TranslationTable.Entry::id).toList();
            assertThat(hiddenOrder).isEqualTo(hidden.stream().map(TranslationTable.Entry::id).toList());
            final Set<String> hiddenIds = new HashSet<>(hidden.stream().map(TranslationTable.Entry::id).toList());
            assertThat(visibility.shown(kept, mayRead).entries()).as("the writer's own rows are stored as written")
                    .isEqualTo(writtenTable.entries().stream().filter(entry -> !hiddenIds.contains(entry.id()))
                            .filter(entry -> OwnedRows.visible(entry, mayRead)).toList());
            stored = kept;
        }
    }

    @Test
    @DisplayName("visibility follows the row's owner at every place of the row, and nothing else")
    void placesFollowTheirOwner() {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, OwnerRef.of(OWNERS.getFirst().id(), "name", CAST),
                "npc.name", Optional.of("Mira"));
        final TranslationTable.Entry own = TranslationTable.Entry.create("menu", Map.of(), Optional.empty());
        final TranslationTable table = empty.withEntries(List.of(row, own));
        final DocumentPath rows = DocumentPath.ROOT.property("entries");

        assertThat(new OwnedRowVisibility().governedBy(table, rows.element(row.id()))).hasValue(OWNERS.getFirst());
        assertThat(new OwnedRowVisibility().governedBy(table, rows.element(row.id()).property("texts").property("en")
                .property("text"))).hasValue(OWNERS.getFirst());
        assertThat(new OwnedRowVisibility().governedBy(table, rows.element(own.id()).property("key"))).isEmpty();
        assertThat(new OwnedRowVisibility().governedBy(table, DocumentPath.ROOT.property("review"))).isEmpty();
    }

    @Test
    @DisplayName("a new row cannot take the key of a row the writer does not see")
    void aHiddenKeyIsNotTaken() {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, OwnerRef.of(OWNERS.getFirst().id(), "name", CAST),
                "npc.name", Optional.of("Mira"));
        final TranslationTable stored = empty.withEntries(List.of(row));
        final TranslationTable written = empty.withEntries(List.of(TranslationTable.Entry.create("npc.name", Map.of(),
                Optional.empty())));

        assertThatThrownBy(() -> new OwnedRowVisibility().kept(stored, written, document -> false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("npc.name")
                .hasMessageContaining("you do not see");
    }

    @Test
    @DisplayName("the table type declares the guard, the write delegate and the row visibility of owned rows")
    void theTableDeclaresTheRules() {
        final DocumentDefinition<?> table = ModuleTester.of(TranslationModule.class).definition()
                .document(TranslationModule.TABLE).orElseThrow();

        assertThat(table.guard()).isPresent();
        assertThat(table.writeDelegate()).isPresent();
        assertThat(table.rowVisibility()).isPresent();
    }

    @Test
    @DisplayName("only Translation's own action and tools retire, add or claim owned rows")
    void theGuardKnowsItsSource() {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable.Entry row = OwnedRows.newRow(empty, OwnerRef.of(OWNERS.getFirst().id(), "name", CAST),
                "npc.name", Optional.of("Mira"));
        final TranslationTable before = empty.withEntries(List.of(row));
        final TranslationTable retired = empty.withEntries(List.of(OwnedRows.withAside(row,
                AsideReason.OWNER_TRASHED, true)));

        assertThat(OwnedRows.refusal(before, retired, EditSource.of(TranslationModule.ID))).isNull();
        assertThat(OwnedRows.refusal(before, retired, EditSource.direct())).contains("Nothing was changed");
        assertThat(OwnedRows.refusal(before, retired, EditSource.of(CAST))).contains("Nothing was changed");
        assertThat(OwnedRows.refusal(before, empty, EditSource.of(TranslationModule.ID)))
                .contains("Nothing was changed");
    }

    @Test
    @DisplayName("the owner of a gone row is found from the history, leaf by leaf or as a whole")
    void aGoneRowKnowsItsFormerOwner() {
        final JsonMapper json = JsonMapper.builder().build();
        final String owner = OWNERS.getFirst().id();
        final DocumentPath row = DocumentPath.ROOT.property("entries").element("r1");
        final RowVisibility<TranslationTable> visibility = new OwnedRowVisibility();
        final Function<Map<DocumentPath, String>, Function<DocumentPath, Optional<JsonNode>>> history = values ->
                place -> Optional.ofNullable(values.get(place)).map(json::readTree);

        assertThat(visibility.formerGovernor(row, history.apply(Map.of(
                row.property("owner").property("document"), "\"" + owner + "\"")))).hasValueSatisfying(former ->
                assertThat(former.governor()).hasValue(OWNERS.getFirst()));
        assertThat(visibility.formerGovernor(row, history.apply(Map.of(
                row.property("owner"), "{\"document\":\"" + owner + "\"}")))).hasValueSatisfying(former ->
                assertThat(former.governor()).hasValue(OWNERS.getFirst()));
        assertThat(visibility.formerGovernor(row, history.apply(Map.of(
                row, "{\"key\":\"a\",\"owner\":{\"document\":\"" + owner + "\"}}")))).hasValueSatisfying(
                former -> assertThat(former.governor()).hasValue(OWNERS.getFirst()));
        assertThat(visibility.formerGovernor(row, history.apply(Map.of(row.property("key"), "\"plain\""))))
                .hasValueSatisfying(former -> assertThat(former.governor()).isEmpty());
        assertThat(visibility.formerGovernor(row, history.apply(Map.of()))).isEmpty();
    }
}
