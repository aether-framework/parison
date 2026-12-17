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

package de.splatgames.parison.module.api.template;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps the published JSON Schema and the reader in step: every field, limit and pattern of the schema is one the
 * reader enforces the same way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FolderTemplateSchemaTest {

    /**
     * The schema, parsed.
     */
    private static final JsonNode SCHEMA = JsonMapper.builder().build().readTree(FolderTemplate.schema());

    /**
     * Returns the names of an object's properties in order.
     *
     * @param object the schema object
     * @return the property names
     */
    @NotNull
    private static List<String> properties(@NotNull final JsonNode object) {
        return new ArrayList<>(object.get("properties").propertyNames());
    }

    /**
     * Returns a definition of the schema.
     *
     * @param name its name below {@code $defs}
     * @return the definition
     */
    @NotNull
    private static JsonNode definition(@NotNull final String name) {
        return SCHEMA.get("$defs").get(name);
    }

    /**
     * Compiles a pattern of the schema as Java reads it; the patterns use only constructs both dialects read alike.
     *
     * @param name the definition that holds the pattern
     * @return the pattern
     */
    @NotNull
    private static Pattern pattern(@NotNull final String name) {
        return Pattern.compile(definition(name).get("pattern").asString());
    }

    /**
     * Tells whether the reader accepts a folder name.
     *
     * @param name the name
     * @return {@code true} if a template with only that folder is valid
     */
    private static boolean readerAccepts(@NotNull final String name) {
        final StringBuilder quoted = new StringBuilder("\"");
        name.chars().forEach(character -> {
            if (character == '"' || character == '\\') {
                quoted.append('\\').append((char) character);
            } else if (character < 0x20 || character > 0x7e) {
                quoted.append(String.format("\\u%04x", character));
            } else {
                quoted.append((char) character);
            }
        });
        return FolderTemplate.read("name: X\nfolders:\n  - name: " + quoted.append('"') + "\n").ok();
    }

    @Test
    @DisplayName("the schema has the published id, draft 2020-12, and the format's version")
    void identity() {
        assertThat(SCHEMA.get("$id").asString()).isEqualTo(FolderTemplate.SCHEMA_ID);
        assertThat(SCHEMA.get("$schema").asString()).isEqualTo("https://json-schema.org/draft/2020-12/schema");
        assertThat(SCHEMA.get("properties").get("format").get("const").asInt()).isEqualTo(FolderTemplate.FORMAT);
    }

    @Test
    @DisplayName("every place of the schema has exactly the reader's fields and refuses others")
    void fields() {
        assertThat(properties(SCHEMA)).isEqualTo(TemplateReader.TEMPLATE_FIELDS);
        assertThat(SCHEMA.get("additionalProperties").asBoolean(true)).isFalse();
        assertThat(SCHEMA.get("required").valueStream().map(JsonNode::asString).toList())
                .containsExactly("name", "folders");

        final JsonNode translation = SCHEMA.get("properties").get("translations").get("additionalProperties");
        assertThat(properties(translation)).isEqualTo(TemplateReader.TRANSLATION_FIELDS);
        assertThat(translation.get("additionalProperties").asBoolean(true)).isFalse();
        assertThat(translation.get("minProperties").asInt()).isEqualTo(1);

        final JsonNode folder = definition("folder");
        assertThat(properties(folder)).isEqualTo(TemplateReader.FOLDER_FIELDS);
        assertThat(folder.get("additionalProperties").asBoolean(true)).isFalse();
        assertThat(folder.get("required").valueStream().map(JsonNode::asString).toList()).containsExactly("name");
    }

    @Test
    @DisplayName("the schema's limits are the reader's limits")
    void limits() {
        final JsonNode folders = SCHEMA.get("properties").get("folders");
        assertThat(folders.get("minItems").asInt()).isEqualTo(1);
        assertThat(folders.get("maxItems").asInt()).isEqualTo(FolderTemplate.MAX_FOLDERS);
        assertThat(definition("folder").get("properties").get("folders").get("maxItems").asInt())
                .isEqualTo(FolderTemplate.MAX_FOLDERS);
        final JsonNode modules = definition("folder").get("properties").get("modules");
        assertThat(modules.get("maxItems").asInt()).isEqualTo(FolderTemplate.MAX_MODULES);
        assertThat(modules.get("uniqueItems").asBoolean()).isTrue();
        assertThat(definition("templateName").get("maxLength").asInt()).isEqualTo(FolderTemplate.MAX_NAME_LENGTH);
        assertThat(definition("description").get("maxLength").asInt()).isEqualTo(LocalizedText.MAX_LENGTH);
        assertThat(definition("folderName").get("maxLength").asInt())
                .isEqualTo(FolderTemplate.MAX_FOLDER_NAME_LENGTH);
        assertThat(definition("moduleId").get("maxLength").asInt()).isEqualTo(ModuleId.MAX_LENGTH);
        assertThat(folders.get("description").asString()).contains("200 folders", "12 deep");
    }

    @Test
    @DisplayName("the white space the schema names at a name's ends is exactly Java's white space")
    void whiteSpaceClass() {
        final Pattern startsWithSpace = Pattern.compile("^[ \\u1680\\u2000-\\u2006\\u2008-\\u200a\\u2028\\u2029"
                + "\\u205f\\u3000]");
        assertThat(definition("folderName").get("pattern").asString()).contains(startsWithSpace.pattern()
                .substring(1));
        for (char character = 0; character < Character.MAX_VALUE; character++) {
            if (Character.isISOControl(character) || Character.isSurrogate(character)) {
                continue;
            }
            assertThat(startsWithSpace.matcher(String.valueOf(character)).find())
                    .as("U+%04X", (int) character).isEqualTo(Character.isWhitespace(character));
        }
    }

    @Test
    @DisplayName("the folder name pattern accepts exactly the names the reader accepts")
    void folderNames() {
        final Pattern pattern = pattern("folderName");
        final List<String> names = List.of("A", "Harbor", "01 Prologue", "Fragen?", "a.b", ".hidden", "trailing.",
                "地域", "Café", "a/b", "a\\b", ".", "..", "...", " A", "A ", "　A", "A　", "A ",
                " A", "A\tB", "A\nB", "A\u0085B", "A ", "A B C", " ", "A​B", "x".repeat(100),
                "-", "_", "CON", "a  b", "A\u007fB");
        for (final String name : names) {
            final boolean schema = pattern.matcher(name).matches()
                    && name.codePointCount(0, name.length()) <= FolderTemplate.MAX_FOLDER_NAME_LENGTH;
            assertThat(schema).as("schema on \"%s\"", name).isEqualTo(readerAccepts(name));
        }
    }

    @Test
    @DisplayName("the module id pattern accepts exactly the ids a module may have")
    void moduleIds() {
        final Pattern pattern = pattern("moduleId");
        final List<String> ids = List.of("core.translation", "acme.maps", "a.b", "a.b.c", "acme.map-editor",
                "acme2.x9", "acme", "Acme.maps", "acme..maps", "acme.-maps", "acme.maps-", "acme.ma--ps", ".acme",
                "acme.", "1acme.maps", "acme.9maps", "acme_maps.x", "acme.maps.", "a-b.c-d", "a.b-1");
        for (final String id : ids) {
            assertThat(pattern.matcher(id).matches()).as("schema on %s", id).isEqualTo(ModuleId.isValid(id));
        }
    }

    @Test
    @DisplayName("the template name and description patterns refuse blank texts and control characters only")
    void textPatterns() {
        for (final String definition : List.of("templateName", "description")) {
            final Pattern pattern = pattern(definition);
            assertThat(pattern.matcher("By chapter").matches()).isTrue();
            assertThat(pattern.matcher(" padded ").matches()).isTrue();
            assertThat(pattern.matcher("   ").matches()).isFalse();
            assertThat(pattern.matcher("　").matches()).isFalse();
            assertThat(pattern.matcher("two\nlines").matches()).isFalse();
            assertThat(pattern.matcher("tab\there").matches()).isFalse();
        }
    }
}
