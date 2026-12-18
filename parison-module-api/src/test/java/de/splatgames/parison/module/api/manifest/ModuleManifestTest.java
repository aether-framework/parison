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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests writing and reading {@link ModuleManifest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleManifestTest {

    /**
     * A manifest with every kind of entry.
     */
    private static final ModuleManifest MANIFEST = new ModuleManifest(1, ModuleId.of("acme.notes"),
            SemanticVersion.parse("1.2.0-rc.1"), "Notes", Optional.of("notebook-pen"), VersionRange.parse("^0.1"),
            List.of(new ModuleManifest.Dependency(ModuleId.of("core.translation"), VersionRange.parse("^1.0"))),
            List.of(new ModuleManifest.Document("notes", 3, List.of("csv"))), "com.acme.NotesModule");

    /**
     * The JSON text of {@link #MANIFEST}.
     */
    private static final String JSON = """
            {
              "formatVersion" : 1,
              "id" : "acme.notes",
              "version" : "1.2.0-rc.1",
              "displayName" : "Notes",
              "icon" : "notebook-pen",
              "requiresHost" : "^0.1",
              "dependencies" : [ {
                "module" : "core.translation",
                "range" : "^1.0"
              } ],
              "documents" : [ {
                "name" : "notes",
                "dataVersion" : 3,
                "formats" : [ "csv" ]
              } ],
              "entryPoint" : "com.acme.NotesModule"
            }
            """;

    /**
     * The hash of {@code export default {};}.
     */
    private static final String HASH_ENTRY = "sha256-nwhbEHmrOPd2u7OTDf0GeoOMo+BIOv+GJfiIN+jtlkw=";

    /**
     * The hash of {@code .a{}}.
     */
    private static final String HASH_STYLE = "sha256-zykMelvY9taAHFfnWfsi7Rnifucb0B5GzFq+5ZuppCM=";

    /**
     * The hash of {@code export const x = 1;}.
     */
    private static final String HASH_CHUNK = "sha256-K/KIScrehxE+xBcO8r+f+xF5/JonavpnXJ3iQkNJVgs=";

    /**
     * The files of {@link #UI}, in an order other than the sorted one.
     */
    private static final Map<String, String> FILES = Map.of("style-9a8b7c6d.css", HASH_STYLE,
            "entry-3f2a1b9c.js", HASH_ENTRY, "chunks/TableEditor-1a2b3c4d.js", HASH_CHUNK);

    /**
     * The files of {@link #UI}, sorted.
     */
    private static final TreeMap<String, String> FILES_SORTED = new TreeMap<>(FILES);

    /**
     * The SDK version of the test UIs.
     */
    private static final SemanticVersion VERSION = SemanticVersion.parse("0.1.0");

    /**
     * A UI for {@link #MANIFEST}.
     */
    private static final ModuleManifest.Ui UI = ui(FILES, List.of("style-9a8b7c6d.css"), Map.of("notes", 3));

    /**
     * The JSON text of {@link #UI}, after the entry point of {@link #JSON}.
     */
    private static final String UI_JSON = """
              "entryPoint" : "com.acme.NotesModule",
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
                  "notes" : 3
                }
              }
            """;

    @Test
    @DisplayName("writes indented JSON with one field per component in declaration order")
    void writesJson() {
        assertThat(MANIFEST.toJson()).isEqualTo(JSON);
    }

    @Test
    @DisplayName("reads what it writes")
    void readsWhatItWrites() {
        assertThat(ModuleManifest.parse(JSON)).isEqualTo(MANIFEST);
    }

    @Test
    @DisplayName("leaves out an absent icon and reads a manifest without icon as one without")
    void handlesAbsentIcon() {
        final ModuleManifest withoutIcon = new ModuleManifest(1, MANIFEST.id(), MANIFEST.version(), "Notes",
                Optional.empty(), MANIFEST.requiresHost(), MANIFEST.dependencies(), MANIFEST.documents(),
                MANIFEST.entryPoint());
        final String json = JSON.replace("  \"icon\" : \"notebook-pen\",\n", "");

        assertThat(withoutIcon.toJson()).isEqualTo(json);
        assertThat(ModuleManifest.parse(json)).isEqualTo(withoutIcon);
        assertThat(ModuleManifest.parse(json).icon()).isEmpty();
    }

    @Test
    @DisplayName("rejects an icon that is not an icon name, also when reading")
    void rejectsMalformedIcon() {
        assertThatThrownBy(() -> new ModuleManifest(1, MANIFEST.id(), MANIFEST.version(), "Notes",
                Optional.of("Notebook Pen"), MANIFEST.requiresHost(), List.of(), List.of(), "com.acme.NotesModule"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid icon \"Notebook Pen\": expected a Lucide icon name of lower-case letters and "
                        + "digits with single hyphens, such as message-square");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"notebook-pen\"", "\"notebook--pen\"")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The module manifest is invalid: ")
                .hasMessageContaining("Invalid icon \"notebook--pen\"");
    }

    @Test
    @DisplayName("refuses a manifest of a newer format version with a message to update")
    void refusesNewerFormat() {
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"formatVersion\" : 1", "\"formatVersion\" : 4")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest has format version 4, but this Parison reads format versions up "
                        + "to 3; update Parison");
    }

    @Test
    @DisplayName("reports text that is not JSON and JSON that is not a manifest")
    void reportsInvalidInput() {
        assertThatThrownBy(() -> ModuleManifest.parse("{"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The module manifest is not valid JSON: ");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"acme.notes\"", "\"Acme\"")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: ModuleManifest.id: Invalid module id \"Acme\": character "
                        + "'A' at position 0 is not allowed; use lower-case letters a-z, digits, single hyphens and "
                        + "dots");
        assertThatThrownBy(() -> ModuleManifest.parse("{\"formatVersion\":1}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: Missing field 'id' of ModuleManifest");
    }

    @Test
    @DisplayName("rejects invalid components")
    void rejectsInvalidComponents() {
        assertThatThrownBy(() -> new ModuleManifest.Document("notes", 0, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("dataVersion must be positive, was 0");
        assertThatThrownBy(() -> ModuleManifest.parse(null)).hasMessage("json");
        assertThatThrownBy(() -> ModuleManifest.of(null, ParisonModule.class)).hasMessage("definition");
        assertThatThrownBy(() -> new ModuleManifest(1, MANIFEST.id(), MANIFEST.version(), "Notes",
                Optional.empty(), MANIFEST.requiresHost(), List.of(), List.of(), "com..Broken"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid entry point \"com..Broken\": expected a class name such as "
                        + "com.example.ExampleModule");
    }

    @Test
    @DisplayName("writes the UI section last, with files and documents sorted, and reads it back")
    void roundTripsUi() {
        final ModuleManifest withUi = MANIFEST.withUi(Optional.of(UI));
        final String json = JSON.replace("  \"entryPoint\" : \"com.acme.NotesModule\"\n", UI_JSON);

        assertThat(withUi.toJson()).isEqualTo(json);
        assertThat(ModuleManifest.parse(json)).isEqualTo(withUi);
        assertThat(ModuleManifest.parse(json).ui()).contains(UI);
    }

    @Test
    @DisplayName("reads a manifest without UI as one without, and a manifest built without UI has none")
    void readsManifestWithoutUi() {
        assertThat(ModuleManifest.parse(JSON).ui()).isEmpty();
        assertThat(MANIFEST.ui()).isEmpty();
        assertThat(MANIFEST.toJson()).doesNotContain("\"ui\"");
    }

    @Test
    @DisplayName("compares equal to the declaration once the UI is stripped")
    void stripsUi() {
        final ModuleManifest withUi = MANIFEST.withUi(Optional.of(UI));

        assertThat(withUi).isNotEqualTo(MANIFEST);
        assertThat(withUi.withUi(Optional.empty())).isEqualTo(MANIFEST);
        assertThatThrownBy(() -> MANIFEST.withUi(null)).isInstanceOf(NullPointerException.class).hasMessage("ui");
    }

    @Test
    @DisplayName("rejects a UI whose document data versions differ from the document types, also when reading")
    void rejectsUiWithOtherDocuments() {
        final ModuleManifest.Ui older = ui(FILES, List.of("style-9a8b7c6d.css"), Map.of("notes", 2));

        assertThatThrownBy(() -> MANIFEST.withUi(Optional.of(older)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The UI's document data versions {notes=2} differ from the data versions of the "
                        + "document types {notes=3}; write the manifest with ModuleManifestWriter");
        final String json = JSON.replace("  \"entryPoint\" : \"com.acme.NotesModule\"\n", UI_JSON)
                .replace("\"notes\" : 3\n", "\"notes\" : 2\n");
        assertThatThrownBy(() -> ModuleManifest.parse(json))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The module manifest is invalid: ")
                .hasMessageContaining("The UI's document data versions {notes=2} differ");
    }

    @Test
    @DisplayName("sorts the files and documents of a UI and returns unmodifiable collections")
    void sortsUiCollections() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("style-9a8b7c6d.css", HASH_STYLE);
        files.put("entry-3f2a1b9c.js", HASH_ENTRY);
        files.put("Chunk.js", HASH_CHUNK);
        final Map<String, Integer> documents = new LinkedHashMap<>();
        documents.put("table", 1);
        documents.put("glossary", 4);
        final ModuleManifest.Ui ui = ui(files, List.of("style-9a8b7c6d.css"), documents);

        assertThat(ui.files().keySet()).containsExactly("Chunk.js", "entry-3f2a1b9c.js", "style-9a8b7c6d.css");
        assertThat(ui.documents().keySet()).containsExactly("glossary", "table");
        assertThatThrownBy(() -> ui.files().put("x.js", HASH_ENTRY))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ui.documents().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ui.styles().add("x.css")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("accepts a path of 200 characters and rejects one of 201")
    void limitsPathLength() {
        final String atLimit = "a".repeat(197) + ".js";
        final String overLimit = "a".repeat(198) + ".js";

        assertThat(atLimit).hasSize(200);
        assertThat(ModuleManifest.Ui.isValidPath(atLimit)).isTrue();
        assertThat(ModuleManifest.Ui.isValidPath(overLimit)).isFalse();
        assertThat(ui(Map.of(atLimit, HASH_ENTRY), atLimit, List.of(), Map.of()).entry()).isEqualTo(atLimit);
        assertThatThrownBy(() -> ui(Map.of(overLimit, HASH_ENTRY), overLimit, List.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid file path \"" + overLimit + "\": expected at most 200 characters in segments "
                        + "of A-Z, a-z, 0-9, '.', '_' and '-' separated by '/', with no segment that ends in '.' or "
                        + "is a device name Windows reserves");
    }

    @Test
    @DisplayName("accepts relative paths of the allowed characters and rejects every other form")
    void checksPaths() {
        assertThat(ModuleManifest.Ui.isValidPath("chunks/TableEditor-1a2b3c4d.js")).isTrue();
        assertThat(ModuleManifest.Ui.isValidPath("a_b/C.d-e/f.css")).isTrue();
        assertThat(ModuleManifest.Ui.isValidPath(".vite/manifest.json")).isTrue();
        assertThat(ModuleManifest.Ui.isValidPath("console.js")).isTrue();
        assertThat(ModuleManifest.Ui.isValidPath("com10.js")).isTrue();
        assertThat(ModuleManifest.Ui.isValidPath("...")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("a./b.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("chunks/a.js.")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath(".")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("/entry.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("chunks/")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("chunks//a.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("./a.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("chunks/../a.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("..")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("chunks\\a.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("a b.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("ä.js")).isFalse();
        assertThat(ModuleManifest.Ui.isValidPath("a%2e.js")).isFalse();
        assertThatThrownBy(() -> ModuleManifest.Ui.isValidPath(null)).hasMessage("path");
    }

    @Test
    @DisplayName("rejects an entry or stylesheet of the wrong kind or missing from the files")
    void checksEntryAndStyles() {
        assertThatThrownBy(() -> ui(FILES, "style-9a8b7c6d.css", List.of(), Map.of("notes", 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid entry \"style-9a8b7c6d.css\": expected a .js file");
        assertThatThrownBy(() -> ui(FILES, "other.js", List.of(), Map.of("notes", 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The entry other.js is not among the files");
        assertThatThrownBy(() -> ui(FILES, List.of("entry-3f2a1b9c.js"), Map.of("notes", 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid stylesheet \"entry-3f2a1b9c.js\": expected a .css file");
        assertThatThrownBy(() -> ui(FILES, List.of("style-9a8b7c6d.css", "style-9a8b7c6d.css"), Map.of("notes", 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The stylesheet style-9a8b7c6d.css is listed twice");
        assertThatThrownBy(() -> ui(FILES, List.of("other.css"), Map.of("notes", 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The stylesheet other.css is not among the files");
        assertThatThrownBy(() -> ui(FILES, List.of("../x.css"), Map.of("notes", 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid stylesheet path \"../x.css\"");
    }

    @Test
    @DisplayName("rejects invalid hashes, data versions and null components of a UI")
    void checksUiValues() {
        assertThatThrownBy(() -> ui(Map.of("entry-3f2a1b9c.js", "sha384-" + HASH_ENTRY.substring(7)),
                "entry-3f2a1b9c.js", List.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid hash \"sha384-");
        assertThatThrownBy(() -> ui(FILES, List.of(), Map.of("notes", 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The data version of the document type notes must be positive, was 0");
        final Map<String, String> nullHash = new HashMap<>();
        nullHash.put("entry-3f2a1b9c.js", null);
        assertThatThrownBy(() -> ui(nullHash, "entry-3f2a1b9c.js", List.of(), Map.of()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("files value");
        assertThatThrownBy(() -> new ModuleManifest.Ui("entry-3f2a1b9c.js", List.of(), FILES_SORTED, null,
                VERSION, VERSION, VERSION, new TreeMap<>()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("sdk");
    }

    @Test
    @DisplayName("hashes bytes in the integrity form and accepts only canonical SHA-256 hashes")
    void hashes() {
        assertThat(ModuleManifest.Ui.hashOf(new byte[0]))
                .isEqualTo("sha256-47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=");
        assertThat(ModuleManifest.Ui.hashOf("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("sha256-ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=");
        assertThat(ModuleManifest.Ui.isValidHash("sha256-ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=")).isTrue();
        assertThat(ModuleManifest.Ui.isValidHash("ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=")).isFalse();
        assertThat(ModuleManifest.Ui.isValidHash("sha256-ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0")).isFalse();
        assertThat(ModuleManifest.Ui.isValidHash("sha256-ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa1=")).isFalse();
        assertThat(ModuleManifest.Ui.isValidHash("sha256-YWJj")).isFalse();
        assertThat(ModuleManifest.Ui.isValidHash("sha256-ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0=")).isFalse();
        assertThatThrownBy(() -> ModuleManifest.Ui.hashOf(null)).hasMessage("content");
    }

    @Test
    @DisplayName("reports an invalid UI section when reading")
    void reportsInvalidUi() {
        final String json = JSON.replace("  \"entryPoint\" : \"com.acme.NotesModule\"\n", UI_JSON)
                .replace("\"entry\" : \"entry-3f2a1b9c.js\"", "\"entry\" : \"missing.js\"");

        assertThatThrownBy(() -> ModuleManifest.parse(json))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: ModuleManifest.ui: Ui: The entry missing.js is not "
                        + "among the files");
        assertThatThrownBy(() -> ModuleManifest.parse(json.replace("\"sdk\" : \"0.1.0\",\n", "")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: ModuleManifest.ui: Missing field 'sdk' of Ui");
    }

    @Test
    @DisplayName("rejects device names Windows reserves, in any case and with any extension")
    void rejectsReservedNames() {
        for (final String path : List.of("CON", "con.js", "Prn.css", "aux", "NUL.txt.js", "chunks/com1.js",
                "COM0", "lpt9.css", "LPT5/a.js")) {
            assertThat(ModuleManifest.Ui.isValidPath(path)).as(path).isFalse();
        }
        assertThatThrownBy(() -> ui(Map.of("entry-3f2a1b9c.js", HASH_ENTRY, "nul.css", HASH_STYLE),
                List.of("nul.css"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid file path \"nul.css\"");
    }

    @Test
    @DisplayName("rejects two files whose paths differ only in case")
    void rejectsCaseCollisions() {
        assertThatThrownBy(() -> ui(Map.of("entry-3f2a1b9c.js", HASH_ENTRY, "Entry-3f2a1b9c.js", HASH_ENTRY),
                List.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The file paths Entry-3f2a1b9c.js and entry-3f2a1b9c.js differ only in case; a file "
                        + "system that ignores case cannot hold both");
        assertThatThrownBy(() -> ui(Map.of("entry-3f2a1b9c.js", HASH_ENTRY, "chunks/a.js", HASH_CHUNK,
                "Chunks/b.js", HASH_CHUNK, "CHUNKS/a.js", HASH_CHUNK), List.of(), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The file paths CHUNKS/a.js and chunks/a.js differ only in case; a file system that "
                        + "ignores case cannot hold both");
    }

    @Test
    @DisplayName("rejects two document types of the same name, so the UI's data versions stay unambiguous")
    void rejectsDuplicateDocumentNames() {
        assertThatThrownBy(() -> new ModuleManifest(1, MANIFEST.id(), MANIFEST.version(), "Notes", Optional.empty(),
                MANIFEST.requiresHost(), List.of(), List.of(new ModuleManifest.Document("notes", 2, List.of()),
                new ModuleManifest.Document("notes", 3, List.of())), "com.acme.NotesModule"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The document type notes is listed twice");
        final String json = JSON.replace("\"documents\" : [ {\n",
                "\"documents\" : [ { \"name\" : \"notes\", \"dataVersion\" : 2 }, {\n");
        assertThatThrownBy(() -> ModuleManifest.parse(json))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: ModuleManifest rejected the decoded values: The "
                        + "document type notes is listed twice");
    }

    @Test
    @DisplayName("refuses a whole-number field that is not an integer literal in the int range, rather than "
            + "narrowing it")
    void refusesInexactWholeNumbers() {
        final String withUi = JSON.replace("  \"entryPoint\" : \"com.acme.NotesModule\"\n", UI_JSON);

        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"formatVersion\" : 1", "\"formatVersion\" : 2.0")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: formatVersion must be an integer from -2147483648 to "
                        + "2147483647, was 2.0");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"formatVersion\" : 1", "\"formatVersion\" : 1.7")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith("formatVersion must be an integer from -2147483648 to 2147483647, was 1.7");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"formatVersion\" : 1",
                "\"formatVersion\" : 4294967297")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest has format version 4294967297, but this Parison reads format "
                        + "versions up to 3; update Parison");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"formatVersion\" : 1",
                "\"formatVersion\" : -4294967295")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith("formatVersion must be an integer from -2147483648 to 2147483647, "
                        + "was -4294967295");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"dataVersion\" : 3", "\"dataVersion\" : 3.5")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: documents[0].dataVersion must be an integer from "
                        + "-2147483648 to 2147483647, was 3.5");
        assertThatThrownBy(() -> ModuleManifest.parse(JSON.replace("\"dataVersion\" : 3",
                "\"dataVersion\" : 4294967299")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageEndingWith("documents[0].dataVersion must be an integer from -2147483648 to "
                        + "2147483647, was 4294967299");
        assertThatThrownBy(() -> ModuleManifest.parse(withUi.replace("\"notes\" : 3\n", "\"notes\" : 3.0\n")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module manifest is invalid: ui.documents.notes must be an integer from "
                        + "-2147483648 to 2147483647, was 3.0");
        assertThat(ModuleManifest.parse(withUi).ui()).contains(UI);
    }

    @Test
    @DisplayName("refuses a field given twice in one object")
    void refusesDuplicateFields() {
        final String withUi = JSON.replace("  \"entryPoint\" : \"com.acme.NotesModule\"\n", UI_JSON);

        assertThatThrownBy(() -> ModuleManifest.parse(withUi.replace("\"ui\" : {", "\"ui\" : null, \"ui\" : {")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The module manifest is not valid JSON: ")
                .hasMessageContaining("\"ui\"");
        assertThatThrownBy(() -> ModuleManifest.parse(withUi.replace("\"entry-3f2a1b9c.js\" : \"" + HASH_ENTRY + "\"",
                "\"entry-3f2a1b9c.js\" : \"" + HASH_CHUNK + "\", \"entry-3f2a1b9c.js\" : \"" + HASH_ENTRY + "\"")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The module manifest is not valid JSON: ")
                .hasMessageContaining("\"entry-3f2a1b9c.js\"");
    }

    @Test
    @DisplayName("writes line feeds whatever the platform's line separator")
    void writesLineFeedsOnEveryPlatform() throws IOException, InterruptedException {
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        final List<String> command = new ArrayList<>(List.of(java.toString(), "-cp",
                System.getProperty("java.class.path"), ManifestPrinter.class.getName()));
        if (!"\r\n".equals(System.lineSeparator())) {
            // Windows has this separator already, and its command lines are no place for control characters.
            command.add(1, "-Dline.separator=\r\n");
        }
        final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        final byte[] output;
        try (InputStream stream = process.getInputStream()) {
            output = stream.readAllBytes();
        }
        assertThat(process.waitFor(Patience.seconds(60), TimeUnit.SECONDS)).as("the printer process ends").isTrue();

        assertThat(process.exitValue()).as(new String(output, StandardCharsets.UTF_8)).isZero();
        assertThat(new String(output, StandardCharsets.UTF_8)).isEqualTo("separator=\\r\\n\n" + JSON);
    }

    /**
     * Prints {@link #MANIFEST} for {@link #writesLineFeedsOnEveryPlatform()}, in a process started with another
     * line separator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class ManifestPrinter {

        /**
         * Prevents instantiation; the class only offers {@link #main(String[])}.
         */
        private ManifestPrinter() {
        }

        /**
         * Prints the escaped line separator of the process, a line feed, and the manifest's JSON text.
         *
         * @param args ignored
         */
        public static void main(@NotNull final String[] args) {
            final String separator = System.lineSeparator().replace("\r", "\\r").replace("\n", "\\n");
            final PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true,
                    StandardCharsets.UTF_8);
            out.print("separator=" + separator + "\n" + MANIFEST.toJson());
            out.flush();
        }
    }

    /**
     * Creates a UI with the entry {@code entry-3f2a1b9c.js} and fixed versions.
     *
     * @param files     the files and their hashes
     * @param styles    the stylesheets
     * @param documents the data versions by document type
     * @return the UI
     */
    @NotNull
    private static ModuleManifest.Ui ui(@NotNull final Map<String, String> files,
                                        @NotNull final List<String> styles,
                                        @NotNull final Map<String, Integer> documents) {
        return ui(files, "entry-3f2a1b9c.js", styles, documents);
    }

    /**
     * Creates a UI with fixed versions.
     *
     * @param files     the files and their hashes
     * @param entry     the entry
     * @param styles    the stylesheets
     * @param documents the data versions by document type
     * @return the UI
     */
    @NotNull
    private static ModuleManifest.Ui ui(@NotNull final Map<String, String> files,
                                        @NotNull final String entry,
                                        @NotNull final List<String> styles,
                                        @NotNull final Map<String, Integer> documents) {
        final TreeMap<String, String> sortedFiles = new TreeMap<>();
        for (final Map.Entry<String, String> file : files.entrySet()) {
            sortedFiles.put(file.getKey(), file.getValue());
        }
        return new ModuleManifest.Ui(entry, styles, sortedFiles, VERSION, SemanticVersion.parse("19.3.1"),
                SemanticVersion.parse("1.8.1"), SemanticVersion.parse("4.3.5"), new TreeMap<>(documents));
    }
}
