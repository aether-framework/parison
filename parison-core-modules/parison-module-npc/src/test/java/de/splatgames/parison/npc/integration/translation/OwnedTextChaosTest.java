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

package de.splatgames.parison.npc.integration.translation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs random sequences of what people do with characters and their texts: making characters, typing names and
 * descriptions over fresh and stale texts, changing a character's key, trashing through the module and through the
 * platform, restoring, and restoring texts. Each step is one action, stored whole or not at all, with Translation's
 * real owned-text action on a model of the tables.
 *
 * <p>After every step: a character and its texts stay together (every link names its own row, at most one row per
 * text), a row's key never changes, keys are unique in a table, a stored text is the text last typed, a refused text
 * is quoted back, a row is marked trashed exactly while the module trashed its character, and the row of a character
 * that is gone for good keeps its words and says so.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextChaosTest {

    /**
     * The steps of one run.
     */
    private static final int STEPS = 120;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89, 144, 233);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a character and its texts stay together through every step, no typed text is lost, and no owned "
            + "text outlives its owner")
    void staysTogether(final long seed) {
        new Run(seed).go();
    }

    /**
     * One run's model.
     */
    private static final class Run {

        /**
         * The seed, for messages.
         */
        private final long seed;

        /**
         * The source of chance.
         */
        @NotNull
        private final Random random;

        /**
         * The stored tables by id.
         */
        @NotNull
        private final Map<String, ProjectDocument<TranslationTable>> tables = new LinkedHashMap<>();

        /**
         * The characters by id, live and trashed.
         */
        @NotNull
        private final Map<String, Model> characters = new LinkedHashMap<>();

        /**
         * The text last stored per character and slot.
         */
        @NotNull
        private final Map<String, String> texts = new HashMap<>();

        /**
         * The key each row got when it was made, per character and slot.
         */
        @NotNull
        private final Map<String, String> keys = new HashMap<>();

        /**
         * The table changes of the step being run; stored only when the step succeeds.
         */
        @NotNull
        private final List<ActionRunResult<OwnedTextResult>> pending = new ArrayList<>();

        /**
         * Creates the run.
         *
         * @param seed the seed
         */
        Run(final long seed) {
            this.seed = seed;
            this.random = new Random(seed);
        }

        /**
         * Runs the steps.
         */
        void go() {
            for (int step = 0; step < STEPS; step++) {
                final List<Model> live = this.characters.values().stream().filter(model -> !model.trashed).toList();
                final int pick = live.isEmpty() ? 0 : this.random.nextInt(18);
                final String what = switch (pick) {
                    case 0, 1 -> this.create(live);
                    case 2, 3, 4, 5 -> this.type(this.pickOf(live), false);
                    case 6 -> this.type(this.pickOf(live), true);
                    case 7 -> this.rekey(this.pickOf(live));
                    case 8 -> this.trash(this.pickOf(live));
                    case 9 -> this.platformTrash(this.pickOf(live));
                    case 10 -> this.platformRestore();
                    case 11 -> this.restoreTexts(this.pickOf(live));
                    case 12, 13 -> this.unlink(this.pickOf(live));
                    case 14 -> this.translatorEdit();
                    case 15 -> this.purge();
                    case 16 -> this.agentType(this.pickOf(live));
                    default -> this.inherit(this.pickOf(live), live);
                };
                this.check("seed " + this.seed + " step " + step + " (" + what + ")");
            }
        }

        /**
         * Makes a character the way the platform does, without texts, sometimes from an archetype. Keys repeat on
         * purpose.
         *
         * @param live the characters not in the trash
         * @return the step's name
         */
        @NotNull
        private String create(@NotNull final List<Model> live) {
            final Model model = new Model(UUID.randomUUID().toString(),
                    List.of("mira", "tom", "aiko", "hero").get(this.random.nextInt(4)));
            if (!live.isEmpty() && this.random.nextBoolean()) {
                model.archetype = this.pickOf(live);
            }
            this.characters.put(model.id, model);
            return "create " + model.key;
        }

        /**
         * Lets a character inherit from another, as choosing an archetype does.
         *
         * @param model the character
         * @param live  the characters not in the trash
         * @return the step's name
         */
        @NotNull
        private String inherit(@NotNull final Model model, @NotNull final List<Model> live) {
            final Model archetype = this.pickOf(live);
            model.archetype = archetype == model ? null : archetype;
            return "inherit";
        }

        /**
         * Returns the text a character's editor shows for a slot: the own text while the character links its row,
         * otherwise the text it inherits, as the editor resolves it.
         *
         * @param model the character
         * @param slot  the slot
         * @return the text shown, {@code null} if none
         */
        @Nullable
        private String shown(@NotNull final Model model, @NotNull final String slot) {
            Model at = model;
            for (int depth = 0; at != null && depth < 8; depth++) {
                if (at.links.containsKey(slot)) {
                    return this.texts.get(at.id + "/" + slot);
                }
                at = at.archetype;
            }
            return null;
        }

        /**
         * Drops a character's link to its row while the row stays, as restoring an older version, undoing or
         * importing the character does.
         *
         * @param model the character
         * @return the step's name
         */
        @NotNull
        private String unlink(@NotNull final Model model) {
            final String slot = CharacterTexts.SLOTS.get(this.random.nextInt(2));
            model.links.remove(slot);
            return "unlink " + slot;
        }

        /**
         * Changes the source text of an owned row in the Translation editor, as a translator may.
         *
         * @return the step's name
         */
        @NotNull
        private String translatorEdit() {
            for (final ProjectDocument<TranslationTable> table : this.tables.values()) {
                final List<TranslationTable.Entry> owned = table.content().entries().stream()
                        .filter(entry -> entry.owner().isPresent()).toList();
                if (owned.isEmpty()) {
                    continue;
                }
                final TranslationTable.Entry entry = this.pickOf(owned);
                final String text = "Translator " + this.random.nextInt(1000);
                final List<TranslationTable.Entry> entries = new ArrayList<>(table.content().entries());
                entries.set(entries.indexOf(entry), OwnedRows.withSource(table.content(), entry, text));
                final TranslationTable after = table.content().withEntries(entries);
                assertThat(OwnedRows.refusal(table.content(), after, false)).as("%d: a translator's edit", this.seed)
                        .isNull();
                this.tables.put(table.id(), new ProjectDocument<>(TranslationModule.TABLE, table.id(), table.name(),
                        after));
                final TranslationTable.Owner owner = entry.owner().orElseThrow();
                this.texts.put(owner.ref().document().id() + "/" + owner.ref().slot(), text);
                return "translator edit";
            }
            return "nothing to translate";
        }

        /**
         * Tells every table what happened to some characters, as the platform does on its own trash paths.
         *
         * @param models the characters
         * @param fate   what happened
         */
        private void follow(@NotNull final List<Model> models, @NotNull final OwnerChange.Fate fate) {
            final Set<DocumentRef> documents = new HashSet<>();
            models.forEach(model -> documents.add(DocumentRef.of(model.id)));
            final OwnerChange change = new OwnerChange(documents, fate);
            for (final ProjectDocument<TranslationTable> table : List.copyOf(this.tables.values())) {
                this.tables.put(table.id(), new ProjectDocument<>(TranslationModule.TABLE, table.id(), table.name(),
                        OwnedRows.follow(table.content(), change)));
            }
        }

        /**
         * Purges a trashed character once its undo window has passed.
         *
         * @return the step's name
         */
        @NotNull
        private String purge() {
            final List<Model> trashed = this.characters.values().stream().filter(model -> model.trashed).toList();
            if (trashed.isEmpty()) {
                return "nothing to purge";
            }
            final Model model = this.pickOf(trashed);
            this.follow(List.of(model), OwnerChange.Fate.REMOVED);
            this.characters.remove(model.id);
            this.characters.values().stream().filter(other -> other.archetype == model)
                    .forEach(other -> other.archetype = null);
            return "purge";
        }

        /**
         * Types a name or a description.
         *
         * @param model the character
         * @param stale whether the editor showed an outdated text
         * @return the step's name
         */
        @NotNull
        private String type(@NotNull final Model model, final boolean stale) {
            final String slot = CharacterTexts.SLOTS.get(this.random.nextInt(2));
            final String typed = this.random.nextInt(8) == 0 ? "" : "Text " + this.random.nextInt(1000);
            final String shown = this.shown(model, slot);
            final String base = stale ? "old " + this.random.nextInt(5) : shown;
            final boolean linked = model.links.containsKey(slot);
            this.pending.clear();
            try {
                final CharacterTexts.Written written = CharacterTexts.write(model.document(), slot, typed, base,
                        false, this::run);
                assertThat(written.string().text()).as("%d: the stored text", this.seed).isEqualTo(typed);
                assertThat(model.retired).as("%d: a write on a trashed row", this.seed).doesNotContain(slot);
                this.commit();
                this.texts.put(model.id + "/" + slot, typed);
                written.link().ifPresent(link -> model.link(slot, link));
                return "type " + slot;
            } catch (final ActionFailure failure) {
                assertThat(failure.getMessage()).as("%d: a refused text is quoted back", this.seed)
                        .contains("Your text: \"" + typed + "\"");
                final boolean expected = model.retired.contains(slot)
                        || (linked && stale && shown != null && !shown.equals(typed));
                assertThat(expected).as("%d: refused without cause: %s", this.seed, failure.getMessage()).isTrue();
                this.pending.clear();
                return "type refused";
            }
        }

        /**
         * Writes a name or a description as an agent does: its base is the text of the owned row as Translation lists
         * it, linked or not, and the empty text when there is no row.
         *
         * <p>The write must be refused exactly when the row is set aside, when there is no row but the agent claims to
         * have read a text, or when the row holds another text than the agent read and than it typed.
         *
         * @param model the character
         * @return the step's name
         */
        @NotNull
        private String agentType(@NotNull final Model model) {
            final String slot = CharacterTexts.SLOTS.get(this.random.nextInt(2));
            final String typed = this.random.nextInt(8) == 0 ? "" : "Agent " + this.random.nextInt(1000);
            final String current = this.texts.get(model.id + "/" + slot);
            final boolean missing = current == null;
            final String base = switch (this.random.nextInt(4)) {
                case 0 -> "";
                case 1 -> "old " + this.random.nextInt(5);
                default -> missing ? "" : current;
            };
            this.pending.clear();
            try {
                final CharacterTexts.Written written = CharacterTexts.write(model.document(), slot, typed, base, true,
                        this::run);
                assertThat(written.string().text()).as("%d: the agent's stored text", this.seed).isEqualTo(typed);
                assertThat(model.retired).as("%d: an agent's write on a trashed row", this.seed).doesNotContain(slot);
                assertThat(missing ? base.isEmpty() : base.equals(current) || current.equals(typed))
                        .as("%d: the agent's text overwrote a text it never read", this.seed).isTrue();
                this.commit();
                this.texts.put(model.id + "/" + slot, typed);
                written.link().ifPresent(link -> model.link(slot, link));
                return "agent type " + slot;
            } catch (final ActionFailure failure) {
                assertThat(failure.getMessage()).as("%d: a refused agent text is quoted back", this.seed)
                        .contains("Your text: \"" + typed + "\"");
                final boolean expected = model.retired.contains(slot)
                        || (missing ? !base.isEmpty() : !base.equals(current) && !current.equals(typed));
                assertThat(expected).as("%d: agent refused without cause: %s", this.seed, failure.getMessage())
                        .isTrue();
                this.pending.clear();
                return "agent type refused";
            }
        }

        /**
         * Changes a character's own key, as a person renaming its export key does.
         *
         * @param model the character
         * @return the step's name
         */
        @NotNull
        private String rekey(@NotNull final Model model) {
            model.key = model.key + "_" + this.random.nextInt(9);
            return "rekey";
        }

        /**
         * Trashes a character through the module.
         *
         * @param model the character
         * @return the step's name
         * @throws AssertionError if Translation refuses
         */
        @NotNull
        private String trash(@NotNull final Model model) {
            this.pending.clear();
            try {
                CharacterTexts.mark(model.id, true, this::run);
            } catch (final ActionFailure failure) {
                return fail("%d: trashing refused: %s", this.seed, failure.getMessage());
            }
            this.commit();
            model.trashed = true;
            for (final String slot : CharacterTexts.SLOTS) {
                if (this.texts.containsKey(model.id + "/" + slot)) {
                    model.retired.add(slot);
                }
            }
            return "trash";
        }

        /**
         * Trashes a character through the platform, without the module, which tells the tables.
         *
         * @param model the character
         * @return the step's name
         */
        @NotNull
        private String platformTrash(@NotNull final Model model) {
            this.follow(List.of(model), OwnerChange.Fate.TRASHED);
            model.trashed = true;
            for (final String slot : CharacterTexts.SLOTS) {
                if (this.texts.containsKey(model.id + "/" + slot)) {
                    model.retired.add(slot);
                }
            }
            return "platform trash";
        }

        /**
         * Restores a trashed character through the platform, which brings its texts back with it.
         *
         * @return the step's name
         */
        @NotNull
        private String platformRestore() {
            final List<Model> trashed = this.characters.values().stream().filter(model -> model.trashed).toList();
            if (trashed.isEmpty()) {
                return "nothing to restore";
            }
            final Model model = this.pickOf(trashed);
            this.follow(List.of(model), OwnerChange.Fate.RESTORED);
            model.trashed = false;
            model.retired.clear();
            return "platform restore";
        }

        /**
         * Restores a live character's texts.
         *
         * @param model the character
         * @return the step's name
         * @throws AssertionError if Translation refuses
         */
        @NotNull
        private String restoreTexts(@NotNull final Model model) {
            this.pending.clear();
            try {
                CharacterTexts.mark(model.id, false, this::run);
            } catch (final ActionFailure failure) {
                return fail("%d: restoring refused: %s", this.seed, failure.getMessage());
            }
            this.commit();
            model.retired.clear();
            return "restore texts";
        }

        /**
         * Runs one request on the tables as they were before the step, as nested actions see them.
         *
         * @param request the request
         * @return Translation's answer
         * @throws ActionFailure if Translation refuses
         */
        @NotNull
        private OwnedTextResult run(@NotNull final OwnedText request) throws ActionFailure {
            final ActionRunResult<OwnedTextResult> result = ModuleTester.of(TranslationModule.class)
                    .action(OwnedText.ACTION).documents(this.tables.values().toArray(ProjectDocument<?>[]::new))
                    .person("Aiko").calledBy(NpcApi.ID).run(request);
            if (result.failed()) {
                throw new ActionFailure(String.valueOf(result.failure()));
            }
            if (!result.edits().isEmpty()) {
                result.applied().assertStored();
                this.pending.add(result);
            }
            return result.requireOutput();
        }

        /**
         * Stores the table changes of a successful step.
         */
        private void commit() {
            assertThat(this.pending).as("%d: one step changes the tables once", this.seed).hasSizeLessThanOrEqualTo(1);
            for (final ActionRunResult<OwnedTextResult> result : this.pending) {
                final Set<String> touched = new HashSet<>();
                result.requireOutput().strings().forEach(string -> touched.add(string.table()));
                for (final String id : touched) {
                    final ProjectDocument<TranslationTable> known = this.tables.get(id);
                    this.tables.put(id, new ProjectDocument<>(TranslationModule.TABLE, id,
                            known == null ? CharacterTexts.TABLE_NAME : known.name(),
                            result.applied().document(TranslationModule.TABLE, id)));
                }
            }
            this.pending.clear();
        }

        /**
         * Checks the invariants.
         *
         * @param when the step, for the message
         */
        private void check(@NotNull final String when) {
            final Map<String, Integer> rows = new HashMap<>();
            for (final ProjectDocument<TranslationTable> table : this.tables.values()) {
                final Set<String> keys = new HashSet<>();
                for (final TranslationTable.Entry entry : table.content().entries()) {
                    assertThat(keys.add(entry.key())).as("%s: key %s twice", when, entry.key()).isTrue();
                    if (entry.owner().isEmpty()) {
                        continue;
                    }
                    final TranslationTable.Owner owner = entry.owner().get();
                    final String slotKey = owner.ref().document().id() + "/" + owner.ref().slot();
                    rows.merge(slotKey, 1, Integer::sum);
                    final String first = this.keys.putIfAbsent(slotKey, entry.key());
                    assertThat(first == null ? entry.key() : first).as("%s: the key of %s", when, slotKey)
                            .isEqualTo(entry.key());
                    assertThat(OwnedRows.source(table.content(), entry)).as("%s: the text of %s", when, slotKey)
                            .isEqualTo(this.texts.getOrDefault(slotKey, ""));
                    final Model model = this.characters.get(owner.ref().document().id());
                    if (model == null) {
                        assertThat(owner.aside()).as("%s: the owner of %s is gone for good", when, slotKey)
                                .contains(AsideReason.OWNER_REMOVED);
                        continue;
                    }
                    assertThat(owner.retired()).as("%s: the trash mark of %s", when, slotKey)
                            .isEqualTo(model.retired.contains(owner.ref().slot()));
                }
            }
            rows.forEach((slotKey, count) -> assertThat(count).as("%s: rows of %s", when, slotKey).isEqualTo(1));
            for (final Model model : this.characters.values()) {
                for (final Map.Entry<String, StringRef> link : model.links.entrySet()) {
                    final ProjectDocument<TranslationTable> table = this.tables.get(link.getValue().table().id());
                    assertThat(table).as("%s: the table %s links", when, model.id).isNotNull();
                    final Optional<TranslationTable.Entry> entry = table.content().entries().stream()
                            .filter(found -> found.id().equals(link.getValue().entry())).findFirst();
                    assertThat(entry).as("%s: the row %s links", when, model.id).isPresent();
                    assertThat(entry.get().owner().orElseThrow().ref().document().id()).isEqualTo(model.id);
                    assertThat(entry.get().owner().orElseThrow().ref().slot()).isEqualTo(link.getKey());
                }
            }
        }

        /**
         * Picks one element.
         *
         * @param <T>  the element type
         * @param from the elements
         * @return one of them
         */
        @NotNull
        private <T> T pickOf(@NotNull final List<T> from) {
            return from.get(this.random.nextInt(from.size()));
        }
    }

    /**
     * A character as the model holds it.
     */
    private static final class Model {

        /**
         * The document id.
         */
        @NotNull
        private final String id;

        /**
         * The character's own key.
         */
        @NotNull
        private String key;

        /**
         * The character it inherits from, if any.
         */
        @Nullable
        private Model archetype;

        /**
         * The rows the character links, by slot.
         */
        @NotNull
        private final Map<String, StringRef> links = new HashMap<>();

        /**
         * Whether the character is in the trash.
         */
        private boolean trashed;

        /**
         * The slots whose rows should carry the trash mark: those that had a row when the character was trashed. A
         * slot first written afterwards gets a fresh row without the mark.
         */
        @NotNull
        private final Set<String> retired = new HashSet<>();

        /**
         * Creates a character.
         *
         * @param id  the id
         * @param key the key
         */
        Model(@NotNull final String id, @NotNull final String key) {
            this.id = id;
            this.key = key;
        }

        /**
         * Links a row.
         *
         * @param slot   the slot
         * @param string the row
         */
        void link(@NotNull final String slot, @NotNull final StringRef string) {
            this.links.put(slot, string);
        }

        /**
         * Returns the character's document.
         *
         * @return the document
         */
        @NotNull
        ProjectDocument<CharacterContent> document() {
            final CharacterValues values = new CharacterValues(Optional.ofNullable(this.links.get("name")),
                    Optional.ofNullable(this.links.get("description")), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty());
            return new ProjectDocument<>(NpcApi.CHARACTER, this.id, this.key, new CharacterContent(this.key,
                    List.of(), Optional.empty(), values, List.of(), Map.of(), OptionalInt.empty()));
        }

        /**
         * Names the character, for messages.
         *
         * @return the id and key
         */
        @NotNull
        @Override
        public String toString() {
            return this.id + "/" + this.key + (this.trashed ? " (trashed)" : "")
                    + (this.retired.isEmpty() ? "" : " (retired " + this.retired + ")");
        }
    }
}
