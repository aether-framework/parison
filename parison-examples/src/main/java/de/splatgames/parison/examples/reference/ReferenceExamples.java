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

package de.splatgames.parison.examples.reference;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Examples for references in module records: {@link AssetRef}, {@link ReferenceKind} and {@link References}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReferenceExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ReferenceExamples() {
    }

    // @start region="assetRefRecord"
    /**
     * A tileset that shows one image of the project's files.
     *
     * @param name       the tileset's name
     * @param tileWidth  the width of a tile in pixels
     * @param tileHeight the height of a tile in pixels
     * @param image      the sheet the tiles are cut from
     * @param preview    a smaller picture for lists, if there is one
     */
    public record Tileset(String name, int tileWidth, int tileHeight, AssetRef image, Optional<AssetRef> preview) {
        /**
         * The codec derived from the record components.
         */
        public static final Codec<Tileset> CODEC = RecordCodecs.derive(Tileset.class);
    }
    // @end

    // @start region="referenceKind"
    /**
     * Points at a location on a map.
     *
     * @param map  the map's id
     * @param name the location's name on the map
     */
    public record LocationRef(String map, String name) {
        /**
         * The kind of references to locations.
         */
        public static final ReferenceKind LOCATION = ReferenceKind.of(ModuleId.of("acme.maps"), "location",
                LocalizedText.of("Location", Map.of("de", "Ort")));
        /**
         * The codec, marked as references to locations.
         */
        public static final Codec<LocationRef> CODEC = LOCATION.codec(
                RecordCodecs.derive(LocationRef.class), ref -> ref.map() + "#" + ref.name());
    }
    // @end

    /**
     * Declares the kind of references to locations in a module.
     *
     * @param module the specification to declare into
     */
    public static void declareReferenceKind(@NotNull final ModuleSpec module) {
        // @start region="declareReferenceKind"
        module.referenceKind(ReferenceExamples.LocationRef.LOCATION);
        // @end
    }

    /**
     * Finds the references of a tileset, as the core does when it stores one.
     *
     * @param forest the tileset
     * @return the references, one per file it uses
     */
    @NotNull
    public static List<FoundReference> findReferences(@NotNull final Tileset forest) {
        // @start region="findReferences"
        final JsonNode content = Tileset.CODEC.encodeStart(JsonNodeOps.INSTANCE, forest)
                .getOrThrow(IllegalStateException::new);
        final List<FoundReference> found = References.find(Tileset.CODEC, content)
                .getOrThrow(IllegalStateException::new);
        // @end
        return found;
    }

    /**
     * A named place in a document that holds the id of a target; another module contributes it.
     *
     * @param name      the key under {@code slots}
     * @param reference the kind of target the place names
     */
    public record SlotKind(@NotNull String name, @NotNull ReferenceKind reference) {
    }

    /**
     * The extension point the kinds of slots are contributed to.
     */
    @NotNull
    public static final ExtensionPoint<SlotKind> SLOTS = ExtensionPoint.of(ModuleId.of("acme.maps"), "slots", 1,
            SlotKind.class);

    /**
     * Finds the references the contributed kinds of slots describe.
     *
     * @param part    the part, or empty for a document stored whole or its head
     * @param content the content
     * @param modules the contributions the module sees
     * @return the references
     */
    // @start region="referenceFinder"
    @NotNull
    static List<FoundReference> find(@NotNull final Optional<PartKey> part,
                                     @NotNull final JsonNode content,
                                     @NotNull final Extensions modules) {
        final List<FoundReference> found = new ArrayList<>();
        for (final Contributed<SlotKind> slot : modules.of(SLOTS)) {
            final String target = content.path("slots").path(slot.extension().name()).asString("");
            if (!target.isEmpty()) {
                found.add(new FoundReference(slot.extension().reference().id(), target, null,
                        "/slots/" + slot.extension().name()));
            }
        }
        return found;
    }
    // @end
}
