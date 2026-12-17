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

package de.splatgames.parison.map.api.extension;

import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.ModuleId;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A kind of object that leads somewhere else, such as a door to a house's inside or a warp to another map: walkers
 * and routes may step from such an object to the location it names, across maps.
 *
 * <p>A module that declares an {@link ObjectKind} for doors or warps says with a passage kind which property of those
 * objects names the location they lead to (a property of the type
 * {@link de.splatgames.parison.map.api.schema.ValueType#LOCATION}), and whether the way leads back as well, by
 * contributing it to {@link de.splatgames.parison.map.api.MapApi#PASSAGES}.
 * {@link de.splatgames.parison.map.api.Maps#passages(String)} then answers every such object whose target property
 * names a location as a {@link de.splatgames.parison.map.api.Passage}. Several kinds may name one object kind; each
 * answers its own passages.
 *
 * <p>Whether a passage leads back is the kind's {@link #twoWay()}, unless the kind names a
 * {@link #twoWayProperty()}: then each object says it for itself with that {@code bool} property, and the kind's value
 * stands for objects that leave it unset, as an object kind's schema default would. A module whose objects carry a
 * "leads back" switch contributes such a kind:
 *
 * <pre>{@code
 * spec.contribute(MapApi.PASSAGES, new PassageKind("acme.world:passage", "target", true)
 *         .withTwoWayProperty("two-way"));
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param objectKind     the id of the object kind whose objects are passages, {@code <module id>:<name>} as
 *                       {@link ObjectKind#idOf} gives it
 * @param targetProperty the name of the objects' property that holds the location the passage leads to; not blank
 * @param twoWay         {@code true} if the way leads back from the target as well, as through a door;
 *                       {@code false} for a one-way warp; with a {@code twoWayProperty}, the value for objects
 *                       that do not set it
 * @param twoWayProperty the name of the objects' {@code bool} property that says per object whether the way leads
 *                       back, or empty if the kind decides for all its objects
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectKind
 */
public record PassageKind(@NotNull String objectKind,
                          @NotNull String targetProperty,
                          boolean twoWay,
                          @NotNull Optional<String> twoWayProperty) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code objectKind} is not {@code <module id>:<name>}, or
     *                                  {@code targetProperty} or the {@code twoWayProperty} it names is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PassageKind {
        Objects.requireNonNull(objectKind, "objectKind");
        Objects.requireNonNull(targetProperty, "targetProperty");
        Objects.requireNonNull(twoWayProperty, "twoWayProperty");
        if (twoWayProperty.isPresent() && twoWayProperty.get().isBlank()) {
            throw new IllegalArgumentException("A passage that lets its objects decide names the property they do "
                    + "it with");
        }
        final int colon = objectKind.indexOf(':');
        if (colon <= 0 || colon == objectKind.length() - 1 || !ModuleId.isValid(objectKind.substring(0, colon))) {
            throw new IllegalArgumentException("A passage names its object kind as <module id>:<name>, unlike \""
                    + objectKind + "\"");
        }
        if (targetProperty.isBlank()) {
            throw new IllegalArgumentException("A passage names the property that holds its target");
        }
    }

    /**
     * Creates a passage kind whose objects all lead back or all do not.
     *
     * @param objectKind     the id of the object kind whose objects are passages, {@code <module id>:<name>}
     * @param targetProperty the name of the objects' property that holds the location the passage leads to
     * @param twoWay         {@code true} if the way leads back from the target as well
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code objectKind} is not {@code <module id>:<name>} or
     *                                  {@code targetProperty} is blank
     */
    public PassageKind(@NotNull final String objectKind, @NotNull final String targetProperty, final boolean twoWay) {
        this(objectKind, targetProperty, twoWay, Optional.empty());
    }

    /**
     * Returns this kind with its objects saying for themselves whether they lead back.
     *
     * @param property the name of the objects' {@code bool} property; objects that leave it unset or hold neither
     *                 {@code true} nor {@code false} in it lead back as {@link #twoWay()} says
     * @return the kind with the property
     * @throws NullPointerException     if {@code property} is {@code null}
     * @throws IllegalArgumentException if {@code property} is blank
     */
    @NotNull
    public PassageKind withTwoWayProperty(@NotNull final String property) {
        return new PassageKind(this.objectKind, this.targetProperty, this.twoWay,
                Optional.of(Objects.requireNonNull(property, "property")));
    }

    /**
     * Tells whether one object of this kind leads back from its target.
     *
     * <p>The object's {@link #twoWayProperty()} decides when it holds {@code true} or {@code false}; otherwise, and
     * for a kind without such a property, {@link #twoWay()} does.
     *
     * @param object the passage object
     * @return {@code true} if the way leads back
     * @throws NullPointerException if {@code object} is {@code null}
     */
    public boolean twoWayFor(@NotNull final MapObject object) {
        Objects.requireNonNull(object, "object");
        if (this.twoWayProperty.isEmpty()) {
            return this.twoWay;
        }
        for (final Property property : object.properties()) {
            if (property.name().equals(this.twoWayProperty.get())) {
                return switch (property.value()) {
                    case "true" -> true;
                    case "false" -> false;
                    default -> this.twoWay;
                };
            }
        }
        return this.twoWay;
    }
}
