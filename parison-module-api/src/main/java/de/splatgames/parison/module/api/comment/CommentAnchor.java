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

package de.splatgames.parison.module.api.comment;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Where in a document a comment points: the typed, versioned place a module lets people pin comments to, such as a
 * region of a map or an entry of a table.
 *
 * <p>Every document can carry comments; a comment without an anchor is about the whole document. A module that owns a
 * document type lets people pin comments to a place inside its documents by declaring an anchor for the type with
 * {@link DocumentSpec#comments(CommentAnchor)}. The anchor is a payload type of the module's own, declared with
 * {@link ModuleSpec#payload ModuleSpec.payload}, so its data has a data version and fixes like any document:
 * {@snippet lang=java id=declareCommentAnchor :
 * module.payload(SpawnArea.TYPE, SpawnArea.CURRENT, new SpawnAreaData());
 * module.document(MAP)
 *         .data(TilemapData.CURRENT, new TilemapData())
 *         .initial(SpawnMap::empty)
 *         .format(new SpawnListFormat())
 *         .comments(SpawnArea.ANCHOR);
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A comment's anchor is stored in the payload's form, {@code {"$payload": "<type>", "version": <n>, "data":
 *       ...}}, the same form {@link ContributedPayload#CODEC} reads and writes; the REST API takes and returns it so.
 *       </li>
 *   <li>When a comment is created or its anchor is read, the server brings the payload to the type's current data
 *       version with the module's fixes, then decodes the data with {@link #codec()}. A new comment whose anchor names
 *       another type, is newer than the module, or does not decode is refused with the codec's message; an anchor
 *       already stored that no longer decodes is returned as it is stored.</li>
 *   <li>The codec is the only check: limits on the anchor's size and shape belong in it. The server also refuses an
 *       anchor larger than 256 KiB as JSON text.</li>
 *   <li>The anchor belongs to the comment's thread: replies carry none, and an edit never changes it.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe as far as the codec is.
 *
 * @param <A> the Java type of the anchor's data
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentSpec#comments(CommentAnchor)
 */
public final class CommentAnchor<A> {

    /**
     * The payload type the anchor is stored as.
     */
    @NotNull
    private final PayloadType type;

    /**
     * The codec of the anchor's data in the type's current data version.
     */
    @NotNull
    private final Codec<A> codec;

    /**
     * Creates an anchor.
     *
     * @param type  the payload type
     * @param codec the codec of the data
     */
    private CommentAnchor(@NotNull final PayloadType type, @NotNull final Codec<A> codec) {
        this.type = type;
        this.codec = codec;
    }

    /**
     * Returns the anchor stored as a payload type, its data read and checked by a codec.
     *
     * @param <A>   the Java type of the anchor's data
     * @param type  the payload type, one the declaring module declares itself
     * @param codec the codec of the data in the payload type's current data version
     * @return the anchor
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <A> CommentAnchor<A> of(@NotNull final PayloadType type, @NotNull final Codec<A> codec) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(codec, "codec");
        return new CommentAnchor<>(type, codec);
    }

    /**
     * Returns the payload type the anchor is stored as.
     *
     * @return the type
     */
    @NotNull
    public PayloadType type() {
        return this.type;
    }

    /**
     * Returns the codec of the anchor's data.
     *
     * @return the codec of the data in the payload type's current data version
     */
    @NotNull
    public Codec<A> codec() {
        return this.codec;
    }

    /**
     * Returns the stored form of an anchor, as a comment carries it.
     *
     * @param version the data version {@code value} is in, the payload type's current one
     * @param value   the anchor's data
     * @return the payload
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the codec cannot encode the value, or {@code version} is not positive
     */
    @NotNull
    @Contract("_, _ -> new")
    public ContributedPayload payload(@NotNull final DataVersion version, @NotNull final A value) {
        return ContributedPayload.of(this.type, version, this.codec, value);
    }

    /**
     * Reads the data of a stored anchor.
     *
     * <p>Check the payload's {@linkplain ContributedPayload#version() version} first, as with any payload: one in the
     * type's current version is one the server migrated, any other one it could not.
     *
     * @param payload the stored anchor
     * @return the data, or an error when the payload is of another type or does not decode
     * @throws NullPointerException if {@code payload} is {@code null}
     */
    @NotNull
    public DataResult<A> read(@NotNull final ContributedPayload payload) {
        Objects.requireNonNull(payload, "payload");
        if (!payload.type().equals(this.type)) {
            return DataResult.error("The anchor is of type " + payload.type() + ", not " + this.type);
        }
        return payload.read(this.codec);
    }

    /**
     * Describes the anchor by its type.
     *
     * @return for example {@code CommentAnchor[core.map:region]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CommentAnchor[" + this.type + "]";
    }
}
