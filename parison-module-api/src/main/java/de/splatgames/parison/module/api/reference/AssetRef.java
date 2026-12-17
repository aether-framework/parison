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
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Points at a file of the project's tree, by the file's id, from a module's record.
 *
 * <p>A reference names the file, not its bytes: when someone replaces the file with a new revision, every document
 * that points at it shows the new content, and renaming or moving the file changes nothing in those documents. A
 * module that needs one frozen state, such as a screenshot in a release note, pins a revision with
 * {@link #pinned(UUID, int)}.
 *
 * <h2>Usage</h2>
 * Use the type as a component of a record. Its {@link #CODEC} is picked up by
 * {@link RecordCodecs} and is marked with {@link ReferenceKind#ASSET}, so the core finds every file a document uses
 * whenever it stores the document, with no further code:
 * {@snippet lang=java id=assetRefRecord :
 * public record Tileset(String name, int tileWidth, int tileHeight, AssetRef image, Optional<AssetRef> preview) {
 *     public static final Codec<Tileset> CODEC = RecordCodecs.derive(Tileset.class);
 * }
 * }
 *
 * <h2>Encoding</h2>
 * A reference is a map with the file's id as text under {@code asset} and, only when pinned, the revision number under
 * {@code revision}: {@code {"asset":"0193f0c4-…"}} or {@code {"asset":"0193f0c4-…","revision":3}}. Decoding refuses a
 * missing or malformed id and a revision below 1, and ignores other fields.
 *
 * <h2>What the core guarantees</h2>
 * <ul>
 *   <li>Deleting a file that a document uses is refused with the list of those documents the person sees, unless an
 *       owner or administrator forces it; the reference then points at nothing.</li>
 *   <li>A reference never grants access. A file the reader may not see answers exactly like a missing one, so a
 *       document may hold a reference that its reader cannot follow.</li>
 *   <li>Nothing checks that the file exists when a document is saved: imports and undone deletions bring documents
 *       back before or without their files.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param asset    the file's id
 * @param revision the pinned revision, at least 1, or {@code null} to follow the file's current revision
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceKind#ASSET
 */
public record AssetRef(@NotNull UUID asset, @Nullable Integer revision) {

    /**
     * The field of the encoded map that holds the file's id.
     */
    public static final String ASSET_FIELD = "asset";

    /**
     * The field of the encoded map that holds the pinned revision.
     */
    public static final String REVISION_FIELD = "revision";

    /**
     * Encodes and decodes references as described on {@link AssetRef}, marked as references to files.
     */
    public static final Codec<AssetRef> CODEC = new MarkedCodec<>(ReferenceKind.ASSET, new Plain(),
            ref -> ref.asset().toString(), AssetRef::revision);

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code asset} is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AssetRef {
        Objects.requireNonNull(asset, "asset");
        if (revision != null && revision < 1) {
            throw new IllegalArgumentException("A pinned revision is at least 1, not " + revision);
        }
    }

    /**
     * Returns a reference that follows the file's current revision.
     *
     * @param asset the file's id
     * @return the reference
     * @throws NullPointerException if {@code asset} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static AssetRef of(@NotNull final UUID asset) {
        return new AssetRef(asset, null);
    }

    /**
     * Returns a reference to one revision of a file.
     *
     * @param asset    the file's id
     * @param revision the revision number, at least 1
     * @return the reference
     * @throws NullPointerException     if {@code asset} is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below 1
     */
    @NotNull
    @Contract("_, _ -> new")
    public static AssetRef pinned(@NotNull final UUID asset, final int revision) {
        return new AssetRef(asset, revision);
    }

    /**
     * Tells whether the reference pins a revision.
     *
     * @return {@code true} if it shows one revision, {@code false} if it follows the current one
     */
    @Contract(pure = true)
    public boolean isPinned() {
        return this.revision != null;
    }

    /**
     * The encoding of a reference, before it is marked.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Plain implements Codec<AssetRef> {

        /**
         * Creates the codec.
         */
        Plain() {
        }

        /**
         * Encodes a reference as a map.
         *
         * @param <T>    the data representation
         * @param input  the reference
         * @param ops    the operations of the data representation
         * @param prefix ignored, as for every complete value
         * @return the map
         */
        @NotNull
        @Override
        public <T> DataResult<T> encode(@NotNull final AssetRef input,
                                        @NotNull final DynamicOps<T> ops,
                                        @NotNull final T prefix) {
            final DataResult<T> asset = ops.mergeToMap(ops.emptyMap(), ops.createString(ASSET_FIELD),
                    ops.createString(input.asset().toString()));
            final Integer pinned = input.revision();
            if (pinned == null) {
                return asset;
            }
            return asset.flatMap(map -> ops.mergeToMap(map, ops.createString(REVISION_FIELD),
                    ops.createInt(pinned)));
        }

        /**
         * Decodes a reference from a map.
         *
         * @param <T>   the data representation
         * @param ops   the operations of the data representation
         * @param input the map
         * @return the reference, or an error naming what is missing or malformed
         */
        @NotNull
        @Override
        public <T> DataResult<Pair<AssetRef, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
            if (!ops.isMap(input)) {
                return DataResult.error("A file reference must be a map");
            }
            final T asset = ops.get(input, ASSET_FIELD);
            if (asset == null) {
                return DataResult.error("A file reference names its file in \"" + ASSET_FIELD + "\"");
            }
            final DataResult<String> text = Codecs.STRING.parse(ops, asset);
            if (text.isError()) {
                return DataResult.error("The file of a file reference is not text: " + text.error().orElse(""));
            }
            final UUID id;
            try {
                id = UUID.fromString(text.result().orElseThrow());
            } catch (final IllegalArgumentException exception) {
                return DataResult.error("The file of a file reference is not an id: " + text.result().orElseThrow());
            }
            final T revision = ops.get(input, REVISION_FIELD);
            if (revision == null) {
                return DataResult.success(Pair.of(new AssetRef(id, null), ops.empty()));
            }
            final DataResult<Integer> number = Codecs.INT.parse(ops, revision);
            if (number.isError() || number.result().orElseThrow() < 1) {
                return DataResult.error("The revision of a file reference is a whole number from 1 on");
            }
            return DataResult.success(Pair.of(new AssetRef(id, number.result().orElseThrow()), ops.empty()));
        }

        /**
         * Describes the codec.
         *
         * @return {@code AssetRef.CODEC}
         */
        @NotNull
        @Override
        public String toString() {
            return "AssetRef.CODEC";
        }
    }
}
