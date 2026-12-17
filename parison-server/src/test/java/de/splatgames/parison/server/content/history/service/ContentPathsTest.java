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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks {@link ContentPaths}: the form of paths, that formatting and parsing are inverse for any names, and that
 * the index range of a prefix holds exactly the paths below it in character and in byte order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContentPathsTest {

    /**
     * Characters the generated names are made of: the escaped ones, the separator, the bound and its neighbors,
     * letters, a combining mark, a CJK character and both halves of a surrogate pair.
     */
    private static final String ALPHABET = "~/{}0.-a1 ́日😀";

    @Test
    @DisplayName("writes property and element segments with their escapes")
    void writesSegments() {
        assertThat(ContentPaths.property(ContentPaths.ROOT, "entries")).isEqualTo("/entries");
        assertThat(ContentPaths.element("/entries", "019a")).isEqualTo("/entries/{019a}");
        assertThat(ContentPaths.property("/x", "~/{")).isEqualTo("/x/~0~1~2");
        assertThat(ContentPaths.element("/x", "~/{}")).isEqualTo("/x/{~0~1{}}");
    }

    @Test
    @DisplayName("parses the root as no segments and names the problem of a malformed path")
    void parsesRootAndRefusesMalformedPaths() {
        assertThat(ContentPaths.parse(ContentPaths.ROOT)).isEmpty();
        assertThatThrownBy(() -> ContentPaths.parse("entries")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A path starts with '/'; \"entries\" does not");
        assertThatThrownBy(() -> ContentPaths.parse("/a~9")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("\"/a~9\" has an unknown escape after '~'; write '~' as ~0, '/' as ~1 and '{' as ~2");
        assertThatThrownBy(() -> ContentPaths.parse("/{a")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The element segment \"{a\" of \"/{a\" does not end with '}'");
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNull() {
        assertThatThrownBy(() -> ContentPaths.property(null, "a")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ContentPaths.element("", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ContentPaths.parse(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ContentPaths.format(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ContentPaths.isWithin("/a", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ContentPaths.Segment(null, false)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("parses what it formats, and formats what it parses, for generated names")
    void roundTripsGeneratedPaths() {
        final Random random = new Random(20261126L);
        for (int run = 0; run < 5_000; run++) {
            final List<ContentPaths.Segment> segments = segments(random);
            final String path = ContentPaths.format(segments);

            assertThat(ContentPaths.parse(path)).as(path).isEqualTo(segments);
            assertThat(ContentPaths.format(ContentPaths.parse(path))).isEqualTo(path);
        }
    }

    @Test
    @DisplayName("the range of a prefix holds exactly the paths below it, by characters and by UTF-8 bytes")
    void rangeHoldsExactlyThePathsBelow() {
        final Random random = new Random(7L);
        for (int run = 0; run < 5_000; run++) {
            final String prefix = ContentPaths.format(segments(random));
            final String path = random.nextBoolean() ? prefix + ContentPaths.format(segments(random))
                    : ContentPaths.format(segments(random));
            final boolean within = ContentPaths.isWithin(path, prefix);
            final boolean inCharacterRange = path.equals(prefix) || (path.compareTo(ContentPaths.childFloor(prefix))
                    >= 0 && path.compareTo(ContentPaths.upperBound(prefix)) < 0);
            final boolean inByteRange = path.equals(prefix) || (compareBytes(path, ContentPaths.childFloor(prefix))
                    >= 0 && compareBytes(path, ContentPaths.upperBound(prefix)) < 0);

            assertThat(inCharacterRange).as(path + " under " + prefix).isEqualTo(within);
            assertThat(inByteRange).as(path + " under " + prefix).isEqualTo(within);
        }
    }

    /**
     * Generates up to four segments of up to four characters each.
     *
     * @param random the source of randomness
     * @return the segments
     */
    @NotNull
    private static List<ContentPaths.Segment> segments(@NotNull final Random random) {
        final List<ContentPaths.Segment> segments = new ArrayList<>();
        final int count = random.nextInt(5);
        for (int index = 0; index < count; index++) {
            final StringBuilder name = new StringBuilder();
            final int length = random.nextInt(5);
            for (int character = 0; character < length; character++) {
                final int pick = random.nextInt(ALPHABET.length() - 1);
                if (ALPHABET.charAt(pick) == '\uD83D') {
                    name.append("😀");
                } else {
                    name.append(ALPHABET.charAt(pick));
                }
            }
            segments.add(new ContentPaths.Segment(name.toString(), random.nextBoolean()));
        }
        return segments;
    }

    /**
     * Compares two texts by their UTF-8 bytes, unsigned, as PostgreSQL's {@code C} collation does.
     *
     * @param left  one text
     * @param right the other text
     * @return negative, zero or positive as {@code left} sorts before, with or after {@code right}
     */
    private static int compareBytes(@NotNull final String left, @NotNull final String right) {
        return Arrays.compareUnsigned(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
}
