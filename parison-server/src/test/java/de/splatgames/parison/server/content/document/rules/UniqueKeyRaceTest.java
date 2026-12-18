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

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.keyed.KeyedModule;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * Runs seeded writers in parallel against a small pool of keys: each creates cards, re-keys them (the old key stays as
 * a former key), gives former keys up, deletes them and undoes the deletion, and keeps a model of its own cards.
 *
 * <p>After every refusal the writer's card is as its model says; a write that only gives keys up, and the undo of a
 * deletion, always succeed. At the end every card, in the project or in the trash, is as its writer's model says, the
 * index holds exactly the keys of each card, and no key is held by two cards. Raced across types, the writers create
 * cards and tokens, which share the key, and no key is held by two documents of either type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UniqueKeyRaceTest extends KeyedServer {

    /**
     * The writers that run at the same time.
     */
    private static final int WRITERS = 4;

    /**
     * The steps of each writer.
     */
    private static final int STEPS = 30;

    /**
     * The keys the writers fight over.
     */
    private static final int KEYS = 8;

    /**
     * Whether the writers create tokens next to cards; set by each race before it starts.
     */
    private boolean tokens;

    /**
     * Creates the test.
     */
    UniqueKeyRaceTest() {
        // The fields are set by Spring and by start().
    }

    /**
     * Returns the seeds of the race.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream raceSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21, 34);
    }

    /**
     * Races writers that create cards only and checks the invariants.
     *
     * @param seed the seed of the race
     * @throws Exception if a writer fails
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("raceSeeds")
    void keysStayUniqueAndNoValueIsLost(final long seed) throws Exception {
        this.race(seed, false);
    }

    /**
     * Races writers that create cards and tokens, which share the export key, and checks that no key is held by a
     * card and a token at once.
     *
     * @param seed the seed of the race
     * @throws Exception if a writer fails
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("raceSeeds")
    void keysStayUniqueAcrossTypes(final long seed) throws Exception {
        this.race(seed, true);
    }

    /**
     * Races the writers and checks the invariants.
     *
     * @param seed       the seed of the race
     * @param withTokens whether the writers create tokens next to cards
     * @throws Exception if a writer fails
     */
    private void race(final long seed, final boolean withTokens) throws Exception {
        this.tokens = withTokens;
        this.start();
        final List<Writer> writers = new ArrayList<>();
        for (int index = 0; index < WRITERS; index++) {
            writers.add(new Writer(index, new Random(seed * 31 + index)));
        }
        final ExecutorService pool = Executors.newFixedThreadPool(WRITERS);
        try {
            final List<Future<?>> running = new ArrayList<>();
            for (final Writer writer : writers) {
                running.add(pool.submit(writer::run));
            }
            for (final Future<?> writer : running) {
                writer.get(Patience.seconds(120), TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).as("the writers stop").isTrue();
        }

        final Set<UUID> live = new LinkedHashSet<>(this.live(KeyedModule.CARDS.name()));
        live.addAll(this.live(KeyedModule.TOKENS.name()));
        final Set<UUID> trashed = new LinkedHashSet<>(this.jdbc.queryForList("select id from trashed_document where "
                + "project_id = :project", new MapSqlParameterSource("project", this.projectId), UUID.class));
        final Map<String, UUID> holders = new HashMap<>();
        final Set<UUID> modeled = new LinkedHashSet<>();
        for (final Writer writer : writers) {
            for (final Owned owned : writer.owned) {
                modeled.add(owned.id);
                assertThat(owned.deletion == null ? live : trashed).as("seed %d: where card %s is", seed, owned.id)
                        .contains(owned.id);
                if (owned.deletion == null) {
                    assertThat(this.stored(owned.id)).as("seed %d: the stored card %s", seed, owned.id)
                            .isEqualTo(owned.card);
                }
                assertThat(this.indexOf(owned.id)).as("seed %d: the index of card %s", seed, owned.id)
                        .isEqualTo(index(owned.card));
                for (final String key : KeyedModule.keysOf(owned.card)) {
                    if (!key.isEmpty()) {
                        final UUID other = holders.put(key, owned.id);
                        assertThat(other == null || other.equals(owned.id)).as("seed %d: key %s is held by %s and %s",
                                seed, key, other, owned.id).isTrue();
                    }
                }
            }
        }
        final Set<UUID> stored = new LinkedHashSet<>(live);
        stored.addAll(trashed);
        assertThat(stored).as("seed %d: the cards stored are the cards the writers created", seed)
                .isEqualTo(modeled);
    }

    /**
     * Returns the rows the index should hold for a card.
     *
     * @param card the card
     * @return the {@code name=value} of each, sorted
     */
    @NotNull
    private static List<String> index(@NotNull final KeyedModule.Card card) {
        final Set<String> rows = new TreeSet<>();
        for (final String key : KeyedModule.keysOf(card)) {
            if (!key.isEmpty()) {
                rows.add("export_key=" + key);
            }
        }
        return List.copyOf(rows);
    }

    /**
     * A card a writer created, as its model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Owned {

        /**
         * The card's id.
         */
        @NotNull
        private final UUID id;

        /**
         * The card as the writer last stored it.
         */
        @NotNull
        private KeyedModule.Card card;

        /**
         * The card's version.
         */
        private long version;

        /**
         * The deletion that holds the card in the trash, or {@code null} while it is in the project.
         */
        @Nullable
        private UUID deletion;

        /**
         * Creates the model of a created card.
         *
         * @param id      the card's id
         * @param card    the card
         * @param version its version
         */
        private Owned(@NotNull final UUID id, @NotNull final KeyedModule.Card card, final long version) {
            this.id = id;
            this.card = card;
            this.version = version;
        }
    }

    /**
     * One writer of the race.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Writer {

        /**
         * The writer's number, which makes the names of its cards unique.
         */
        private final int number;

        /**
         * The writer's random source.
         */
        @NotNull
        private final Random random;

        /**
         * The cards the writer created.
         */
        @NotNull
        private final List<Owned> owned = new ArrayList<>();

        /**
         * Creates a writer.
         *
         * @param number the writer's number
         * @param random its random source
         */
        private Writer(final int number, @NotNull final Random random) {
            this.number = number;
            this.random = random;
        }

        /**
         * Runs the writer's steps.
         */
        private void run() {
            for (int step = 0; step < STEPS; step++) {
                final List<Owned> inProject = this.owned.stream().filter(card -> card.deletion == null).toList();
                final List<Owned> inTrash = this.owned.stream().filter(card -> card.deletion != null).toList();
                final int choice = this.random.nextInt(10);
                if (choice < 3 || this.owned.isEmpty()) {
                    this.create(step);
                } else if (choice < 6 && !inProject.isEmpty()) {
                    this.rekey(this.pick(inProject));
                } else if (choice < 7 && !inProject.isEmpty()) {
                    this.giveUp(this.pick(inProject));
                } else if (choice < 8 && !inProject.isEmpty()) {
                    this.delete(this.pick(inProject));
                } else if (!inTrash.isEmpty()) {
                    this.undo(this.pick(inTrash));
                } else {
                    this.create(step);
                }
            }
        }

        /**
         * Picks one card.
         *
         * @param cards the cards to pick from
         * @return the card
         */
        @NotNull
        private Owned pick(@NotNull final List<Owned> cards) {
            return cards.get(this.random.nextInt(cards.size()));
        }

        /**
         * Returns a key of the pool.
         *
         * @return the key
         */
        @NotNull
        private String key() {
            return "k" + this.random.nextInt(KEYS);
        }

        /**
         * Creates a card with a key of the pool.
         *
         * @param step the step, which names the card
         */
        private void create(final int step) {
            final KeyedModule.Card card = new KeyedModule.Card(this.key(), List.of(), "text " + step);
            final DocumentType<KeyedModule.Card> type = UniqueKeyRaceTest.this.tokens && this.random.nextBoolean()
                    ? KeyedModule.TOKENS : KeyedModule.CARDS;
            try {
                final DocumentEntity created = UniqueKeyRaceTest.this.create(type, "w" + this.number + "-" + step,
                        card);
                this.owned.add(new Owned(created.id(), card, created.version()));
            } catch (final ApiException refused) {
                assertThat(refused.status()).as(refused.getMessage()).isEqualTo(HttpStatus.CONFLICT);
            }
        }

        /**
         * Gives a card a key of the pool; its old key stays as a former key.
         *
         * @param owned the card
         */
        private void rekey(@NotNull final Owned owned) {
            final Set<String> former = new LinkedHashSet<>(owned.card.former());
            if (!owned.card.key().isEmpty()) {
                former.add(owned.card.key());
            }
            final String key = this.key();
            former.remove(key);
            this.replace(owned, new KeyedModule.Card(key, List.copyOf(former), owned.card.text() + "+"), false);
        }

        /**
         * Gives up a card's former keys, which always succeeds.
         *
         * @param owned the card
         */
        private void giveUp(@NotNull final Owned owned) {
            this.replace(owned, new KeyedModule.Card(owned.card.key(), List.of(), owned.card.text() + "-"), true);
        }

        /**
         * Replaces a card and keeps the model.
         *
         * @param owned   the card
         * @param card    its new content
         * @param certain whether the replacement must succeed
         */
        private void replace(@NotNull final Owned owned, @NotNull final KeyedModule.Card card, final boolean certain) {
            try {
                final DocumentEntity saved = UniqueKeyRaceTest.this.documents.replace(UniqueKeyRaceTest.this
                        .projectId, owned.id, content(card), 1, owned.version, UniqueKeyRaceTest.this.kira())
                        .document();
                owned.card = card;
                owned.version = saved.version();
            } catch (final ApiException refused) {
                assertThat(certain).as("a change that only gives keys up was refused: " + refused.getMessage())
                        .isFalse();
                assertThat(refused.status()).as(refused.getMessage()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(UniqueKeyRaceTest.this.stored(owned.id)).as("the card after a refusal")
                        .isEqualTo(owned.card);
            }
        }

        /**
         * Moves a card to the trash.
         *
         * @param owned the card
         */
        private void delete(@NotNull final Owned owned) {
            final FolderViews.EntriesDeleted deleted = UniqueKeyRaceTest.this.documents.delete(UniqueKeyRaceTest.this
                    .projectId, owned.id, owned.version, UniqueKeyRaceTest.this.kira());
            owned.deletion = deleted.deletion();
        }

        /**
         * Brings a card back from the trash, which always succeeds, because the trash kept its keys.
         *
         * @param owned the card
         */
        private void undo(@NotNull final Owned owned) {
            UniqueKeyRaceTest.this.folders.undoEntries(UniqueKeyRaceTest.this.projectId,
                    Objects.requireNonNull(owned.deletion), UniqueKeyRaceTest.this.kira());
            owned.deletion = null;
            owned.version = UniqueKeyRaceTest.this.documents.read(UniqueKeyRaceTest.this.projectId, owned.id,
                    UniqueKeyRaceTest.this.kira()).document().version();
        }
    }
}
