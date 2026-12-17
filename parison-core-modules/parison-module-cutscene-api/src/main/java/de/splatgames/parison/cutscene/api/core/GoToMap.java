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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link CoreSteps#GO_TO_MAP} stores: the map the scene goes on at.
 *
 * <p>It moves nobody: whoever should be there is placed by a {@link Place} step.
 *
 * @param map the map
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GoToMap(@NotNull DocumentRef map) {

    /**
     * Checks the component.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GoToMap {
        Objects.requireNonNull(map, "map");
    }
}
