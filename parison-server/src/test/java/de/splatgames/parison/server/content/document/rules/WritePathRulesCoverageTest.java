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

package de.splatgames.parison.server.content.document.rules;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.keyed.KeyedModule;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks that every path that writes a document's content keeps the rules its type declares: a key another document
 * of the project holds, in the project or in the trash, refuses the write with a conflict that names that document,
 * and the refused write changes nothing; a type held once per project is created on the first list and never twice.
 *
 * <p>A guard over the service's public methods fails when a method is added that is neither probed here nor named as
 * one that writes no content, so a new write path cannot slip past the rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WritePathRulesCoverageTest extends KeyedServer {

    /**
     * The public methods of the document service that write content, each with the probe that covers it.
     */
    @NotNull
    private static final Map<String, String> PROBED = Map.of(
            "create", "aSecondOneIsRefusedAndAListCreatesTheFirstOnce, aDeckSavedInPartsKeepsItsKeys",
            "createWithContent", "aCreationWithATakenKeyIsRefused; the edit guard on every creation, and the owner's "
                    + "restore of an archive as the only one it does not ask: "
                    + "OwnedRowsWriteTest.aCreationIsJudgedByTheGuard",
            "createOnce", "aCreationOfAChosenIdWithATakenKeyIsRefusedAndMayBeRepeated",
            "replace", "aReplacementWithATakenKeyIsRefusedAndTheValueStays; the edit guard, delegated writes and "
                    + "hidden rows on every caller: OwnedRowsWriteTest",
            "saveParts", "aDeckSavedInPartsKeepsItsKeys",
            "applyLive", "writes through the same parted storage write as saveParts, which claims the keys",
            "restoreParts", "writes through the same parted storage write as saveParts, which claims the keys",
            "list", "aSecondOneIsRefusedAndAListCreatesTheFirstOnce",
            "createOnesOf", "turningOnCreatesTheAnnouncedOneOnceBesideLists");

    /**
     * The public methods of the document service that take a user and write no content, each with the reason.
     */
    @NotNull
    private static final Map<String, String> UNTOUCHED = Map.ofEntries(
            Map.entry("read", "reads"),
            Map.entry("readAllRows", "reads"),
            Map.entry("migrate", "returns migrated content without storing it"),
            Map.entry("rename", "changes the name, not the content"),
            Map.entry("change", "changes the name and the folder, not the content"),
            Map.entry("delete", "moves the document to the trash, where it keeps its keys"),
            Map.entry("partIndex", "reads"),
            Map.entry("readParts", "reads"),
            Map.entry("searchObjects", "reads"),
            Map.entry("layerUses", "reads"),
            Map.entry("undoRefusal", "tells what an undo would leave without its target, without storing anything"),
            Map.entry("hiddenPlaces", "reads"),
            Map.entry("rowSight", "reads"),
            Map.entry("measuredFor", "measures the shown content without storing it"),
            Map.entry("plannedOnes", "names the documents turning modules on would create, without creating them"));

    /**
     * Creates the test.
     */
    WritePathRulesCoverageTest() {
        // The fields are set by Spring and by start().
    }

    /**
     * Starts a fresh project.
     */
    @BeforeEach
    void startProject() {
        this.start();
    }

    /**
     * Every public method of the service that acts for a user is probed or named as one that writes no content.
     */
    @Test
    void everyWritePathOfTheServiceIsProbed() {
        final Set<String> found = new TreeSet<>();
        for (final Method method : DocumentService.class.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers()) && Arrays.asList(method.getParameterTypes())
                    .contains(UserEntity.class)) {
                found.add(method.getName());
            }
        }
        final Set<String> known = new TreeSet<>(PROBED.keySet());
        known.addAll(UNTOUCHED.keySet());
        assertThat(found).as("a public method of the document service is neither probed for the document rules nor "
                + "named as one that writes no content").isSubsetOf(known);
    }

    /**
     * The first list creates the one almanac, once, even when lists run at the same moment; a second creation is
     * refused naming the first; the trash keeps the place until it is emptied.
     *
     * @throws Exception if a list fails
     */
    @Test
    void aSecondOneIsRefusedAndAListCreatesTheFirstOnce() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            final List<Future<?>> lists = new ArrayList<>();
            for (int count = 0; count < 4; count++) {
                lists.add(pool.submit(() -> this.documents.list(this.projectId, this.kira())));
            }
            for (final Future<?> list : lists) {
                list.get(Patience.seconds(60), TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
        final List<UUID> almanacs = this.live(KeyedModule.ALMANACS.name());
        assertThat(almanacs).hasSize(1);
        this.documents.list(this.projectId, this.kira());
        assertThat(this.live(KeyedModule.ALMANACS.name())).isEqualTo(almanacs);
        final DocumentEntity almanac = this.documents.read(this.projectId, almanacs.getFirst(), this.kira())
                .document();
        assertThat(almanac.name()).isEqualTo("Almanac");

        refusedFor(() -> this.documents.create(this.projectId, KeyedModule.ID.value(), KeyedModule.ALMANACS.name(),
                "Second", this.kira()), "Almanac");
        assertThat(this.live(KeyedModule.ALMANACS.name())).isEqualTo(almanacs);

        this.documents.delete(this.projectId, almanac.id(), almanac.version(), this.kira());
        this.documents.list(this.projectId, this.kira());
        assertThat(this.live(KeyedModule.ALMANACS.name())).as("the trash keeps the place of the one almanac").isEmpty();
        refusedFor(() -> this.documents.create(this.projectId, KeyedModule.ID.value(), KeyedModule.ALMANACS.name(),
                "Second", this.kira()), "Almanac");

        this.emptyTrash();
        this.documents.list(this.projectId, this.kira());
        assertThat(this.live(KeyedModule.ALMANACS.name())).hasSize(1).doesNotContainAnyElementsOf(almanacs);
    }

    /**
     * Turning a module on announces the one almanac and creates exactly that, once, even while lists that create it
     * run at the same moment; afterwards neither the plan nor another turn-on names or creates a second one.
     *
     * @throws Exception if a call fails
     */
    @Test
    void turningOnCreatesTheAnnouncedOneOnceBesideLists() throws Exception {
        final List<String> modules = List.of(KeyedModule.ID.value());
        assertThat(this.documents.plannedOnes(this.projectId, modules, null, this.kira()))
                .extracting(DocumentService.PlannedOne::name).containsExactly("Almanac");
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        final List<Future<List<DocumentEntity>>> turnOns = new ArrayList<>();
        try {
            final List<Future<?>> lists = new ArrayList<>();
            for (int count = 0; count < 2; count++) {
                turnOns.add(pool.submit(() -> this.documents.createOnesOf(this.projectId, modules, null,
                        this.kira())));
                lists.add(pool.submit(() -> this.documents.list(this.projectId, this.kira())));
            }
            for (final Future<?> list : lists) {
                list.get(Patience.seconds(60), TimeUnit.SECONDS);
            }
            for (final Future<List<DocumentEntity>> turnOn : turnOns) {
                turnOn.get(Patience.seconds(60), TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
        final List<UUID> almanacs = this.live(KeyedModule.ALMANACS.name());
        assertThat(almanacs).hasSize(1);
        final List<UUID> created = new ArrayList<>();
        for (final Future<List<DocumentEntity>> turnOn : turnOns) {
            turnOn.get(Patience.seconds(1), TimeUnit.SECONDS).forEach(document -> created.add(document.id()));
        }
        assertThat(created).as("a turn-on returns only what it created").isSubsetOf(almanacs).hasSizeLessThan(2);
        assertThat(this.documents.plannedOnes(this.projectId, modules, null, this.kira())).isEmpty();
        assertThat(this.documents.createOnesOf(this.projectId, modules, null, this.kira())).isEmpty();
        assertThat(this.live(KeyedModule.ALMANACS.name())).isEqualTo(almanacs);
    }

    /**
     * A creation with a key another card holds, as its current or a former key, is refused and creates nothing.
     */
    @Test
    void aCreationWithATakenKeyIsRefused() {
        final DocumentEntity first = this.createCard("First", new KeyedModule.Card("k2", List.of("k1"), "a"));
        refusedFor(() -> this.createCard("Second", new KeyedModule.Card("k1", List.of(), "b")), "First");
        refusedFor(() -> this.createCard("Third", new KeyedModule.Card("k9", List.of("k2"), "c")), "First");
        assertThat(this.live(KeyedModule.CARDS.name())).containsExactly(first.id());
        assertThat(this.indexOf(first.id())).containsExactly("export_key=k1", "export_key=k2");
        final DocumentEntity other = this.createCard("Other", new KeyedModule.Card("k3", List.of(), "d"));
        assertThat(this.indexOf(other.id())).containsExactly("export_key=k3");
    }

    /**
     * A creation of a chosen id with a key another card holds is refused and uses up nothing: the same id is free for
     * a creation with another key, and once that is made, asking again makes and changes nothing.
     */
    @Test
    void aCreationOfAChosenIdWithATakenKeyIsRefusedAndMayBeRepeated() {
        final DocumentEntity first = this.createCard("First", new KeyedModule.Card("k1", List.of(), "a"));
        final UUID id = UUID.randomUUID();
        refusedFor(() -> this.createOnce(id, new KeyedModule.Card("k1", List.of(), "b")), "First");
        assertThat(this.live(KeyedModule.CARDS.name())).containsExactly(first.id());

        this.createOnce(id, new KeyedModule.Card("k2", List.of(), "c"));
        this.createOnce(id, new KeyedModule.Card("k3", List.of(), "d"));
        assertThat(this.live(KeyedModule.CARDS.name())).containsExactlyInAnyOrder(first.id(), id);
        assertThat(this.stored(id).text()).isEqualTo("c");
        assertThat(this.indexOf(id)).containsExactly("export_key=k2");
    }

    /**
     * Creates a card of a chosen id, unless the id was used.
     *
     * @param id   the id
     * @param card the content
     */
    private void createOnce(@NotNull final UUID id, @NotNull final KeyedModule.Card card) {
        this.documents.createOnce(this.projectId, id, null, KeyedModule.ID.value(), KeyedModule.CARDS.name(),
                "Chosen", content(card), this.kira());
    }

    /**
     * A replacement that takes another card's key is refused and leaves the stored card as it was; a key a card gives
     * up is free for another.
     */
    @Test
    void aReplacementWithATakenKeyIsRefusedAndTheValueStays() {
        final DocumentEntity first = this.createCard("First", new KeyedModule.Card("k1", List.of(), "a"));
        final DocumentEntity second = this.createCard("Second", new KeyedModule.Card("k2", List.of(), "b"));
        final KeyedModule.Card before = this.stored(second.id());
        final ApiException refused = refusedFor(() -> this.documents.replace(this.projectId, second.id(),
                content(new KeyedModule.Card("k1", List.of(), "changed")), 1, second.version(), this.kira()),
                "First");
        assertThat(refused.properties().get("keysTaken").toString()).contains("k1").contains(first.id().toString());
        assertThat(this.stored(second.id())).isEqualTo(before);
        assertThat(this.indexOf(second.id())).containsExactly("export_key=k2");

        // The first card is re-keyed and keeps its former key; then it gives the former key up.
        final DocumentEntity renamed = this.documents.replace(this.projectId, first.id(), content(
                new KeyedModule.Card("k3", List.of("k1"), "a")), 1, first.version(), this.kira()).document();
        refusedFor(() -> this.documents.replace(this.projectId, second.id(), content(new KeyedModule.Card("k1",
                List.of(), "b")), 1, second.version(), this.kira()), "First");
        this.documents.replace(this.projectId, first.id(), content(new KeyedModule.Card("k3", List.of(), "a")), 1,
                renamed.version(), this.kira());
        this.documents.replace(this.projectId, second.id(), content(new KeyedModule.Card("k1", List.of(), "b")), 1,
                second.version(), this.kira());
        assertThat(this.indexOf(first.id())).containsExactly("export_key=k3");
        assertThat(this.indexOf(second.id())).containsExactly("export_key=k1");
    }

    /**
     * A card in the trash keeps its keys until the trash is emptied; an undo brings it back with them.
     */
    @Test
    void theTrashKeepsTheKeysUntilItIsEmptied() {
        final DocumentEntity first = this.createCard("First", new KeyedModule.Card("k1", List.of(), "a"));
        final FolderViews.EntriesDeleted deleted = this.documents.delete(this.projectId, first.id(), first.version(),
                this.kira());
        final ApiException refused = refusedFor(() -> this.createCard("Second", new KeyedModule.Card("k1",
                List.of(), "b")), "First");
        assertThat(refused.getMessage()).contains("trash");
        this.folders.undoEntries(this.projectId, deleted.deletion(), this.kira());
        assertThat(this.stored(first.id()).key()).isEqualTo("k1");
        assertThat(this.indexOf(first.id())).containsExactly("export_key=k1");
        final DocumentEntity restored = this.documents.read(this.projectId, first.id(), this.kira()).document();
        this.documents.delete(this.projectId, first.id(), restored.version(), this.kira());
        this.emptyTrash();
        final DocumentEntity second = this.createCard("Second", new KeyedModule.Card("k1", List.of(), "b"));
        assertThat(this.indexOf(second.id())).containsExactly("export_key=k1");
        assertThat(this.indexOf(first.id())).isEmpty();
    }

    /**
     * A key too long to index is refused as invalid content, and nothing is stored.
     */
    @Test
    void aKeyTooLongIsRefused() {
        try {
            this.createCard("Long", new KeyedModule.Card("k".repeat(257), List.of(), "a"));
            throw new AssertionError("a key of 257 characters was stored");
        } catch (final ApiException refused) {
            assertThat(refused.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        }
        assertThat(this.live(KeyedModule.CARDS.name())).isEmpty();
    }

    /**
     * A deck stored in parts claims the key in its head on a save of parts and on a whole replacement; a taken key
     * refuses both and leaves the deck as it was.
     */
    @Test
    void aDeckSavedInPartsKeepsItsKeys() {
        final DocumentEntity first = this.documents.create(this.projectId, KeyedModule.ID.value(),
                KeyedModule.DECKS.name(), "First deck", this.kira());
        final DocumentEntity second = this.documents.create(this.projectId, KeyedModule.ID.value(),
                KeyedModule.DECKS.name(), "Second deck", this.kira());
        this.documents.saveParts(this.projectId, first.id(), this.head("d1", first), ContentChangeKind.EDIT,
                this.kira());
        assertThat(this.indexOf(first.id())).containsExactly("deck_key=d1");

        final JsonNode before = this.documents.read(this.projectId, second.id(), this.kira()).content();
        refusedFor(() -> this.documents.saveParts(this.projectId, second.id(), this.head("d1", second),
                ContentChangeKind.EDIT, this.kira()), "First deck");
        final ObjectNode whole = (ObjectNode) before.deepCopy();
        ((ObjectNode) whole.get("head")).put("key", "d1");
        refusedFor(() -> this.documents.replace(this.projectId, second.id(), whole, 1, second.version(),
                this.kira()), "First deck");
        assertThat(this.documents.read(this.projectId, second.id(), this.kira()).content()).isEqualTo(before);
        assertThat(this.indexOf(second.id())).isEmpty();
    }

    /**
     * Returns a save that sets a deck's key in its head.
     *
     * @param key      the key
     * @param document the deck as read
     * @return the save
     */
    @NotNull
    private PartedDocument.Save head(@NotNull final String key, @NotNull final DocumentEntity document) {
        final ObjectNode head = JsonNodeFactory.instance.objectNode().put("key", key);
        return new PartedDocument.Save(1, new PartedDocument.HeadChange(head, document.headRevision()), List.of(),
                null);
    }

    /**
     * Empties the project's trash, as its purge does.
     */
    private void emptyTrash() {
        this.jdbc.update("delete from folder_deletion where project_id = :project", new MapSqlParameterSource(
                "project", this.projectId));
    }
}
