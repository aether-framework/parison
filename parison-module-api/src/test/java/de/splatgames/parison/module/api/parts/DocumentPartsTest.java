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

package de.splatgames.parison.module.api.parts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentType;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link DocumentParts}, {@link PartKind} and {@link PartedContent} with a sheet of cells and notes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class DocumentPartsTest {

    /**
     * Reads JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A sheet with two cell chunks and a note.
     */
    private static final Sheet SHEET = new Sheet("Harbor", Map.of("0,0", new Sheet.Cells(List.of(1, 2)), "-1,0",
            new Sheet.Cells(List.of(3))), Map.of("dock", new Sheet.Note("Boats")));

    @Test
    @DisplayName("the whole form holds the head and the parts sorted by key, and decodes to the same value")
    void wholeForm() {
        final JsonNode whole = Sheet.PARTS.toJson(SHEET).result().orElseThrow();

        assertThat(whole.toString()).isEqualTo("{\"head\":{\"title\":\"Harbor\"},\"parts\":{"
                + "\"cells/-1,0\":{\"values\":[3]},\"cells/0,0\":{\"values\":[1,2]},"
                + "\"notes/dock\":{\"text\":\"Boats\"}}}");
        assertThat(Sheet.PARTS.fromJson(whole).result()).contains(SHEET);
        final Codec<Sheet> codec = Sheet.PARTS.wholeCodec();
        assertThat(codec.encodeStart(JsonNodeOps.INSTANCE, SHEET).result()).contains(whole);
        assertThat(codec.parse(JsonNodeOps.INSTANCE, whole).result()).contains(SHEET);
    }

    @Test
    @DisplayName("a whole form without parts decodes to the head alone")
    void headOnly() {
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{\"title\":\"A\"}}")).result())
                .contains(new Sheet("A", Map.of(), Map.of()));
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{\"title\":\"A\"},\"parts\":null}")).result())
                .contains(new Sheet("A", Map.of(), Map.of()));
    }

    @Test
    @DisplayName("a malformed whole form, a bad key, an unknown kind or an invalid part fails decoding with a message")
    void refusesBadWholeForms() {
        assertThat(Sheet.PARTS.fromJson(json("[]")).error()).hasValueSatisfying(message ->
                assertThat(message).contains("\"head\""));
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{}}")).error()).hasValueSatisfying(message ->
                assertThat(message).contains("head is not valid"));
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{\"title\":\"A\"},\"parts\":[]}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("object from key to part"));
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{\"title\":\"A\"},\"parts\":{\"cells//a\":{}}}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("cells//a"));
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{\"title\":\"A\"},\"parts\":{\"rows/a\":{}}}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("rows"));
        assertThat(Sheet.PARTS.fromJson(json("{\"head\":{\"title\":\"A\"},\"parts\":{\"cells/a\":{\"values\":"
                + "\"x\"}}}")).error()).hasValueSatisfying(message -> assertThat(message).contains("cells/a"));
    }

    @Test
    @DisplayName("canonical heads and parts are decoded and encoded again; a part of an unknown kind is an error")
    void canonical() {
        assertThat(Sheet.PARTS.canonicalHead(json("{\"title\":\"A\",\"extra\":1}")).result())
                .contains(json("{\"title\":\"A\"}"));
        assertThat(Sheet.PARTS.canonicalPart(PartKey.of("cells/a"), json("{\"values\":[1],\"x\":2}")).result())
                .contains(json("{\"values\":[1]}"));
        assertThat(Sheet.PARTS.canonicalPart(PartKey.of("rows/a"), json("{}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("rows"));
        assertThat(Sheet.PARTS.canonicalHead(json("{}")).isError()).isTrue();
    }

    @Test
    @DisplayName("a split that returns null or a part of a kind not added breaks the contract")
    void checksSplit() {
        final DocumentParts<Sheet, Sheet.Head> nothing = DocumentParts.<Sheet, Sheet.Head>of(Sheet.Head.class,
                sheet -> null, Sheet::assemble).withKind(Sheet.CELLS);
        assertThatThrownBy(() -> nothing.split(SHEET)).isInstanceOf(IllegalStateException.class);
        final DocumentParts<Sheet, Sheet.Head> cellsOnly = DocumentParts.of(Sheet.Head.class, Sheet::split,
                Sheet::assemble).withKind(Sheet.CELLS);
        assertThatThrownBy(() -> cellsOnly.split(SHEET)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("notes");
        assertThat(cellsOnly.toJson(SHEET).error()).hasValueSatisfying(message ->
                assertThat(message).contains("could not be split"));
        final DocumentParts<Sheet, Sheet.Head> broken = DocumentParts.<Sheet, Sheet.Head>of(Sheet.Head.class,
                Sheet::split, content -> null).withKind(Sheet.CELLS).withKind(Sheet.NOTES);
        assertThatThrownBy(() -> broken.assemble(Sheet.split(SHEET))).isInstanceOf(IllegalStateException.class);
        assertThat(broken.fromJson(Sheet.PARTS.toJson(SHEET).result().orElseThrow()).error())
                .hasValueSatisfying(message -> assertThat(message).contains("assembled"));
    }

    @Test
    @DisplayName("kinds keep their order, a name is added once, and a head type must be a public record")
    void kinds() {
        assertThat(Sheet.PARTS.kinds()).containsExactly(Sheet.CELLS, Sheet.NOTES);
        assertThat(Sheet.PARTS.kind("notes")).contains(Sheet.NOTES);
        assertThat(Sheet.PARTS.kind("rows")).isEmpty();
        assertThatThrownBy(() -> Sheet.PARTS.withKind(PartKind.of("cells", Sheet.Note.class)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cells");
        assertThatThrownBy(() -> DocumentParts.of(String.class, sheet -> null, content -> null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Sheet.PARTS).hasToString("DocumentParts[kinds=[cells, notes]]");
    }

    @Test
    @DisplayName("a kind names its keys, its type reference and is equal by name and type")
    void partKind() {
        final DocumentType<Sheet> type = DocumentType.of(ModuleId.of("acme.sheets"), "sheet", Sheet.class);

        assertThat(Sheet.CELLS.key("3,-2")).isEqualTo(PartKey.of("cells/3,-2"));
        assertThat(Sheet.CELLS.key()).isEqualTo(PartKey.of("cells"));
        assertThat(Sheet.CELLS.typeReference(type).getId()).isEqualTo("acme.sheets:sheet/cells");
        assertThat(PartKind.of("cells", Sheet.Cells.class)).isEqualTo(Sheet.CELLS).hasSameHashCodeAs(Sheet.CELLS);
        assertThat(Sheet.CELLS).hasToString("PartKind[cells: Cells]");
        assertThatThrownBy(() -> PartKind.of("Cells", Sheet.Cells.class)).isInstanceOf(
                IllegalArgumentException.class);
        assertThatThrownBy(() -> PartKind.of("c".repeat(33), Sheet.Cells.class)).isInstanceOf(
                IllegalArgumentException.class);
        assertThat(PartKind.of("c".repeat(32), Sheet.Cells.class).name()).hasSize(32);
        assertThatThrownBy(() -> PartKind.of("cells", String.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Sheet.CELLS.key("a/b")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("parted content keeps parts sorted, by kind, and refuses a key of another kind or a second part")
    void partedContent() {
        final PartedContent<Sheet.Head> content = Sheet.split(SHEET);

        assertThat(content.size()).isEqualTo(3);
        assertThat(content.keys()).extracting(PartKey::value).containsExactly("cells/-1,0", "cells/0,0",
                "notes/dock");
        assertThat(content.parts(Sheet.NOTES)).containsOnlyKeys(PartKey.of("notes/dock"));
        assertThat(content.part(Sheet.CELLS, PartKey.of("cells/9,9"))).isEmpty();
        assertThat(content.kindOf(PartKey.of("notes/dock"))).contains(Sheet.NOTES);
        assertThat(content.value(PartKey.of("notes/x"))).isEmpty();
        assertThat(content).isEqualTo(Sheet.split(SHEET)).hasSameHashCodeAs(Sheet.split(SHEET));
        assertThat(content).hasToString("PartedContent[head=Head[title=Harbor], parts=3]");
        assertThatThrownBy(() -> content.part(Sheet.CELLS, PartKey.of("notes/dock")))
                .isInstanceOf(IllegalArgumentException.class);
        final PartedContent.Builder<Sheet.Head> builder = PartedContent.builder(new Sheet.Head("A"))
                .part(Sheet.CELLS, PartKey.of("cells/a"), new Sheet.Cells(List.of()));
        assertThatThrownBy(() -> builder.part(Sheet.CELLS, PartKey.of("cells/a"), new Sheet.Cells(List.of())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("added already");
        assertThatThrownBy(() -> builder.part(Sheet.NOTES, PartKey.of("cells/b"), new Sheet.Note("x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PartedContent.builder(null)).isInstanceOf(NullPointerException.class);
    }

    @FuzzTest(maxDuration = "10s")
    void decodingNeverThrows(@NotNull final byte[] data) {
        final JsonNode json;
        try {
            json = MAPPER.readTree(new String(data, StandardCharsets.UTF_8));
        } catch (final JacksonException exception) {
            return;
        }
        if (json == null) {
            return;
        }
        final DataResult<Sheet> decoded = Sheet.PARTS.fromJson(json);

        assertThat(decoded.isSuccess() || decoded.isError()).isTrue();
        decoded.result().ifPresent(sheet -> assertThat(Sheet.PARTS.fromJson(Sheet.PARTS.toJson(sheet).result()
                .orElseThrow()).result()).contains(sheet));
    }

    /**
     * Parses JSON text.
     *
     * @param text the text
     * @return the tree
     */
    @NotNull
    private static JsonNode json(@NotNull final String text) {
        return MAPPER.readTree(text);
    }
}
