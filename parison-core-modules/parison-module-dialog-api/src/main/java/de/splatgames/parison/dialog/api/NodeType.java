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

package de.splatgames.parison.dialog.api;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * How one kind of node is stored: its name, the version of its data, and the Java type it is read as.
 *
 * <p>A module keeps one constant per kind of node. The kind itself ({@link NodeKind}), the module's payload
 * declaration and every export that reads the node use it:
 *
 * {@snippet lang=java id=typeOfSong :
 * NodeType<Song> type = NodeType.of(PayloadType.of(SongsModule.ID, "song"), 1, Song.class);
 * ContributedPayload stored = type.node(new Song("The old mill", true));
 * Optional<Song> read = type.read(stored);
 * }
 *
 * <p>A record is the usual form. Its components are the stored fields; a field it does not name is lost when the node
 * is made anew with {@link #node(Object)}, so a module that reads data of a newer version of itself keeps such fields
 * with a codec of its own.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param <D> what the node's data is read as
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NodeType<D> {

    /**
     * The payload type.
     */
    @NotNull
    private final PayloadType payload;

    /**
     * The current version of the data.
     */
    @NotNull
    private final DataVersion version;

    /**
     * The codec.
     */
    @NotNull
    private final Codec<D> codec;

    /**
     * The record whose components are the stored fields, or {@code null} if a codec was given.
     */
    @Nullable
    private final Class<?> data;

    /**
     * Creates a type.
     *
     * @param payload the payload type
     * @param version the current version of the data
     * @param codec   the codec
     * @param data    the record, or {@code null}
     */
    private NodeType(@NotNull final PayloadType payload, final int version, @NotNull final Codec<D> codec,
                     @Nullable final Class<?> data) {
        this.payload = Objects.requireNonNull(payload, "payload");
        this.version = new DataVersion(version);
        this.codec = Objects.requireNonNull(codec, "codec");
        this.data = data;
    }

    /**
     * Returns the type of a node whose data is a record.
     *
     * @param <R>     the record
     * @param payload the name, under the id of the module that brings the node
     * @param version the current version of the data; 1 for a new kind
     * @param data    the record, which {@link RecordCodecs} can read; it is public, and so is a class around it
     * @return the type
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is negative, a component has a type that cannot be
     *                                  stored, or the record is not public
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <R extends Record> NodeType<R> of(@NotNull final PayloadType payload, final int version,
                                                    @NotNull final Class<R> data) {
        return new NodeType<>(payload, version, RecordCodecs.derive(Objects.requireNonNull(data, "data")), data);
    }

    /**
     * Returns the type of a node whose data has its own codec.
     *
     * @param <D>     what the data is read as
     * @param payload the name, under the id of the module that brings the node
     * @param version the current version of the data; 1 for a new kind
     * @param codec   reads and writes the data, a JSON object
     * @return the type
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the version is negative
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <D> NodeType<D> of(@NotNull final PayloadType payload, final int version,
                                     @NotNull final Codec<D> codec) {
        return new NodeType<>(payload, version, codec, null);
    }

    /**
     * Returns the name the data is stored under.
     *
     * @return the payload type
     */
    @NotNull
    public PayloadType payload() {
        return this.payload;
    }

    /**
     * Returns the current version of the data.
     *
     * @return the version
     */
    @NotNull
    public DataVersion version() {
        return this.version;
    }

    /**
     * Returns the codec.
     *
     * @return the codec
     */
    @NotNull
    public Codec<D> codec() {
        return this.codec;
    }

    /**
     * Returns what a node of this kind holds.
     *
     * @param data the data
     * @return the payload, which a conversation stores
     * @throws NullPointerException     if {@code data} is {@code null}
     * @throws IllegalArgumentException if the codec cannot write the data
     */
    @NotNull
    public ContributedPayload node(@NotNull final D data) {
        return ContributedPayload.of(this.payload, this.version, this.codec, Objects.requireNonNull(data, "data"));
    }

    /**
     * Reads the data of a node.
     *
     * @param node the payload of any node
     * @return the data, or empty if the node is of another kind, of another version or malformed
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    public Optional<D> read(@NotNull final ContributedPayload node) {
        return Objects.requireNonNull(node, "node").type().equals(this.payload)
                ? node.read(this.version, this.codec) : Optional.empty();
    }

    /**
     * Returns the record whose components are the stored fields.
     *
     * @return the record, or empty if a codec was given
     */
    @NotNull
    Optional<Class<?>> data() {
        return Optional.ofNullable(this.data);
    }

    /**
     * Returns the name.
     *
     * @return the payload type's id
     */
    @NotNull
    @Override
    public String toString() {
        return this.payload.id();
    }
}
