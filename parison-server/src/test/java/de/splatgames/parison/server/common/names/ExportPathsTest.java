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

package de.splatgames.parison.server.common.names;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ExportPaths}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportPathsTest {

    @Test
    @DisplayName("characters Windows cannot store become underscores, Unicode stays")
    void escapesUnsafeCharacters() {
        assertThat(ExportPaths.segment("Fragen?")).isEqualTo("Fragen_");
        assertThat(ExportPaths.segment("a<b>c:d\"e|f?g*h")).isEqualTo("a_b_c_d_e_f_g_h");
        assertThat(ExportPaths.segment("港町")).isEqualTo("港町");
        assertThat(ExportPaths.segment(".hidden")).isEqualTo(".hidden");
    }

    @Test
    @DisplayName("dots and spaces at the end are dropped, and nothing left becomes an underscore")
    void dropsTrailingDotsAndSpaces() {
        assertThat(ExportPaths.segment("Chapter 1.")).isEqualTo("Chapter 1");
        assertThat(ExportPaths.segment("End. . ")).isEqualTo("End");
        assertThat(ExportPaths.segment("?")).isEqualTo("_");
    }

    @Test
    @DisplayName("reserved device names get an underscore, also before an extension and in any case")
    void escapesReservedNames() {
        assertThat(ExportPaths.segment("CON")).isEqualTo("CON_");
        assertThat(ExportPaths.segment("nul.txt")).isEqualTo("nul_.txt");
        assertThat(ExportPaths.segment("Com9")).isEqualTo("Com9_");
        assertThat(ExportPaths.segment("LPT1.tar.gz")).isEqualTo("LPT1_.tar.gz");
        assertThat(ExportPaths.segment("CONSOLE")).isEqualTo("CONSOLE");
        assertThat(ExportPaths.segment("COM10")).isEqualTo("COM10");
    }

    @Test
    @DisplayName("the escape is stable: escaping an escaped segment changes nothing")
    void isStable() {
        for (final String name : List.of("Fragen?", "CON", "nul.txt", "End. .", "a:b", "港町")) {
            final String once = ExportPaths.segment(name);
            assertThat(ExportPaths.segment(once)).as(name).isEqualTo(once);
        }
    }

    @Test
    @DisplayName("a path joins the escaped names with slashes")
    void joinsPaths() {
        assertThat(ExportPaths.path(List.of("Sonnenbach", "Fragen?", "Harbor"))).isEqualTo("Sonnenbach/Fragen_/Harbor");
        assertThat(ExportPaths.path(List.of())).isEmpty();
    }

    @Test
    @DisplayName("12 folder levels pass and 13 do not; a document does not count as a level")
    void limitsDepth() {
        final List<String> twelve = new ArrayList<>(Collections.nCopies(12, "f"));
        assertThat(ExportPaths.problem(twelve, true)).isNull();
        final List<String> document = new ArrayList<>(twelve);
        document.add("doc");
        assertThat(ExportPaths.problem(document, false)).isNull();
        assertThat(ExportPaths.problem(document, true))
                .isEqualTo("is nested 13 folders deep; the limit is 12, so an export can be unpacked on Windows");
    }

    @Test
    @DisplayName("an exported path of 200 characters passes and 201 does not")
    void limitsLength() {
        assertThat(ExportPaths.problem(List.of("a".repeat(99), "b".repeat(100)), false)).isNull();
        assertThat(ExportPaths.problem(List.of("a".repeat(100), "b".repeat(100)), false))
                .isEqualTo("has an exported path of 201 characters; the limit is 200, so an export can be unpacked "
                        + "on Windows");
    }

    @Test
    @DisplayName("the typed check names the limit, the measured value and the limit, depth before length")
    void checksTyped() {
        final List<String> thirteen = new ArrayList<>(Collections.nCopies(13, "f".repeat(20)));
        assertThat(ExportPaths.check(thirteen, true)).isEqualTo(new PathProblem(PathProblem.TOO_DEEP, 13, 12));
        assertThat(ExportPaths.check(List.of("a".repeat(100), "b".repeat(100)), false))
                .isEqualTo(new PathProblem(PathProblem.TOO_LONG, 201, 200));
        assertThat(ExportPaths.check(List.of("a"), false)).isNull();
        assertThat(new PathProblem(PathProblem.TOO_LONG, 201, 200).at("x/y"))
                .isEqualTo(new PathProblem.Place("x/y", "too-long", 201, 200));
    }

    @Test
    @DisplayName("a refusal lists at most 20 places by path and counts the rest")
    void refusesWithPlaces() {
        final List<PathProblem.Place> places = new ArrayList<>();
        for (int index = 25; index > 0; index--) {
            places.add(new PathProblem.Place(String.format("p%02d", index), PathProblem.TOO_DEEP, 13, 12));
        }
        final var refusal = PathProblem.refusal(false, "The archive breaks the limits", places);
        assertThat(refusal.status().value()).isEqualTo(422);
        assertThat(refusal.getMessage()).isEqualTo("The archive breaks the limits");
        assertThat((List<?>) refusal.properties().get(PathProblem.PLACES)).hasSize(20).first()
                .isEqualTo(new PathProblem.Place("p01", PathProblem.TOO_DEEP, 13, 12));
        assertThat(refusal.properties().get(PathProblem.MORE)).isEqualTo(5);
        assertThat(PathProblem.refusal(true, "x", List.of()).status().value()).isEqualTo(409);
    }
}
