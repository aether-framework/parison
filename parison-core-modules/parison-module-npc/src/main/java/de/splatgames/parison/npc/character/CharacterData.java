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

package de.splatgames.parison.npc.character;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.npc.api.NpcApi;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The data versions of the character and archetype documents: the schemas and the fixes that bring stored
 * characters and archetypes to the current version.
 *
 * <ul>
 *   <li>Version 1: a relation's kind is one of the fixed names {@code FAMILY}, {@code FRIEND}, {@code ROMANCE},
 *       {@code RIVAL}, {@code WORK} and {@code OTHER}.</li>
 *   <li>Version 2: a relation's kind is a key of the cast's relation kinds. The fix {@code relation-kind-keys} writes
 *       each fixed name as its lower-case key, which the cast's starting kinds carry, and leaves every other value
 *       and every other field exactly as it is.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterData implements DataFixerBootstrap {

    /**
     * The current data version, the one the API publishes.
     */
    @NotNull
    public static final DataVersion CURRENT = NpcApi.CHARACTER_VERSION;

    /**
     * The first data version, with relation kinds as fixed names.
     */
    @NotNull
    static final DataVersion FIXED_KINDS = new DataVersion(1);

    /**
     * The fixed relation kind names of version 1.
     */
    @NotNull
    private static final Set<String> FIXED_KIND_NAMES = Set.of("FAMILY", "FRIEND", "ROMANCE", "RIVAL", "WORK",
            "OTHER");

    /**
     * The type reference of the document type whose data this bootstrap versions.
     */
    @NotNull
    private final TypeReference type;

    /**
     * Creates the bootstrap for one document type.
     *
     * @param type the document type's type reference, under which the fixes are registered
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public CharacterData(@NotNull final TypeReference type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    /**
     * Registers the schema of every data version.
     *
     * @param schemas the registry
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(FIXED_KINDS, new SimpleTypeRegistry()));
        schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers the fixes between data versions under this bootstrap's document type; characters and archetypes get
     * the same fixes, each under its own type.
     *
     * @param fixes the registrar
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        fixes.register(this.type, new RelationKindKeys());
    }

    /**
     * Writes the fixed relation kind names of a version 1 character as keys.
     *
     * <p>Only {@code values.relations[*].kind} is touched, and only where it is one of the fixed names; content of
     * another shape is returned as it is, so nothing a person stored is lost.
     *
     * @param <T>       the form of the data
     * @param character the version 1 character or archetype
     * @return the version 2 form
     */
    @NotNull
    static <T> Dynamic<T> relationKindKeys(@NotNull final Dynamic<T> character) {
        if (!character.isMap()) {
            return character;
        }
        final Optional<Dynamic<T>> values = character.getOptional("values").filter(Dynamic::isMap);
        final Optional<Dynamic<T>> relations = values.flatMap(found -> found.getOptional("relations"))
                .filter(Dynamic::isList);
        if (relations.isEmpty()) {
            return character;
        }
        final List<Dynamic<T>> fixed = relations.get().asListStream().result().orElseThrow()
                .map(CharacterData::relationKindKey).toList();
        return character.set("values", values.get().set("relations", relations.get().createList(fixed.stream())));
    }

    /**
     * Writes the fixed kind name of one relation as a key.
     *
     * @param <T>      the form of the data
     * @param relation the relation
     * @return the relation with its kind as a key, or as it was
     */
    @NotNull
    private static <T> Dynamic<T> relationKindKey(@NotNull final Dynamic<T> relation) {
        if (!relation.isMap()) {
            return relation;
        }
        final Optional<String> kind = relation.getOptional("kind").filter(Dynamic::isString)
                .flatMap(value -> value.asString().result()).filter(FIXED_KIND_NAMES::contains);
        return kind.map(name -> relation.set("kind", relation.createString(name.toLowerCase(Locale.ROOT))))
                .orElse(relation);
    }

    /**
     * The fix from version 1 to 2, writing relation kinds as keys.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class RelationKindKeys implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        RelationKindKeys() {
            // Stateless.
        }

        /**
         * Returns the fix's name.
         *
         * @return {@code relation-kind-keys}
         */
        @NotNull
        @Override
        public String name() {
            return "relation-kind-keys";
        }

        /**
         * Returns the version the fix starts from.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return FIXED_KINDS;
        }

        /**
         * Returns the version the fix ends at.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return CURRENT;
        }

        /**
         * Migrates a version 1 character or archetype.
         *
         * @param type    the type reference
         * @param input   the version 1 content
         * @param context the context
         * @return the version 2 content
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return relationKindKeys(input);
        }
    }
}
