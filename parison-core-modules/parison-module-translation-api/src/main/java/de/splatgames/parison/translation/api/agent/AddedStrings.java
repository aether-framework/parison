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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The output of {@link TranslationAgents#STRINGS_ADD}: the strings the call proposed to add, with their new ids, and
 * the keys it left alone.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param added   the strings the call proposed to add, in the order of the input
 * @param skipped the keys the table already has; those strings were left alone
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AddedStrings(
        @ToolField("The strings the call proposed to add, with their new ids")
        @NotNull @Unmodifiable List<Added> added,
        @ToolField("Keys the table already has; those strings were left alone")
        @NotNull @Unmodifiable List<String> skipped) {

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AddedStrings {
        added = List.copyOf(added);
        skipped = List.copyOf(skipped);
    }

    /**
     * One string the call proposed to add.
     *
     * @param key   the string's key
     * @param entry the string's new id, which the writing tools name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Added(@ToolField("The string's key") @NotNull String key,
                        @ToolField("The string's new id, which the writing tools name as entry")
                        @NotNull String entry) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Added {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(entry, "entry");
        }
    }
}
