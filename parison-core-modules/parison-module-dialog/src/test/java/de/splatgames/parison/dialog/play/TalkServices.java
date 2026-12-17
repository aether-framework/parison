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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.NodeKinds;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import de.splatgames.parison.world.api.WorldApi;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The services a conversation is played and checked with: the world of {@link Talk}, its kinds of nodes, and texts.
 *
 * @param services the services by what they are
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TalkServices(@NotNull Map<ServiceRef<?>, Object> services) implements Services {

    /**
     * Returns the world and the kinds of nodes.
     *
     * @return the services, without texts
     */
    @NotNull
    public static TalkServices playing() {
        final NodeKinds kinds = () -> Talk.KINDS;
        return new TalkServices(Map.of(WorldApi.WORLD_SERVICE, Talk.WORLD, DialogApi.KINDS, kinds));
    }

    /**
     * Returns the same services with the texts of every document.
     *
     * @param texts the texts by their names, each by language
     * @return the services
     */
    @NotNull
    public TalkServices with(@NotNull final Map<String, Map<String, String>> texts) {
        final Map<ServiceRef<?>, Object> more = new HashMap<>(this.services);
        more.put(TranslationApi.STRINGS, new Texts(texts, Set.of()));
        return new TalkServices(more);
    }

    /**
     * Returns the same services with the texts of every document, some of whose places have a text in two rows.
     *
     * @param texts the texts by their names, each by language
     * @param twice the places with a text in two rows
     * @return the services
     */
    @NotNull
    public TalkServices with(@NotNull final Map<String, Map<String, String>> texts, @NotNull final Set<String> twice) {
        final Map<ServiceRef<?>, Object> more = new HashMap<>(this.services);
        more.put(TranslationApi.STRINGS, new Texts(texts, twice));
        return new TalkServices(more);
    }

    /**
     * Returns the same services without one.
     *
     * @param ref the service
     * @return the services
     */
    @NotNull
    public TalkServices without(@NotNull final ServiceRef<?> ref) {
        final Map<ServiceRef<?>, Object> less = new HashMap<>(this.services);
        less.remove(ref);
        return new TalkServices(less);
    }

    /**
     * Finds a service.
     *
     * @param ref   the service
     * @param range the version range
     * @param <S>   the service's type
     * @return the service, or nothing
     */
    @NotNull
    @Override
    public <S> Optional<S> find(@NotNull final ServiceRef<S> ref, @NotNull final String range) {
        return Optional.ofNullable(this.services.get(ref)).map(ref.type()::cast);
    }

    /**
     * The texts of a conversation.
     *
     * @param texts the texts by their names, each by language
     * @param twice the places with a text in two rows
     */
    private record Texts(@NotNull Map<String, Map<String, String>> texts, @NotNull Set<String> twice)
            implements TranslationStrings {

        /**
         * Finds no string by key.
         *
         * @param key the key
         * @return nothing
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            return List.of();
        }

        /**
         * Finds no string.
         *
         * @param table the table
         * @param entry the entry
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
            return Optional.empty();
        }

        /**
         * Returns the texts, whatever the document is.
         *
         * @param document the document
         * @return the texts
         */
        @NotNull
        @Override
        public Optional<Map<String, Map<String, String>>> owned(@NotNull final DocumentRef document) {
            return Optional.of(this.texts);
        }

        /**
         * Returns the places with a text in two rows, whatever the document is.
         *
         * @param document the document
         * @return the places
         */
        @NotNull
        @Override
        public Optional<Set<String>> ownedTwice(@NotNull final DocumentRef document) {
            return Optional.of(this.twice);
        }

        /**
         * Finds no data of a module.
         *
         * @param table the table
         * @param entry the entry
         * @param type  the type of the data
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ContributedPayload> payload(@NotNull final String table, @NotNull final String entry,
                                                    @NotNull final PayloadType type) {
            return Optional.empty();
        }
    }
}
