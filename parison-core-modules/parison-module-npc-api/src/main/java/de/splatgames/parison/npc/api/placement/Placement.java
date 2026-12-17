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

package de.splatgames.parison.npc.api.placement;

import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.npc.api.reference.ArchetypeRef;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * A character standing on a map apart from its schedule: a named character, or one instance of an archetype, at a
 * map object of the kind {@value #KIND}.
 *
 * <p>The Characters module contributes the object kind to the maps. Its object keeps who stands there in the
 * properties {@value #CHARACTER} and {@value #ARCHETYPE} (the document's id, exactly one of the two) and the direction
 * in {@value #FACING} ({@code north}, {@code east}, {@code south} or {@code west}; empty for the character's
 * default), so Tiled sees them and every map editor writes them. A module reads the placements of a project through
 * the maps' locations, since the kind is a location:
 * {@snippet lang=java :
 * List<Placement> placed = maps.locations(LocationQuery.all().withKinds(Placement.KIND)
 *                 .limitedTo(LocationQuery.MAX_LIMIT)).stream()
 *         .flatMap(location -> Placement.read(location.object()).stream())
 *         .toList();
 * long instances = placed.stream().filter(each -> each.places(archetypeId)).count();
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param character the named character placed, or empty for an archetype's instance
 * @param archetype the archetype one instance of which is placed, or empty for a named character
 * @param facing    the direction it faces, or empty for its default
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Placement(@NotNull Optional<CharacterRef> character,
                        @NotNull Optional<ArchetypeRef> archetype,
                        @NotNull Optional<Facing> facing) {

    /**
     * The name of the object kind within the Characters module.
     */
    @NotNull
    public static final String KIND_NAME = "placement";

    /**
     * The id of the object kind of placements.
     */
    @NotNull
    public static final String KIND = "core.npc:placement";

    /**
     * The class Tiled sees on a placement's object.
     */
    @NotNull
    public static final String TMX_TYPE = "npc_placement";

    /**
     * The property that names the placed character's document.
     */
    @NotNull
    public static final String CHARACTER = "character";

    /**
     * The property that names the archetype's document, one instance of which is placed.
     */
    @NotNull
    public static final String ARCHETYPE = "archetype";

    /**
     * The property that names the direction the character faces.
     */
    @NotNull
    public static final String FACING = "facing";

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if not exactly one of character and archetype is present
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Placement {
        Objects.requireNonNull(character, "character");
        Objects.requireNonNull(archetype, "archetype");
        Objects.requireNonNull(facing, "facing");
        if (character.isPresent() == archetype.isPresent()) {
            throw new IllegalArgumentException("A placement places either a character or an archetype's instance");
        }
    }

    /**
     * Places a named character.
     *
     * @param character the character
     * @param facing    the direction it faces, or empty for its default
     * @return the placement
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Placement of(@NotNull final CharacterRef character, @NotNull final Optional<Facing> facing) {
        return new Placement(Optional.of(character), Optional.empty(), facing);
    }

    /**
     * Places one instance of an archetype.
     *
     * @param archetype the archetype
     * @param facing    the direction it faces, or empty for its default
     * @return the placement
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Placement of(@NotNull final ArchetypeRef archetype, @NotNull final Optional<Facing> facing) {
        return new Placement(Optional.empty(), Optional.of(archetype), facing);
    }

    /**
     * Reads the placement a map object holds in its properties.
     *
     * <p>Empty when the object names no one, names both a character and an archetype, or names a document with an id
     * that is no stable id. An unknown direction reads as the default. The object's class is not checked, so a
     * caller passes objects of the kind, such as the locations of {@value #KIND}.
     *
     * @param object the map object
     * @return the placement, or empty
     * @throws NullPointerException if {@code object} is {@code null}
     */
    @NotNull
    public static Optional<Placement> read(@NotNull final MapObject object) {
        Objects.requireNonNull(object, "object");
        final Optional<String> character = value(object, CHARACTER);
        final Optional<String> archetype = value(object, ARCHETYPE);
        if (character.isPresent() == archetype.isPresent()) {
            return Optional.empty();
        }
        final String id = character.or(() -> archetype).orElseThrow();
        if (!StableIds.isValid(id)) {
            return Optional.empty();
        }
        final Optional<Facing> facing = value(object, FACING).flatMap(Placement::facing);
        return Optional.of(character.isPresent() ? of(CharacterRef.of(id), facing) : of(ArchetypeRef.of(id), facing));
    }

    /**
     * Returns the id of the document placed: the character's or the archetype's.
     *
     * @return the document's id
     */
    @NotNull
    public String document() {
        return this.character.map(ref -> ref.character().id())
                .orElseGet(() -> this.archetype.orElseThrow().archetype().id());
    }

    /**
     * Returns whether the placement places the document, as the character itself or as one of the archetype's
     * instances.
     *
     * @param documentId the character's or archetype's document id
     * @return whether it is placed here
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    public boolean places(@NotNull final String documentId) {
        return this.document().equals(Objects.requireNonNull(documentId, "documentId"));
    }

    /**
     * Returns a property's text, trimmed, when the object has it and it is not blank.
     *
     * @param object the object
     * @param name   the property's name
     * @return the text, or empty
     */
    @NotNull
    private static Optional<String> value(@NotNull final MapObject object, @NotNull final String name) {
        return object.properties().stream().filter(property -> property.name().equals(name)).findFirst()
                .map(Property::value).map(String::strip).filter(text -> !text.isEmpty());
    }

    /**
     * Reads a direction by its lower-case name.
     *
     * @param text the text
     * @return the direction, or empty for an unknown one
     */
    @NotNull
    private static Optional<Facing> facing(@NotNull final String text) {
        for (final Facing each : Facing.values()) {
            if (each.name().toLowerCase(Locale.ROOT).equals(text)) {
                return Optional.of(each);
            }
        }
        return Optional.empty();
    }
}
