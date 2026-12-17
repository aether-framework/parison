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

package de.splatgames.parison.npc.character;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.ExportKeys;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests of export keys: made from names, unique in a project and never lost.
 *
 * <p>The seeded test runs random sequences of creating, renaming, renaming back and trashing characters and archetypes
 * of one project against a model, and after every step checks that the keys all documents hold, trashed ones
 * included, are pairwise distinct, and that no document ever lost a key it held.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportKeysTest {

    /**
     * Names to make keys from, with accents, digits, scripts without Latin letters and long ones.
     */
    private static final List<String> NAMES = List.of("Mira", "mira", "Jörg Müller", "Jorg  Muller", "Straße 7",
            "7 Seas", "ミラ", "Ærø Łódź", "", "the-guard", "The Guard", "x".repeat(80), "guard_2", "Guard 2");

    @Test
    @DisplayName("a key is made from a name: plain letters, digits and single underscores")
    void fromName() {
        assertThat(ExportKeys.fromName("Mira")).isEqualTo("mira");
        assertThat(ExportKeys.fromName("Jörg Müller")).isEqualTo("jorg_muller");
        assertThat(ExportKeys.fromName("  Straße  7! ")).isEqualTo("strasse_7");
        assertThat(ExportKeys.fromName("7 Seas")).isEqualTo("c_7_seas");
        assertThat(ExportKeys.fromName("Ærø Łódź")).isEqualTo("aero_lodz");
        assertThat(ExportKeys.fromName("ミラ")).isEqualTo(ExportKeys.FALLBACK);
        assertThat(ExportKeys.fromName("a".repeat(70) + " b")).hasSize(ExportKeys.MAX_LENGTH);
        assertThat(ExportKeys.fromName("a".repeat(63) + " b")).isEqualTo("a".repeat(63));
        for (final String name : NAMES) {
            final String key = ExportKeys.fromName(name);
            assertThat(key).matches("[a-z][a-z0-9_]*").doesNotContain("__").doesNotEndWith("_")
                    .hasSizeLessThanOrEqualTo(ExportKeys.MAX_LENGTH);
        }
    }

    @Test
    @DisplayName("a taken key gets the first free number, and a long key is cut to make room for it")
    void unique() {
        assertThat(ExportKeys.unique("mira", Set.of()::contains)).isEqualTo("mira");
        assertThat(ExportKeys.unique("mira", Set.of("mira", "mira_2")::contains)).isEqualTo("mira_3");
        final String longKey = "k".repeat(ExportKeys.MAX_LENGTH);
        assertThat(ExportKeys.unique(longKey, Set.of(longKey)::contains))
                .isEqualTo("k".repeat(ExportKeys.MAX_LENGTH - 2) + "_2");
        assertThatThrownBy(() -> ExportKeys.unique("Mira", key -> false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a rename keeps the old key, and taking a former key back moves it out of the former keys")
    void renameAndBack() {
        final CharacterContent mira = character("mira");
        final CharacterContent renamed = ExportKeys.rename(mira, "mira_smith");
        assertThat(renamed.key()).isEqualTo("mira_smith");
        assertThat(renamed.formerKeys()).containsExactly("mira");
        final CharacterContent back = ExportKeys.rename(renamed, "mira");
        assertThat(back.key()).isEqualTo("mira");
        assertThat(back.formerKeys()).containsExactly("mira_smith");
        assertThat(ExportKeys.rename(back, "mira")).isSameAs(back);
        assertThat(ExportKeys.refusal(mira, renamed)).isNull();
        assertThat(ExportKeys.refusal(renamed, back)).isNull();
    }

    @Test
    @DisplayName("a change that drops a key the character held is refused and names the key")
    void dropIsRefused() {
        final CharacterContent before = ExportKeys.rename(character("mira"), "mira_smith");
        final CharacterContent silentChange = new CharacterContent("mira_jones", List.of("mira"), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty());
        final CharacterContent formerDropped = new CharacterContent("mira_smith", List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty());
        assertThat(ExportKeys.refusal(before, silentChange)).contains("mira_smith");
        assertThat(ExportKeys.refusal(before, formerDropped)).contains("mira").doesNotContain("mira_smith");
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every key a project's characters and archetypes held stays distinct and stays held")
    void keysStayDistinctAndHeld(final long seed) {
        final Random random = new Random(seed);
        final Map<Integer, CharacterContent> documents = new LinkedHashMap<>();
        final Map<Integer, Set<String>> everHeld = new LinkedHashMap<>();
        final Set<Integer> trashed = new HashSet<>();
        int next = 0;
        for (int step = 0; step < 120; step++) {
            final int operation = documents.isEmpty() ? 0 : random.nextInt(10);
            if (operation < 3) {
                final int id = next++;
                final String key = ExportKeys.unique(ExportKeys.fromName(NAMES.get(random.nextInt(NAMES.size()))),
                        candidate -> heldByOthers(documents, id).contains(candidate));
                documents.put(id, character(key));
            } else {
                final List<Integer> ids = new ArrayList<>(documents.keySet());
                final int id = ids.get(random.nextInt(ids.size()));
                final CharacterContent before = documents.get(id);
                final CharacterContent after;
                if (operation < 7) {
                    final String key = ExportKeys.unique(ExportKeys.fromName(NAMES.get(random.nextInt(NAMES.size()))),
                            candidate -> heldByOthers(documents, id).contains(candidate));
                    after = ExportKeys.rename(before, key);
                    assertThat(after.key()).isEqualTo(key);
                } else if (operation < 9 && !before.formerKeys().isEmpty()) {
                    final String former = before.formerKeys().get(random.nextInt(before.formerKeys().size()));
                    after = ExportKeys.rename(before, former);
                    assertThat(after.key()).isEqualTo(former);
                    assertThat(after.formerKeys()).doesNotContain(former).contains(before.key());
                } else {
                    trashed.add(id);
                    after = before;
                }
                assertThat(ExportKeys.refusal(before, after)).as("seed %d step %d", seed, step).isNull();
                documents.put(id, after);
            }
            final Set<String> seen = new HashSet<>();
            for (final Map.Entry<Integer, CharacterContent> entry : documents.entrySet()) {
                for (final String key : ExportKeys.held(entry.getValue())) {
                    assertThat(seen.add(key)).as("seed %d step %d: %s is held twice", seed, step, key).isTrue();
                }
                final Set<String> held = everHeld.computeIfAbsent(entry.getKey(), id -> new HashSet<>());
                assertThat(ExportKeys.held(entry.getValue())).as("seed %d step %d", seed, step)
                        .containsAll(held);
                held.addAll(ExportKeys.held(entry.getValue()));
            }
        }
        assertThat(documents.keySet()).containsAll(trashed);
    }

    /**
     * Returns the seeds of the model test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 401).toArray());
    }

    /**
     * Collects the keys every other document holds.
     *
     * @param documents the documents by id, trashed ones included
     * @param id        the document that asks
     * @return the keys
     */
    @NotNull
    private static Set<String> heldByOthers(@NotNull final Map<Integer, CharacterContent> documents,
                                            final int id) {
        final Set<String> keys = new HashSet<>();
        documents.forEach((other, content) -> {
            if (other != id) {
                keys.addAll(ExportKeys.held(content));
            }
        });
        return keys;
    }

    /**
     * Makes a character with nothing but a key.
     *
     * @param key the key
     * @return the character
     */
    @NotNull
    private static CharacterContent character(@NotNull final String key) {
        return new CharacterContent(key, List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
                Map.of(), OptionalInt.empty());
    }
}
