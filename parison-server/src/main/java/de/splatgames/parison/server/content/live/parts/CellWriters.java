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

package de.splatgames.parison.server.content.live.parts;

import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Remembers who wrote each cell of a grid recently, so a stroke that paints over someone else's fresh cells can tell
 * them, once per stroke and quietly.
 *
 * <p>A write counts as painting over another person's cell when the cell's value changes and that person wrote it
 * within the last {@link #RECENT}, or after the stroke was made: a stroke painted offline and sent minutes or hours
 * later names how long ago it was made, and every cell someone else wrote since then counts, however old, because its
 * painter never saw it. Older cells are anybody's. Memory only: a restart forgets the writers, which costs
 * at most a notice nobody would miss.
 *
 * <p>It also remembers per cell which stroke wrote it last, also where the stroke left the value as it was, so taking
 * a stroke back leaves a cell someone painted since with the very same value ({@link #stamp}, {@link #strokes}), and
 * what that stroke found there: the value, and the stroke that had painted it. A cell whose last stroke is taken back
 * belongs to the stroke beneath again ({@link #painters}), so another undo does not take it for nobody's. Where that is
 * forgotten, an undo compares the values alone.
 *
 * <h2>Bounds</h2>
 * Each tracked chunk keeps four {@code int}s per cell (the writer's place in the document's table of writers with the
 * second of the write, the mark of the stroke, the value it found and the mark beneath), 16 KiB a chunk. At most
 * {@code maxChunks} chunks are tracked for the whole server and {@code maxPerDocument} for one document, by default
 * 6,144 and 2,048: several maps the size of a large tile map (1,171 chunks, 18.3 MiB) fit together in 96 MiB.
 * Beyond a bound the chunk written least recently goes first, of the same document when the document's bound is
 * reached. A document's writers are forgotten when it is changed outside the live channel, since restored or replaced
 * cells are nobody's. When a stream retires, whatever was written longer than {@link #KEPT} ago goes: whoever comes
 * back from a longer time offline still learns which cells are their own.
 *
 * <p>The class is thread-safe. The live channel applies the operations of one document one at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CellWriters {

    /**
     * How long a written cell counts as its writer's.
     */
    public static final Duration RECENT = Duration.ofMinutes(5);

    /**
     * How long the writers of a chunk nobody writes any more are kept once a stream retires.
     */
    static final Duration KEPT = Duration.ofDays(1);

    /**
     * The default bound of tracked chunks for the whole server.
     */
    static final int MAX_CHUNKS = 6144;

    /**
     * The default bound of tracked chunks for one document.
     */
    static final int MAX_PER_DOCUMENT = 2048;

    /**
     * The bits of a mark that hold the second of the write; the writer's place takes the bits above.
     */
    private static final int TIME_BITS = 20;

    /**
     * The most writers one document's table holds before it starts over.
     */
    private static final int MAX_WRITERS = (1 << (Integer.SIZE - 1 - TIME_BITS)) - 1;

    /**
     * The longest time ago a stroke may say it was made, in seconds: well within the {@link #TIME_BITS} seconds a mark
     * counts before it wraps around.
     */
    static final int MAX_MADE_AGO = 7 * 24 * 60 * 60;

    /**
     * The bit of a stroke's mark that says the cell was put back by an undo, so it belongs to no stroke any more.
     */
    private static final int PUT_BACK = 1 << (Integer.SIZE - 1);

    /**
     * The tracked chunks of every document, the least recently written first.
     */
    @NotNull
    private final LinkedHashMap<String, Chunk> chunks = new LinkedHashMap<>(256, 0.75f, true);

    /**
     * Each document's writers and the number of its tracked chunks.
     */
    @NotNull
    private final Map<UUID, Writers> documents = new HashMap<>();

    /**
     * Per document the grid edit whose commit has not been confirmed: the server asks whether it landed before it
     * applies the next edit, so the marks follow the order of the edits.
     */
    @NotNull
    private final Map<UUID, Unconfirmed> unconfirmed = new HashMap<>();

    /**
     * The source of the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * The time the seconds of a mark count from.
     */
    @NotNull
    private final Instant base;

    /**
     * The bound of tracked chunks for the whole server.
     */
    private final int maxChunks;

    /**
     * The bound of tracked chunks for one document.
     */
    private final int maxPerDocument;

    /**
     * Creates the tracker with the default bounds.
     *
     * @param clock the source of the time
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    @Autowired
    public CellWriters(@NotNull final Clock clock) {
        this(clock, MAX_CHUNKS, MAX_PER_DOCUMENT);
    }

    /**
     * Creates the tracker with bounds of its own.
     *
     * @param clock          the source of the time
     * @param maxChunks      the bound of tracked chunks for the whole server
     * @param maxPerDocument the bound of tracked chunks for one document
     * @throws NullPointerException     if {@code clock} is {@code null}
     * @throws IllegalArgumentException if a bound is not positive
     */
    CellWriters(@NotNull final Clock clock, final int maxChunks, final int maxPerDocument) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxChunks < 1 || maxPerDocument < 1) {
            throw new IllegalArgumentException("The bounds of tracked chunks are positive");
        }
        this.base = clock.instant();
        this.maxChunks = maxChunks;
        this.maxPerDocument = maxPerDocument;
    }

    /**
     * Keeps what a grid edit wrote until its commit is confirmed: by {@link #landed}, or by the next edit of the
     * document, which finds out what became of it.
     *
     * @param op      the edit
     * @param applied what it wrote
     */
    synchronized void unconfirmed(@NotNull final LiveOp op, @NotNull final PartOps.Applied applied) {
        this.unconfirmed.put(op.documentId(), new Unconfirmed(op, applied, this.now()));
    }

    /**
     * Returns the grid edit of a document whose commit has not been confirmed.
     *
     * @param documentId the document
     * @return the edit, or {@code null} if there is none
     */
    @Nullable
    synchronized Unconfirmed unconfirmed(@NotNull final UUID documentId) {
        return this.unconfirmed.get(documentId);
    }

    /**
     * Drops the unconfirmed grid edit of a document, since what became of it is known.
     *
     * @param documentId the document
     */
    synchronized void confirm(@NotNull final UUID documentId) {
        this.unconfirmed.remove(documentId);
    }

    /**
     * Records the cells of a grid edit that is stored, and returns whom they painted over.
     *
     * @param op      the edit
     * @param applied what it wrote
     * @return one entry per other person whose recent cells were painted over, as {@link #write} gives them
     */
    @NotNull
    @Unmodifiable
    synchronized List<Overwritten> landed(@NotNull final LiveOp op, @NotNull final PartOps.Applied applied) {
        final String target = Objects.requireNonNull(applied.target(), "target");
        final List<Overwritten> over = this.write(op.documentId(), target, op.by(), applied.cells(),
                PartOpHandler.madeAgo(op.data()));
        this.stamp(op.documentId(), target, applied.mark(), applied.undone(), applied.written());
        this.confirm(op.documentId());
        return over;
    }

    /**
     * Records that a person wrote cells, and returns whom they painted over.
     *
     * @param documentId the document
     * @param target     the grid kind and layer, as {@code tiles/ground}
     * @param writer     the person who wrote
     * @param cells      the cells whose value changed, two ints each: column and row
     * @return one entry per other person whose recent cells were painted over, with the count and the box of those
     *         cells, in the order first met
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Overwritten> write(@NotNull final UUID documentId,
                                   @NotNull final String target,
                                   @NotNull final LivePerson writer,
                                   @NotNull final int[] cells) {
        return this.write(documentId, target, writer, cells, 0);
    }

    /**
     * Records that a person wrote cells with a stroke made some time ago, and returns whom they painted over: whoever
     * wrote one of the cells within {@link #RECENT} or after the stroke was made.
     *
     * @param documentId the document
     * @param target     the grid kind and layer, as {@code tiles/ground}
     * @param writer     the person who wrote
     * @param cells      the cells whose value changed, two ints each: column and row
     * @param madeAgo    how many seconds ago the stroke was made, 0 for now; capped at {@link #MAX_MADE_AGO}
     * @return one entry per other person whose cells were painted over, with the count and the box of those cells, in
     *         the order first met
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public synchronized List<Overwritten> write(@NotNull final UUID documentId,
                                                @NotNull final String target,
                                                @NotNull final LivePerson writer,
                                                @NotNull final int[] cells,
                                                final int madeAgo) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(cells, "cells");
        final int now = (int) (this.now() % (1 << TIME_BITS));
        final long window = Math.max(RECENT.toSeconds(), Math.min(Math.max(0, madeAgo), MAX_MADE_AGO));
        final Writers writers = this.documents.computeIfAbsent(documentId, ignored -> new Writers());
        final int place = writers.placeOf(writer);
        final Map<Integer, int[]> over = new LinkedHashMap<>();
        for (int index = 0; index + 1 < cells.length; index += 2) {
            final int x = cells[index];
            final int y = cells[index + 1];
            final Chunk chunk = this.chunk(documentId, writers, suffix(target, x, y));
            final int cell = cellOf(x, y);
            final int mark = chunk.marks[cell];
            final int previous = mark >>> TIME_BITS;
            if (previous != 0 && previous != place && previous <= writers.people.size()
                    && age(now, mark & ((1 << TIME_BITS) - 1)) <= window) {
                final int[] box = over.computeIfAbsent(previous, ignored -> new int[] {0, x, y, x, y});
                box[0]++;
                box[1] = Math.min(box[1], x);
                box[2] = Math.min(box[2], y);
                box[3] = Math.max(box[3], x);
                box[4] = Math.max(box[4], y);
            }
            chunk.marks[cell] = (place << TIME_BITS) | now;
        }
        final List<Overwritten> result = new ArrayList<>(over.size());
        for (final Map.Entry<Integer, int[]> entry : over.entrySet()) {
            final int[] box = entry.getValue();
            result.add(new Overwritten(writers.people.get(entry.getKey() - 1), box[0], box[1], box[2], box[3],
                    box[4]));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the mark the cells of a stroke carry: a number made from the stroke's id, so a stroke sent again after a
     * page was loaded anew carries the same one. Two strokes share a mark about once in two billion pairs, which
     * matters only where they also wrote one value into one cell.
     *
     * @param stroke the stroke id
     * @return the mark, positive
     * @throws NullPointerException if {@code stroke} is {@code null}
     */
    static int mark(@NotNull final String stroke) {
        int hash = 0x811C_9DC5;
        for (int index = 0; index < stroke.length(); index++) {
            hash = (hash ^ stroke.charAt(index)) * 0x0100_0193;
        }
        hash = (hash ^ (hash >>> 16)) * 0x85EB_CA6B;
        hash = (hash ^ (hash >>> 13)) & ~PUT_BACK;
        return hash == 0 ? 1 : hash;
    }

    /**
     * Returns the mark a cell carries that an undo put back, or that an edit wrote only where it found the value it
     * expected: {@link #strokeOf} still names the edit, and {@link #painted} tells that no stroke painted it.
     *
     * @param mark the mark of the undo, from {@link #mark}
     * @return the mark to set
     */
    static int putBack(final int mark) {
        return mark | PUT_BACK;
    }

    /**
     * Returns the edit a cell's mark names.
     *
     * @param carried the mark a cell carries
     * @return the edit's {@link #mark}, or 0 when nobody knows who wrote the cell last
     */
    static int strokeOf(final int carried) {
        return carried & ~PUT_BACK;
    }

    /**
     * Tells whether a cell is known to hold what a stroke painted.
     *
     * @param carried the mark a cell carries
     * @return {@code true} for the mark of a stroke, {@code false} for an unknown writer or a cell put back
     */
    static boolean painted(final int carried) {
        return carried > 0;
    }

    /**
     * Marks cells as written by an edit, also those whose value it left unchanged: they are the edit's from now on, so
     * taking back an older stroke of the same value leaves them. An edit that writes a cell twice in a row keeps what
     * it found the first time, and one painted over a stroke already taken back lies on what that one had found. An
     * undo gives a cell back to the stroke beneath the one it takes back, where it puts back the very value that one
     * had found.
     *
     * @param documentId the document
     * @param target     the grid kind and layer, as {@code tiles/ground}
     * @param mark       the mark, from {@link #mark} or {@link #putBack}
     * @param undone     the marks of the strokes taken back: the one an undo names, or those its sender had taken back
     *                   before it painted
     * @param cells      every cell written, four ints each: column, row, the value found there and the value written
     */
    synchronized void stamp(@NotNull final UUID documentId,
                            @NotNull final String target,
                            final int mark,
                            @NotNull final int[] undone,
                            @NotNull final int[] cells) {
        final Writers writers = this.documents.computeIfAbsent(documentId, ignored -> new Writers());
        Chunk chunk = null;
        for (int index = 0; index + 3 < cells.length; index += 4) {
            if (chunk == null || !sameChunk(cells, index, 4)) {
                chunk = this.chunk(documentId, writers, suffix(target, cells[index], cells[index + 1]));
            }
            final int cell = cellOf(cells[index], cells[index + 1]);
            final int last = chunk.strokes[cell];
            final boolean gone = contains(undone, strokeOf(last));
            if (last != mark && !(gone && painted(mark) && painted(last))) {
                if (painted(mark)) {
                    chunk.beneath[cell] = painted(last) ? last : chunk.beneath[cell];
                } else if (!gone || chunk.found[cell] != cells[index + 3]) {
                    chunk.beneath[cell] = 0;
                }
                chunk.found[cell] = cells[index + 2];
            }
            chunk.strokes[cell] = mark;
        }
    }

    /**
     * Tells whether a mark is among others.
     *
     * @param marks the marks, few
     * @param mark  the mark to look for
     * @return {@code true} if it is one of them
     */
    private static boolean contains(@NotNull final int[] marks, final int mark) {
        for (final int each : marks) {
            if (each == mark) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the marks cells carry.
     *
     * @param documentId the document
     * @param target     the grid kind and layer, as {@code tiles/ground}
     * @param cells      the cells, two ints each: column and row
     * @return one mark per cell; 0 where the writer is unknown: nobody wrote the cell since the server started, or it
     *         was forgotten
     */
    @NotNull
    synchronized int[] strokes(@NotNull final UUID documentId,
                               @NotNull final String target,
                               @NotNull final int[] cells) {
        return this.read(documentId, target, cells, false);
    }

    /**
     * Returns the marks of the strokes whose values cells hold: the last stroke's, or for a cell put back the one
     * that had painted what was put back.
     *
     * @param documentId the document
     * @param target     the grid kind and layer, as {@code tiles/ground}
     * @param cells      the cells, two ints each: column and row
     * @return one mark per cell; 0 where nobody knows
     */
    @NotNull
    synchronized int[] painters(@NotNull final UUID documentId,
                                @NotNull final String target,
                                @NotNull final int[] cells) {
        return this.read(documentId, target, cells, true);
    }

    /**
     * Reads the marks of cells.
     *
     * @param documentId the document
     * @param target     the grid kind and layer, as {@code tiles/ground}
     * @param cells      the cells, two ints each: column and row
     * @param painters   whether a cell put back answers with the stroke beneath, as {@link #painters} does
     * @return one mark per cell; 0 where nobody knows
     */
    @NotNull
    private int[] read(@NotNull final UUID documentId,
                       @NotNull final String target,
                       @NotNull final int[] cells,
                       final boolean painters) {
        final int[] marks = new int[cells.length / 2];
        Chunk chunk = null;
        for (int index = 0; index + 1 < cells.length; index += 2) {
            if (index == 0 || !sameChunk(cells, index, 2)) {
                chunk = this.chunks.get(documentId + "/" + suffix(target, cells[index], cells[index + 1]));
            }
            final int cell = cellOf(cells[index], cells[index + 1]);
            final int mark = chunk == null ? 0 : chunk.strokes[cell];
            marks[index / 2] = painters && !painted(mark) && chunk != null ? chunk.beneath[cell] : mark;
        }
        return marks;
    }

    /**
     * Tells whether a cell of a list lies in the same chunk as the one before it.
     *
     * @param cells the cells, column and row first
     * @param index the place of the cell's column, after the first cell's
     * @param step  how many ints each cell takes
     * @return {@code true} if both lie in one chunk
     */
    private static boolean sameChunk(@NotNull final int[] cells, final int index, final int step) {
        final int before = index - step;
        return index > 0
                && Math.floorDiv(cells[index], GridChunk.SIZE) == Math.floorDiv(cells[before], GridChunk.SIZE)
                && Math.floorDiv(cells[index + 1], GridChunk.SIZE) == Math.floorDiv(cells[before + 1], GridChunk.SIZE);
    }

    /**
     * Returns the part of a chunk's key that follows its document.
     *
     * @param target the grid kind and layer
     * @param x      a column of the chunk
     * @param y      a row of the chunk
     * @return the target and the chunk's coordinates
     */
    @NotNull
    private static String suffix(@NotNull final String target, final int x, final int y) {
        return target + "/" + Math.floorDiv(x, GridChunk.SIZE) + "," + Math.floorDiv(y, GridChunk.SIZE);
    }

    /**
     * Returns a cell's place in its chunk.
     *
     * @param x the column
     * @param y the row
     * @return the index
     */
    private static int cellOf(final int x, final int y) {
        return Math.floorMod(y, GridChunk.SIZE) * GridChunk.SIZE + Math.floorMod(x, GridChunk.SIZE);
    }

    /**
     * Forgets every cell of a document.
     *
     * @param documentId the document
     */
    public synchronized void forget(@NotNull final UUID documentId) {
        this.unconfirmed.remove(documentId);
        if (this.documents.remove(documentId) != null) {
            this.chunks.keySet().removeIf(key -> key.startsWith(documentId + "/"));
        }
    }

    /**
     * Forgets the chunks of every document that nobody wrote for {@link #KEPT}, as when a stream retires.
     */
    synchronized void forgetOld() {
        final long oldest = this.now() - KEPT.toSeconds();
        this.unconfirmed.values().removeIf(edit -> edit.at() < oldest);
        this.chunks.values().removeIf(chunk -> {
            if (chunk.written >= oldest) {
                return false;
            }
            this.documents.get(chunk.documentId).chunks--;
            return true;
        });
        this.documents.values().removeIf(writers -> writers.chunks == 0);
    }

    /**
     * Returns the current time as a mark counts it, before it wraps around.
     *
     * @return the seconds since {@link #base}
     */
    private long now() {
        return Math.max(0, Duration.between(this.base, this.clock.instant()).toSeconds());
    }

    /**
     * Returns the number of chunks tracked, for the tests of the bounds.
     *
     * @param documentId the document, or {@code null} for all documents
     * @return the number of chunks
     */
    synchronized int tracked(@Nullable final UUID documentId) {
        if (documentId == null) {
            return this.chunks.size();
        }
        final Writers writers = this.documents.get(documentId);
        return writers == null ? 0 : writers.chunks;
    }

    /**
     * Returns a tracked chunk, starting to track it and evicting the least recently written beyond the bounds.
     *
     * @param documentId the document
     * @param writers    the document's writers
     * @param suffix     the chunk's target and coordinates
     * @return the chunk
     */
    @NotNull
    private Chunk chunk(@NotNull final UUID documentId, @NotNull final Writers writers, @NotNull final String suffix) {
        final String key = documentId + "/" + suffix;
        final Chunk existing = this.chunks.get(key);
        if (existing != null) {
            existing.written = this.now();
            return existing;
        }
        if (writers.chunks >= this.maxPerDocument) {
            this.evict(documentId);
        }
        while (this.chunks.size() >= this.maxChunks) {
            this.evict(null);
        }
        final Chunk chunk = new Chunk(documentId);
        chunk.written = this.now();
        this.chunks.put(key, chunk);
        writers.chunks++;
        return chunk;
    }

    /**
     * Drops the chunk written least recently, of one document or of any.
     *
     * @param documentId the document, or {@code null} for any
     */
    private void evict(@Nullable final UUID documentId) {
        final Iterator<Map.Entry<String, Chunk>> iterator = this.chunks.entrySet().iterator();
        while (iterator.hasNext()) {
            final Chunk chunk = iterator.next().getValue();
            if (documentId == null || chunk.documentId.equals(documentId)) {
                iterator.remove();
                this.documents.get(documentId == null ? chunk.documentId : documentId).chunks--;
                return;
            }
        }
    }

    /**
     * Returns the seconds between two marks' times, which wrap around.
     *
     * @param now     the current second
     * @param written the second of the write
     * @return the age in seconds
     */
    private static int age(final int now, final int written) {
        return Math.floorMod(now - written, 1 << TIME_BITS);
    }

    /**
     * The cells of one person that a write painted over.
     *
     * @param person the person painted over
     * @param cells  how many of their cells
     * @param minX   the leftmost column
     * @param minY   the top row
     * @param maxX   the rightmost column
     * @param maxY   the bottom row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Overwritten(@NotNull LivePerson person, int cells, int minX, int minY, int maxX, int maxY) {

        /**
         * Checks that the person is present.
         *
         * @throws NullPointerException if {@code person} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Overwritten {
            Objects.requireNonNull(person, "person");
        }
    }

    /**
     * A grid edit whose commit has not been confirmed.
     *
     * @param op      the edit
     * @param applied what it wrote
     * @param at      when it was applied, in seconds since {@link #base}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unconfirmed(@NotNull LiveOp op, @NotNull PartOps.Applied applied, long at) {
    }

    /**
     * The writers of one document: their places, from 1, and how many of its chunks are tracked.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Writers {

        /**
         * The people, the one at index {@code i} in place {@code i + 1}.
         */
        @NotNull
        private final List<LivePerson> people = new ArrayList<>();

        /**
         * The places by participant key, so an agent and its person are two writers, and painting over each
         * other's tiles is told like between two people.
         */
        @NotNull
        private final Map<UUID, Integer> places = new HashMap<>();

        /**
         * How many of the document's chunks are tracked.
         */
        private int chunks;

        /**
         * Creates an empty table.
         */
        Writers() {
            // Nobody wrote yet.
        }

        /**
         * Returns a person's place, adding the person; a full table starts over, forgetting nobody's marks but
         * reusing places, which can only misname an old writer in a notice.
         *
         * @param person the person
         * @return the place, from 1
         */
        int placeOf(@NotNull final LivePerson person) {
            final Integer known = this.places.get(person.participant());
            if (known != null) {
                this.people.set(known - 1, person);
                return known;
            }
            if (this.people.size() >= MAX_WRITERS) {
                this.people.clear();
                this.places.clear();
            }
            this.people.add(person);
            this.places.put(person.participant(), this.people.size());
            return this.people.size();
        }
    }

    /**
     * The recent writers of one chunk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Chunk {

        /**
         * The document the chunk belongs to.
         */
        @NotNull
        private final UUID documentId;

        /**
         * Per cell the writer's place above {@link #TIME_BITS} and the second of the write below; 0 where nobody
         * wrote since the chunk was tracked.
         */
        @NotNull
        private final int[] marks = new int[GridChunk.CELLS];

        /**
         * Per cell the mark of the stroke that wrote it last, also without changing its value; 0 where nobody knows.
         */
        @NotNull
        private final int[] strokes = new int[GridChunk.CELLS];

        /**
         * Per cell the value the edit of {@link #strokes} found there.
         */
        @NotNull
        private final int[] found = new int[GridChunk.CELLS];

        /**
         * Per cell the mark of the stroke that had painted what the edit of {@link #strokes} painted over or, for a
         * cell put back, what lies there now; 0 where nobody knows.
         */
        @NotNull
        private final int[] beneath = new int[GridChunk.CELLS];

        /**
         * The second, from {@link CellWriters#base}, the chunk was written last.
         */
        private long written;

        /**
         * Creates the writers of a chunk nobody wrote yet.
         *
         * @param documentId the document
         */
        Chunk(@NotNull final UUID documentId) {
            this.documentId = documentId;
        }
    }
}
