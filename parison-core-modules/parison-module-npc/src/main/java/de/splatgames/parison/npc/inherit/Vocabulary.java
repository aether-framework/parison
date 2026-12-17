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


package de.splatgames.parison.npc.inherit;

import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.cast.Role;
import de.splatgames.parison.npc.api.expression.Expression;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a character's own values may name: the cast's roles, expressions and team fields.
 *
 * @param roles       the role keys
 * @param expressions the expression ids
 * @param fields      the team field ids, presets included
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Vocabulary(@NotNull @Unmodifiable Set<String> roles,
                         @NotNull @Unmodifiable Set<String> expressions,
                         @NotNull @Unmodifiable Set<String> fields) {

    /**
     * Copies the sets.
     *
     * @param roles       the role keys
     * @param expressions the expression ids
     * @param fields      the team field ids
     * @throws NullPointerException if an argument is {@code null} or holds {@code null}
     */
    public Vocabulary {
        roles = Set.copyOf(roles);
        expressions = Set.copyOf(expressions);
        fields = Set.copyOf(fields);
    }

    /**
     * Reads the vocabulary of a cast.
     *
     * @param cast the cast
     * @return its role keys, expression ids and team field ids
     * @throws NullPointerException if {@code cast} is {@code null}
     */
    @NotNull
    public static Vocabulary of(@NotNull final CastContent cast) {
        final Set<String> roles = new LinkedHashSet<>();
        cast.roles().stream().map(Role::key).forEach(roles::add);
        final Set<String> expressions = new LinkedHashSet<>();
        cast.expressions().stream().map(Expression::id).forEach(expressions::add);
        final Set<String> fields = new LinkedHashSet<>();
        Objects.requireNonNull(cast.fields(), "fields").resolved().stream().map(Field::id).forEach(fields::add);
        return new Vocabulary(roles, expressions, fields);
    }
}
