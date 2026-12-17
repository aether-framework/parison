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

package de.splatgames.parison.module.api.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.manifest.ModuleManifestWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the legal declaration: its validation, its manifest round trip and the check of its resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleLegalTest {

    @NotNull
    private static ModuleDefinition define(@NotNull final Consumer<ModuleSpec> legal) {
        return ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.legal")).version("1.0.0").requiresHost("^0.1").displayName("Legal test");
            legal.accept(module);
        });
    }

    @Test
    @DisplayName("a module that declares nothing has no legal declaration and writes format version 1")
    void undeclared() {
        final ModuleDefinition definition = define(module -> { });

        assertThat(definition.legal()).isEmpty();
        assertThat(ModuleManifest.of(definition, Entry.class).legal()).isEmpty();
        assertThat(ModuleManifest.of(definition, Entry.class).formatVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("blank, oversized and malformed values are refused with a message that names them")
    void refusesBadValues() {
        assertThatThrownBy(() -> define(m -> m.legal().license("   ")))
                .hasMessageContaining("SPDX");
        assertThatThrownBy(() -> define(m -> m.legal().license("Apache 2.0; DROP")))
                .hasMessageContaining("SPDX");
        assertThatThrownBy(() -> define(m -> m.legal().copyright(" ")))
                .hasMessageContaining("copyright line is blank");
        assertThatThrownBy(() -> define(m -> m.legal().copyright("x".repeat(301))))
                .hasMessageContaining("301 characters");
        assertThatThrownBy(() -> define(m -> m.legal().copyright("a\nb")))
                .hasMessageContaining("control character");
        assertThatThrownBy(() -> define(m -> m.legal().licenseText("../secret")))
                .hasMessageContaining("relative path");
        assertThatThrownBy(() -> define(m -> m.legal().licenseText("/etc/passwd")))
                .hasMessageContaining("relative path");
        assertThatThrownBy(() -> define(m -> m.legal().thirdParty("", "1", "MIT", "a.txt")))
                .hasMessageContaining("blank");
        assertThatThrownBy(() -> define(m -> m.legal().notice("x".repeat(4001))))
                .hasMessageContaining("4001 characters");
        assertThatThrownBy(() -> define(m -> m.legal().notice("de", "Hinweis")))
                .hasMessageContaining("default notice");
        assertThatThrownBy(() -> define(m -> m.legal().notice("Hint").notice("not a tag!", "x")))
                .hasMessageContaining("language tag");
        assertThatThrownBy(() -> define(m -> m.legal().license("MIT").license("MIT")))
                .hasMessageContaining("declared twice");
    }

    @Test
    @DisplayName("a declaration survives the manifest's JSON and raises the format version")
    void roundTrips() {
        final ModuleDefinition definition = define(m -> m.legal().license("MIT OR Apache-2.0")
                .copyright("2026 Splatgames.de Software and Contributors")
                .thirdParty("Some Lib", "1.4", "MIT", "META-INF/some-lib.txt")
                .trademark("Quest is a trademark")
                .notice("Hint").notice("de", "Hinweis"));
        final ModuleManifest manifest = ModuleManifest.of(definition, Entry.class);

        assertThat(manifest.formatVersion()).isEqualTo(ModuleManifest.LEGAL_FORMAT_VERSION);
        assertThat(ModuleManifest.parse(manifest.toJson())).isEqualTo(manifest);
        assertThat(ModuleManifest.parse(manifest.toJson()).legal().get().noticeTranslations())
                .containsEntry("de", "Hinweis");
    }

    @Test
    @DisplayName("the writer fails the build when a named resource is missing and writes it when present")
    void writerChecksResources(@TempDir @NotNull final Path output) throws IOException {
        assertThatThrownBy(() -> ModuleManifestWriter.write(Declaring.class.getName(), output))
                .hasMessageContaining("META-INF/LICENSE").hasMessageContaining("does not exist");

        Files.createDirectories(output.resolve("META-INF"));
        Files.writeString(output.resolve("META-INF/LICENSE"), "text");
        final Path file = ModuleManifestWriter.write(Declaring.class.getName(), output);

        assertThat(ModuleManifest.parse(Files.readString(file)).legal().get().licenseText())
                .contains("META-INF/LICENSE");
    }

    /**
     * A module that names a license text.
     */
    public static final class Declaring implements ParisonModule {

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.legal")).version("1.0.0").requiresHost("^0.1").displayName("Legal test");
            module.legal().license("Apache-2.0").licenseText("META-INF/LICENSE");
        }
    }

    /**
     * Stands for the entry point class.
     */
    public static final class Entry implements ParisonModule {

        /**
         * Declares nothing.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
        }
    }
}
