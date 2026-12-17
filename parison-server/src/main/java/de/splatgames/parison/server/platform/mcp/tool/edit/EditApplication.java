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


package de.splatgames.parison.server.platform.mcp.tool.edit;

import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What became of a call's edits.
 *
 * <p>A call is <em>complete</em> when every edit was stored or proposed as its routing said. A call that is not
 * complete has a sentence for the agent: either nothing was written ({@code edits.stored() == 0} and
 * {@code edits.suggested() == 0}), or the sentence names exactly what was written before a later step was refused.
 *
 * @param complete whether every edit landed as routed
 * @param edits    how many edits were stored, suggested and refused
 * @param sentence what the agent reads when the call is not complete, or a short summary when it is; {@code null}
 *                 for a call without edits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolEditRouter
 */
public record EditApplication(boolean complete, @NotNull EditCount edits, @Nullable String sentence) {

    /**
     * Validates the components.
     *
     * @throws IllegalArgumentException if an incomplete application has no sentence
     * @throws NullPointerException     if {@code edits} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EditApplication {
        Objects.requireNonNull(edits, "edits");
        if (!complete && sentence == null) {
            throw new IllegalArgumentException("A call that did not land tells the agent why");
        }
    }

    /**
     * Returns the application of a call without edits.
     *
     * @return the application
     */
    @NotNull
    public static EditApplication none() {
        return new EditApplication(true, EditCount.NONE, null);
    }

    /**
     * Returns an application that wrote nothing.
     *
     * @param refused  how many edits were refused
     * @param sentence why
     * @return the application
     * @throws NullPointerException if {@code sentence} is {@code null}
     */
    @NotNull
    public static EditApplication refused(final int refused, @NotNull final String sentence) {
        return new EditApplication(false, new EditCount(0, 0, refused), Objects.requireNonNull(sentence, "sentence"));
    }
}
