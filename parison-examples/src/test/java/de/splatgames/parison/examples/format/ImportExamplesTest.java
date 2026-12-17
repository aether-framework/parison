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

package de.splatgames.parison.examples.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnMap;
import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the import examples and checks the map editor's spawn list against its declared shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImportExamplesTest {

    @Test
    @DisplayName("the spawn list is recognized by its first line and read into a new map")
    void recognizesAndReads() {
        assertThat(ImportExamples.testRecognition().spawns()).containsExactly(new Spawn("s1", "villager"));
    }

    @Test
    @DisplayName("a text file whose first line is not a spawn point is not recognized")
    void ignoresOtherText() {
        final ModuleTester tester = ModuleTester.of(MapsModule.class);

        assertThat(tester.recognize("notes.txt", "Remember the harbor\n".getBytes(StandardCharsets.UTF_8)))
                .hasSize(1);
        assertThat(tester.recognize("notes.txt", "single\n".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(tester.recognize("spawns.csv", "s1 villager\n".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThatThrownBy(() -> tester.importFile(MapsModule.MAP, "notes.md",
                "s1 villager\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("No format of acme.maps:map recognizes");
    }

    @Test
    @DisplayName("the spawn list always writes its one declared file, even for an empty map")
    void keepsItsShape() {
        final FileSet files = ModuleTester.of(MapsModule.class).export(MapsModule.MAP, "spawn-list",
                new SpawnMap(List.of()));

        assertThat(files.paths()).containsExactly("spawns.txt");
    }
}
