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

package de.splatgames.parison.server.common.files;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Puts a finished file in its place with one atomic rename, which replaces the file that is there.
 *
 * <p>POSIX systems rename over a file whatever is done with it. Windows refuses while the file in place is open or
 * another rename over it is under way, as when two people upload the same bytes at once or one uploads what another
 * downloads. On Windows a refused rename is therefore no failure yet: if the file in place has the same bytes already,
 * it stays, with its time renewed as a rename would have done; otherwise the rename is tried again for a short while,
 * and only then fails. Bytes are never lost: the file in place is only ever replaced as a whole or left alone.
 *
 * <p>The class only offers static methods, which are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AtomicReplace {

    /**
     * Whether the server runs on Windows.
     */
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
            .startsWith("windows");

    /**
     * How often a refused rename is tried in all.
     */
    static final int ATTEMPTS = 100;

    /**
     * The pause between two attempts, in milliseconds.
     */
    private static final long PAUSE_MILLIS = 20;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private AtomicReplace() {
    }

    /**
     * Renames a file to its place, replacing the file that is there.
     *
     * @param source the finished file; on Windows it may still exist afterwards, so the caller removes it
     * @param target its place, on the same file system
     * @throws AtomicMoveNotSupportedException if the two paths lie on different file systems
     * @throws IOException                     if the file cannot be renamed
     * @throws NullPointerException            if an argument is {@code null}
     */
    public static void move(@NotNull final Path source, @NotNull final Path target) throws IOException {
        move(source, target, WINDOWS, (from, to) -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING));
    }

    /**
     * Renames a file to its place, on a platform that may refuse it while the file in place is in use.
     *
     * @param source  the finished file
     * @param target  its place
     * @param refuses whether the platform refuses to replace a file in use
     * @param rename  renames the file
     * @throws IOException          if the file cannot be renamed
     * @throws NullPointerException if an argument is {@code null}
     */
    static void move(@NotNull final Path source,
                     @NotNull final Path target,
                     final boolean refuses,
                     @NotNull final Rename rename) throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(rename, "rename");
        for (int attempt = 1;; attempt++) {
            try {
                rename.rename(source, target);
                return;
            } catch (final AtomicMoveNotSupportedException | NoSuchFileException failure) {
                throw failure;
            } catch (final FileSystemException refused) {
                if (!refuses) {
                    throw refused;
                }
                if (keeps(source, target)) {
                    return;
                }
                if (attempt >= ATTEMPTS || !pause()) {
                    throw refused;
                }
            }
        }
    }

    /**
     * Keeps the file in place if it has the bytes of the finished one, and renews its time.
     *
     * @param source the finished file
     * @param target its place
     * @return {@code true} if the file in place has the same bytes and stays, {@code false} if it has others, is gone
     *         or cannot be read now
     */
    private static boolean keeps(@NotNull final Path source, @NotNull final Path target) {
        try {
            if (Files.mismatch(source, target) != -1) {
                return false;
            }
            Files.setLastModifiedTime(target, FileTime.from(Instant.now()));
            return true;
        } catch (final IOException unreadable) {
            return false;
        }
    }

    /**
     * Waits before the next attempt.
     *
     * @return {@code false} if the thread was interrupted, which it stays
     */
    private static boolean pause() {
        try {
            Thread.sleep(PAUSE_MILLIS);
            return true;
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Renames a file over another.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Rename {

        /**
         * Renames a file.
         *
         * @param source the file
         * @param target its new path, replaced if it exists
         * @throws IOException if the file cannot be renamed
         */
        void rename(@NotNull final Path source, @NotNull final Path target) throws IOException;
    }
}
