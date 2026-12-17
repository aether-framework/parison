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
 * What one test run of an action returned: its output, or the failure it reported, and the edits of the whole unit.
 *
 * <p>The edits are those of the action and of the actions it ran inside itself, in order, before the host checks the
 * person's rights. {@link #applied()} shows what storing them does to the fixture documents, applied with the same code
 * the server applies them with. A failure carries no edits: the host stores nothing of a failed action.
 *
 * <p>Instances are immutable and thread-safe as far as the output is.
 *
 * @param <O>     the output record
 * @param output  the output, or {@code null} for a failure
 * @param failure the message of the action's {@link de.splatgames.parison.module.api.action.ActionFailure}, or
 *                {@code null} if the action did not fail
 * @param edits   the edits of the unit in order; empty for a failure
 * @param applied the fixture documents after the host applied the edits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionRun
 */
public record ActionRunResult<O extends Record>(@Nullable O output,
                                                @Nullable String failure,
                                                @NotNull @Unmodifiable List<Edit> edits,
                                                @NotNull AppliedEdits applied) {

    /**
     * Copies the edits and checks that exactly one of output and failure is present.
     *
     * @throws NullPointerException     if {@code edits} or {@code applied} is {@code null}
     * @throws IllegalArgumentException if both or neither of output and failure are present
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ActionRunResult {
        edits = List.copyOf(edits);
        Objects.requireNonNull(applied, "applied");
        if ((output == null) == (failure == null)) {
            throw new IllegalArgumentException("An action run has either an output or a failure");
        }
    }

    /**
     * Returns whether the action failed with an {@link de.splatgames.parison.module.api.action.ActionFailure}.
     *
     * @return {@code true} if {@link #failure()} is present
     */
    public boolean failed() {
        return this.failure != null;
    }

    /**
     * Returns the output, failing the test if the action failed.
     *
     * @return the output
     * @throws AssertionError if the action failed; the message carries the failure
     */
    @NotNull
    public O requireOutput() {
        if (this.output == null) {
            throw new AssertionError("The action failed: " + this.failure);
        }
        return this.output;
    }
}
