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

import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What one test run of a tool returned: its output or text, or the failure it reported, and the edits it proposed.
 *
 * <p>The edits are what the tool returned, before the host decides anything about them. Whether the host stores or
 * suggests them depends on rights and modes, which a module's test does not have; {@link #applied()} shows what
 * storing them does to the fixture documents, applied with the same code the server applies them with.
 *
 * <p>Instances are immutable and thread-safe as far as the output is.
 *
 * @param <O>       the output record
 * @param output    the output, or {@code null} for a text result or a failure
 * @param text      the text of a text result, or {@code null}
 * @param failure   the message of the tool's {@link de.splatgames.parison.module.api.tool.ToolFailure}, or
 *                  {@code null} if the tool did not fail
 * @param edits     the proposed edits in order; empty for a failure
 * @param suggested whether the tool asked to keep its edits as suggestions
 * @param applied   the fixture documents after the host applied the edits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRun
 */
public record ToolRunResult<O extends Record>(@Nullable O output,
                                              @Nullable String text,
                                              @Nullable String failure,
                                              @NotNull @Unmodifiable List<Edit> edits,
                                              boolean suggested,
                                              @NotNull AppliedEdits applied) {

    /**
     * Copies the edits.
     *
     * @throws NullPointerException if {@code edits}, one of them or {@code applied} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolRunResult {
        edits = List.copyOf(edits);
        Objects.requireNonNull(applied, "applied");
    }

    /**
     * Tells whether the tool reported a failure.
     *
     * @return {@code true} if {@link #failure()} is set
     */
    public boolean failed() {
        return this.failure != null;
    }

    /**
     * Returns the output, for a run that must have one.
     *
     * @return the output
     * @throws AssertionError if the tool failed or returned a text
     */
    @NotNull
    public O requireOutput() {
        if (this.output == null) {
            throw new AssertionError(this.failure != null ? "The tool failed: " + this.failure
                    : "The tool returned the text \"" + this.text + "\" instead of an output");
        }
        return this.output;
    }
}
