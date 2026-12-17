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

package de.splatgames.parison.module.api.format;

import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The memory the formats of one import or one export may fill with what they decode from their files, shared by every
 * document of it.
 *
 * <p>A file can say far more than it holds: a few hundred kilobytes of compressed tile data can claim gigabytes of
 * cells, and an import reads every document before it stores any. A format that expands what it reads claims the
 * bytes it is about to allocate with {@link #claim(long)} first, and refuses the file when the claim fails, so a
 * crafted upload ends as an error on its document instead of exhausting the server's memory. Formats whose content is
 * no larger than their files need not claim anything.
 *
 * <p>Parison gives every document of one import or export the same budget of {@value #MAX_BYTES} bytes; a context
 * from {@link FormatContext#of} or a {@link FormatFixture} has a budget of its own of that size.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatContext#decoding()
 */
public final class DecodeBudget {

    /**
     * The bytes the formats of one import or export may decode together: 1 GiB.
     */
    public static final long MAX_BYTES = 1L << 30;

    /**
     * The bytes left.
     */
    @NotNull
    private final AtomicLong left;

    /**
     * Creates a budget.
     *
     * @param bytes the bytes it holds
     */
    private DecodeBudget(final long bytes) {
        this.left = new AtomicLong(bytes);
    }

    /**
     * Returns a budget of some bytes.
     *
     * @param bytes the bytes it holds, at least 0
     * @return the budget
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    @NotNull
    @Contract("_ -> new")
    public static DecodeBudget of(final long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("A budget holds at least 0 bytes, not " + bytes);
        }
        return new DecodeBudget(bytes);
    }

    /**
     * Claims bytes before they are allocated.
     *
     * @param bytes the bytes about to be allocated, at least 0
     * @return {@code true} if the budget held them, which it now holds less by; {@code false} if it did not, and then
     *         it is unchanged
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    public boolean claim(final long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("A claim is at least 0 bytes, not " + bytes);
        }
        while (true) {
            final long current = this.left.get();
            if (current < bytes) {
                return false;
            }
            if (this.left.compareAndSet(current, current - bytes)) {
                return true;
            }
        }
    }

    /**
     * Returns the bytes left.
     *
     * @return the bytes, at least 0
     */
    public long remaining() {
        return this.left.get();
    }

    /**
     * Describes the budget.
     *
     * @return for example {@code DecodeBudget[1073741824 bytes left]}
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodeBudget[" + this.left.get() + " bytes left]";
    }
}
