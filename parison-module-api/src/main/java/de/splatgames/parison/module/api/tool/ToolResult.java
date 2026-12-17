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

import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a tool returns: its output for the agent, and the edits it proposes for the host to apply.
 *
 * <p>The output is sent to the agent as structured content, together with the same content as JSON text for clients
 * that read only text. A tool that has nothing structured to say returns {@link #text(String)}.
 *
 * <p>The edits are a copy taken when the result is made; adding to the {@link ToolEdits} afterwards changes nothing.
 * When the host stores only some edits, or none, it tells the agent so beside the output, edit by edit; the output
 * therefore describes what the tool proposed, not what was stored ("3 strings proposed", not "3 strings saved").
 *
 * <p>Instances are immutable and thread-safe as far as the output is.
 *
 * @param <O>       the output record
 * @param output    the output, or {@code null} for a text result
 * @param text      the text of a text result, or {@code null} when there is an output
 * @param edits     the proposed edits in order
 * @param suggested whether the tool asked to keep its edits as suggestions
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolProvider
 */
public record ToolResult<O extends Record>(@Nullable O output,
                                           @Nullable String text,
                                           @NotNull @Unmodifiable List<Edit> edits,
                                           boolean suggested) {

    /**
     * Checks that the result has an output or a text, not both, and copies the edits.
     *
     * @throws NullPointerException     if {@code edits} or one of them is {@code null}
     * @throws IllegalArgumentException if both or neither of {@code output} and {@code text} are given
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolResult {
        edits = List.copyOf(edits);
        if ((output == null) == (text == null)) {
            throw new IllegalArgumentException("A tool result has an output or a text, not both and not neither");
        }
    }

    /**
     * Returns a result with an output and no edits, as a reading tool returns.
     *
     * @param <O>    the output record
     * @param output the output
     * @return the result
     * @throws NullPointerException if {@code output} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <O extends Record> ToolResult<O> of(@NotNull final O output) {
        return new ToolResult<>(Objects.requireNonNull(output, "output"), null, List.of(), false);
    }

    /**
     * Returns a result with an output and the edits of the call.
     *
     * @param <O>    the output record
     * @param output the output
     * @param edits  the call's edits, usually {@link ToolCall#edits()}
     * @return the result, with a copy of the edits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <O extends Record> ToolResult<O> of(@NotNull final O output, @NotNull final ToolEdits edits) {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(edits, "edits");
        return new ToolResult<>(output, null, edits.edits(), edits.suggested());
    }

    /**
     * Returns a result with only a text for the agent and no edits.
     *
     * @param <O>  the output record the tool declares
     * @param text the text, not blank
     * @return the result
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is blank
     */
    @NotNull
    @Contract("_ -> new")
    public static <O extends Record> ToolResult<O> text(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isBlank()) {
            throw new IllegalArgumentException("A text result tells the agent something; the text is blank");
        }
        return new ToolResult<>(null, text, List.of(), false);
    }
}
