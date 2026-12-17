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

package de.splatgames.parison.module.api.reference;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.BigIntegerNode;
import tools.jackson.databind.node.BinaryNode;
import tools.jackson.databind.node.BooleanNode;
import tools.jackson.databind.node.DecimalNode;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.FloatNode;
import tools.jackson.databind.node.IntNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.LongNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.ShortNode;
import tools.jackson.databind.node.StringNode;

/**
 * Finds the references in a document's content, as the core does whenever it stores a document.
 *
 * <p>{@link #find(Codec, JsonNode)} decodes the content with the codec of its type, encodes the decoded value again,
 * and collects every value a {@linkplain ReferenceKind#codec(Codec, java.util.function.Function) marked codec} encodes
 * on the way, such as each {@link AssetRef}, together with the JSON Pointer of its place in the encoding. The server
 * calls it with the type's codec for a document stored whole, and with the head codec and each part kind's codec for a
 * document stored in parts. A module calls it in a test to check that the core sees the references it expects:
 * {@snippet lang=java id=findReferences :
 * final JsonNode content = Tileset.CODEC.encodeStart(JsonNodeOps.INSTANCE, forest)
 *         .getOrThrow(IllegalStateException::new);
 * final List<FoundReference> found = References.find(Tileset.CODEC, content)
 *         .getOrThrow(IllegalStateException::new);
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The references are what the decoded value holds, no more and no less: a value an alternative codec read in a
 *       branch that failed (such as the first codec of {@link Codec#orElse(Codec)}) is not in the decoded value and is
 *       not reported, and two references with equal targets at two places are two references.</li>
 *   <li>The references come in the order the codec encodes them, which for a derived record is the order of its
 *       components, and for lists and maps the order of their elements.</li>
 *   <li>The paths are places in the codec's canonical encoding of the content, the form the server stores. For
 *       canonical content they are places in {@code content} itself.</li>
 *   <li>The search runs on the calling thread only. A codec that encodes on another thread is not searched.</li>
 *   <li>Nothing is cached and nothing is changed: {@code content} is only read.</li>
 * </ul>
 *
 * <h2>Thread safety and cost</h2>
 * The class is stateless and thread-safe; searches on different threads do not see each other. A search costs one
 * decode and one encode of the content and one walk over the encoding, which stops once every reference is placed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceKind
 * @see FoundReference
 */
public final class References {

    /**
     * The search running on the current thread, bound only while {@link #find(Codec, JsonNode)} encodes.
     */
    private static final ScopedValue<Search> SEARCH = ScopedValue.newInstance();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private References() {
    }

