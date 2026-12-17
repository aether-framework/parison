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

package de.splatgames.parison.npc.api.cast;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.npc.api.expression.Expression;
import de.splatgames.parison.npc.api.internal.Checks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The cast of a project, the content of its one {@code core.npc:cast} document: the vocabulary every character of the
 * project chooses from, and the project's own fields.
 *
 * <p>The cast holds the roles, the activities of schedules, the expressions portraits are drawn for, the kinds of
 * relations with their inverses, the schema of the fields the team adds to every character without code, and whether
 * the built-in relations and social aspect are in use at all. Switching an aspect off hides it and leaves out its
 * checks and exports; it never deletes a value a character holds, so switching it on again brings everything back.
 *
 * <h2>Stored form</h2>
 * {@link #CODEC} writes the components by name; the field schema in the form of {@link FieldSchema#CODEC}:
 * <pre>{@code
 * {"roles": [{"key": "shopkeeper", "name": "Shopkeeper"}],
 *  "activities": [{"id": "019a...", "key": "fishing", "name": "Fishing"}],
 *  "expressions": [{"id": "019a...", "key": "smile", "name": "Smile"}],
 *  "relationTypes": [{"key": "parent", "name": "Parent", "inverse": "child"},
 *                    {"key": "child", "name": "Child", "inverse": "parent"}],
 *  "fields": {"fields": []}, "relations": true, "social": true}
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param roles         the roles, in the order they are shown; distinct keys
 * @param activities    the activities, in the order they are shown; distinct ids and keys
 * @param expressions   the expressions, in the order they are shown; distinct ids and keys
 * @param relationTypes the kinds of relations, in the order they are shown; distinct keys, each inverse names a
 *                      kind of the list whose own inverse names this kind back
 * @param fields        the schema of the team's own fields on every character and archetype
 * @param relations     whether the built-in relations between characters are in use
 * @param social        whether the built-in social aspect (affection, gifts, birthday) is in use
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CastContent(@NotNull @Unmodifiable List<Role> roles,
                          @NotNull @Unmodifiable List<Activity> activities,
                          @NotNull @Unmodifiable List<Expression> expressions,
                          @NotNull @Unmodifiable List<RelationType> relationTypes,
                          @NotNull FieldSchema fields,
                          boolean relations,
                          boolean social) {

    /**
     * A cast with nothing declared: no roles, activities, expressions, relation kinds or fields, both built-in
     * aspects in use.
     */
    @NotNull
    public static final CastContent EMPTY = new CastContent(List.of(), List.of(), List.of());

    /**
     * The relation kinds a new project starts with: family, friend, romance, rival, work and other, each its own
     * inverse, keyed by their lower-case names.
     */
    @NotNull
    @Unmodifiable
    public static final List<RelationType> STARTING_RELATION_TYPES = List.of(
            new RelationType("family", "Family", "family"),
            new RelationType("friend", "Friend", "friend"),
            new RelationType("romance", "Romance", "romance"),
            new RelationType("rival", "Rival", "rival"),
            new RelationType("work", "Work", "work"),
            new RelationType("other", "Other", "other"));

    /**
     * The cast of a new project: the starting relation kinds, nothing else declared, both built-in aspects in use.
     */
    @NotNull
    public static final CastContent INITIAL = new CastContent(List.of(), List.of(), List.of(),
            STARTING_RELATION_TYPES, new FieldSchema(List.of(), Map.of()), true, true);

    /**
     * Reads and writes a cast in its stored form; see the type's description.
     */
    @NotNull
    public static final Codec<CastContent> CODEC = RecordCodecs.derive(CastContent.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if two elements of a list share a key or id, or a relation kind's inverse is
     *                                  missing or does not name the kind back
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CastContent {
        roles = List.copyOf(roles);
        activities = List.copyOf(activities);
        expressions = List.copyOf(expressions);
        relationTypes = List.copyOf(relationTypes);
        Objects.requireNonNull(fields, "fields");
        Checks.distinct(roles, Role::key, "roles");
        Checks.distinct(activities, Activity::id, "activities");
        Checks.distinct(activities, Activity::key, "activities");
        Checks.distinct(expressions, Expression::id, "expressions");
        Checks.distinct(expressions, Expression::key, "expressions");
        Checks.distinct(relationTypes, RelationType::key, "relation kinds");
        checkInverses(relationTypes);
    }

    /**
     * Creates a cast with roles, activities and expressions only: no relation kinds, no fields, both built-in aspects
     * in use.
     *
     * @param roles       the roles, in the order they are shown; distinct keys
     * @param activities  the activities, in the order they are shown; distinct ids and keys
     * @param expressions the expressions, in the order they are shown; distinct ids and keys
     * @throws NullPointerException     if a list or an element is {@code null}
     * @throws IllegalArgumentException if two elements of a list share a key or id
     */
    public CastContent(@NotNull final List<Role> roles,
                       @NotNull final List<Activity> activities,
                       @NotNull final List<Expression> expressions) {
        this(roles, activities, expressions, List.of(), new FieldSchema(List.of(), Map.of()), true, true);
    }

    /**
     * Finds a relation kind by key.
     *
     * @param key the kind's key
     * @return the kind, or {@code null} if the cast has none with the key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    public RelationType relationType(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.relationTypes.stream().filter(type -> type.key().equals(key)).findFirst().orElse(null);
    }

    /**
     * Checks that every inverse names a kind of the list whose own inverse names the kind back.
     *
     * @param types the relation kinds, with distinct keys
     * @throws IllegalArgumentException if an inverse is missing or one-sided
     */
    private static void checkInverses(@NotNull final List<RelationType> types) {
        final Map<String, RelationType> byKey = new HashMap<>();
        types.forEach(type -> byKey.put(type.key(), type));
        for (final RelationType type : types) {
            final RelationType inverse = byKey.get(type.inverse());
            if (inverse == null) {
                throw new IllegalArgumentException("The relation kind " + type.key() + " names the inverse "
                        + type.inverse() + ", which the cast does not have");
            }
            if (!inverse.inverse().equals(type.key())) {
                throw new IllegalArgumentException("The relation kind " + type.key() + " names the inverse "
                        + inverse.key() + ", whose own inverse is " + inverse.inverse() + ", not " + type.key());
            }
        }
    }
}
