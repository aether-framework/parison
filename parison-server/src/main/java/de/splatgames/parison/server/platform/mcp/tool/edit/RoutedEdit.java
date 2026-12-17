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

import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.identity.agent.policy.Routing;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One edit of a call with what the host decided about it: where it lands, which action it is, and whether it is
 * stored, suggested or refused.
 *
 * <p>A creation has no document yet; its place carries a fresh id that names nothing stored.
 *
 * @param edit    the edit as the tool returned it
 * @param place   the document the edit changes
 * @param action  the action the edit is, by its intent
 * @param routing what becomes of it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolEditRouter
 */
public record RoutedEdit(@NotNull Edit edit,
                         @NotNull DocumentPlace place,
                         @NotNull Action action,
                         @NotNull Routing routing) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RoutedEdit {
        Objects.requireNonNull(edit, "edit");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(routing, "routing");
    }
}
