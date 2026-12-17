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

import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.history.service.StrokeJournal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * One live edit of a grid layer: a stroke slice ({@code grid.set}), a rectangle filled with one value
 * ({@code grid.fill}) or cleared ({@code grid.clear}).
 *
 * <p>The payload names the grid kind ({@code part}), the layer, optionally the stroke it belongs to, and either the
 * cells as a flat array {@code [x, y, value, x, y, value, ...]} or a rectangle {@code x}, {@code y}, {@code width},
 * {@code height} with a {@code value} (a fill) or without (a clear). Values are unsigned 32-bit numbers. Cells are
 * applied in order, so a cell named twice ends with its last value: within an edit and across edits, the last write of
 * a cell wins. A {@code grid.set} without cells writes nothing; a stroke sent again goes out so when later strokes
 * painted over all of it, to learn what it did if it had landed.
 *
 * <p>A {@code grid.set} may name in {@code expect} the value each of its cells must hold for it to be written, as an
 * undo does with what its stroke wrote: a cell that holds something else, because someone painted it since, is left
 * as it is. The sender's acknowledgment carries what each named cell held before in {@code was} and the cells left in
 * {@code kept} ({@link #echo()}), so the sender's undo puts back what the server held, also a value someone else
 * painted after the sender last read the cell, and never writes over a value someone painted after it.
 *
 * <p>An undo names in {@code undoes} the stroke it takes back: a cell known to be written by another stroke since is
 * left then, also when that stroke wrote the same value. An expected value given as {@code -1 - value} asks for more,
 * that the cell is known to be the stroke's own; an undo says so for cells it cannot vouch for otherwise. A redo names
 * the undo it takes back the same way, with {@code redo}: it paints, so its cells are its own stroke's afterwards. An
 * edit that names strokes in {@code own} hears in {@code own} of its acknowledgment which of its cells these had
 * written, as {@code [x, y, place, ...]} with the stroke's place in the list from 1, and of which nobody knows, as
 * {@code [x, y, 0, ...]}, and into which an undo put their value back, as {@code [x, y, -1, ...]}, so the sender does
 * not take an equal value there for its own stroke's. None of this writes a cell the same edit without it would not
 * write.
 *
 * <p>A painted edit that arrives late, after its sender had no connection, names in {@code seen} the document version
 * its sender had painted on. A cell somebody else has changed since is left then, whatever is painted there, and the
 * acknowledgment names it in {@code covered} as runs {@code [x, y, length, ...]}. An edit that names no version is
 * taken to have seen nothing.
 *
 * <p>An instance is used once, on the thread that applies it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GridOp {

    /**
     * The most cells a {@code grid.set} names.
     */
    static final int MAX_CELLS = 4096;

    /**
     * How many stored states of one chunk tell whose its cells are; a chunk with as many or more since the sender
     * painted counts as changed everywhere.
     */
    static final int MAX_LATER = 2_000;

    /**
     * The most stored states one late edit loads, over all its chunks: the document is locked meanwhile, and a filled
     * rectangle can reach 289 chunks.
     */
    static final int MAX_LOADED = 5_000;

    /**
     * The most columns and rows of a filled or cleared rectangle: 512, sixteen chunks a side.
     */
    static final int MAX_SIDE = 512;

    /**
     * The most chunks one edit may write: those a rectangle of {@value #MAX_SIDE} by {@value #MAX_SIDE} cells touches
     * at most, wherever it lies. An edit that touches more is refused as {@code too-large} before any part is read, so
     * a slice of a few kilobytes cannot make the server decode and write hundreds of chunks.
     */
    static final int MAX_CHUNKS = (MAX_SIDE / GridChunk.SIZE + 1) * (MAX_SIDE / GridChunk.SIZE + 1);

    /**
     * The most strokes an edit names in {@code own}.
     */
    static final int MAX_OWN = 64;

    /**
     * What stands in {@code own} in place of a stroke's place for a cell whose value another edit put back, as an undo
     * does: no stroke painted what lies there, which is not the same as nobody knowing who did.
     */
    static final int PUT_BACK_PLACE = -1;

    /**
     * The largest cell value, as an unsigned 32-bit number.
     */
    private static final long MAX_VALUE = 0xFFFF_FFFFL;

    /**
     * What the edit does: {@code paint}, {@code fill} or {@code clear}.
     */
    @NotNull
    private final String action;

    /**
     * The grid kind's name.
     */
    @NotNull
    private final String part;

    /**
     * The layer.
     */
    @NotNull
    private final String layer;

    /**
     * The stroke the edit belongs to.
     */
    @NotNull
    private final String stroke;

    /**
     * The cells of a set, three ints each; {@code null} for a rectangle.
     */
    @Nullable
    private final int[] cells;

    /**
     * The rectangle of a fill or clear: x, y, width, height; {@code null} for a set.
     */
    @Nullable
    private final int[] rect;

    /**
     * The value of a fill, zero for a clear.
     */
    private final int value;

    /**
     * The cells whose value changed, two ints each, filled by {@link #apply}.
     */
    @NotNull
    private int[] changed = new int[0];

    /**
     * The number of ints of {@link #changed} in use.
     */
    private int changedLength;

    /**
     * Every cell the edit wrote with the value it held before, three ints each, filled by {@link #apply}; at most
     * {@value #MAX_CELLS} cells.
     */
    @NotNull
    private int[] was = new int[0];

    /**
     * The number of ints of {@link #was} in use.
     */
    private int wasLength;

    /**
     * Whether the edit wrote more cells than {@link #was} keeps, so the acknowledgment carries none of them.
     */
    private boolean wasFull;

    /**
     * For a set, the value each cell must hold to be written, one per cell; {@code null} to write every cell.
     */
    @Nullable
    private int[] expect;

    /**
     * For a set with {@link #expect}, per cell whether it is written only if known to be the {@link #undoes} stroke's.
     */
    @Nullable
    private boolean[] sure;

    /**
     * The mark of the stroke or undo the edit takes back, or 0 when it names none.
     */
    private int undoes;

    /**
     * Whether the edit paints again what an undo took back, so its cells become its own stroke's.
     */
    private boolean redo;

    /**
     * The marks of the strokes the sender asks about; {@code null} when it asks for none.
     */
    @Nullable
    private int[] own;

    /**
     * The mark each cell carried before the edit, one per cell; empty unless the edit needs them.
     */
    @NotNull
    private int[] carried = new int[0];

    /**
     * The mark of the stroke whose value each cell held before the edit, one per cell; empty unless the edit takes one
     * back.
     */
    @NotNull
    private int[] painters = new int[0];

    /**
     * The value each named cell held before the edit, one per cell, filled by {@link #apply}.
     */
    @NotNull
    private int[] found = new int[0];

    /**
     * The number of ints of {@link #found} in use.
     */
    private int foundLength;

    /**
     * The cells a set left because they did not hold the expected value, two ints each, filled by {@link #apply}.
     */
    @NotNull
    private int[] kept = new int[0];

    /**
     * The number of ints of {@link #kept} in use.
     */
    private int keptLength;

    /**
     * Per cell named whether it was left, for an edit that expects values or arrived late; {@code null} otherwise.
     */
    @Nullable
    private boolean[] left;

    /**
     * The document version the sender had painted on, or 0 when the payload names none.
     */
    private long seen;

    /**
     * The cells left because somebody else changed them since {@link #seen}, as runs of three ints: column, row and
     * length; filled by {@link #apply}.
     */
    @NotNull
    private int[] covered = new int[0];

    /**
     * Creates an edit.
     *
     * @param action what the edit does
     * @param part   the grid kind's name
     * @param layer  the layer
     * @param stroke the stroke
     * @param cells  the cells of a set
     * @param rect   the rectangle of a fill or clear
     * @param value  the value of a fill
     */
    private GridOp(@NotNull final String action,
                   @NotNull final String part,
                   @NotNull final String layer,
                   @NotNull final String stroke,
                   @Nullable final int[] cells,
                   @Nullable final int[] rect,
                   final int value) {
        this.action = action;
        this.part = part;
        this.layer = layer;
        this.stroke = stroke;
        this.cells = cells;
        this.rect = rect;
        this.value = value;
    }

    /**
     * Reads an edit from an operation's payload.
     *
     * @param kind          the operation's kind: {@code grid.set}, {@code grid.fill} or {@code grid.clear}
     * @param data          the payload
     * @param defaultStroke the stroke id to use when the payload names none
     * @return the edit
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if the payload is malformed, or
     *                                 {@code out-of-bounds} if a cell lies beyond the grid's coordinates
     */
    @NotNull
    static GridOp parse(@NotNull final String kind,
                        @NotNull final JsonNode data,
                        @NotNull final String defaultStroke) {
        final String part = PartOps.text(data, "part");
        final String layer = PartOps.text(data, "layer");
        final String stroke = PartOps.stroke(data, defaultStroke);
        if (part == null || layer == null || !Grid.isLayerId(layer)) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        if (kind.equals(PartOps.GRID_SET)) {
            final JsonNode list = data.get("cells");
            if (list == null || !list.isArray() || list.size() % 3 != 0 || list.size() / 3 > MAX_CELLS) {
                throw new LivePartsEdit.Rejection("invalid");
            }
            final int[] cells = new int[list.size()];
            for (int index = 0; index < cells.length; index += 3) {
                cells[index] = coordinate(list.get(index));
                cells[index + 1] = coordinate(list.get(index + 1));
                cells[index + 2] = value(list.get(index + 2));
            }
            final Set<Long> touched = new HashSet<>();
            for (int index = 0; index < cells.length; index += 3) {
                touched.add(((long) Math.floorDiv(cells[index + 1], GridChunk.SIZE) << 32)
                        | (Math.floorDiv(cells[index], GridChunk.SIZE) & 0xFFFF_FFFFL));
                if (touched.size() > MAX_CHUNKS) {
                    throw new LivePartsEdit.Rejection("too-large");
                }
            }
            final GridOp op = new GridOp("paint", part, layer, stroke, cells, null, 0);
            final JsonNode expected = data.get("expect");
            if (expected != null && !expected.isNull()) {
                if (!expected.isArray() || expected.size() != cells.length / 3) {
                    throw new LivePartsEdit.Rejection("invalid");
                }
                op.undoes = named(data.get("undoes"));
                op.redo = data.path("redo").asBoolean(false);
                op.expect = new int[expected.size()];
                op.sure = new boolean[op.expect.length];
                for (int index = 0; index < op.expect.length; index++) {
                    final JsonNode each = expected.get(index);
                    op.sure[index] = op.undoes != 0 && each.isIntegralNumber() && each.canConvertToLong()
                            && each.longValue() < 0;
                    op.expect[index] = value(op.sure[index]
                            ? JsonNodeFactory.instance.numberNode(-1 - each.longValue()) : each);
                }
            }
            op.own = strokes(data.get("own"));
            op.seen = version(data.get("seen"));
            return op;
        }
        final int x = coordinate(data.get("x"));
        final int y = coordinate(data.get("y"));
        final int width = PartOps.integer(data.get("width"), 1, MAX_SIDE);
        final int height = PartOps.integer(data.get("height"), 1, MAX_SIDE);
        if ((long) x + width > Grid.MAX_COORDINATE || (long) y + height > Grid.MAX_COORDINATE) {
            throw new LivePartsEdit.Rejection("out-of-bounds");
        }
        final boolean fill = kind.equals(PartOps.GRID_FILL);
        final GridOp op = new GridOp(fill ? "fill" : "clear", part, layer, stroke, null,
                new int[] {x, y, width, height}, fill ? value(data.get("value")) : 0);
        op.own = strokes(data.get("own"));
        op.seen = version(data.get("seen"));
        return op;
    }

    /**
     * Reads the document version an edit was painted on.
     *
     * @param node the JSON value of {@code seen}
     * @return the version, or 0 when the payload names none
     */
    private static long version(@Nullable final JsonNode node) {
        return node != null && node.isIntegralNumber() && node.canConvertToLong() ? Math.max(0, node.longValue()) : 0;
    }

    /**
     * Reads the strokes an edit asks about.
     *
     * @param node the JSON value of {@code own}
     * @return their marks, or {@code null} when the payload names none
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no list of at most {@value #MAX_OWN}
     *                                 stroke ids
     */
    @Nullable
    private static int[] strokes(@Nullable final JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isArray() || node.size() > MAX_OWN) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        final int[] marks = new int[node.size()];
        for (int index = 0; index < marks.length; index++) {
            marks[index] = named(node.get(index));
        }
        return marks;
    }

    /**
     * Reads the id of another stroke.
     *
     * @param node the JSON value
     * @return the stroke's mark, or 0 when the payload names none
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no stroke id
     */
    private static int named(@Nullable final JsonNode node) {
        if (node == null || node.isNull()) {
            return 0;
        }
        final String stroke = node.isString() ? node.stringValue() : null;
        if (!StrokeJournal.isStrokeId(stroke)) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return CellWriters.mark(Objects.requireNonNull(stroke));
    }

    /**
     * Applies the edit to the locked document's parts.
     *
     * @param context the document
     * @param marks   returns the marks cells carry ({@link CellWriters#strokes}), given two ints each
     * @param painted returns the marks of the strokes whose values they hold ({@link CellWriters#painters}), likewise
     * @param late    whether the edit waited for a connection, so a cell somebody else changed since is left
     * @return the new content of every chunk the edit changed; {@code null} removes a chunk whose cells all became zero
     * @throws LivePartsEdit.Rejection with the reason {@code unknown-part} if the document type has no such grid kind,
     *                                 or the module rule's reason
     */
    @NotNull
    Map<String, JsonNode> apply(@NotNull final LivePartsEdit.Context context,
                                @NotNull final UnaryOperator<int[]> marks,
                                @NotNull final UnaryOperator<int[]> painted,
                                final boolean late) {
        final DocumentParts<?, ?> parts = context.parts();
        final Optional<PartKind<?>> found = parts.kind(this.part);
        if (found.isEmpty() || !Grid.isGridKind(found.get())) {
            throw new LivePartsEdit.Rejection("unknown-part");
        }
        if (this.count() == 0) {
            return Map.of();
        }
        @SuppressWarnings("unchecked")
        final PartKind<GridChunk> kind = (PartKind<GridChunk>) found.get();
        final int[] box = this.box();
        final Optional<String> reason = parts.checkGrid(context.head(), this.part, new GridEdit(this.layer, box[0],
                box[1], box[2], box[3], this.count(), this.values()));
        if (reason.isPresent()) {
            throw new LivePartsEdit.Rejection(reason.get());
        }
        // Applied once more after a retried transaction: what an earlier attempt noted is not this one's.
        this.changedLength = 0;
        this.wasLength = 0;
        this.wasFull = false;
        this.keptLength = 0;
        this.carried = this.undoes == 0 && this.own == null ? new int[0] : marks.apply(this.named());
        this.painters = this.undoes == 0 ? new int[0] : painted.apply(this.named());
        this.found = new int[this.count()];
        this.foundLength = 0;
        final Map<String, int[]> chunks = new LinkedHashMap<>();
        for (final String key : this.chunkKeys(kind)) {
            chunks.put(key, null);
        }
        for (final Map.Entry<String, JsonNode> stored : context.read(chunks.keySet()).entrySet()) {
            final JsonNode text = stored.getValue().get("cells");
            if (text == null || !text.isString()) {
                throw new LivePartsEdit.Rejection("invalid-part");
            }
            chunks.put(stored.getKey(), GridChunk.valuesOf(text.stringValue()));
        }
        final Set<String> dirty = new TreeSet<>();
        // An undo and a redo name what each cell must hold, which already leaves what others painted.
        this.left = late && this.expect == null ? this.cover(context, kind, chunks.keySet()) : null;
        final boolean[] covering = this.left;
        this.covered = covering == null ? new int[0] : this.runs(covering);
        if (this.cells != null) {
            if (this.expect != null) {
                this.left = new boolean[this.cells.length / 3];
            }
            for (int index = 0; index < this.cells.length; index += 3) {
                final long expected = this.expect == null ? -1 : Integer.toUnsignedLong(this.expect[index / 3]);
                final int keptBefore = this.keptLength;
                this.write(kind, chunks, dirty, this.cells[index], this.cells[index + 1], this.cells[index + 2],
                        expected, this.foreign(index / 3), covering != null && covering[index / 3]);
                if (this.expect != null) {
                    this.left[index / 3] = this.keptLength != keptBefore;
                }
            }
        } else {
            final int[] area = this.rect();
            for (int row = area[1]; row < area[1] + area[3]; row++) {
                for (int column = area[0]; column < area[0] + area[2]; column++) {
                    this.write(kind, chunks, dirty, column, row, this.value, -1, false, covering != null
                            && covering[(row - area[1]) * area[2] + column - area[0]]);
                }
            }
        }
        final Map<String, JsonNode> after = new TreeMap<>();
        for (final String key : dirty) {
            final int[] values = chunks.get(key);
            if (values == null || !GridChunk.hasCells(values)) {
                after.put(key, null);
            } else {
                final ObjectNode chunk = JsonNodeFactory.instance.objectNode();
                chunk.put("cells", GridChunk.of(values).cells());
                after.put(key, chunk);
            }
        }
        return after;
    }

    /**
     * Finds the cells somebody else changed since the sender painted them.
     *
     * <p>A cell counts when its last change after {@link #seen} was somebody else's, also if it holds the same value
     * again as before. What cannot be told apart counts as changed, so it is offered to the sender rather than written
     * over somebody's work: chunks with {@value #MAX_LATER} states or more, those that are left once an edit has
     * loaded {@value #MAX_LOADED} states, and states in another data version.
     *
     * @param context the document
     * @param kind    the grid kind
     * @param keys    the keys of the chunks the edit writes
     * @return per cell named whether it is left, or {@code null} when none is
     */
    @Nullable
    private boolean[] cover(@NotNull final LivePartsEdit.Context context,
                            @NotNull final PartKind<GridChunk> kind,
                            @NotNull final Set<String> keys) {
        // A version from the future is one of a database that was put back since: it says nothing.
        final long since = this.seen > context.version() ? 0 : this.seen;
        final Map<String, boolean[]> changedSince = new HashMap<>();
        int room = MAX_LOADED;
        // One chunk after the other, so only one chunk's states are in memory while the document is locked.
        for (final String key : context.contested(keys, since)) {
            final int limit = Math.min(MAX_LATER, room);
            final List<LivePartsEdit.Context.State> states = limit == 0 ? List.of()
                    : context.later(key, since, limit);
            room -= states.size();
            changedSince.put(key, states.size() >= limit ? everyCell() : changedByOthers(states, since));
        }
        if (changedSince.isEmpty()) {
            return null;
        }
        final int[] named = this.named();
        final boolean[] leave = new boolean[named.length / 2];
        int count = 0;
        for (int cell = 0; cell < leave.length; cell++) {
            final int x = named[cell * 2];
            final int y = named[cell * 2 + 1];
            final boolean[] chunk = changedSince.get(Grid.key(kind, this.layer, Math.floorDiv(x, GridChunk.SIZE),
                    Math.floorDiv(y, GridChunk.SIZE)).value());
            if (chunk != null && chunk[Math.floorMod(y, GridChunk.SIZE) * GridChunk.SIZE
                    + Math.floorMod(x, GridChunk.SIZE)]) {
                leave[cell] = true;
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        if (this.cells == null && this.runs(leave).length / 3 > MAX_CELLS) {
            // Too ragged to name run by run: each row is left from its first such cell to its last.
            final int width = this.rect()[2];
            for (int row = 0; row < leave.length; row += width) {
                int first = row;
                int last = row + width - 1;
                while (first <= last && !leave[first]) {
                    first++;
                }
                while (last > first && !leave[last]) {
                    last--;
                }
                if (first <= last) {
                    Arrays.fill(leave, first, last + 1, true);
                }
            }
        }
        return leave;
    }

    /**
     * Finds the cells of a chunk whose last change after a version was somebody else's. A cell the sender's own state
     * brought back to what somebody else had last made of it after the version counts as somebody else's again, as
     * after an undo.
     *
     * @param states the chunk's states as {@link LivePartsEdit.Context#later} gives them
     * @param since  the version
     * @return per cell of the chunk, row by row, whether it is one
     */
    @NotNull
    private static boolean[] changedByOthers(@NotNull final List<LivePartsEdit.Context.State> states,
                                             final long since) {
        final boolean[] others = new boolean[GridChunk.CELLS];
        final boolean[] known = new boolean[GridChunk.CELLS];
        final int[] theirs = new int[GridChunk.CELLS];
        int[] before = new int[GridChunk.CELLS];
        for (final LivePartsEdit.Context.State state : states) {
            final JsonNode text = state.content() == null ? null : state.content().get("cells");
            if (!state.readable() || (state.content() != null && (text == null || !text.isString()))) {
                return everyCell();
            }
            final int[] values = text == null ? new int[GridChunk.CELLS] : GridChunk.valuesOf(text.stringValue());
            if (state.revision() > since) {
                for (int cell = 0; cell < values.length; cell++) {
                    if (values[cell] == before[cell]) {
                        continue;
                    }
                    if (state.others()) {
                        known[cell] = true;
                        theirs[cell] = values[cell];
                    }
                    others[cell] = known[cell] && theirs[cell] == values[cell];
                }
            }
            before = values;
        }
        return others;
    }

    /**
     * Returns every cell of a chunk as somebody else's.
     *
     * @return per cell of the chunk {@code true}
     */
    @NotNull
    private static boolean[] everyCell() {
        final boolean[] all = new boolean[GridChunk.CELLS];
        Arrays.fill(all, true);
        return all;
    }

    /**
     * Joins cells named next to each other in a row into runs.
     *
     * @param chosen per cell named whether it is taken
     * @return the runs of the cells taken, three ints each: column, row and length
     */
    @NotNull
    private int[] runs(@NotNull final boolean[] chosen) {
        final int[] named = this.named();
        int[] runs = new int[48];
        int length = 0;
        for (int cell = 0; cell < chosen.length; cell++) {
            if (!chosen[cell]) {
                continue;
            }
            final int x = named[cell * 2];
            final int y = named[cell * 2 + 1];
            if (length > 0 && runs[length - 2] == y && runs[length - 3] + runs[length - 1] == x) {
                runs[length - 1]++;
                continue;
            }
            if (length + 3 > runs.length) {
                runs = Arrays.copyOf(runs, runs.length * 2);
            }
            runs[length++] = x;
            runs[length++] = y;
            runs[length++] = 1;
        }
        return Arrays.copyOf(runs, length);
    }

    /**
     * Returns the payload the other subscribers receive: the edit in its normalized form, without the document's
     * version and the notices, which the caller adds. Cells that were left are missing from a set and named as runs in
     * {@code except} for a rectangle.
     *
     * @return the payload
     */
    @NotNull
    ObjectNode payload() {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("part", this.part);
        data.put("layer", this.layer);
        data.put("stroke", this.stroke);
        if (this.cells != null) {
            final ArrayNode list = data.putArray("cells");
            for (int index = 0; index < this.cells.length; index += 3) {
                if (this.left != null && this.left[index / 3]) {
                    // A cell left as it was is no part of what the others apply.
                    continue;
                }
                list.add(this.cells[index]);
                list.add(this.cells[index + 1]);
                list.add(Integer.toUnsignedLong(this.cells[index + 2]));
            }
        } else {
            final int[] area = this.rect();
            data.put("x", area[0]);
            data.put("y", area[1]);
            data.put("width", area[2]);
            data.put("height", area[3]);
            if (this.action.equals("fill")) {
                data.put("value", Integer.toUnsignedLong(this.value));
            }
            if (this.covered.length > 0) {
                final ArrayNode except = data.putArray("except");
                for (final int each : this.covered) {
                    except.add(each);
                }
            }
        }
        return data;
    }

    /**
     * Returns the slice the stroke journal records.
     *
     * @return the slice: the cells whose value changed, within the box the edit wrote
     */
    @NotNull
    StrokeJournal.Slice slice() {
        final int[] box = this.box();
        return new StrokeJournal.Slice(this.stroke, this.action, this.part + "/" + this.layer,
                this.changedLength / 2, box[0], box[1], box[2], box[3]);
    }

    /**
     * Returns the key under which the cells' writers are remembered: the grid kind and layer.
     *
     * @return the key
     */
    @NotNull
    String target() {
        return this.part + "/" + this.layer;
    }

    /**
     * Returns what only the sender's acknowledgment carries: {@code was}, every cell the edit named with the value it
     * held before, as a flat array {@code [x, y, value, ...]} in the order named, unless the edit named more than
     * {@value #MAX_CELLS} cells; and {@code kept}, the cells left because they did not hold the expected value, as
     * {@code [x, y, ...]}, when there are any; and {@code own}, when the edit named strokes in it, as
     * {@code [x, y, place, ...]} for the cells one of them wrote (its place in the list, from 1), nobody knows of
     * ({@code 0}) or another edit put back ({@value #PUT_BACK_PLACE}); and {@code covered}, the cells of a late edit
     * left because somebody else changed them since, as {@code [x, y, length, ...]}, when there are any.
     *
     * @return the echo, or {@code null} when it would carry nothing
     */
    @Nullable
    ObjectNode echo() {
        if (this.wasFull && this.keptLength == 0 && this.covered.length == 0) {
            return null;
        }
        final ObjectNode echo = JsonNodeFactory.instance.objectNode();
        if (this.covered.length > 0) {
            final ArrayNode list = echo.putArray("covered");
            for (final int each : this.covered) {
                list.add(each);
            }
        }
        if (!this.wasFull) {
            final ArrayNode list = echo.putArray("was");
            for (int index = 0; index < this.wasLength; index += 3) {
                list.add(this.was[index]);
                list.add(this.was[index + 1]);
                list.add(Integer.toUnsignedLong(this.was[index + 2]));
            }
        }
        if (this.keptLength > 0) {
            final ArrayNode list = echo.putArray("kept");
            for (int index = 0; index < this.keptLength; index++) {
                list.add(this.kept[index]);
            }
        }
        if (this.own != null && !this.wasFull) {
            final ArrayNode list = echo.putArray("own");
            final int[] named = this.named();
            for (int index = 0; index < this.carried.length; index++) {
                final int stroke = CellWriters.strokeOf(this.carried[index]);
                int place = stroke == 0 ? 0 : this.own.length;
                while (place > 0 && this.own[place - 1] != stroke) {
                    place--;
                }
                if (place > 0 || !CellWriters.painted(this.carried[index])) {
                    list.add(named[index * 2]);
                    list.add(named[index * 2 + 1]);
                    list.add(place == 0 && stroke != 0 ? PUT_BACK_PLACE : place);
                }
            }
        }
        return echo;
    }

    /**
     * Notes the value a cell held before the edit wrote it.
     *
     * @param x        the column
     * @param y        the row
     * @param previous the value before
     */
    private void noteWas(final int x, final int y, final int previous) {
        if (this.wasFull) {
            return;
        }
        if (this.wasLength / 3 >= MAX_CELLS) {
            this.wasFull = true;
            return;
        }
        if (this.wasLength + 3 > this.was.length) {
            this.was = Arrays.copyOf(this.was, Math.max(48, this.was.length * 2));
        }
        this.was[this.wasLength++] = x;
        this.was[this.wasLength++] = y;
        this.was[this.wasLength++] = previous;
    }

    /**
     * Tells whether a cell is left because it is another stroke's than the one the edit takes back. A redo leaves only
     * a cell it must be sure of: the redo of an older step may have painted the cell in between.
     *
     * @param cell the cell's place in the set
     * @return {@code true} to leave it
     */
    private boolean foreign(final int cell) {
        if (this.undoes == 0 || CellWriters.strokeOf(this.carried[cell]) == this.undoes
                || this.painters[cell] == this.undoes) {
            return false;
        }
        return (this.sure != null && this.sure[cell]) || (!this.redo && this.painters[cell] != 0);
    }

    /**
     * Returns the cells the edit names.
     *
     * @return the cells, two ints each: column and row
     */
    @NotNull
    private int[] named() {
        if (this.cells != null) {
            final int[] named = new int[this.cells.length / 3 * 2];
            for (int index = 0; index < named.length; index += 2) {
                named[index] = this.cells[index / 2 * 3];
                named[index + 1] = this.cells[index / 2 * 3 + 1];
            }
            return named;
        }
        final int[] area = this.rect();
        final int[] named = new int[area[2] * area[3] * 2];
        for (int index = 0; index < named.length; index += 2) {
            named[index] = area[0] + index / 2 % area[2];
            named[index + 1] = area[1] + index / 2 / area[2];
        }
        return named;
    }

    /**
     * Returns the cells the edit wrote, also those whose value it left unchanged.
     *
     * @return the cells, four ints each, as {@link CellWriters#stamp} takes them: column, row, the value found there
     *         and the value written
     */
    @NotNull
    int[] writtenCells() {
        final int[] named = this.named();
        final int[] written = new int[this.found.length * 4];
        int length = 0;
        for (int index = 0; index < this.found.length; index++) {
            if (this.left == null || !this.left[index]) {
                written[length++] = named[index * 2];
                written[length++] = named[index * 2 + 1];
                written[length++] = this.found[index];
                written[length++] = this.cells == null ? this.value : this.cells[index * 3 + 2];
            }
        }
        return length == written.length ? written : Arrays.copyOf(written, length);
    }

    /**
     * Returns the marks of the strokes taken back: the one an undo or a redo names, or those a painted edit asks about,
     * which its sender had taken back before painting.
     *
     * @return the marks; none when none is named
     */
    @NotNull
    int[] undone() {
        if (this.undoes != 0) {
            return new int[] {this.undoes};
        }
        return this.own == null ? new int[0] : this.own;
    }

    /**
     * Returns the mark the written cells carry from now on: that of the edit's stroke for painting and a redo, and one
     * that belongs to no stroke for an edit that expected values, as an undo does.
     *
     * @return the mark
     */
    int mark() {
        final int mark = CellWriters.mark(this.stroke);
        return this.expect == null || this.redo ? mark : CellWriters.putBack(mark);
    }

    /**
     * Returns the cells whose value changed, in the order they were written.
     *
     * @return the cells, two ints each: column and row
     */
    @NotNull
    int[] changedCells() {
        return Arrays.copyOf(this.changed, this.changedLength);
    }

    /**
     * Writes one cell into the chunks read, remembering the chunk as dirty and the cell as changed if its value
     * differs.
     *
     * @param kind   the grid kind
     * @param chunks the chunks read, by key; {@code null} for an absent chunk
     * @param dirty  collects the keys of changed chunks
     * @param x      the column
     * @param y        the row
     * @param cell     the value
     * @param expected the value the cell must hold to be written, as an unsigned number; -1 to write it whatever it
     *                 holds
     * @param foreign  whether the cell is left whatever it holds, since another stroke wrote it
     * @param covering whether the cell is left because somebody else changed it since the edit was painted
     */
    private void write(@NotNull final PartKind<GridChunk> kind,
                       @NotNull final Map<String, int[]> chunks,
                       @NotNull final Set<String> dirty,
                       final int x,
                       final int y,
                       final int cell,
                       final long expected,
                       final boolean foreign,
                       final boolean covering) {
        final String key = Grid.key(kind, this.layer, Math.floorDiv(x, GridChunk.SIZE),
                Math.floorDiv(y, GridChunk.SIZE)).value();
        int[] values = chunks.get(key);
        final int index = Math.floorMod(y, GridChunk.SIZE) * GridChunk.SIZE + Math.floorMod(x, GridChunk.SIZE);
        final int previous = values == null ? 0 : values[index];
        this.noteWas(x, y, previous);
        this.found[this.foundLength++] = previous;
        if (covering) {
            return;
        }
        if (foreign || (expected >= 0 && Integer.toUnsignedLong(previous) != expected)) {
            if (this.keptLength + 2 > this.kept.length) {
                this.kept = Arrays.copyOf(this.kept, Math.max(32, this.kept.length * 2));
            }
            this.kept[this.keptLength++] = x;
            this.kept[this.keptLength++] = y;
            return;
        }
        if (values == null) {
            if (cell == 0) {
                return;
            }
            values = new int[GridChunk.CELLS];
            chunks.put(key, values);
        }
        if (values[index] == cell) {
            return;
        }
        values[index] = cell;
        dirty.add(key);
        if (this.changedLength + 2 > this.changed.length) {
            this.changed = Arrays.copyOf(this.changed, Math.max(64, this.changed.length * 2));
        }
        this.changed[this.changedLength++] = x;
        this.changed[this.changedLength++] = y;
    }

    /**
     * Returns the keys of the chunks the edit writes.
     *
     * @param kind the grid kind
     * @return the keys, in the order first written
     */
    @NotNull
    private List<String> chunkKeys(@NotNull final PartKind<GridChunk> kind) {
        final LinkedHashSet<String> keys = new LinkedHashSet<>();
        if (this.cells != null) {
            for (int index = 0; index < this.cells.length; index += 3) {
                keys.add(Grid.key(kind, this.layer, Math.floorDiv(this.cells[index], GridChunk.SIZE),
                        Math.floorDiv(this.cells[index + 1], GridChunk.SIZE)).value());
            }
        } else {
            final int[] area = this.rect();
            for (int chunkY = Math.floorDiv(area[1], GridChunk.SIZE);
                 chunkY <= Math.floorDiv(area[1] + area[3] - 1, GridChunk.SIZE); chunkY++) {
                for (int chunkX = Math.floorDiv(area[0], GridChunk.SIZE);
                     chunkX <= Math.floorDiv(area[0] + area[2] - 1, GridChunk.SIZE); chunkX++) {
                    keys.add(Grid.key(kind, this.layer, chunkX, chunkY).value());
                }
            }
        }
        return new ArrayList<>(keys);
    }

    /**
     * Returns the bounding box of the cells the edit writes.
     *
     * @return the leftmost column, top row, rightmost column and bottom row
     */
    @NotNull
    private int[] box() {
        if (this.cells == null) {
            final int[] area = this.rect();
            return new int[] {area[0], area[1], area[0] + area[2] - 1, area[1] + area[3] - 1};
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int index = 0; index < this.cells.length; index += 3) {
            minX = Math.min(minX, this.cells[index]);
            minY = Math.min(minY, this.cells[index + 1]);
            maxX = Math.max(maxX, this.cells[index]);
            maxY = Math.max(maxY, this.cells[index + 1]);
        }
        return new int[] {minX, minY, maxX, maxY};
    }

    /**
     * Returns the number of cells the edit writes.
     *
     * @return the count
     */
    private int count() {
        if (this.cells != null) {
            return this.cells.length / 3;
        }
        final int[] area = this.rect();
        return area[2] * area[3];
    }

    /**
     * Returns the distinct values the edit writes.
     *
     * @return the values as unsigned numbers, ascending
     */
    @NotNull
    private List<Long> values() {
        if (this.cells == null) {
            return List.of(Integer.toUnsignedLong(this.value));
        }
        final TreeSet<Long> values = new TreeSet<>();
        for (int index = 2; index < this.cells.length; index += 3) {
            values.add(Integer.toUnsignedLong(this.cells[index]));
        }
        return List.copyOf(values);
    }

    /**
     * Returns the rectangle of a fill or clear.
     *
     * @return x, y, width and height
     */
    @NotNull
    private int[] rect() {
        if (this.rect == null) {
            throw new IllegalStateException("A set of cells has no rectangle");
        }
        return this.rect;
    }

    /**
     * Reads a coordinate.
     *
     * @param node the JSON value
     * @return the coordinate
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no integer, {@code out-of-bounds} if it
     *                                 lies beyond the grid
     */
    private static int coordinate(@Nullable final JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        final long coordinate = node.longValue();
        if (coordinate < -Grid.MAX_COORDINATE || coordinate >= Grid.MAX_COORDINATE) {
            throw new LivePartsEdit.Rejection("out-of-bounds");
        }
        return (int) coordinate;
    }

    /**
     * Reads a cell value.
     *
     * @param node the JSON value
     * @return the value's bits
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no integer from 0 to 4294967295
     */
    private static int value(@Nullable final JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        final long value = node.longValue();
        if (value < 0 || value > MAX_VALUE) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return (int) value;
    }
}
