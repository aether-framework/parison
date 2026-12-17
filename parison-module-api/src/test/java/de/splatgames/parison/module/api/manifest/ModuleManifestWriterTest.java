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

package de.splatgames.parison.module.api.manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests generating a module manifest from a module class with {@link ModuleManifestWriter}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleManifestWriterTest {

    /**
     * A bundle descriptor for {@link ValidModule} and the files of {@link #writeUiFiles(Path)}, in the form the UI
     * build writes, with a field the writer does not know.
     */
    private static final String DESCRIPTOR = """
            {"formatVersion": 1, "module": "acme.valid", "entry": "entry-3f2a1b9c.js", "styles": ["style-9a8b7c6d.css"],
             "files": ["chunks/TableEditor-1a2b3c4d.js", "entry-3f2a1b9c.js", "style-9a8b7c6d.css"],
             "sdk": "0.1.0", "react": "19.3.1", "radix": "1.8.1", "tailwindcss": "4.3.5", "future": true}
            """;

    @Test
    @DisplayName("writes the manifest of a module below the output directory")
    void writesManifest(@TempDir @NotNull final Path output) throws IOException {
        final Path file = ModuleManifestWriter.write(ValidModule.class.getName(), output);

        assertThat(file).isEqualTo(output.resolve("META-INF/parison/module.json"));
        final ModuleManifest manifest = ModuleManifest.parse(Files.readString(file, StandardCharsets.UTF_8));
        assertThat(manifest.id()).isEqualTo(ModuleId.of("acme.valid"));
        assertThat(manifest.entryPoint()).isEqualTo(ValidModule.class.getName());
        assertThat(manifest.documents()).containsExactly(new ModuleManifest.Document("lines", 1, List.of()));
    }

    @Test
    @DisplayName("fails with the problems of an invalid declaration")
    void failsForInvalidDeclaration(@TempDir @NotNull final Path output) {
        assertThatThrownBy(() -> ModuleManifestWriter.write(EmptyModule.class.getName(), output))
                .isInstanceOf(ModuleDefinitionException.class)
                .hasMessageContaining("Missing the module id");
        assertThat(output.resolve("META-INF")).doesNotExist();
    }

    @Test
    @DisplayName("names a missing class, a class that is no module and a missing constructor")
    void reportsWrongClasses(@TempDir @NotNull final Path output) {
        assertThatThrownBy(() -> ModuleManifestWriter.write("com.acme.Missing", output))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module class com.acme.Missing is not on the class path");
        assertThatThrownBy(() -> ModuleManifestWriter.write(String.class.getName(), output))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The class java.lang.String does not implement ParisonModule");
        assertThatThrownBy(() -> ModuleManifestWriter.write(NoDefaultConstructor.class.getName(), output))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module class " + NoDefaultConstructor.class.getName() + " needs a public "
                        + "no-argument constructor");
    }

    @Test
    @DisplayName("rejects a wrong number of command-line arguments")
    void rejectsWrongArguments() {
        assertThatThrownBy(() -> ModuleManifestWriter.main(new String[] {"one"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Usage: ModuleManifestWriter <module class> <class output directory> "
                        + "[<bundle descriptor>]");
        assertThatThrownBy(() -> ModuleManifestWriter.main(new String[] {"one", "two", "three", "four"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Usage: ");
    }

    @Test
    @DisplayName("writes the UI section from the descriptor, with the hashes of the files and the declared documents")
    void writesUi(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);

        final Path file = ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).endsWith("""
                  "entryPoint" : "%s",
                  "ui" : {
                    "entry" : "entry-3f2a1b9c.js",
                    "styles" : [ "style-9a8b7c6d.css" ],
                    "files" : {
                      "chunks/TableEditor-1a2b3c4d.js" : "sha256-K/KIScrehxE+xBcO8r+f+xF5/JonavpnXJ3iQkNJVgs=",
                      "entry-3f2a1b9c.js" : "sha256-nwhbEHmrOPd2u7OTDf0GeoOMo+BIOv+GJfiIN+jtlkw=",
                      "style-9a8b7c6d.css" : "sha256-zykMelvY9taAHFfnWfsi7Rnifucb0B5GzFq+5ZuppCM="
                    },
                    "sdk" : "0.1.0",
                    "react" : "19.3.1",
                    "radix" : "1.8.1",
                    "tailwindcss" : "4.3.5",
                    "documents" : {
                      "lines" : 1
                    }
                  }
                }
                """.formatted(ValidModule.class.getName()));
        final ModuleManifest manifest = ModuleManifest.parse(Files.readString(file, StandardCharsets.UTF_8));
        assertThat(manifest.ui()).isPresent();
        assertThat(manifest.withUi(Optional.empty())).isEqualTo(ModuleManifest.of(
                ModuleDefinition.of(new ValidModule()), ValidModule.class));
    }

    @Test
    @DisplayName("writes the same bytes for the same inputs, whatever the order of the descriptor's file list")
    void writesDeterministically(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);
        final String first = Files.readString(ModuleManifestWriter.write(ValidModule.class.getName(), classes,
                descriptor), StandardCharsets.UTF_8);
        writeDescriptor(build, DESCRIPTOR.replace("""
                "files": ["chunks/TableEditor-1a2b3c4d.js", "entry-3f2a1b9c.js", "style-9a8b7c6d.css"]""", """
                "files": ["style-9a8b7c6d.css", "entry-3f2a1b9c.js", "chunks/TableEditor-1a2b3c4d.js"]"""));

        final String second = Files.readString(ModuleManifestWriter.write(ValidModule.class.getName(), classes,
                descriptor), StandardCharsets.UTF_8);

        assertThat(second).isEqualTo(first);
    }

    @Test
    @DisplayName("refuses a file on disk that the descriptor does not list, and writes nothing")
    void refusesStaleFile(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        Files.writeString(classes.resolve("META-INF/parison/ui/chunks/Old-0a0b0c0d.js"), "old",
                StandardCharsets.UTF_8);
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);

        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Stale file chunks/Old-0a0b0c0d.js in " + classes.resolve("META-INF/parison/ui/")
                        + ", not listed in the bundle descriptor " + descriptor + "; clean the build");
        assertThat(classes.resolve("META-INF/parison/module.json")).doesNotExist();
    }

    @Test
    @DisplayName("refuses a descriptor entry that is missing on disk, and writes nothing")
    void refusesMissingFile(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        Files.delete(classes.resolve("META-INF/parison/ui/chunks/TableEditor-1a2b3c4d.js"));
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);

        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The bundle descriptor " + descriptor + " lists chunks/TableEditor-1a2b3c4d.js, missing "
                        + "from " + classes.resolve("META-INF/parison/ui/") + "; rebuild the UI");
        assertThat(classes.resolve("META-INF/parison/module.json")).doesNotExist();
    }

    @Test
    @DisplayName("refuses a link among the UI files")
    void refusesLinks(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path target = Files.writeString(build.resolve("outside.js"), "outside", StandardCharsets.UTF_8);
        Files.createSymbolicLink(classes.resolve("META-INF/parison/ui/link.js"), target);
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);

        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("The UI file link.js in ")
                .hasMessageEndingWith(" is not a regular file; replace links with the files themselves");
    }

    @Test
    @DisplayName("writes no UI without a descriptor, and refuses UI files that no descriptor describes")
    void writesNoUiWithoutDescriptor(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        final Path absent = build.resolve("parison-ui/bundle.json");

        final Path file = ModuleManifestWriter.write(ValidModule.class.getName(), classes, absent);
        assertThat(ModuleManifest.parse(Files.readString(file, StandardCharsets.UTF_8)).ui()).isEmpty();
        assertThat(ModuleManifest.parse(Files.readString(ModuleManifestWriter.write(ValidModule.class.getName(),
                classes, null), StandardCharsets.UTF_8)).ui()).isEmpty();
        Files.createDirectories(classes.resolve("META-INF/parison/ui"));
        assertThat(ModuleManifest.parse(Files.readString(ModuleManifestWriter.write(ValidModule.class.getName(),
                classes), StandardCharsets.UTF_8)).ui()).isEmpty();

        writeUiFiles(classes);
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, absent))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The UI directory " + classes.resolve("META-INF/parison/ui/") + " holds files, but "
                        + "there is no bundle descriptor at " + absent + ": chunks/TableEditor-1a2b3c4d.js, "
                        + "entry-3f2a1b9c.js, style-9a8b7c6d.css; clean the build");
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("holds files, but there is no bundle descriptor: ");
    }

    @Test
    @DisplayName("refuses a descriptor of another module or of an SDK outside the declared host range")
    void checksModuleAndSdk(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path other = writeDescriptor(build, DESCRIPTOR.replace("\"acme.valid\"", "\"acme.other\""));

        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, other))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + other + " was written for the module acme.other, but the "
                        + "class declares acme.valid; give the UI build the module's id");
        final Path newer = writeDescriptor(build, DESCRIPTOR.replace("\"sdk\": \"0.1.0\"", "\"sdk\": \"0.2.0\""));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, newer))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module requires the host versions ^0.1, but its UI was built with the SDK 0.2.0; "
                        + "build the UI with an SDK in that range or change the module's requiresHost");
        final Path patch = writeDescriptor(build, DESCRIPTOR.replace("\"sdk\": \"0.1.0\"", "\"sdk\": \"0.1.7\""));
        assertThat(ModuleManifest.parse(Files.readString(ModuleManifestWriter.write(ValidModule.class.getName(),
                classes, patch), StandardCharsets.UTF_8)).ui().orElseThrow().sdk().toString()).isEqualTo("0.1.7");
    }

    @Test
    @DisplayName("refuses a descriptor that is not JSON, not a descriptor, or of a newer format version")
    void checksDescriptorForm(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = build.resolve("parison-ui/bundle.json");

        writeDescriptor(build, "{");
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The bundle descriptor " + descriptor + " is not valid JSON: ");
        writeDescriptor(build, DESCRIPTOR.replace("\"formatVersion\": 1", "\"formatVersion\": 2"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " has format version 2, but this Parison reads "
                        + "format versions up to 1; update Parison");
        writeDescriptor(build, DESCRIPTOR.replace("\"formatVersion\": 1", "\"formatVersion\": 0"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " is invalid: formatVersion must be positive, "
                        + "was 0");
        writeDescriptor(build, DESCRIPTOR.replace("\"module\": \"acme.valid\", ", ""));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " is invalid: Missing field 'module' of "
                        + "BundleDescriptor");
        writeDescriptor(build, DESCRIPTOR.replace("\"19.3.1\"", "\"19.3\""));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The bundle descriptor " + descriptor + " is invalid: "
                        + "BundleDescriptor.react: ");
        Files.delete(descriptor);
        Files.createDirectories(descriptor);
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " is not a file");
        assertThat(classes.resolve("META-INF/parison/module.json")).doesNotExist();
    }

    @Test
    @DisplayName("refuses invalid and duplicate paths and an entry the files do not contain")
    void checksDescriptorPaths(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = build.resolve("parison-ui/bundle.json");

        writeDescriptor(build, DESCRIPTOR.replace("[\"chunks/TableEditor-1a2b3c4d.js\",",
                "[\"../chunks/TableEditor-1a2b3c4d.js\","));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " lists the invalid path "
                        + "\"../chunks/TableEditor-1a2b3c4d.js\"");
        writeDescriptor(build, DESCRIPTOR.replace("\"style-9a8b7c6d.css\"]", "\"style-9a8b7c6d.css\", "
                + "\"entry-3f2a1b9c.js\"]"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " lists the file entry-3f2a1b9c.js twice");
        writeDescriptor(build, DESCRIPTOR.replace("\"entry\": \"entry-3f2a1b9c.js\"", "\"entry\": \"main.js\""));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " is invalid: The entry main.js is not among "
                        + "the files");
    }

    @Test
    @DisplayName("refuses an empty directory below the UI directory, with or without a descriptor")
    void refusesEmptyDirectories(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        final Path ui = classes.resolve("META-INF/parison/ui/");
        Files.createDirectories(ui.resolve("empty/deeper"));
        Files.createDirectories(ui.resolve("other"));

        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The UI directory " + ui + " holds the empty directories empty/deeper, other; clean the "
                        + "build");
        writeUiFiles(classes);
        Files.delete(ui.resolve("other"));
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The UI directory " + ui + " holds the empty directory empty/deeper; clean the build");
        assertThat(classes.resolve("META-INF/parison/module.json")).doesNotExist();
    }

    @Test
    @DisplayName("refuses a UI directory that is a link or is reached through one, naming the link")
    void refusesLinkedDirectories(@TempDir @NotNull final Path build) throws IOException {
        final Path real = build.resolve("real");
        writeUiFiles(real);
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);

        final Path linkedUi = build.resolve("linked-ui");
        Files.createDirectories(linkedUi.resolve("META-INF/parison"));
        Files.createSymbolicLink(linkedUi.resolve("META-INF/parison/ui"), real.resolve("META-INF/parison/ui"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), linkedUi, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The UI directory " + linkedUi.resolve("META-INF/parison/ui/") + " is reached through "
                        + "the link " + linkedUi.resolve("META-INF/parison/ui") + "; replace links with the "
                        + "directories themselves");

        final Path linkedParent = build.resolve("linked-parent");
        Files.createDirectories(linkedParent.resolve("META-INF"));
        Files.createSymbolicLink(linkedParent.resolve("META-INF/parison"), real.resolve("META-INF/parison"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), linkedParent, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(" is reached through the link " + linkedParent.resolve("META-INF/parison")
                        + ";");
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), linkedParent))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(" is reached through the link ");

        final Path linkedChunks = build.resolve("linked-chunks");
        writeUiFiles(linkedChunks);
        final Path chunks = linkedChunks.resolve("META-INF/parison/ui/chunks");
        Files.move(chunks, build.resolve("chunks-real"));
        Files.createSymbolicLink(chunks, build.resolve("chunks-real"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), linkedChunks, descriptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("The UI file chunks in ")
                .hasMessageEndingWith(" is not a regular file; replace links with the files themselves");
    }

    @Test
    @DisplayName("refuses a descriptor that is a link to a missing file instead of writing no UI")
    void refusesDanglingDescriptorLink(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = build.resolve("parison-ui/bundle.json");
        Files.createDirectories(descriptor.getParent());
        Files.createSymbolicLink(descriptor, build.resolve("gone.json"));

        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " is a link to a missing file; rebuild the UI or "
                        + "remove the link");
        assertThat(classes.resolve("META-INF/parison/module.json")).doesNotExist();
    }

    @Test
    @DisplayName("refuses a descriptor whose format version is not an integer, or that gives a field twice")
    void refusesInexactDescriptors(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = build.resolve("parison-ui/bundle.json");

        for (final String version : List.of("1.9", "1.0", "-4294967295")) {
            writeDescriptor(build, DESCRIPTOR.replace("\"formatVersion\": 1", "\"formatVersion\": " + version));
            assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("The bundle descriptor " + descriptor + " is invalid: formatVersion must be an "
                            + "integer, was " + version);
        }
        writeDescriptor(build, DESCRIPTOR.replace("\"formatVersion\": 1", "\"formatVersion\": 4294967297"));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The bundle descriptor " + descriptor + " has format version 4294967297, but this "
                        + "Parison reads format versions up to 1; update Parison");
        writeDescriptor(build, DESCRIPTOR.replace("\"entry\": \"entry-3f2a1b9c.js\"",
                "\"entry\": \"nope.js\", \"entry\": \"entry-3f2a1b9c.js\""));
        assertThatThrownBy(() -> ModuleManifestWriter.write(ValidModule.class.getName(), classes, descriptor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The bundle descriptor " + descriptor + " is not valid JSON: ")
                .hasMessageContaining("\"entry\"");
        assertThat(classes.resolve("META-INF/parison/module.json")).doesNotExist();
    }

    @Test
    @DisplayName("runs from the command line with a descriptor argument")
    void runsWithDescriptorArgument(@TempDir @NotNull final Path build) throws IOException {
        final Path classes = build.resolve("classes");
        writeUiFiles(classes);
        final Path descriptor = writeDescriptor(build, DESCRIPTOR);

        ModuleManifestWriter.main(new String[] {ValidModule.class.getName(), classes.toString(),
                descriptor.toString()});

        assertThat(ModuleManifest.parse(Files.readString(classes.resolve("META-INF/parison/module.json"),
                StandardCharsets.UTF_8)).ui().orElseThrow().entry()).isEqualTo("entry-3f2a1b9c.js");
    }

    /**
     * Writes the three UI files of {@link #DESCRIPTOR} below a class output directory.
     *
     * @param classes the class output directory
     * @throws IOException if a file cannot be written
     */
    private static void writeUiFiles(@NotNull final Path classes) throws IOException {
        final Path ui = classes.resolve("META-INF/parison/ui");
        Files.createDirectories(ui.resolve("chunks"));
        Files.writeString(ui.resolve("entry-3f2a1b9c.js"), "export default {};", StandardCharsets.UTF_8);
        Files.writeString(ui.resolve("style-9a8b7c6d.css"), ".a{}", StandardCharsets.UTF_8);
        Files.writeString(ui.resolve("chunks/TableEditor-1a2b3c4d.js"), "export const x = 1;",
                StandardCharsets.UTF_8);
    }

    /**
     * Writes a bundle descriptor to {@code parison-ui/bundle.json} below a build directory.
     *
     * @param build the build directory
     * @param json  the descriptor text
     * @return the descriptor file
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private static Path writeDescriptor(@NotNull final Path build, @NotNull final String json) throws IOException {
        final Path file = build.resolve("parison-ui/bundle.json");
        Files.createDirectories(file.getParent());
        return Files.writeString(file, json, StandardCharsets.UTF_8);
    }

    /**
     * A record used as document content.
     *
     * @param lines the lines
     */
    public record Lines(@NotNull List<String> lines) {
    }

    /**
     * Registers the schema of version 1 and no fixes.
     */
    public static final class LinesData implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        public LinesData() {
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers nothing.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
        }
    }

    /**
     * A valid module with one document type.
     */
    public static final class ValidModule implements ParisonModule {

        /**
         * The module id.
         */
        private static final ModuleId ID = ModuleId.of("acme.valid");

        /**
         * Creates the module.
         */
        public ValidModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Valid");
            module.document(DocumentType.of(ID, "lines", Lines.class)).data(new DataVersion(1), new LinesData())
                    .initial(() -> new Lines(List.of()));
        }
    }

    /**
     * A module that declares nothing.
     */
    public static final class EmptyModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public EmptyModule() {
        }

        /**
         * Declares nothing.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
        }
    }

    /**
     * A module without a no-argument constructor.
     */
    public static final class NoDefaultConstructor implements ParisonModule {

        /**
         * Creates the module.
         *
         * @param ignored a parameter that makes the constructor unusable for Parison
         */
        public NoDefaultConstructor(@NotNull final String ignored) {
        }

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
