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

package de.splatgames.parison.world.api.condition;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Whom or what a condition's term asks about: the thing the condition belongs to, the place it is evaluated at, the
 * player, or a named character.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Condition.Term
 */
public sealed interface Subject permits Subject.This, Subject.Here, Subject.Player, Subject.Named {

    /**
     * The codec of stored subjects: {@code "this"}, {@code "here"}, {@code "player"} or
     * {@code {"character": {"document": "<id>"}}}.
     */
    @NotNull
    Codec<Subject> CODEC = new ConditionJson.Json<>(ConditionJson::write, ConditionJson::readSubject, "subject");

    /**
     * The subject {@link This}.
     */
    @NotNull
    Subject THIS = new This();

    /**
     * The subject {@link Here}.
     */
    @NotNull
    Subject HERE = new Here();

    /**
     * The subject {@link Player}.
     */
    @NotNull
    Subject PLAYER = new Player();

    /**
     * The thing the condition belongs to, such as the character whose schedule holds it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record This() implements Subject {
    }

    /**
     * The place the condition is evaluated at, such as the map a character stands on.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Here() implements Subject {
    }

    /**
     * The player.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Player() implements Subject {
    }

    /**
     * A named character.
     *
     * @param character the character's document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Named(@NotNull DocumentRef character) implements Subject {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code character} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Named {
            Objects.requireNonNull(character, "character");
        }
    }
}
