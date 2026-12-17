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


package de.splatgames.parison.server.content.reference.service;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.payload.internal.PayloadSearch;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Finds and re-points the references inside the payloads other modules keep in a document.
 *
 * <h2>Rows of a payload</h2>
 * A payload is found where the host's codec decodes it ({@link PayloadSearch}). When its contributor can read it, in
 * its current data version or after the contributor's fixes in memory, its references are what the contributor's
 * codec finds in its data ({@link References#find}), and so are those of the payloads inside it. When the contributor
 * cannot read it (not installed, a payload newer than the contributor, or a codec or fix that fails), the rows the
 * payload had last stay: they are found by the payload's place, type and data, and follow the payload when the host
 * moved it. A payload without such rows, such as one an import brought or one whose contributor found none, gets a
 * row for each map of the core's encoding of a file or document reference in its data (see
 * {@link ReferenceRemap#byShape(JsonNode)}), so a file it uses is guarded until its contributor reads it; a map that
 * only looks like a reference is guarded as well, which errs on the side of keeping files.
 *
 * <h2>Paths</h2>
 * A payload's row has the path {@code <payload>/$payload=<type>#<digest>/data<inner>}: the JSON Pointer of the
 * payload's map in the host's content, a segment that names the payload's type and a digest of its data, and the
 * pointer of the reference inside the data. The first segment is the host's, as for any other row, so a row of a
 * payload on an object of a bucket belongs to that object. {@link #typeOf(String)} reads the type back for "used in",
 * and {@link #pointerOf(String)} gives the plain JSON Pointer into the host's content.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PayloadRows {

    /**
     * The start of the path segment that names a payload's type.
     */
    static final String MARKER = "$payload=";

    /**
     * The separator of the type and the digest in that segment.
     */
    static final char DIGEST_SEPARATOR = '#';

    /**
     * How deep payloads inside payloads are searched.
     */
    static final int MAX_DEPTH = 4;

    /**
     * The path from a payload's map to its data.
     */
    private static final String DATA = "/" + ContributedPayload.DATA_FIELD;

    /**
     * Logs payloads whose contributor cannot read them.
     */
    private static final Logger LOG = LoggerFactory.getLogger(PayloadRows.class);

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private PayloadRows() {
    }

    /**
     * Reads payloads for their contributors.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Contributors {

        /**
         * Reads a payload as its contributor does.
         *
         * @param payload the payload as stored
         * @return the contributor's codec with the data in its current data version, or {@code null} if no installed
         *         module can read the payload
         */
        @Nullable
        Reading read(@NotNull final ContributedPayload payload);
    }

    /**
     * A payload as its contributor reads it.
     *
     * @param codec    the contributor's codec of the current data version
     * @param data     the data in that version
     * @param migrated whether the data was brought to that version in memory, so it differs from what is stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Reading(@NotNull Codec<?> codec, @NotNull JsonNode data, boolean migrated) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException if a part is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Reading {
            Objects.requireNonNull(codec, "codec");
            Objects.requireNonNull(data, "data");
        }
    }

    /**
     * Finds the rows of the payloads in one piece of content.
     *
     * @param partKey      the part key the rows get
     * @param codec        the host's codec of the piece
     * @param content      the piece
     * @param contributors reads payloads
     * @param previous     the rows the piece has now, asked only when a payload cannot be read
     * @return the rows of the payloads; none if the piece does not decode
     */
    @NotNull
    static List<ReferenceStore.Row> rows(@NotNull final String partKey,
                                         @NotNull final Codec<?> codec,
                                         @NotNull final JsonNode content,
                                         @NotNull final Contributors contributors,
                                         @NotNull final Supplier<List<ReferenceStore.Row>> previous) {
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        final Supplier<List<ReferenceStore.Row>> once = once(() -> previous.get().stream()
                .filter(row -> row.partKey().equals(partKey)).toList());
        collect(partKey, codec, content, "", contributors, once, rows, 0);
        return rows;
    }

    /**
     * Finds the rows of the payloads in one piece, and of the payloads inside them.
     *
     * @param partKey      the part key the rows get
     * @param codec        the codec of the piece
     * @param content      the piece
     * @param prefix       the path of the piece in the stored content
     * @param contributors reads payloads
     * @param previous     the rows of the part now
     * @param rows         receives the rows
     * @param depth        how many payloads the piece is inside
     */
    private static void collect(@NotNull final String partKey,
                                @NotNull final Codec<?> codec,
                                @NotNull final JsonNode content,
                                @NotNull final String prefix,
                                @NotNull final Contributors contributors,
                                @NotNull final Supplier<List<ReferenceStore.Row>> previous,
                                @NotNull final List<ReferenceStore.Row> rows,
                                final int depth) {
        final DataResult<List<PayloadSearch.Found>> found = PayloadSearch.find(codec, content);
        if (found.isError()) {
            return;
        }
        final List<PayloadSearch.Found> unread = new ArrayList<>();
        for (final PayloadSearch.Found payload : found.result().orElseThrow()) {
            final String base = prefix + segmentOf(payload);
            if (!read(partKey, payload.payload(), base, contributors, previous, rows, depth)) {
                unread.add(payload);
            }
        }
        if (!unread.isEmpty()) {
            keepLast(partKey, prefix, unread, previous.get(), rows);
        }
    }

    /**
     * Adds the rows of one payload as its contributor reads it.
     *
     * @param partKey      the part key the rows get
     * @param payload      the payload
     * @param base         the path of the payload's data
     * @param contributors reads payloads
     * @param previous     the rows of the part now
     * @param rows         receives the rows
     * @param depth        how many payloads the payload is inside
     * @return {@code true} if the contributor read it, {@code false} if its last rows have to stay
     */
    private static boolean read(@NotNull final String partKey,
                                @NotNull final ContributedPayload payload,
                                @NotNull final String base,
                                @NotNull final Contributors contributors,
                                @NotNull final Supplier<List<ReferenceStore.Row>> previous,
                                @NotNull final List<ReferenceStore.Row> rows,
                                final int depth) {
        final Reading reading;
        final DataResult<List<FoundReference>> found;
        try {
            reading = contributors.read(payload);
            if (reading == null) {
                return false;
            }
            found = References.find(reading.codec(), reading.data());
        } catch (final RuntimeException | LinkageError failure) {
            LOG.warn("The module {} failed to read a payload of type {}; its references are kept as they were",
                    payload.type().module(), payload.type(), failure);
            return false;
        }
        if (found.isError()) {
            LOG.warn("The module {} does not decode a payload of type {}: {}; its references are kept as they were",
                    payload.type().module(), payload.type(), found.error().orElse(""));
            return false;
        }
        for (final FoundReference reference : found.result().orElseThrow()) {
            if (ReferenceIndex.isUse(reference)) {
                rows.add(new ReferenceStore.Row(partKey, base + reference.path(), reference.kind(),
                        reference.target(), reference.revision()));
            }
        }
        if (depth + 1 < MAX_DEPTH) {
            collect(partKey, reading.codec(), reading.data(), base, contributors, previous, rows, depth + 1);
        }
        return true;
    }

    /**
     * Keeps the last rows of the payloads no contributor read, at their places now. A payload's last rows are found
     * by its type and data wherever they were, so they follow the payload when the host moved it, or moved a payload
     * it is inside; a payload without such rows gets the rows of its data's reference maps.
     *
     * @param partKey  the part key the rows get
     * @param prefix   the path of the piece the payloads are in
     * @param unread   the payloads
     * @param previous the rows of the part now
     * @param rows     receives the rows
     */
    private static void keepLast(@NotNull final String partKey,
                                 @NotNull final String prefix,
                                 @NotNull final List<PayloadSearch.Found> unread,
                                 @NotNull final List<ReferenceStore.Row> previous,
                                 @NotNull final List<ReferenceStore.Row> rows) {
        for (final PayloadSearch.Found payload : unread) {
            final String segment = segmentOf(payload);
            final String base = prefix + segment;
            final String group = group(segment.substring(segment.indexOf("/" + MARKER)), previous);
            if (group == null) {
                shapeRows(partKey, base, payload.payload().data(), rows);
                continue;
            }
            for (final ReferenceStore.Row row : previous) {
                if (row.path().startsWith(group + "/") || row.path().equals(group)) {
                    rows.add(new ReferenceStore.Row(partKey, base + row.path().substring(group.length()),
                            row.kind(), row.target(), row.revision()));
                }
            }
        }
    }

    /**
     * Finds where the last rows of a payload were: the path of the first row that is inside a payload of the same type
     * and data, up to that payload's data. Payloads of equal type and data have equal rows, so which one it is does
     * not matter.
     *
     * @param identity the payload's type and digest segment followed by its data segment
     * @param previous the rows of the part now
     * @return the path of the payload's data then, or {@code null} if no row is inside such a payload
     */
    @Nullable
    static String group(@NotNull final String identity, @NotNull final List<ReferenceStore.Row> previous) {
        for (final ReferenceStore.Row row : previous) {
            final String path = row.path();
            int at = path.indexOf(identity);
            while (at >= 0) {
                final int end = at + identity.length();
                if (end == path.length() || path.charAt(end) == '/') {
                    return path.substring(0, end);
                }
                at = path.indexOf(identity, at + 1);
            }
        }
        return null;
    }

    /**
     * Adds a row for each map of the core's encoding of a file or document reference in a payload's data.
     *
     * @param partKey the part key the rows get
     * @param base    the path of the data
     * @param data    the data
     * @param rows    receives the rows
     */
    private static void shapeRows(@NotNull final String partKey,
                                  @NotNull final String base,
                                  @NotNull final JsonNode data,
                                  @NotNull final List<ReferenceStore.Row> rows) {
        final List<Map.Entry<String, JsonNode>> open = new ArrayList<>();
        open.add(Map.entry("", data));
        while (!open.isEmpty()) {
            final Map.Entry<String, JsonNode> next = open.removeLast();
            final JsonNode node = next.getValue();
            if (node instanceof final ObjectNode object) {
                final String file = ReferenceRemap.fileShape(object);
                if (file != null) {
                    final JsonNode pin = object.get(AssetRef.REVISION_FIELD);
                    rows.add(new ReferenceStore.Row(partKey, base + next.getKey(), ReferenceKind.ASSET.id(), file,
                            pin == null ? null : pin.intValue()));
                    continue;
                }
                final String document = ReferenceRemap.documentShape(object);
                if (document != null) {
                    rows.add(new ReferenceStore.Row(partKey, base + next.getKey(), ReferenceKind.DOCUMENT.id(),
                            document, null));
                    continue;
                }
                for (final Map.Entry<String, JsonNode> property : object.properties()) {
                    open.add(Map.entry(next.getKey() + "/" + escape(property.getKey()), property.getValue()));
                }
            } else if (node.isArray()) {
                for (int index = 0; index < node.size(); index++) {
                    open.add(Map.entry(next.getKey() + "/" + index, node.get(index)));
                }
            }
        }
    }

    /**
     * Re-points the references inside the payloads of one piece of content, in place: through the contributor's
     * codec when it reads the payload in its current data version, else by the form of the data's values
     * ({@link ReferenceRemap#byShape(JsonNode)}).
     *
     * <p>A payload the contributor reads only after a migration is re-pointed by form as well, so the stored
     * data keeps its version; it is migrated when it is saved in a project that uses the contributor.
     *
     * @param piece        the piece, a copy the caller owns
     * @param codec        the host's codec of the piece
     * @param contributors reads payloads
     * @param remap        the new ids
     * @return {@code true} if a reference changed
     */
    static boolean remap(@NotNull final JsonNode piece,
                         @NotNull final Codec<?> codec,
                         @NotNull final Contributors contributors,
                         @NotNull final ReferenceRemap remap) {
        return remap(piece, codec, contributors, remap, 0);
    }

    /**
     * Re-points the payloads of one piece and of the payloads inside them.
     *
     * @param piece        the piece
     * @param codec        its codec
     * @param contributors reads payloads
     * @param remap        the new ids
     * @param depth        how many payloads the piece is inside
     * @return {@code true} if a reference changed
     */
    private static boolean remap(@NotNull final JsonNode piece,
                                 @NotNull final Codec<?> codec,
                                 @NotNull final Contributors contributors,
                                 @NotNull final ReferenceRemap remap,
                                 final int depth) {
        final DataResult<List<PayloadSearch.Found>> found = PayloadSearch.find(codec, piece);
        if (found.isError()) {
            return false;
        }
        boolean changed = false;
        for (final PayloadSearch.Found payload : found.result().orElseThrow()) {
            final JsonNode map = payload.path().isEmpty() ? piece : piece.at(payload.path());
            final JsonNode data = map.get(ContributedPayload.DATA_FIELD);
            if (data == null) {
                continue;
            }
            Reading reading;
            try {
                reading = contributors.read(payload.payload());
                if (reading != null && (reading.migrated()
                        || References.find(reading.codec(), data).isError())) {
                    reading = null;
                }
            } catch (final RuntimeException | LinkageError failure) {
                reading = null;
            }
            if (reading == null) {
                changed |= remap.byShape(data);
                continue;
            }
            changed |= remap.viaCodec(data, reading.codec());
            if (depth + 1 < MAX_DEPTH) {
                changed |= remap(data, reading.codec(), contributors, remap, depth + 1);
            }
        }
        return changed;
    }

    /**
     * Returns the type of the payload a row's path is inside.
     *
     * @param path the row's path
     * @return the type of the outermost payload, or {@code null} if the row is the host's own
     */
    @Nullable
    static PayloadType typeOf(@NotNull final String path) {
        final int marker = path.indexOf("/" + MARKER);
        if (marker < 0) {
            return null;
        }
        final int start = marker + 1 + MARKER.length();
        final int end = path.indexOf(DIGEST_SEPARATOR, start);
        return end < 0 ? null : PayloadType.parse(path.substring(start, end));
    }

    /**
     * Returns the plain JSON Pointer of a row's place in the stored content, without the segments that name payloads.
     *
     * @param path the row's path
     * @return the pointer
     */
    @NotNull
    static String pointerOf(@NotNull final String path) {
        final StringBuilder pointer = new StringBuilder(path.length());
        int at = 0;
        while (at < path.length()) {
            int next = path.indexOf('/', at + 1);
            if (next < 0) {
                next = path.length();
            }
            final String segment = path.substring(at, next);
            if (!segment.startsWith("/" + MARKER)) {
                pointer.append(segment);
            }
            at = next;
        }
        return pointer.toString();
    }

    /**
     * Returns the path segments of a payload: its place, its type and digest, and its data.
     *
     * @param payload the payload
     * @return such as {@code /items/0/aspects/1/$payload=acme.npc:spot#3fa9c2d1e07b4a56/data}
     */
    @NotNull
    private static String segmentOf(@NotNull final PayloadSearch.Found payload) {
        return payload.path() + "/" + MARKER + payload.payload().type().id() + DIGEST_SEPARATOR
                + digest(payload.payload()) + DATA;
    }

    /**
     * Returns a digest of a payload's version and data, which tells the payload's rows apart from those of another
     * payload of its type.
     *
     * @param payload the payload
     * @return sixteen hex digits
     */
    @NotNull
    static String digest(@NotNull final ContributedPayload payload) {
        try {
            final MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update((payload.version().getVersion() + ":").getBytes(StandardCharsets.UTF_8));
            sha.update(payload.data().toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sha.digest(), 0, 8);
        } catch (final NoSuchAlgorithmException missing) {
            throw new IllegalStateException("Every Java runtime has SHA-256", missing);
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
     * Returns a supplier that asks another once, on its first call, and answers the same value from then on.
     *
     * @param <T>    the value type
     * @param source the supplier asked once
     * @return the supplier; not thread-safe
     */
    @NotNull
    static <T> Supplier<T> once(@NotNull final Supplier<T> source) {
        return new Once<>(Objects.requireNonNull(source, "source"));
    }

    /**
     * A supplier that asks another once.
     *
     * @param <T> the value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Once<T> implements Supplier<T> {

        /**
         * The supplier asked once.
         */
        @NotNull
        private final Supplier<T> source;

        /**
         * Whether the source was asked.
         */
        private boolean asked;

        /**
         * What the source answered.
         */
        @Nullable
        private T value;

        /**
         * Creates the supplier.
         *
         * @param source the supplier asked once
         */
        Once(@NotNull final Supplier<T> source) {
            this.source = source;
        }

        /**
         * Returns the source's value, asking it on the first call.
         *
         * @return the value
         */
        @Nullable
        @Override
        public T get() {
            if (!this.asked) {
                this.value = this.source.get();
                this.asked = true;
            }
            return this.value;
        }
    }
}
