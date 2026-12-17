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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Who calls a tool, as a tool may know it: the display name of the person the agent acts for and the agent's name.
 *
 * <p>The view never carries the person's account, id or email: a tool needs no more than a name to write into a
 * result, such as "translated for Aiko", and what it changes is attributed by the host, not by the tool.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param person the display name of the person the agent acts for
 * @param agent  the name the person gave the agent, such as {@code Lektor-Bot}, or {@code null} when a person calls
 *               the tool through Parison itself
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolCall#caller()
 */
public record ToolCaller(@NotNull String person, @Nullable String agent) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolCaller {
        Objects.requireNonNull(person, "person");
    }
}
