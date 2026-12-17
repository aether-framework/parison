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

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ModuleTester#folderTemplates()} against files on the test class path, and the declaration's rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterFolderTemplatesTest {

    @Test
    @DisplayName("checks every declared template against its file")
    void checksTheFiles() {
        assertThat(ModuleTester.of(Fine.class).folderTemplates()).containsOnlyKeys("tester-fine");
        assertThat(ModuleTester.of(Fine.class).folderTemplates().get("tester-fine").folderCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("lists a missing file and a file with problems together, each problem with its line")
    void listsEveryProblem() {
        assertThatThrownBy(() -> ModuleTester.of(Broken.class).folderTemplates())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The folder template tester-missing has no file "
                        + "META-INF/parison/folder-templates/tester-missing.yaml; put it into src/main/resources/"
                        + "META-INF/parison/folder-templates/tester-missing.yaml")
                .hasMessageContaining("The folder template tester-broken "
                        + "(META-INF/parison/folder-templates/tester-broken.yaml) has problems:\n"
                        + "  line 3, column 11: Expected a text here, but found a number");
    }

    @Test
    @DisplayName("refuses invalid and repeated template names, and more than the maximum")
    void declarationRules() {
        assertThatThrownBy(() -> ModuleDefinition.of(new Named("By Region", "twice", "twice")))
                .isInstanceOf(ModuleDefinitionException.class)
                .hasMessageContaining("The folder template name \"By Region\" is invalid")
                .hasMessageContaining("The folder template twice is declared more than once");
        final String[] many = new String[ModuleDefinition.MAX_FOLDER_TEMPLATES + 1];
        for (int index = 0; index < many.length; index++) {
            many[index] = "t" + index;
        }
        assertThatThrownBy(() -> ModuleDefinition.of(new Named(many)))
                .hasMessageContaining("declares 17 folder templates; the maximum is 16");
        assertThat(ModuleDefinition.of(new Named(Arrays.copyOf(many, 16))).folderTemplates()).hasSize(16);
        assertThatThrownBy(() -> ModuleDefinition.of(new Named(new String[] {null})))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * A module that declares templates of the given names.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Named implements ParisonModule {

        /**
         * The names to declare.
         */
        @NotNull
        private final String[] names;

        /**
         * Creates the module.
         *
         * @param names the names to declare
         */
        Named(@NotNull final String... names) {
            this.names = names.clone();
        }

        /**
         * Declares the module with the templates.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.named")).version("1.0.0").requiresHost("^0.1").displayName("Named");
            for (final String name : this.names) {
                module.folderTemplate(name);
            }
        }
    }

    /**
     * A module whose template passes.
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
         * Declares the module with a template.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.fine")).version("1.0.0").requiresHost("^0.1").displayName("Fine");
            module.folderTemplate("tester-fine");
        }
    }

    /**
     * A module with a missing template and one with a problem.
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
         * Declares the module with two bad templates.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.broken")).version("1.0.0").requiresHost("^0.1").displayName("Broken");
            module.folderTemplate("tester-missing");
            module.folderTemplate("tester-broken");
        }
    }
}
