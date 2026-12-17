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
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A codec whose values count as references of one kind.
 *
 * <p>It delegates encoding and decoding to the codec it marks. After a successful decode it checks the value's target
 * id, refusing the value if the id is blank or too long. While {@link References#find} runs on the current thread,
 * each value it encodes is handed to the running search with its encoding, which the search then looks for in the
 * final encoding of the content; a value encoded only in an alternative that failed never reaches that encoding.
 *
 * @param <A> the value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkedCodec<A> implements Codec<A> {

    /**
     * The kind of the references.
     */
    @NotNull
    private final ReferenceKind kind;

    /**
     * The codec of the reference value.
     */
    @NotNull
    private final Codec<A> delegate;

    /**
     * Gives the id of the thing a value points at.
     */
    @NotNull
    private final Function<? super A, String> target;

    /**
     * Gives the revision a value pins, or {@code null} for none.
     */
    @NotNull
    private final Function<? super A, Integer> revision;

    /**
     * Creates the codec.
     *
     * @param kind     the kind of the references
     * @param delegate the codec of the reference value
     * @param target   gives the id of the thing a value points at
     * @param revision gives the revision a value pins, or {@code null} for none
     */
    MarkedCodec(@NotNull final ReferenceKind kind,
                @NotNull final Codec<A> delegate,
                @NotNull final Function<? super A, String> target,
                @NotNull final Function<? super A, Integer> revision) {
        this.kind = kind;
        this.delegate = delegate;
        this.target = target;
        this.revision = revision;
    }

    /**
     * Encodes a value with the marked codec and records it for a running search.
     *
     * @param <T>    the data representation
     * @param input  the value
     * @param ops    the operations of the data representation
     * @param prefix passed on
     * @return the marked codec's result, during a search as an encoding of its own; an error if the value's target id
     *         cannot be named, is blank or is too long
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final A input, @NotNull final DynamicOps<T> ops, @NotNull final T prefix) {
        final DataResult<T> encoded = this.delegate.encode(input, ops, prefix);
        if (encoded.isError() || !References.searching()) {
            return encoded;
        }
        final String id;
        final Integer pinned;
        try {
            id = this.target.apply(input);
            pinned = this.revision.apply(input);
        } catch (final RuntimeException exception) {
            return DataResult.error("The " + this.kind.id() + " reference cannot name its target: "
                    + exception.getMessage());
        }
        final String problem = ReferenceKind.targetProblem(id);
        if (problem != null) {
            return DataResult.error("Invalid " + this.kind.id() + " reference: " + problem);
        }
        return encoded.map(node -> cast(References.record(this.kind, id, pinned, node)));
    }

    /**
     * Decodes a value with the marked codec and checks its target id.
     *
     * @param <T>   the data representation
     * @param ops   the operations of the data representation
     * @param input the encoded value
     * @return the marked codec's result, or an error if the value's target id cannot be named, is blank or is too long
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<A, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        final DataResult<Pair<A, T>> decoded = this.delegate.decode(ops, input);
        if (decoded.isError()) {
            return decoded;
        }
        final String problem = this.problemOf(decoded.result().orElseThrow().first());
        return problem == null ? decoded : DataResult.error(problem);
    }

    /**
     * Describes what is wrong with a value's target id.
     *
     * @param value the value
     * @return the problem as a sentence, or {@code null} if the target id is valid
     */
    @Nullable
    private String problemOf(@NotNull final A value) {
        final String id;
        try {
            id = this.target.apply(value);
        } catch (final RuntimeException exception) {
            return "The " + this.kind.id() + " reference cannot name its target: " + exception.getMessage();
        }
        final String problem = ReferenceKind.targetProblem(id);
        return problem == null ? null : "Invalid " + this.kind.id() + " reference: " + problem;
    }

    /**
     * Narrows the node a search hands back to the representation's type, which it has: the search returns either the
     * node it was given or an equal JSON node, and it searches only JSON nodes.
     *
     * @param <T>  the data representation
     * @param node the node
     * @return the same node, typed
     */
    @NotNull
    @SuppressWarnings({"unchecked", "TypeParameterUnusedInFormals"})
    private static <T> T cast(@NotNull final Object node) {
        return (T) node;
    }

    /**
     * Describes the codec by its kind.
     *
     * @return for example {@code MarkedCodec[asset]}
     */
    @NotNull
    @Override
    public String toString() {
        return "MarkedCodec[" + this.kind.id() + "]";
    }
}
