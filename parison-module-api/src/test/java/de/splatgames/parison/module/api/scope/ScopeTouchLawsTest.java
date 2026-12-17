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
package de.splatgames.parison.module.api.scope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the laws of {@link ScopeTouch} over seeded random touches: combining is a union that does not depend on order
 * or repetition, a scope touched as a whole stays whole, and equal touches are equal.
 *
 * <p>The server refuses or allows a change from the touch alone, so a touch that lost a value while being combined
 * would let a narrowed person change it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScopeTouchLawsTest {

    /**
     * The seeds of the random touches.
     */
    private static final int SEEDS = 300;

    /**
     * The scope ids the random touches draw from.
     */
    private static final String[] SCOPES = {"language", "region", "layer"};

    /**
     * The values the random touches draw from.
     */
    private static final String[] VALUES = {"de", "en", "ja", "north", "ground"};

    @Test
    @DisplayName("combining is a union, independent of order, grouping and repetition")
    void combiningIsAUnion() {
        for (int seed = 0; seed < SEEDS; seed++) {
            final Random random = new Random(seed);
            final ScopeTouch a = random(random);
            final ScopeTouch b = random(random);
            final ScopeTouch c = random(random);

            assertThat(a.plus(b)).as("seed %d", seed).isEqualTo(b.plus(a));
            assertThat(a.plus(b).plus(c)).as("seed %d", seed).isEqualTo(a.plus(b.plus(c)));
            assertThat(a.plus(a)).as("seed %d", seed).isEqualTo(a);
            assertThat(a.plus(ScopeTouch.none())).as("seed %d", seed).isEqualTo(a);
            final ScopeTouch both = a.plus(b);
            assertThat(both.whole()).as("seed %d", seed).containsAll(a.whole()).containsAll(b.whole());
            for (final ScopeTouch part : new ScopeTouch[] {a, b}) {
                part.values().forEach((scope, values) -> {
                    if (!both.whole().contains(scope)) {
                        assertThat(both.values().get(scope)).containsAll(values);
                    }
                });
            }
            assertThat(both.scopes()).as("seed %d", seed).containsAll(a.scopes()).containsAll(b.scopes());
        }
    }

    @Test
    @DisplayName("a whole scope is never listed by value, and an empty touch names no scope")
    void wholeSubsumesValues() {
        for (int seed = 0; seed < SEEDS; seed++) {
            final ScopeTouch touch = random(new Random(seed));

            for (final String scope : touch.whole()) {
                assertThat(touch.values()).as("seed %d", seed).doesNotContainKey(scope);
            }
            touch.values().values().forEach(values -> assertThat(values).isNotEmpty());
            assertThat(touch.isEmpty()).as("seed %d", seed).isEqualTo(touch.scopes().isEmpty());
        }
        final ScopeRef language = ScopeRef.of(ModuleId.of("acme.glossary"), "language");
        assertThat(ScopeTouch.of(language, "ja").plus(ScopeTouch.all(language)))
                .isEqualTo(ScopeTouch.all(language));
        assertThat(ScopeTouch.all(language).isEmpty()).isFalse();
        assertThat(ScopeTouch.of(language)).isEqualTo(ScopeTouch.none());
        assertThat(new ScopeTouch(Map.of("language", Set.of("ja"))))
                .isEqualTo(new ScopeTouch(Map.of("language", Set.of("ja")), Set.of()));
    }

    @Test
    @DisplayName("refuses null scopes and values")
    void refusesNulls() {
        final Map<String, Set<String>> nullValue = new HashMap<>();
        final Set<String> withNull = new HashSet<>();
        withNull.add(null);
        nullValue.put("language", withNull);

        assertThatThrownBy(() -> new ScopeTouch(nullValue)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ScopeTouch(Map.of(), withNull)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Draws a random touch.
     *
     * @param random the source of randomness
     * @return the touch
     */
    @NotNull
    private static ScopeTouch random(@NotNull final Random random) {
        final Map<String, Set<String>> values = new HashMap<>();
        final Set<String> whole = new TreeSet<>();
        for (final String scope : SCOPES) {
            switch (random.nextInt(4)) {
                case 0 -> whole.add(scope);
                case 1 -> {
                    final Set<String> set = new HashSet<>();
                    final int count = random.nextInt(3);
                    for (int index = 0; index < count; index++) {
                        set.add(VALUES[random.nextInt(VALUES.length)]);
                    }
                    values.put(scope, set);
                }
                case 2 -> {
                    values.put(scope, Set.of(VALUES[random.nextInt(VALUES.length)]));
                    if (random.nextBoolean()) {
                        whole.add(scope);
                    }
                }
                default -> {
                    // The scope is not touched.
                }
            }
        }
        return new ScopeTouch(values, whole);
    }
}
