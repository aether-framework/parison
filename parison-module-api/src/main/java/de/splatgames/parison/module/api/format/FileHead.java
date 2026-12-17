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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * The beginning of a file Parison asks a module to recognize: its name, its size, and at most as many of its first
 * bytes as the module's {@link FileRecognition} asked for.
 *
 * <p>A {@link FileRecognition#sniff(int, java.util.function.Predicate) sniff} looks at a head to tell whether the file
 * is one of its format's files, for example whether a CSV file's header starts with {@code key}. It sees only the
 * head, never the whole file, so recognizing a directory of thousands of files stays cheap and a file that is not the
 * module's never reaches its parser.
 *
 * <p>Instances are immutable and thread-safe; the byte array is copied in and out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileRecognition
 */
public final class FileHead {

    /**
     * The file's path, relative to where it was found.
     */
    @NotNull
    private final String path;

    /**
     * The file's size in bytes.
     */
    private final long size;

    /**
     * The first bytes of the file.
     */
    @NotNull
    private final byte[] head;

    /**
     * Creates a head from already copied bytes.
     *
     * @param path the path
     * @param size the size of the whole file
     * @param head the first bytes; owned by the new instance
     */
    private FileHead(@NotNull final String path, final long size, @NotNull final byte[] head) {
        this.path = path;
        this.size = size;
        this.head = head;
    }

    /**
     * Returns the head of a file's content.
     *
     * @param path    the file's path, relative to where it was found, segments separated by {@code /}; for a file on
     *                its own its name, such as {@code Signposts.csv}, for a file inside a directory its path below
     *                that directory, such as {@code de.yaml}
     * @param content the whole content of the file; only the first {@code budget} bytes are kept
     * @param budget  the most bytes to keep, from 0 to {@value FileRecognition#MAX_SNIFF_BYTES}
     * @return the head
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the path is blank or the budget is out of range
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static FileHead of(@NotNull final String path,
                              @NotNull final byte[] content,
                              @Range(from = 0, to = FileRecognition.MAX_SNIFF_BYTES) final int budget) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(content, "content");
        if (path.isBlank()) {
            throw new IllegalArgumentException("The path of a file head is blank");
        }
        if (budget < 0 || budget > FileRecognition.MAX_SNIFF_BYTES) {
            throw new IllegalArgumentException("The budget " + budget + " is not between 0 and "
                    + FileRecognition.MAX_SNIFF_BYTES);
        }
        return new FileHead(path, content.length, Arrays.copyOf(content, Math.min(content.length, budget)));
    }

    /**
     * Returns the head of a file whose first bytes were read without the rest, for a host that keeps large files on
     * disk rather than in memory.
     *
     * @param path   the file's path, as {@link #of(String, byte[], int)} describes it
     * @param size   the size of the whole file in bytes
     * @param head   the first bytes of the file: all of them if the file has at most {@code budget} bytes,
     *               otherwise at least {@code budget} of them; only the first {@code budget} are kept
     * @param budget the most bytes to keep, from 0 to {@value FileRecognition#MAX_SNIFF_BYTES}
     * @return the head
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the path is blank, the budget is out of range, or {@code head} has more
     *                                  bytes than {@code size} or fewer than the head needs
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static FileHead of(@NotNull final String path,
                              final long size,
                              @NotNull final byte[] head,
                              @Range(from = 0, to = FileRecognition.MAX_SNIFF_BYTES) final int budget) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(head, "head");
        if (path.isBlank()) {
            throw new IllegalArgumentException("The path of a file head is blank");
        }
        if (budget < 0 || budget > FileRecognition.MAX_SNIFF_BYTES) {
            throw new IllegalArgumentException("The budget " + budget + " is not between 0 and "
                    + FileRecognition.MAX_SNIFF_BYTES);
        }
        final int kept = (int) Math.min(size, budget);
        if (head.length > size || head.length < kept) {
            throw new IllegalArgumentException("A head of " + head.length + " bytes does not fit a file of " + size
                    + " bytes and a budget of " + budget);
        }
        return new FileHead(path, size, Arrays.copyOf(head, kept));
    }

    /**
     * Returns the file's path, relative to where it was found.
     *
     * @return the path, for example {@code Signposts.csv} or {@code de.yaml}
     */
    @NotNull
    public String path() {
        return this.path;
    }

    /**
     * Returns the file's name, the last segment of its path.
     *
     * @return the name, for example {@code de.yaml} for {@code texts/de.yaml}
     */
    @NotNull
    public String name() {
        return this.path.substring(this.path.lastIndexOf('/') + 1);
    }

    /**
     * Returns the size of the whole file.
     *
     * @return the size in bytes
     */
    public long size() {
        return this.size;
    }

    /**
     * Returns a copy of the first bytes of the file.
     *
     * @return at most as many bytes as the recognition asked for; all of them if the file is that small
     */
    @NotNull
    public byte[] bytes() {
        return this.head.clone();
    }

    /**
     * Returns the first bytes of the file decoded as UTF-8.
     *
     * <p>A byte order mark at the start is left out. Malformed UTF-8, including a character cut in two at the end of
     * the head, is replaced by U+FFFD rather than rejected, so a sniff never fails on a file it does not know.
     *
     * @return the text of the head
     */
    @NotNull
    public String text() {
        final int start = this.head.length >= 3 && (this.head[0] & 0xFF) == 0xEF && (this.head[1] & 0xFF) == 0xBB
                && (this.head[2] & 0xFF) == 0xBF ? 3 : 0;
        return new String(this.head, start, this.head.length - start, StandardCharsets.UTF_8);
    }

    /**
     * Returns the first line of the head, without its line break.
     *
     * <p>A line ends at {@code \n}, {@code \r\n} or {@code \r}; a head without a line break is one line, which may be
     * cut off at the end of the head.
     *
     * @return the first line of {@link #text()}
     */
    @NotNull
    public String firstLine() {
        final String text = this.text();
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                return text.substring(0, index);
            }
        }
        return text;
    }

    /**
     * Tells whether the head is the whole file.
     *
     * @return {@code true} if the file has no more bytes than the head
     */
    public boolean isComplete() {
        return this.head.length == this.size;
    }

    /**
     * Names the file and the sizes, never the content.
     *
     * @return for example {@code FileHead[Signposts.csv, 4096 of 18311 bytes]}
     */
    @NotNull
    @Override
    public String toString() {
        return "FileHead[" + this.path + ", " + this.head.length + " of " + this.size + " bytes]";
    }
}
