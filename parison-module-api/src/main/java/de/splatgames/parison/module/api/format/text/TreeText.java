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

package de.splatgames.parison.module.api.format.text;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

/**
 * Writes {@link JsonNode} trees as JSON or YAML text, the way every Parison format writes them, and reads such text
 * back into trees.
 *
 * <p>Formats that produce JSON or YAML encode their content into a tree, usually with a codec and
 * {@link JsonNodeOps}, and turn it into text here, so all of them look alike:
 * <ul>
 *   <li>JSON is indented by two spaces;</li>
 *   <li>YAML has no document start marker, never splits long lines, quotes every string value, and quotes every key
 *       a YAML 1.1 reader could take for something else, such as {@code no}, {@code on}, {@code null} or {@code 1};
 *       so a text such as {@code yes} or {@code 1.0} stays a string for every YAML reader;</li>
 *   <li>both keep the order of the tree's properties and end with a line break.</li>
 * </ul>
 *
 * <p>{@link #parseJson(String)} and {@link #parseYaml(String)} read text a format's {@code read} gets, including text
 * that Parison did not write; malformed text is an error result, never an exception. YAML is read as YAML 1.2 with the
 * parser's limits on document size and aliases, so a file built to exhaust memory is refused.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TreeText {

    /**
     * Writes JSON.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Indents objects with two spaces and a line feed, whatever the platform's line separator, so a project exports
     * to the same bytes everywhere.
     */
    private static final DefaultPrettyPrinter PRETTY_PRINTER = new DefaultPrettyPrinter()
            .withObjectIndenter(new DefaultIndenter("  ", "\n"));

    /**
     * Writes YAML.
     */
    private static final YAMLMapper YAML = YAMLMapper.builder()
            .disable(YAMLWriteFeature.WRITE_DOC_START_MARKER)
            .disable(YAMLWriteFeature.SPLIT_LINES)
            .build();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private TreeText() {
    }

    /**
     * Writes a tree as indented JSON.
     *
     * @param tree the tree
     * @return the JSON text, ending with a line break
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    public static String json(@NotNull final JsonNode tree) {
        return JSON.writer().with(PRETTY_PRINTER).writeValueAsString(Objects.requireNonNull(tree, "tree")) + "\n";
    }

    /**
     * Writes a tree as YAML.
     *
     * @param tree the tree
     * @return the YAML text, ending with a line break
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    public static String yaml(@NotNull final JsonNode tree) {
        final String text = YAML.writeValueAsString(Objects.requireNonNull(tree, "tree"));
        return text.endsWith("\n") ? text : text + "\n";
    }

    /**
     * Reads JSON text into a tree.
     *
     * @param text the text
     * @return the tree, {@link NullNode} for text without a value; or an error saying where the text is malformed
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static DataResult<JsonNode> parseJson(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        try {
            return DataResult.success(present(JSON.readTree(text)));
        } catch (final JacksonException exception) {
            return DataResult.error(exception.getOriginalMessage());
        }
    }

    /**
     * Reads YAML text into a tree.
     *
     * <p>Only the first document of a text with several is read. Scalars that are not quoted keep the type YAML 1.2
     * gives them: {@code 1} is a number, {@code true} a boolean, {@code yes} a string.
     *
     * @param text the text
     * @return the tree, {@link NullNode} for text without a value; or an error saying where the text is malformed
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static DataResult<JsonNode> parseYaml(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        try {
            return DataResult.success(present(YAML.readTree(text)));
        } catch (final JacksonException exception) {
            return DataResult.error(exception.getOriginalMessage());
        }
    }

    /**
     * Turns the missing node of an empty text into a null node.
     *
     * @param tree the tree read, possibly {@code null} or missing
     * @return the tree, or {@link NullNode#getInstance()}
     */
    @NotNull
    private static JsonNode present(@Nullable final JsonNode tree) {
        return tree == null || tree.isMissingNode() ? NullNode.getInstance() : tree;
    }
}
