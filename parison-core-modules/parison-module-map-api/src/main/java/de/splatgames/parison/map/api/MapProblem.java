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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Something wrong with a map, as {@link Maps#problems(String)} reports it and contributed checks find it.
 *
 * <p>A problem names where it is: the map as a whole, a layer, an object of a layer, or a cell. A check makes one with
 * {@link #of(Severity, String, LocalizedText)} and narrows the place with {@link #onLayer(String)},
 * {@link #onObject(String, String)} and {@link #atCell(CellPoint)}; the Map module fills in {@link #source()}, the
 * module that reported it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param severity how bad it is
 * @param code     what is wrong, 1 to 64 lower-case letters, digits and hyphens, such as {@code missing-lamp}
 * @param message  the explanation people read
 * @param layer    the stable id of the layer it is on, or empty for the map as a whole
 * @param object   the stable id of the object it is about, or empty
 * @param cell     the cell it is at, or empty
 * @param source   the id of the module that reported it, {@code core.map} for the Map module's own checks
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapCheck
 */
public record MapProblem(@NotNull Severity severity,
                         @NotNull String code,
                         @NotNull LocalizedText message,
                         @NotNull Optional<String> layer,
                         @NotNull Optional<String> object,
                         @NotNull Optional<CellPoint> cell,
                         @NotNull String source) {

    /**
     * The form of a code.
     */
    @NotNull
    private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if the code is not 1 to 64 lower-case letters, digits and hyphens starting with
     *                                  a letter, or an object is named without its layer
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MapProblem {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(source, "source");
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("A problem's code is 1 to 64 lower-case letters, digits and hyphens "
                    + "starting with a letter, not \"" + code + "\"");
        }
        if (object.isPresent() && layer.isEmpty()) {
            throw new IllegalArgumentException("A problem about an object names the object's layer too");
        }
    }

    /**
     * Returns a problem of the map as a whole.
     *
     * @param severity how bad it is
     * @param code     what is wrong
     * @param message  the explanation people read
     * @return the problem, with the source {@code core.map} until the Map module sets the reporter's
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the code breaks its form
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static MapProblem of(@NotNull final Severity severity,
                                @NotNull final String code,
                                @NotNull final LocalizedText message) {
        return new MapProblem(severity, code, message, Optional.empty(), Optional.empty(), Optional.empty(),
                MapApi.ID.value());
    }

    /**
     * Returns a copy on a layer.
     *
     * @param layerId the layer's stable id
     * @return the problem
     * @throws NullPointerException if {@code layerId} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public MapProblem onLayer(@NotNull final String layerId) {
        return new MapProblem(this.severity, this.code, this.message, Optional.of(Objects.requireNonNull(layerId,
                "layerId")), Optional.empty(), this.cell, this.source);
    }

    /**
     * Returns a copy about an object.
     *
     * @param layerId  the stable id of the object's layer
     * @param objectId the object's stable id
     * @return the problem
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public MapProblem onObject(@NotNull final String layerId, @NotNull final String objectId) {
        return new MapProblem(this.severity, this.code, this.message, Optional.of(Objects.requireNonNull(layerId,
                "layerId")), Optional.of(Objects.requireNonNull(objectId, "objectId")), this.cell, this.source);
    }

    /**
     * Returns a copy at a cell.
     *
     * @param at the cell
     * @return the problem
     * @throws NullPointerException if {@code at} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public MapProblem atCell(@NotNull final CellPoint at) {
        return new MapProblem(this.severity, this.code, this.message, this.layer, this.object,
                Optional.of(Objects.requireNonNull(at, "at")), this.source);
    }

    /**
     * Returns a copy reported by a module; the Map module calls it for every problem a contribution returns.
     *
     * @param moduleId the reporting module's id
     * @return the problem
     * @throws NullPointerException if {@code moduleId} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public MapProblem from(@NotNull final String moduleId) {
        return new MapProblem(this.severity, this.code, this.message, this.layer, this.object, this.cell,
                Objects.requireNonNull(moduleId, "moduleId"));
    }

    /**
     * How bad a problem is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Severity {

        /**
         * The map is wrong for what uses it; an export that depends on it should not go ahead.
         */
        ERROR,

        /**
         * Probably a mistake, such as a value outside its range.
         */
        WARNING,

        /**
         * Worth knowing, such as two locations of one kind with the same name.
         */
        INFO
    }
}
