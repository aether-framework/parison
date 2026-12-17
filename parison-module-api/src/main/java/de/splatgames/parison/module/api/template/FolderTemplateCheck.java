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

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The outcome of reading a folder template: the template, or every problem that keeps it from being used.
 *
 * <p>Exactly one side is present: a check with problems has no template, a check without problems has one. The
 * problems are in the order of the file, by line and then column, so the first one is the first a person meets.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param template the template, or {@code null} if it has problems
 * @param problems the problems in file order; empty if the template can be used
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplate#read(String)
 */
public record FolderTemplateCheck(@Nullable FolderTemplate template,
                                  @NotNull @Unmodifiable List<TemplateProblem> problems) {

    /**
     * Validates that exactly one side is present and copies the problems.
     *
     * @throws NullPointerException if {@code problems} or a problem is {@code null}
     * @throws IllegalArgumentException if both a template and problems, or neither, are given
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FolderTemplateCheck {
        problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        if ((template == null) == problems.isEmpty()) {
            throw new IllegalArgumentException("A check holds either a template or problems");
        }
    }

    /**
     * Tells whether the template can be used.
     *
     * @return {@code true} if there are no problems
     */
    public boolean ok() {
        return this.template != null;
    }

    /**
     * Returns the template, or fails with every problem.
     *
     * @return the template
     * @throws IllegalArgumentException if the template has problems; the message lists each with its line and column
     */
    @NotNull
    public FolderTemplate require() {
        if (this.template == null) {
            throw new IllegalArgumentException("The folder template has problems:\n" + this.describe());
        }
        return this.template;
    }

    /**
     * Returns every problem as a compiler would print it, one after the other.
     *
     * @return the problems, or the empty string if there are none
     * @see TemplateProblem#describe()
     */
    @NotNull
    public String describe() {
        return this.problems.stream().map(TemplateProblem::describe).collect(Collectors.joining("\n"));
    }
}
