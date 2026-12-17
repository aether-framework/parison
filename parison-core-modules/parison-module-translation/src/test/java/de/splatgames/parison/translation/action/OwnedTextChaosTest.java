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

package de.splatgames.parison.translation.action;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import de.splatgames.parison.translation.format.CsvFormat;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Drives Translation's action for owned texts with a test owner module, as a character module would use it, through
 * random steps: owners are made, renamed, trashed and restored, people type over each other, translators translate,
 * try to rename and delete owned rows, and tables are exported and imported again.
 *
 * <p>After every step two invariants hold. An owner and its texts change together: every text of every owner is the
 * row its reference points at, with the text the owner shows, the key it was given and its trash mark. And no
 * translation is ever lost: every translation a translator wrote is still there, and every outdated translation still
 * shows the source text it was written from. A write that is refused writes nothing and quotes the text the person
 * typed, so it can be written again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextChaosTest {

    /**
     * The test owner module.
     */
    private static final ModuleId CAST = ModuleId.of("test.cast");

    /**
     * A module that owns none of the owners and tries to keep or drop their texts all the same.
     */
    private static final ModuleId STRANGER = ModuleId.of("test.stranger");

    /**
     * The slots of every owner.
     */
    private static final List<String> SLOTS = List.of("name", "description");

    /**
     * The steps of one run.
     */
    private static final int STEPS = 60;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(8, LongStream.range(1, 201).toArray());
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void ownersAndTheirTextsChangeTogetherAndNoTranslationIsLost(final long seed) {
        new Run(seed).go();
    }

    /**
     * One seeded run: the stored tables, the owners as their module sees them, and the translations translators wrote.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Run {

        /**
         * The seed, named in every failure.
         */
        private final long seed;

        /**
         * The random steps.
         */
        @NotNull
        private final Random random;

        /**
         * The stored tables, by id, in the order they were made.
         */
        @NotNull
        private final Map<String, ProjectDocument<TranslationTable>> tables = new LinkedHashMap<>();

        /**
         * The owners as the owner module keeps them.
         */
        @NotNull
        private final List<Owner> owners = new ArrayList<>();

        /**
         * Every translation translators wrote and nobody wrote over, by row and language.
         */
        @NotNull
        private final Map<String, String> translations = new HashMap<>();

        /**
         * Starts a run with one table of the project's own.
         *
         * @param seed the seed
         */
        Run(final long seed) {
            this.seed = seed;
            this.random = new Random(seed);
            final TranslationTable ui = new TranslationTable("en", List.of("en", "de"), List.of(
                    TranslationTable.Entry.create("menu.start", Map.of("en", TranslationTable.Text.of("Start")),
                            Optional.empty())));
            this.store(new ProjectDocument<>(TranslationModule.TABLE, UUID.randomUUID().toString(), "UI", ui));
        }

        /**
         * Runs the steps and checks the invariants after each.
         */
        void go() {
            for (int step = 0; step < STEPS; step++) {
                final int pick = this.owners.isEmpty() ? 0 : this.random.nextInt(11);
                switch (pick) {
                    case 0, 1 -> this.create();
                    case 2 -> this.ensureAgain();
                    case 3 -> this.type();
                    case 4 -> this.typeOverSomeoneElse();
                    case 5 -> this.trashOrRestore();
                    case 6 -> this.translate();
                    case 7 -> this.breakAnOwnedRow();
                    case 8 -> this.reimport();
                    case 9 -> this.intrude();
                    default -> this.typeIntoTrash();
                }
                this.check("step " + step + " (" + pick + ")");
            }
        }

        /**
         * Makes an owner with its texts.
         */
        private void create() {
            final Owner owner = new Owner(DocumentRef.of(UUID.randomUUID().toString()),
                    "hero " + this.random.nextInt(4));
            final Map<String, String> texts = new LinkedHashMap<>();
            for (final String slot : SLOTS) {
                texts.put(slot, this.random.nextInt(4) == 0 ? "" : this.text());
            }
            final OwnedTextResult result = this.run(OwnedText.ensure(owner.document, CAST, owner.key, "Cast", texts))
                    .requireOutput();
            for (final String slot : SLOTS) {
                final OwnedTextResult.OwnedString string = result.string(slot).orElseThrow();
                owner.refs.put(slot, string.string());
                owner.keys.put(slot, string.key());
                owner.texts.put(slot, texts.get(slot));
                assertThat(string.text()).as(this.seed + ": new text").isEqualTo(texts.get(slot));
            }
            this.owners.add(owner);
        }

        /**
         * Ensures an existing owner's texts again, which changes nothing.
         */
        private void ensureAgain() {
            final Owner owner = this.owner();
            final ActionRunResult<OwnedTextResult> result = this.run(OwnedText.ensure(owner.document, CAST,
                    "renamed", "Cast", Map.of("name", "ignored")));
            assertThat(result.edits()).as(this.seed + ": ensure again").isEmpty();
            assertThat(result.requireOutput().string("name").orElseThrow().string())
                    .isEqualTo(owner.refs.get("name"));
        }

        /**
         * Types a new text in an owner's editor, which saw the stored text.
         */
        private void type() {
            final Owner owner = this.owner();
            if (owner.trashed) {
                return;
            }
            final String slot = SLOTS.get(this.random.nextInt(SLOTS.size()));
            final String typed = this.random.nextInt(6) == 0 ? "" : this.text();
            this.run(OwnedText.write(owner.document, CAST, slot, typed, owner.texts.get(slot))).requireOutput();
            owner.texts.put(slot, typed);
        }

        /**
         * Types in an editor that saw an older text than is stored: nothing is written, and the typed text comes back.
         */
        private void typeOverSomeoneElse() {
            final Owner owner = this.owner();
            if (owner.trashed) {
                return;
            }
            final String slot = SLOTS.get(this.random.nextInt(SLOTS.size()));
            final String typed = this.text();
            if (typed.equals(owner.texts.get(slot))) {
                return;
            }
            final ActionRunResult<OwnedTextResult> result = this.run(OwnedText.write(owner.document, CAST, slot,
                    typed, "seen before " + this.random.nextInt()));
            assertThat(result.failure()).as(this.seed + ": stale write").isNotNull().contains(typed);
            assertThat(result.edits()).isEmpty();
        }

        /**
         * Types into the text of a trashed owner: nothing is written, and the typed text comes back.
         */
        private void typeIntoTrash() {
            final Owner owner = this.owner();
            if (!owner.trashed) {
                return;
            }
            final String typed = this.text();
            final ActionRunResult<OwnedTextResult> result = this.run(OwnedText.write(owner.document, CAST, "name",
                    typed, owner.texts.get("name")));
            assertThat(result.failure()).as(this.seed + ": write into trash").isNotNull().contains(typed);
            assertThat(result.edits()).isEmpty();
        }

        /**
         * Someone who may not keep an owner's texts asks Translation to: browser code, a module that does not own the
         * owner, a module that claims an owner of another module, a call whose person cannot see the owner, a flood of
         * texts for documents that are not the caller's, or a person who may only read the owner. Every one is refused
         * with a readable sentence that gives typed texts back, and nothing is stored.
         */
        private void intrude() {
            final Owner owner = this.owner();
            final int kind = this.random.nextInt(6);
            final DocumentRef stranger = DocumentRef.of(UUID.randomUUID().toString());
            final DocumentRef target = kind == 4 ? stranger : owner.document;
            final ModuleId claimed = kind == 2 ? STRANGER : CAST;
            final String typed = this.text();
            final int op = kind == 5 ? this.random.nextInt(3) : this.random.nextInt(4);
            final OwnedText request = switch (op) {
                case 0 -> OwnedText.ensure(target, claimed, "intruder", "Cast", Map.of("name", typed));
                case 1 -> OwnedText.retire(target, claimed);
                case 2 -> OwnedText.restore(target, claimed);
                default -> OwnedText.write(target, claimed, "name", typed, owner.texts.get("name"));
            };
            final UnaryOperator<ActionRun<OwnedText, OwnedTextResult>> who = switch (kind) {
                case 0 -> run -> run;
                case 1 -> run -> run.calledBy(STRANGER);
                case 2 -> run -> run.calledBy(STRANGER);
                case 3 -> run -> run.calledBy(CAST).unreadable(owner.document);
                case 4 -> run -> this.random.nextBoolean() ? run.calledBy(CAST).unreadable(stranger)
                        : run.calledBy(CAST).rights(stranger, DocumentRights.change(STRANGER));
                default -> run -> run.calledBy(CAST).rights(owner.document, DocumentRights.read(CAST));
            };
            final String what = this.seed + ": intruder " + kind + " with operation " + op;
            final ActionRunResult<OwnedTextResult> result = this.run(request, who);
            assertThat(result.failure()).as(what).isNotNull().containsIgnoringCase("nothing was");
            if (kind > 0 && (op == 0 || op == 3)) {
                assertThat(result.failure()).as(what + ": the typed text comes back").contains(typed);
            }
            assertThat(result.edits()).as(what).isEmpty();
        }

        /**
         * Trashes or restores an owner with its texts.
         */
        private void trashOrRestore() {
            final Owner owner = this.owner();
            final boolean trash = !owner.trashed;
            final OwnedTextResult result = this.run(trash ? OwnedText.retire(owner.document, CAST)
                    : OwnedText.restore(owner.document, CAST)).requireOutput();
            assertThat(result.strings()).hasSize(SLOTS.size()).allSatisfy(string -> assertThat(string.retired())
                    .isEqualTo(trash));
            owner.trashed = trash;
        }

        /**
         * A translator writes a German translation of an owned row, as their editor stores it.
         */
        private void translate() {
            final Owner owner = this.owner();
            final StringRef ref = owner.refs.get(SLOTS.get(this.random.nextInt(SLOTS.size())));
            final TranslationTable table = this.tables.get(ref.table().id()).content();
            final TranslationTable.Entry entry = entry(table, ref);
            final TranslationTable.Text source = entry.texts().get("en");
            final String text = "de " + this.text();
            final Optional<String> basis = source == null || this.random.nextBoolean() ? Optional.empty()
                    : Optional.of(TextHash.of(source.text()));
            final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>(entry.texts());
            texts.put("de", new TranslationTable.Text(text, basis, false, Optional.empty(), List.of(),
                    Optional.empty(), Map.of()));
            final TranslationTable after = replace(table, entry.withTexts(texts));
            assertThat(OwnedRows.refusal(table, after, false)).as(this.seed + ": translating is allowed").isNull();
            this.store(new ProjectDocument<>(TranslationModule.TABLE, ref.table().id(), "Cast", after));
            this.translations.put(ref.entry() + "/de", text);
        }

        /**
         * A translator tries to rename, remove, retire or claim an owned row; every such write is refused.
         */
        private void breakAnOwnedRow() {
            final Owner owner = this.owner();
            final StringRef ref = owner.refs.get(SLOTS.get(this.random.nextInt(SLOTS.size())));
            final TranslationTable table = this.tables.get(ref.table().id()).content();
            final TranslationTable.Entry entry = entry(table, ref);
            final TranslationTable after = switch (this.random.nextInt(4)) {
                case 0 -> replace(table, entry.withKey(entry.key() + "_renamed"));
                case 1 -> table.withEntries(table.entries().stream().filter(each -> !each.id().equals(entry.id()))
                        .toList());
                case 2 -> replace(table, OwnedRows.withAside(entry, AsideReason.OWNER_TRASHED, !owner.trashed));
                default -> replace(table, entry.withOwner(Optional.empty()));
            };
            assertThat(OwnedRows.refusal(table, after, false)).as(this.seed + ": breaking an owned row")
                    .isNotNull().contains(entry.key());
            final List<TranslationTable.Entry> claimed = new ArrayList<>(table.entries());
            claimed.add(TranslationTable.Entry.create("claimed." + this.random.nextInt(1000), Map.of(),
                    Optional.empty()).withOwner(entry.owner()));
            assertThat(OwnedRows.refusal(table, table.withEntries(claimed), false)).isNotNull();
        }

        /**
         * Exports every table as CSV and imports it again, as a translator's round trip through a spreadsheet does.
         */
        private void reimport() {
            final CsvFormat csv = new CsvFormat();
            for (final ProjectDocument<TranslationTable> table : List.copyOf(this.tables.values())) {
                final FileSet files = csv.write(table.content());
                final TranslationTable read = csv.read(files, table.content()).getOrThrow(AssertionError::new);
                assertThat(OwnedRows.refusal(table.content(), read, false)).as(this.seed + ": import").isNull();
                this.store(new ProjectDocument<>(TranslationModule.TABLE, table.id(), table.name(), read));
            }
        }

        /**
         * Checks both invariants.
         *
         * @param when the step, for the message
         */
        private void check(@NotNull final String when) {
            final String at = "seed " + this.seed + ", " + when;
            for (final Owner owner : this.owners) {
                for (final String slot : SLOTS) {
                    final StringRef ref = owner.refs.get(slot);
                    final ProjectDocument<TranslationTable> table = this.tables.get(ref.table().id());
                    assertThat(table).as(at + ": table of " + slot).isNotNull();
                    final TranslationTable.Entry entry = entry(table.content(), ref);
                    assertThat(entry.key()).as(at + ": key").isEqualTo(owner.keys.get(slot));
                    final TranslationTable.Text source = entry.texts().get("en");
                    assertThat(source == null ? "" : source.text()).as(at + ": text of " + slot)
                            .isEqualTo(owner.texts.get(slot));
                    assertThat(entry.owner()).as(at + ": owner").hasValue(new TranslationTable.Owner(
                            owner.ownerRef(slot),
                            owner.trashed ? Set.of(AsideReason.OWNER_TRASHED) : Set.of()));
                }
            }
            for (final ProjectDocument<TranslationTable> table : this.tables.values()) {
                final List<String> keys = table.content().entries().stream().map(TranslationTable.Entry::key)
                        .toList();
                assertThat(keys).as(at + ": keys are unique").doesNotHaveDuplicates();
                for (final TranslationTable.Entry entry : table.content().entries()) {
                    final String de = this.translations.get(entry.id() + "/de");
                    if (de != null) {
                        assertThat(entry.texts().get("de")).as(at + ": translation of " + entry.key()).isNotNull();
                        assertThat(entry.texts().get("de").text()).as(at + ": translation of " + entry.key())
                                .isEqualTo(de);
                    }
                    final TranslationTable.Text source = entry.texts().get("en");
                    final String current = source == null ? null : TextHash.of(source.text());
                    entry.texts().forEach((locale, text) -> text.basis().filter(basis -> !basis.equals(current))
                            .ifPresent(basis -> assertThat(entry.earlierSources()).as(at + ": what "
                                    + entry.key() + " in " + locale + " was written from").containsKey(basis)));
                }
            }
            final long owned = this.tables.values().stream().flatMap(table -> table.content().entries().stream())
                    .filter(entry -> entry.owner().isPresent()).count();
            assertThat(owned).as(at + ": one row per text").isEqualTo((long) this.owners.size() * SLOTS.size());
            final long cast = this.tables.values().stream()
                    .filter(table -> OwnedRows.holdsRowsOf(table.content(), CAST)).count();
            assertThat(cast).as(at + ": one table per owner module").isLessThanOrEqualTo(1);
        }

        /**
         * Runs the action on the stored tables and stores what it wrote.
         *
         * @param request the request
         * @return the result
         */
        @NotNull
        private ActionRunResult<OwnedTextResult> run(@NotNull final OwnedText request) {
            return this.run(request, run -> run.calledBy(CAST));
        }

        /**
         * Runs the action on the stored tables for a given caller and stores what it wrote. The person may change every
         * owner, as one of the owner module's documents, unless {@code who} says otherwise.
         *
         * @param request the request
         * @param who     who runs the action and what the person may do with which document
         * @return the result
         */
        @NotNull
        private ActionRunResult<OwnedTextResult> run(@NotNull final OwnedText request,
                                                     @NotNull final UnaryOperator<ActionRun<OwnedText,
                                                             OwnedTextResult>> who) {
            ActionRun<OwnedText, OwnedTextResult> run = ModuleTester.of(TranslationModule.class)
                    .action(OwnedText.ACTION).documents(this.tables.values().toArray(ProjectDocument<?>[]::new))
                    .person("Aiko");
            for (final Owner owner : this.owners) {
                run = run.rights(owner.document, DocumentRights.change(CAST));
            }
            final ActionRunResult<OwnedTextResult> result = who.apply(run).run(request);
            if (result.failed()) {
                return result;
            }
            result.applied().assertStored();
            for (final OwnedTextResult.OwnedString string : result.requireOutput().strings()) {
                final DocumentRef ref = string.string().table();
                final ProjectDocument<TranslationTable> known = this.tables.get(ref.id());
                this.store(new ProjectDocument<>(TranslationModule.TABLE, ref.id(),
                        known == null ? "Cast" : known.name(),
                        result.applied().document(TranslationModule.TABLE, ref)));
            }
            return result;
        }

        /**
         * Stores a table.
         *
         * @param table the table
         */
        private void store(@NotNull final ProjectDocument<TranslationTable> table) {
            this.tables.put(table.id(), table);
        }

        /**
         * Picks an owner.
         *
         * @return the owner
         */
        @NotNull
        private Owner owner() {
            return this.owners.get(this.random.nextInt(this.owners.size()));
        }

        /**
         * Returns a random text, sometimes with characters a key may not hold.
         *
         * @return the text
         */
        @NotNull
        private String text() {
            final String[] words = {"Mira", "the smith", "Ölfass", "黒猫", "a \"quoted\" line", "Fire!", "x,y;z"};
            return words[this.random.nextInt(words.length)] + " " + this.random.nextInt(50);
        }

        /**
         * Returns the row a reference points at.
         *
         * @param table the table
         * @param ref   the reference
         * @return the row
         */
        @NotNull
        private static TranslationTable.Entry entry(@NotNull final TranslationTable table,
                                                    @NotNull final StringRef ref) {
            return table.entries().stream().filter(each -> each.id().equals(ref.entry())).findFirst()
                    .orElseThrow(() -> new AssertionError("The row " + ref + " is gone"));
        }

        /**
         * Returns a table with one row replaced.
         *
         * @param table the table
         * @param entry the new row, with the id of the row it replaces
         * @return the table
         */
        @NotNull
        private static TranslationTable replace(@NotNull final TranslationTable table,
                                                @NotNull final TranslationTable.Entry entry) {
            return table.withEntries(table.entries().stream()
                    .map(each -> each.id().equals(entry.id()) ? entry : each).toList());
        }
    }

    /**
     * An owner as the test owner module keeps it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Owner {

        /**
         * The owner document.
         */
        @NotNull
        private final DocumentRef document;

        /**
         * The owner's key.
         */
        @NotNull
        private final String key;

        /**
         * The reference of each slot's text.
         */
        @NotNull
        private final Map<String, StringRef> refs = new HashMap<>();

        /**
         * The key of each slot's text, as it was given.
         */
        @NotNull
        private final Map<String, String> keys = new HashMap<>();

        /**
         * Each slot's text as the owner's editor shows it.
         */
        @NotNull
        private final Map<String, String> texts = new HashMap<>();

        /**
         * Whether the owner is in the trash.
         */
        private boolean trashed;

        /**
         * Creates an owner.
         *
         * @param document the owner document
         * @param key      the owner's key
         */
        Owner(@NotNull final DocumentRef document, @NotNull final String key) {
            this.document = document;
            this.key = key;
        }

        /**
         * Returns the owner of a slot's text.
         *
         * @param slot the slot
         * @return the owner
         */
        @NotNull
        OwnerRef ownerRef(@NotNull final String slot) {
            return new OwnerRef(this.document, slot, CAST);
        }
    }
}
