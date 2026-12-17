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

package de.splatgames.parison.server.content.history.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks that the module API's {@link DocumentPath} writes and reads exactly the paths {@link ContentPaths} stores in
 * the history, so tools, scopes and history name every value the same way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentPathAgreementTest {

    /**
     * Characters the generated names are made of: the escaped ones, the separator, braces, letters, a combining mark,
     * a CJK character and a surrogate pair.
     */
    private static final String ALPHABET = "~/{}0.-a1 ́日😀";

    /**
     * The seeds of the generated paths.
     */
    private static final long[] SEEDS = {1L, 2L, 3L, 42L, 2026L};

    @Test
    @DisplayName("both write the same text for random paths and read each other's text to the same segments")
    void agreeOnRandomPaths() {
        for (final long seed : SEEDS) {
            final Random random = new Random(seed);
            for (int round = 0; round < 500; round++) {
                final List<ContentPaths.Segment> segments = new ArrayList<>();
                DocumentPath path = DocumentPath.ROOT;
                final int length = random.nextInt(6);
                for (int index = 0; index < length; index++) {
                    final String name = name(random);
                    final boolean element = random.nextBoolean();
                    segments.add(new ContentPaths.Segment(name, element));
                    path = element ? path.element(name) : path.property(name);
                }
                final String text = ContentPaths.format(segments);
                assertThat(path.toString()).as("seed %d round %d", seed, round).isEqualTo(text);
                assertThat(DocumentPath.parse(text)).as("seed %d round %d", seed, round).isEqualTo(path);
                assertThat(ContentPaths.parse(path.toString())).as("seed %d round %d", seed, round)
                        .isEqualTo(segments);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"entries", "/a/{b", "/a/~3", "/a/~", "/x{y", "/{a}/~2{"})
    @DisplayName("both refuse the same malformed texts")
    void refuseTheSame(@NotNull final String text) {
        assertThatThrownBy(() -> ContentPaths.parse(text)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DocumentPath.parse(text)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Returns a random name of zero to five characters of {@link #ALPHABET}, keeping surrogate pairs whole.
     *
     * @param random the source of randomness
     * @return the name
     */
    @NotNull
    private static String name(@NotNull final Random random) {
        final int[] points = ALPHABET.codePoints().toArray();
        final StringBuilder name = new StringBuilder();
        final int length = random.nextInt(6);
        for (int index = 0; index < length; index++) {
            name.appendCodePoint(points[random.nextInt(points.length)]);
        }
        return name.toString();
    }
}