    /**
     * Finds the references in content.
     *
     * @param codec   the codec of the content, such as a document type's codec, a head codec or a part kind's codec
     * @param content the content, in the codec's current data version
     * @return the references in encoding order, or the codec's error if the content does not decode or its value does
     *         not encode again
     * @throws NullPointerException if {@code codec} or {@code content} is {@code null}
     */
    @NotNull
    public static DataResult<List<FoundReference>> find(@NotNull final Codec<?> codec,
                                                        @NotNull final JsonNode content) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(content, "content");
        return search(codec, content);
    }

    /**
     * Decodes content and encodes its value again while a search records the marked values.
     *
     * @param <A>     the value type
     * @param codec   the codec
     * @param content the content
     * @return the references, or the codec's error
     */
    @NotNull
    private static <A> DataResult<List<FoundReference>> search(@NotNull final Codec<A> codec,
                                                               @NotNull final JsonNode content) {
        final DataResult<A> decoded = codec.parse(JsonNodeOps.INSTANCE, content);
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
     * Records the encoding of a value a marked codec encoded, if a search runs on the current thread.
     *
     * <p>The encoding is returned as a node of its own, never shared with another place, so the search can find its
     * place by identity; Jackson shares small numbers, booleans and the empty text between places otherwise.
     *
     * @param kind     the reference's kind
     * @param target   the target's id
     * @param revision the pinned revision, or {@code null}
     * @param encoded  what the marked codec's delegate encoded
     * @return the node to put in the encoding: {@code encoded} itself when no search runs or it is no JSON node, else
     *         an equal node of its own
     */
    @NotNull
    static Object record(@NotNull final ReferenceKind kind,
                         @NotNull final String target,
                         @Nullable final Integer revision,
                         @NotNull final Object encoded) {
        if (!SEARCH.isBound() || !(encoded instanceof final JsonNode json)) {
            return encoded;
        }
        final JsonNode own = own(json);
        SEARCH.get().add(kind, target, revision, own);
        return own;
    }

    /**
     * Tells whether a search runs on the current thread.
     *
     * @return {@code true} while {@link #find(Codec, JsonNode)} encodes on this thread
     */
    static boolean searching() {
        return SEARCH.isBound();
    }

    /**
     * Returns a node equal to the given one that no other place shares: a new container with the same children, or
     * a new scalar of the same value.
     *
     * @param node the node
     * @return the new node
     */
    @NotNull
    static JsonNode own(@NotNull final JsonNode node) {
        if (node instanceof final ObjectNode object) {
            final ObjectNode copy = JsonNodeFactory.instance.objectNode();
            object.properties().forEach(property -> copy.set(property.getKey(), property.getValue()));
            return copy;
        }
        if (node instanceof final ArrayNode array) {
            final ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            array.values().forEach(copy::add);
            return copy;
        }
        return switch (node) {
            case final IntNode number -> new IntNode(number.intValue());
            case final LongNode number -> new LongNode(number.longValue());
            case final ShortNode number -> new ShortNode(number.shortValue());
            case final DoubleNode number -> new DoubleNode(number.doubleValue());
            case final FloatNode number -> new FloatNode(number.floatValue());
            case final DecimalNode number -> new DecimalNode(number.decimalValue());
            case final BigIntegerNode number -> new BigIntegerNode(number.bigIntegerValue());
            case final StringNode text -> new StringNode(text.stringValue());
            case final BinaryNode binary -> new BinaryNode(binary.binaryValue());
            case final BooleanNode bool -> new OwnBoolean(bool.booleanValue());
            case final NullNode empty -> new OwnNull();
            default -> node;
        };
    }

    /**
     * Escapes a property name for a JSON Pointer.
     *
     * @param name the property name
     * @return the name with {@code ~} written as {@code ~0} and {@code /} as {@code ~1}
     */
    @NotNull
    @Contract(pure = true)
    static String escape(@NotNull final String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }

    /**
     * A boolean node of its own, since Jackson keeps only two shared ones.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OwnBoolean extends BooleanNode {

        /**
         * The serial version, as for every node.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the node.
         *
         * @param value the value
         */
        OwnBoolean(final boolean value) {
            super(value);
        }
    }

    /**
     * A null node of its own, since Jackson keeps only one shared one.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OwnNull extends NullNode {

        /**
         * The serial version, as for every node.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the node.
         */
        OwnNull() {
        }
    }

    /**
     * The values marked codecs encoded during one search.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Search {

        /**
         * The recorded values in encoding order.
         */
        @NotNull
        private final List<Hit> hits = new ArrayList<>();

        /**
         * The recorded nodes, which are all distinct.
         */
        @NotNull
        private final IdentityHashMap<JsonNode, Hit> byNode = new IdentityHashMap<>();

        /**
         * Creates an empty search.
         */
        Search() {
        }

        /**
         * Records an encoded value.
         *
         * @param kind     the reference's kind
         * @param target   the target's id
         * @param revision the pinned revision, or {@code null}
         * @param node     the value's own encoding
         */
        void add(@NotNull final ReferenceKind kind,
                 @NotNull final String target,
                 @Nullable final Integer revision,
                 @NotNull final JsonNode node) {
            final Hit hit = new Hit(kind.id(), target, revision, node);
            this.hits.add(hit);
            this.byNode.put(node, hit);
        }

        /**
         * Returns the recorded values that are part of the final encoding, with their places.
         *
         * <p>A value encoded in an alternative that failed is not part of the encoding and is left out. The walk
         * keeps each place as a link to its parent's place and spells out a pointer only for a recorded node.
         *
         * @param encoding the final encoding
         * @return the references in encoding order
         */
        @NotNull
        @Unmodifiable
        List<FoundReference> found(@NotNull final JsonNode encoding) {
            if (this.hits.isEmpty()) {
                return List.of();
            }
            final IdentityHashMap<JsonNode, String> paths = new IdentityHashMap<>();
            final Deque<Place> open = new ArrayDeque<>();
            open.push(new Place(null, "", encoding));
            while (!open.isEmpty() && paths.size() < this.byNode.size()) {
                final Place place = open.pop();
                final JsonNode node = place.node();
                if (this.byNode.containsKey(node)) {
                    paths.put(node, place.pointer());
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
            final List<FoundReference> found = new ArrayList<>(this.hits.size());
            for (final Hit hit : this.hits) {
                final String path = paths.get(hit.node());
                if (path != null) {
                    found.add(new FoundReference(hit.kind(), hit.target(), hit.revision(), path));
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

    /**
     * One recorded value.
     *
     * @param kind     the kind's id
     * @param target   the target's id
     * @param revision the pinned revision, or {@code null}
     * @param node     its own encoding
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Hit(@NotNull String kind, @NotNull String target, @Nullable Integer revision,
                       @NotNull JsonNode node) {
    }
}
