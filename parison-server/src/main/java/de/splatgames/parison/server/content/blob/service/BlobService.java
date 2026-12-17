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

package de.splatgames.parison.server.content.blob.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.blob.persistence.BlobRows;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.blob.service.media.MediaSniffer;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.channels.SeekableByteChannel;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores content once per server, by the SHA-256 of its bytes, and keeps track of who uses it.
 *
 * <h2>Storing</h2>
 * {@link #store(InputStream)} streams content into the {@link BlobStore} while hashing it, refuses it above
 * {@link FileLimits#fileBytes()} with {@code 413} and {@link ProblemType#FILE_TOO_LARGE}, reads what it is with
 * {@link MediaSniffer} (refusing a broken, oversized or two-faced image with {@code 422}), and only then writes the
 * row and makes the bytes readable. Identical bytes are stored once: storing them again renews their row's time and
 * replaces the file with the same bytes. The client always sends the bytes, so nobody learns whether any project
 * holds them already.
 *
 * <h2>Using</h2>
 * Content is kept while an owner uses it: {@link #use} records that an owner, such as a revision of a file, uses
 * content in a project, and {@link #release} that it no longer does. Content nobody uses is removed by the
 * {@link BlobCollector} once it was not stored again for the grace period. {@link #usage} measures what a project
 * uses, counting content several of its owners share once, and never content of other projects.
 *
 * <h2>Order of writes</h2>
 * The row is written before the bytes become readable, and the collector removes a row before its bytes. So a crash
 * leaves at worst bytes without a row, which the collector removes after the grace period, or a row without bytes
 * that nobody uses yet, which the next store of the same content heals; content an owner uses always has its bytes.
 *
 * <p>{@link #store(InputStream)} and {@link #keep(InputStream, long)} open no transaction of their own: they stream
 * the bytes to a temporary file first, which must not happen while a database connection is held, and write the row
 * in the caller's transaction if there is one, else on its own. Every other public method runs in the caller's
 * transaction or its own. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlobStore
 * @see BlobCollector
 */
@Service
public class BlobService {

    /**
     * Keeps the bytes.
     */
    @NotNull
    private final BlobStore store;

    /**
     * Keeps the rows.
     */
    @NotNull
    private final BlobRows rows;

    /**
     * The limits of files and images.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param store    keeps the bytes
     * @param rows     keeps the rows
     * @param settings the limits of files and images
     * @param clock    the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public BlobService(@NotNull final BlobStore store,
                       @NotNull final BlobRows rows,
                       @NotNull final ServerSettings settings,
                       @NotNull final Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Stores content.
     *
     * @param content the content, read to its end and not closed
     * @return the stored content
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws ApiException         with status 413 and {@link ProblemType#FILE_TOO_LARGE} if the content is larger
     *                              than one file may be, 422 with {@link ProblemType#IMAGE_INVALID},
     *                              {@link ProblemType#IMAGE_TOO_LARGE} or {@link ProblemType#IMAGE_POLYGLOT} if it
     *                              starts like an image and is refused as {@link MediaSniffer} describes
     * @throws UncheckedIOException if the content cannot be read or stored
     */
    @NotNull
    public Blob store(@NotNull final InputStream content) {
        Objects.requireNonNull(content, "content");
        return this.stage(content, this.settings.fileLimits().fileBytes(), false);
    }

    /**
     * Stores content held to a bound below the one for every file, such as an image attached to a comment.
     *
     * @param content  the content, read to its end and not closed
     * @param maxBytes the most bytes it may have; the server's bound for one file holds as well
     * @return the stored content
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws ApiException         as {@link #store(InputStream)}, and with status 413 and
     *                              {@link ProblemType#FILE_TOO_LARGE} if the content is larger than {@code maxBytes}
     * @throws UncheckedIOException if the content cannot be read or stored
     */
    @NotNull
    public Blob store(@NotNull final InputStream content, final long maxBytes) {
        Objects.requireNonNull(content, "content");
        return this.stage(content, Math.min(maxBytes, this.settings.fileLimits().fileBytes()), false);
    }

    /**
     * Stores content that must be kept as it is, such as a file of an import or of an earlier version of the server.
     *
     * <p>Unlike {@link #store(InputStream)}, content the sniffer refuses as an image is not refused here: it is stored
     * as {@link MediaInfo#OCTET_STREAM}, a plain file that is only ever handed out as an attachment, so its bytes come
     * back unchanged and no browser shows it as an image.
     *
     * @param content  the content, read to its end and not closed
     * @param maxBytes the most bytes the content may have
     * @return the stored content
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws ApiException         with status 413 and {@link ProblemType#FILE_TOO_LARGE} if the content is larger
     *                              than {@code maxBytes}
     * @throws UncheckedIOException if the content cannot be read or stored
     */
    @NotNull
    public Blob keep(@NotNull final InputStream content, final long maxBytes) {
        Objects.requireNonNull(content, "content");
        return this.stage(content, maxBytes, true);
    }

    /**
     * Streams content into the store, describes it, writes its row and makes it readable.
     *
     * @param content   the content
     * @param maxBytes  the most bytes it may have
     * @param plainOnly whether an image the sniffer refuses is stored as a plain file instead of refused
     * @return the stored content
     * @throws ApiException         with status 413 above {@code maxBytes}, 422 for a refused image unless
     *                              {@code plainOnly}
     * @throws UncheckedIOException if the content cannot be read or stored
     */
    @NotNull
    private Blob stage(@NotNull final InputStream content, final long maxBytes, final boolean plainOnly) {
        final FileLimits limits = this.settings.fileLimits();
        try (BlobStore.Staged staged = this.store.stage(content, maxBytes)) {
            MediaInfo media;
            try {
                media = MediaSniffer.sniff(staged::open, staged.size(), limits);
            } catch (final ApiException refusal) {
                if (!plainOnly) {
                    throw refusal;
                }
                media = MediaInfo.UNKNOWN;
            }
            final Instant now = this.clock.instant();
            if (!this.rows.touch(staged.hash(), now)) {
                this.rows.insertIfAbsent(new BlobRows.BlobRow(staged.hash(), staged.size(), media, now, now));
            }
            if (media.isSound()) {
                this.rows.recognize(staged.hash(), media);
            }
            this.store.commit(staged);
            final MediaInfo stored = this.rows.find(staged.hash()).map(BlobRows.BlobRow::media).orElse(media);
            return new Blob(staged.hash(), staged.size(), stored);
        } catch (final BlobTooLargeException exception) {
            throw ApiException.tooLarge(ProblemType.FILE_TOO_LARGE, "The file is larger than "
                    + exception.maxBytes() + " bytes, the most one file may have");
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Finds stored content.
     *
     * @param hash the content's hash
     * @return the content, or empty if the server knows no such content
     * @throws NullPointerException if {@code hash} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Blob> find(@NotNull final BlobHash hash) {
        Objects.requireNonNull(hash, "hash");
        return this.rows.find(hash).map(row -> new Blob(row.hash(), row.byteSize(), row.media()));
    }

    /**
     * Opens the bytes of stored content.
     *
     * @param hash the content's hash
     * @return the stream; the caller closes it
     * @throws NullPointerException if {@code hash} is {@code null}
     * @throws IOException          if the bytes cannot be read, {@link java.nio.file.NoSuchFileException} if there
     *                              are none
     */
    @NotNull
    public InputStream open(@NotNull final BlobHash hash) throws IOException {
        return this.store.open(Objects.requireNonNull(hash, "hash"));
    }

    /**
     * Opens the bytes of stored content for reading at any position.
     *
     * @param hash the content's hash
     * @return the channel; the caller closes it
     * @throws NullPointerException if {@code hash} is {@code null}
     * @throws IOException          if the bytes cannot be read, {@link java.nio.file.NoSuchFileException} if there
     *                              are none
     */
    @NotNull
    public SeekableByteChannel openChannel(@NotNull final BlobHash hash) throws IOException {
        return this.store.openChannel(Objects.requireNonNull(hash, "hash"));
    }

    /**
     * Records that an owner uses content, or moves the owner's use to other content.
     *
     * <p>An owner uses at most one content; using another moves the use. The content stays until no owner uses it.
     * Using content renews its time first, which locks its row: a collector that removed the row first makes this
     * call fail, and one that comes second finds the content recent, so a use never points at removed content.
     *
     * @param projectId the project the owner belongs to; deleting the project ends the use
     * @param ownerKind what kind of owner it is, such as {@code file-revision}; 1 to 40 characters
     * @param ownerId   the owner
     * @param hash      the content, stored by {@link #store(InputStream)}
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code ownerKind} is empty or longer than 40 characters, or the server
     *                                  knows no such content
     */
    @Transactional
    public void use(@NotNull final UUID projectId,
                    @NotNull final String ownerKind,
                    @NotNull final UUID ownerId,
                    @NotNull final BlobHash hash) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(ownerKind, "ownerKind");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(hash, "hash");
        if (ownerKind.isEmpty() || ownerKind.length() > 40) {
            throw new IllegalArgumentException("An owner kind has 1 to 40 characters, not \"" + ownerKind + "\"");
        }
        final Instant now = this.clock.instant();
        if (!this.rows.touch(hash, now)) {
            throw new IllegalArgumentException("The server knows no content " + hash);
        }
        this.rows.use(projectId, ownerKind, ownerId, hash, now);
    }

    /**
     * Records that an owner no longer uses content.
     *
     * <p>The content's time is renewed first, so the grace period counts from the release: a download or a batch
     * that opened the bytes just before keeps reading them, since the collector leaves the content for the grace
     * period.
     *
     * @param ownerKind what kind of owner it is
     * @param ownerId   the owner
     * @return {@code true} if the owner used content
     * @throws NullPointerException if an argument is {@code null}
     */
    @Transactional
    public boolean release(@NotNull final String ownerKind, @NotNull final UUID ownerId) {
        Objects.requireNonNull(ownerKind, "ownerKind");
        Objects.requireNonNull(ownerId, "ownerId");
        this.rows.usedBy(ownerKind, ownerId).ifPresent(hash -> this.rows.touch(hash, this.clock.instant()));
        return this.rows.release(ownerKind, ownerId);
    }

    /**
     * Measures the stored content a project uses.
     *
     * @param projectId the project
     * @return the bytes and the number of distinct contents; content several owners of the project share counts
     *         once, and content other projects share counts fully for each
     * @throws NullPointerException if {@code projectId} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public StorageUsage usage(@NotNull final UUID projectId) {
        final BlobRows.Usage usage = this.rows.usage(Objects.requireNonNull(projectId, "projectId"));
        return new StorageUsage(usage.bytes(), usage.blobs());
    }

    /**
     * Stored content.
     *
     * @param hash  the content's hash
     * @param size  its size in bytes
     * @param media what it is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Blob(@NotNull BlobHash hash, long size, @NotNull MediaInfo media) {
    }

    /**
     * The stored content a project uses.
     *
     * @param bytes    the bytes of the distinct contents together
     * @param contents the number of distinct contents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record StorageUsage(long bytes, long contents) {
    }
}
