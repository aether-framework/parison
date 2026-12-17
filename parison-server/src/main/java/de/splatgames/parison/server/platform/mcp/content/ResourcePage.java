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

package de.splatgames.parison.server.platform.mcp.content;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One page of resources.
 *
 * @param resources the resources
 * @param next      the cursor of the next page, bound to the person and connection, or {@code null} on the last page
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceRegistry#list(de.splatgames.parison.server.common.actor.Actor, String)
 */
public record ResourcePage(@NotNull @Unmodifiable List<ListedResource> resources, @Nullable String next) {

    /**
     * Copies the resources.
     *
     * @throws NullPointerException if {@code resources} or one of them is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResourcePage {
        resources = List.copyOf(resources);
    }
}
