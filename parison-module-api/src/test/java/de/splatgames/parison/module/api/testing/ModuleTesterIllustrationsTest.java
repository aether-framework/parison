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

package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ModuleTester#illustrations()} against files on the test class path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterIllustrationsTest {

    @Test
    @DisplayName("checks every declared illustration against its file")
    void checksTheFiles() {
        assertThat(ModuleTester.of(Fine.class).illustrations()).containsOnlyKeys("tester-fine");
        assertThat(ModuleTester.of(Fine.class).illustrations().get("tester-fine").layers()).containsExactly("dot");
    }

    @Test
    @DisplayName("lists a missing file and a refused file together")
    void listsEveryProblem() {
        assertThatThrownBy(() -> ModuleTester.of(Broken.class).illustrations())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The illustration tester-missing has no file "
                        + "META-INF/parison/illustrations/tester-missing.svg; put it into src/main/resources/"
                        + "META-INF/parison/illustrations/tester-missing.svg")
                .hasMessageContaining("The illustration META-INF/parison/illustrations/tester-broken.svg contains "
                        + "the element <text>");
    }

    /**
     * A module whose illustration passes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Fine implements ParisonModule {

        /**
         * Creates the module.
         */
        public Fine() {
        }

        /**
         * Declares the module with a scene.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.fine")).version("1.0.0").requiresHost("^0.1").displayName("Fine");
            module.illustration("tester-fine").layerIn("dot");
        }
    }

    /**
     * A module with a missing and a refused illustration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Broken implements ParisonModule {

        /**
         * Creates the module.
         */
        public Broken() {
        }

        /**
         * Declares the module with two bad illustrations.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.broken")).version("1.0.0").requiresHost("^0.1").displayName("Broken");
            module.illustration("tester-missing");
            module.illustration("tester-broken");
        }
    }
}
