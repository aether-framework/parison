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
package de.splatgames.parison.module.api.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.RecordedEdits;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.StringNode;

/**
 * Tests {@link ToolRef}, {@link ToolIntent}, {@link ToolResult}, {@link ToolCaller} and {@link ToolFailure}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ToolRefTest {

    /**
     * The module of the references.
     */
    private static final ModuleId MODULE = ModuleId.of("core.translation");

    /**
     * An input record.
     *
     * @param text a text
     */
    public record In(String text) {
    }

    /**
     * An output record.
     *
     * @param count a count
     */
    public record Out(int count) {
    }

    @Test
    @DisplayName("a reference names the tool as <module>.<name> and compares all its parts")
    void namesTheTool() {
        final ToolRef<In, Out> ref = ToolRef.of(MODULE, "strings_read", 1, In.class, Out.class);

        assertThat(ref.id()).isEqualTo("core.translation.strings_read");
        assertThat(ref).hasToString("core.translation.strings_read v1");
        assertThat(ref).isEqualTo(ToolRef.of(MODULE, "strings_read", 1, In.class, Out.class))
                .hasSameHashCodeAs(ToolRef.of(MODULE, "strings_read", 1, In.class, Out.class))
                .isNotEqualTo(ToolRef.of(MODULE, "strings_read", 2, In.class, Out.class));
    }

    @Test
    @DisplayName("refuses a bad name, an id over 64 characters, a version below 1 and nulls")
    void refusesBadReferences() {
        assertThatThrownBy(() -> ToolRef.of(MODULE, "Strings", 1, In.class, Out.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("Invalid tool name \"Strings\"");
        assertThatThrownBy(() -> ToolRef.of(MODULE, "1st", 1, In.class, Out.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolRef.of(MODULE, "a".repeat(49), 1, In.class, Out.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ToolRef.of(ModuleId.of("a.b"), "a".repeat(48), 1, In.class, Out.class).id()).hasSize(52);
        assertThat(ToolRef.of(ModuleId.of("a".repeat(13) + ".b"), "c".repeat(48), 1, In.class, Out.class).id())
                .hasSize(64);
        assertThatThrownBy(() -> ToolRef.of(ModuleId.of("a".repeat(14) + ".b"), "c".repeat(48), 1, In.class,
                Out.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has more than 64 characters");
        assertThatThrownBy(() -> ToolRef.of(MODULE, "strings_read", 0, In.class, Out.class))
                .isInstanceOf(IllegalArgumentException.class).hasMessageEndingWith("versions start at 1");
        assertThatThrownBy(() -> ToolRef.of(null, "x", 1, In.class, Out.class))
                .isInstanceOf(NullPointerException.class).hasMessage("module");
    }

    @Test
    @DisplayName("each intent includes those before it")
    void intentsInclude() {
        assertThat(ToolIntent.DELETE.includes(ToolIntent.CHANGE)).isTrue();
        assertThat(ToolIntent.CHANGE.includes(ToolIntent.ADD)).isTrue();
        assertThat(ToolIntent.ADD.includes(ToolIntent.CHANGE)).isFalse();
        assertThat(ToolIntent.READ.includes(ToolIntent.READ)).isTrue();
    }

    @Test
    @DisplayName("a result has an output or a text, and copies the edits when it is made")
    void resultsCopyTheEdits() {
        final RecordedEdits edits = new RecordedEdits();
        edits.setText(DocumentRef.of("d"), DocumentPath.parse("/a"), null, "x");
        final ToolResult<Out> result = ToolResult.of(new Out(1), edits);
        edits.setText(DocumentRef.of("d"), DocumentPath.parse("/b"), null, "y").suggest();

        assertThat(result.edits()).containsExactly(new Edit.PathEdit(DocumentRef.of("d"), DocumentPath.parse("/a"),
                null, StringNode.valueOf("x")));
        assertThat(result.suggested()).isFalse();
        assertThat(ToolResult.<Out>text("Nothing to do").text()).isEqualTo("Nothing to do");
        assertThatThrownBy(() -> ToolResult.text(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ToolResult<Out>(new Out(1), "both", List.of(), false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ToolFailure(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(new ToolFailure("Say what").getMessage()).isEqualTo("Say what");
        assertThatThrownBy(() -> new ToolCaller(null, null)).isInstanceOf(NullPointerException.class);
    }
}
