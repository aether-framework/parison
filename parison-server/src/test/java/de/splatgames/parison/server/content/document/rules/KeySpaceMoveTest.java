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

import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.rules.keyed.KeyedModule;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.content.document.rules.service.KeySpaces;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * Checks that the keys documents took while their type held a unique key alone move into the space the type shares
 * with others, so a document of another type of the group can no longer take them.
 *
 * <p>A seeded run creates tokens, puts their keys back into the token's own space as a server before the sharing
 * kept them, and lets cards take some of the same keys while the two spaces are apart. After the move every key no
 * card holds is in the shared space and refused to a new card naming its token; a key held twice stays where it
 * was; no row is lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeySpaceMoveTest extends KeyedServer {

    /**
     * The space of the key the cards and tokens share.
     */
    @NotNull
    private static final String SHARED = DocumentKeys.typeOf(KeyedModule.ID.value(), KeyedModule.CARDS.name());

    /**
     * The token's own space.
     */
    @NotNull
    private static final String OWN = DocumentKeys.typeOf(KeyedModule.ID.value(), KeyedModule.TOKENS.name());

    /**
     * The move under test.
     */
    @Autowired
    KeySpaces spaces;

    /**
     * Creates the test.
     */
    KeySpaceMoveTest() {
        // The fields are set by Spring and by start().
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream moveSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    /**
     * Moves seeded tokens' keys and checks every key afterwards.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("moveSeeds")
    void keysFromBeforeTheSharingMoveIntoTheSharedSpace(final long seed) {
        this.start();
        final Random random = new Random(seed);
        final List<DocumentEntity> tokens = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        final List<Boolean> twice = new ArrayList<>();
        final int count = 3 + random.nextInt(5);
        for (int i = 0; i < count; i++) {
            final String key = "k" + i + "-" + this.run;
            final List<String> former = random.nextBoolean() ? List.of("f" + i + "-" + this.run) : List.of();
            tokens.add(this.create(KeyedModule.TOKENS, "Token " + i, new KeyedModule.Card(key, former, "")));
            keys.add(key);
        }
        this.jdbc.update("update document_key set document_type = :own where project_id = :project",
                new MapSqlParameterSource("own", OWN).addValue("project", this.projectId));
        final int rows = this.rows();
        for (int i = 0; i < count; i++) {
            final boolean taken = random.nextInt(3) == 0;
            twice.add(taken);
            if (taken) {
                this.createCard("Card " + i, new KeyedModule.Card(keys.get(i), List.of(), ""));
            }
        }
        final int cards = (int) twice.stream().filter(Boolean::booleanValue).count();

        this.spaces.reclaim();

        assertThat(this.rows()).as("no key row is lost").isEqualTo(rows + cards);
        for (int i = 0; i < count; i++) {
            final UUID token = tokens.get(i).id();
            final String key = keys.get(i);
            if (twice.get(i)) {
                assertThat(this.spaceOf(token, key)).as("a key held twice stays where it was").isEqualTo(OWN);
                continue;
            }
            assertThat(this.spaceOf(token, key)).as("seed %d, key %s", seed, key).isEqualTo(SHARED);
            final int index = i;
            refusedFor(() -> this.createCard("Late " + index, new KeyedModule.Card(key, List.of(), "")),
                    "Token " + i);
        }
        assertThat(this.jdbc.queryForObject("select count(*) from document_key where project_id = :project "
                        + "and document_type = :own and key_value not in (select key_value from document_key "
                        + "where project_id = :project and document_type = :shared)",
                new MapSqlParameterSource("project", this.projectId).addValue("own", OWN).addValue("shared", SHARED),
                Integer.class)).as("only keys held twice stay in the token's own space").isZero();
    }

    /**
     * Counts the project's key rows.
     *
     * @return the number of rows
     */
    private int rows() {
        final Integer counted = this.jdbc.queryForObject("select count(*) from document_key where project_id = "
                + ":project", new MapSqlParameterSource("project", this.projectId), Integer.class);
        return counted == null ? 0 : counted;
    }

    /**
     * Returns the space a document holds a key in.
     *
     * @param document the document
     * @param key      the key's value
     * @return the space
     */
    @NotNull
    private String spaceOf(@NotNull final UUID document, @NotNull final String key) {
        return this.jdbc.queryForObject("select document_type from document_key where document_id = :document "
                + "and key_value = :key", new MapSqlParameterSource("document", document).addValue("key", key),
                String.class);
    }
}
