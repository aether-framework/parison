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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Whose nodes to tell the ways of.
 *
 * @param dialog  the id of the conversation, to read it as it is stored
 * @param content the conversation as the person sees it, which counts instead of the stored one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record WaysRequest(@NotNull @ToolField("The id of the stored dialog") Optional<String> dialog,
                          @NotNull @ToolField("The dialog as it is on the screen") Optional<Sent> content) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WaysRequest {
        Objects.requireNonNull(dialog, "dialog");
        Objects.requireNonNull(content, "content");
    }
}
