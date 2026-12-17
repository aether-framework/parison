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

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the shared fixture {@code contract/history-paths.json}, which pins how the content history names places and
 * which leaves differ, against {@link ContentPaths} and {@link ContentDiff}. The module SDK runs the same fixture, so
 * the paths a view asks for are the paths the server stores.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HistoryPathsContractTest {

    /**
     * Reads the fixture.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @NotNull
    @TestFactory
    @DisplayName("formats and parses every path of the fixture")
    Stream<DynamicTest> formatsAndParsesPaths() {
        return stream(fixture().get("paths")).map(path -> DynamicTest.dynamicTest("'"
                + path.get("path").stringValue() + "'", () -> {
                    final List<ContentPaths.Segment> segments = segments(path.get("segments"));
                    assertThat(ContentPaths.format(segments)).isEqualTo(path.get("path").stringValue());
                    assertThat(ContentPaths.parse(path.get("path").stringValue())).isEqualTo(segments);
                }));
    }

    @NotNull
    @TestFactory
    @DisplayName("refuses every malformed path of the fixture")
    Stream<DynamicTest> refusesMalformedPaths() {
        return stream(fixture().get("invalid")).map(path -> DynamicTest.dynamicTest(path.stringValue(),
                () -> assertThatThrownBy(() -> ContentPaths.parse(path.stringValue()))
                        .isInstanceOf(IllegalArgumentException.class)));
    }

    @NotNull
    @TestFactory
    @DisplayName("tells for every case of the fixture whether a path lies under a prefix")
    Stream<DynamicTest> placesPathsUnderPrefixes() {
        return stream(fixture().get("within")).map(item -> DynamicTest.dynamicTest(item.get("path").stringValue()
                + " under '" + item.get("prefix").stringValue() + "'", () -> {
                    final String path = item.get("path").stringValue();
                    final String prefix = item.get("prefix").stringValue();
                    final boolean within = item.get("within").booleanValue();
                    assertThat(ContentPaths.isWithin(path, prefix)).isEqualTo(within);
                    final boolean inRange = path.equals(prefix) || (path.compareTo(ContentPaths.childFloor(prefix))
                            >= 0 && path.compareTo(ContentPaths.upperBound(prefix)) < 0);
                    assertThat(inRange).as("the index range of the prefix").isEqualTo(within);
                }));
    }

    @NotNull
    @TestFactory
    @DisplayName("finds exactly the changed leaves of every case of the fixture")
    Stream<DynamicTest> diffsContents() {
        return stream(fixture().get("diffs")).map(item -> DynamicTest.dynamicTest(item.get("name").stringValue(),
                () -> {
                    final List<String> expected = new ArrayList<>();
                    for (final JsonNode change : item.get("changes")) {
                        expected.add(describe(change.get("path").stringValue(), change.get("before"),
                                change.get("after")));
                    }
                    final List<String> actual = new ArrayList<>();
                    for (final ContentDiff.Change change : ContentDiff.between(item.get("before"),
                            item.get("after"))) {
                        actual.add(describe(change.path(), change.before(), change.after()));
                    }
                    assertThat(actual).containsExactlyElementsOf(expected);
                }));
    }

    /**
     * Reads the fixture from the test class path.
     *
     * @return the fixture
     */
    @NotNull
    private static JsonNode fixture() {
        try (InputStream input = Objects.requireNonNull(HistoryPathsContractTest.class.getResourceAsStream(
                "/contract/history-paths.json"), "contract/history-paths.json")) {
            return MAPPER.readTree(input);
        } catch (final IOException exception) {
            throw new IllegalStateException("The fixture cannot be read", exception);
        }
    }

    /**
     * Streams the elements of an array.
     *
     * @param array the array
     * @return the elements
     */
    @NotNull
    private static Stream<JsonNode> stream(@NotNull final JsonNode array) {
        final List<JsonNode> elements = new ArrayList<>();
        for (final JsonNode element : array) {
            elements.add(element);
        }
        return elements.stream();
    }

    /**
     * Reads the segments of a fixture path: a string for a property, an object with {@code id} for an element.
     *
     * @param array the segments
     * @return the segments
     */
    @NotNull
    private static List<ContentPaths.Segment> segments(@NotNull final JsonNode array) {
        final List<ContentPaths.Segment> segments = new ArrayList<>();
        for (final JsonNode segment : array) {
            segments.add(segment.isObject() ? new ContentPaths.Segment(segment.get("id").stringValue(), true)
                    : new ContentPaths.Segment(segment.stringValue(), false));
        }
        return segments;
    }

    /**
     * Describes a change as one comparable line.
     *
     * @param path   the leaf's path
     * @param before the value before, or {@code null} if absent
     * @param after  the value after, or {@code null} if absent
     * @return the line
     */
    @NotNull
    private static String describe(@NotNull final String path,
                                   @Nullable final JsonNode before,
                                   @Nullable final JsonNode after) {
        return path + ": " + (before == null ? "(absent)" : before.toString()) + " -> "
                + (after == null ? "(absent)" : after.toString());
    }
}
