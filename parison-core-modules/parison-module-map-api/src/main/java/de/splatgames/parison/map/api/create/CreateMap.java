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
package de.splatgames.parison.map.api.create;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.action.ActionRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * One request to the map module's action {@link #ACTION}, {@code core.map.map_create}: make a map document, empty or
 * from a Tiled map a module ships.
 *
 * <p>A module that brings a map of its own, such as an example scene that plays on a pier, keeps the map as a Tiled
 * {@code .tmx} file among its resources and runs the action inside its own call, so the map and that module's
 * documents are stored together or not at all. The answer names the map's objects by name, so the module can point
 * at them right away:
 * {@snippet lang=java :
 * final CreatedMap pier = call.actions().run(CreateMap.ACTION, CreateMap.named("Pier").from(tmx));
 * final LocationRef end = LocationRef.of(pier.id(), pier.places().get("pier-end"));
 * }
 * A map from a file brings no tilesets, since the files a tileset names are not in the project: its layers are
 * object layers, empty tile layers or data layers, and a file that uses a tileset is refused.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name   the name, as typed; it becomes the document's name and must not be blank
 * @param tmx    the Tiled map's XML text to start from, or empty for a new empty map
 * @param folder the folder to put it in, or empty for the top of the project
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CreatedMap
 */
public record CreateMap(@NotNull String name, @NotNull Optional<String> tmx, @NotNull Optional<String> folder) {

    /**
     * Makes a map, {@code core.map.map_create} in version 1.
     */
    @NotNull
    public static final ActionRef<CreateMap, CreatedMap> ACTION = ActionRef.of(MapApi.ID, "map_create", 1,
            CreateMap.class, CreatedMap.class);

    /**
     * The longest Tiled text a request may bring, in characters.
     */
    public static final int MAX_TMX_LENGTH = 1 << 20;

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the Tiled text is longer than {@link #MAX_TMX_LENGTH}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CreateMap {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(tmx, "tmx");
        Objects.requireNonNull(folder, "folder");
        if (tmx.isPresent() && tmx.get().length() > MAX_TMX_LENGTH) {
            throw new IllegalArgumentException("A starting map holds at most " + MAX_TMX_LENGTH + " characters");
        }
    }

    /**
     * Returns the request for a new empty map at the top of the project.
     *
     * @param name the name, as typed
     * @return the request
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static CreateMap named(@NotNull final String name) {
        return new CreateMap(name, Optional.empty(), Optional.empty());
    }

    /**
     * Returns this request starting from a Tiled map.
     *
     * @param text the map's XML text, as a {@code .tmx} file holds it
     * @return the request
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text is longer than {@link #MAX_TMX_LENGTH}
     */
    @NotNull
    @Contract("_ -> new")
    public CreateMap from(@NotNull final String text) {
        return new CreateMap(this.name, Optional.of(Objects.requireNonNull(text, "text")), this.folder);
    }

    /**
     * Returns this request putting the map into a folder.
     *
     * @param id the folder's id
     * @return the request
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public CreateMap in(@NotNull final String id) {
        return new CreateMap(this.name, this.tmx, Optional.of(Objects.requireNonNull(id, "id")));
    }
}
