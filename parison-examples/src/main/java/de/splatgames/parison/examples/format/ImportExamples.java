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

import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnMap;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Examples of how a module tests that it recognizes and reads files someone brings into a project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ImportExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ImportExamples() {
    }

    /**
     * Checks that the example map editor recognizes a spawn list and reads it into a new map.
     *
     * @return the map read from the file
     * @throws IllegalStateException if no format recognized the file
     * @throws AssertionError if the module's declaration has problems or reading fails
     */
    @NotNull
    public static SpawnMap testRecognition() {
        // @start region="testRecognition"
        final ModuleTester tester = ModuleTester.of(MapsModule.class);
        final List<ModuleTester.Recognized> claims = tester.recognize("Harbor.txt",
                "s1 villager\n".getBytes(StandardCharsets.UTF_8));
        final SpawnMap harbor = tester.importFile(MapsModule.MAP, "Harbor.txt",
                "s1 villager\n".getBytes(StandardCharsets.UTF_8));
        // @end
        if (claims.isEmpty()) {
            throw new IllegalStateException("No format recognized Harbor.txt");
        }
        return harbor;
    }
}
