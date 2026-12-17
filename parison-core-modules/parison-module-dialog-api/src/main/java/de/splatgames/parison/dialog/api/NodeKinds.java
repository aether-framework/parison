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
package de.splatgames.parison.dialog.api;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The kinds of nodes that the modules enabled in a project add to its conversations.
 *
 * <p>A module asks for it with {@link DialogApi#KINDS} where it has no extensions of its own to look through, such as
 * in an action:
 * {@snippet lang=java :
 * List<NodeKind> kinds = call.services().find(DialogApi.KINDS).map(NodeKinds::all).orElse(List.of());
 * }
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface NodeKinds {

    /**
     * Returns the kinds.
     *
     * @return the kinds, each type once
     */
    @NotNull
    @Unmodifiable
    List<NodeKind> all();
}
