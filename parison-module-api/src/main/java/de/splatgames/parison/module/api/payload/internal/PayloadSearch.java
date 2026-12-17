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


package de.splatgames.parison.module.api.payload.internal;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The server's search for the payloads inside a piece of content: where a host's codec decodes
 * {@link ContributedPayload#CODEC}, and what each payload holds there.
 *
 * <p>{@link #find(Codec, JsonNode)} decodes the content with the host's codec, encodes the decoded value again, and
 * collects every payload {@link ContributedPayload#CODEC} encodes on the way, together with the JSON Pointer of its
 * place in the encoding. A value of a payload's form that the host's codec does not decode as a payload is not one,
 * and a payload in a branch of the codec that failed is not in the decoded value and is not reported. The payloads are
 * reported as stored: a migration in place on the calling thread ({@link PayloadMigration}) does not run during the
 * search. The paths are places in the host codec's canonical encoding, which for canonical content are places in the
 * content itself.
 *
 * <p>The server uses the search to index and re-point the references inside payloads with their contributors'
 * codecs. Not for modules: a module that calls this class fails its build. The class is stateless and thread-safe;
 * searches on different threads do not see each other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PayloadSearch {

    /**
     * The search running on the current thread, bound only while {@link #find(Codec, JsonNode)} encodes.
     */
    private static final ScopedValue<Search> SEARCH = ScopedValue.newInstance();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private PayloadSearch() {
    }

    /**
     * Finds the payloads in content.
     *
     * @param codec   the host's codec of the content, such as a document type's codec, a head codec or a part kind's
     *                codec, or a contributor's codec of a payload's data
     * @param content the content, in the codec's current data version
     * @return the payloads in encoding order, or the codec's error if the content does not decode or its value does
     *         not encode again
     * @throws NullPointerException if {@code codec} or {@code content} is {@code null}
     */
    @NotNull
    public static DataResult<List<Found>> find(@NotNull final Codec<?> codec, @NotNull final JsonNode content) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(content, "content");
        return search(codec, content);
    }

    /**
     * Decodes content without migration and encodes its value again while a search records the payloads.
     *
     * @param <A>     the value type
     * @param codec   the codec
     * @param content the content
     * @return the payloads, or the codec's error
     */
    @NotNull
    private static <A> DataResult<List<Found>> search(@NotNull final Codec<A> codec, @NotNull final JsonNode content) {
        final DataResult<A> decoded = Objects.requireNonNull(PayloadMigration.during(UnaryOperator.identity(),
                () -> codec.parse(JsonNodeOps.INSTANCE, content)));
        if (decoded.isError()) {
            return DataResult.error(decoded.error().orElse("The content does not decode"));
        }
        final A value = decoded.result().orElseThrow();
        final Search search = new Search();
        final DataResult<JsonNode> encoded = ScopedValue.where(SEARCH, search)
                .call(() -> codec.encodeStart(JsonNodeOps.INSTANCE, value));
        if (encoded.isError()) {
            return DataResult.error(encoded.error().orElse("The content does not encode again"));
        }
        return DataResult.success(search.found(encoded.result().orElseThrow()));
    }

    /**
     * Records the encoding of a payload, if a search runs on the current thread; called by
     * {@link ContributedPayload#CODEC} for every payload it encodes.
     *
     * <p>The encoding must be a node of its own, never shared with another place, so the search can find its place by
     * identity; the payload codec builds a new map for every payload.
     *
     * @param payload the payload
     * @param encoded what the codec encoded
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void record(@NotNull final ContributedPayload payload, @NotNull final Object encoded) {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(encoded, "encoded");
        if (SEARCH.isBound() && encoded instanceof final JsonNode json) {
            SEARCH.get().add(payload, json);
        }
    }

    /**
     * Escapes a property name for a JSON Pointer.
     *
     * @param name the property name
     * @return the name with {@code ~} written as {@code ~0} and {@code /} as {@code ~1}
     */
    @NotNull
    private static String escape(@NotNull final String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }

    /**
     * One payload found in content.
     *
     * @param path    the JSON Pointer of the payload's map in the encoding; empty when the content is the payload
     * @param payload the payload as stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull String path, @NotNull ContributedPayload payload) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException if a part is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(payload, "payload");
        }
    }

    /**
     * The payloads the payload codec encoded during one search.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Search {

        /**
         * The recorded payloads in encoding order, with their encodings.
         */
        @NotNull
        private final List<Map.Entry<JsonNode, ContributedPayload>> hits = new ArrayList<>();

        /**
         * The recorded encodings, which are all distinct.
         */
        @NotNull
        private final IdentityHashMap<JsonNode, String> recorded = new IdentityHashMap<>();

        /**
         * Creates an empty search.
         */
        Search() {
        }

        /**
         * Records an encoded payload.
         *
         * @param payload the payload
         * @param node    its encoding
         */
        void add(@NotNull final ContributedPayload payload, @NotNull final JsonNode node) {
            this.hits.add(Map.entry(node, payload));
            this.recorded.put(node, "");
        }

        /**
         * Returns the recorded payloads that are part of the final encoding, with their places.
         *
         * @param encoding the final encoding
         * @return the payloads in encoding order
         */
        @NotNull
        @Unmodifiable
        List<Found> found(@NotNull final JsonNode encoding) {
            if (this.hits.isEmpty()) {
                return List.of();
            }
            final IdentityHashMap<JsonNode, String> paths = new IdentityHashMap<>();
            final Deque<Place> open = new ArrayDeque<>();
            open.push(new Place(null, "", encoding));
            while (!open.isEmpty() && paths.size() < this.recorded.size()) {
                final Place place = open.pop();
                final JsonNode node = place.node();
                if (this.recorded.containsKey(node)) {
                    paths.put(node, place.pointer());
                    // A payload's data is the contributor's; the host's payloads are never inside it.
                    continue;
                }
                if (node.isObject()) {
                    for (final Map.Entry<String, JsonNode> property : node.properties()) {
                        open.push(new Place(place, escape(property.getKey()), property.getValue()));
                    }
                } else if (node.isArray()) {
                    for (int index = 0; index < node.size(); index++) {
                        open.push(new Place(place, Integer.toString(index), node.get(index)));
                    }
                }
            }
            final List<Found> found = new ArrayList<>(this.hits.size());
            for (final Map.Entry<JsonNode, ContributedPayload> hit : this.hits) {
                final String path = paths.get(hit.getKey());
                if (path != null) {
                    found.add(new Found(path, hit.getValue()));
                }
            }
            return List.copyOf(found);
        }
    }

    /**
     * A place in the encoding during the walk.
     *
     * @param parent  the place of the container, or {@code null} for the root
     * @param segment the escaped property name or index in the container; empty for the root
     * @param node    the node at the place
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Place(@Nullable Place parent, @NotNull String segment, @NotNull JsonNode node) {

        /**
         * Spells out the place as a JSON Pointer.
         *
         * @return the pointer, empty for the root
         */
        @NotNull
        String pointer() {
            final Deque<String> segments = new ArrayDeque<>();
            for (Place at = this; at != null && at.parent() != null; at = at.parent()) {
                segments.push(at.segment());
            }
            final StringBuilder pointer = new StringBuilder();
            segments.forEach(segment -> pointer.append('/').append(segment));
            return pointer.toString();
        }
    }
}
