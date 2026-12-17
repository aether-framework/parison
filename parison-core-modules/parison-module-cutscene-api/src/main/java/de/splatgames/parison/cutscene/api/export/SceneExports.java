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

package de.splatgames.parison.cutscene.api.export;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The formats the scenes of a project can be exported in, for modules that offer an export of their own or show
 * what an engine would refuse.
 *
 * {@snippet lang=java id=sceneExports :
 * final List<SceneFinding> findings = context.services().find(CutsceneApi.EXPORTS)
 *         .flatMap(exports -> exports.format("acme"))
 *         .map(acme -> acme.target().findings(scene))
 *         .orElse(List.of());
 * }
 *
 * <p>The open format {@code parison-scene} is always there; it writes every scene and refuses only what no game could
 * play. A service is bound to one call and used on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface SceneExports {

    /**
     * The name of the open format, which writes every scene.
     */
    @NotNull
    String OPEN = "parison-scene";

    /**
     * Returns every format.
     *
     * @return the open format first, then those of the modules turned on in the project, by name
     */
    @NotNull
    @Unmodifiable
    List<SceneFormat> formats();

    /**
     * Returns one format by its name.
     *
     * @param name the name, such as {@value #OPEN}
     * @return the format, or empty if no module turned on in the project has one of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    default Optional<SceneFormat> format(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.formats().stream().filter(format -> format.name().equals(name)).findFirst();
    }

    /**
     * Returns the format names that are left out because they are not clear: a name more than one module offers, or
     * a module's format named {@value #OPEN}. None of these formats is in {@link #formats()}, whichever module loaded
     * first, so that an export never depends on the order the modules were loaded in.
     *
     * @return each left-out name with the ids of the modules that offer it, sorted; empty when every name is clear
     */
    @NotNull
    @Unmodifiable
    default Map<String, List<String>> leftOut() {
        return Map.of();
    }
}
