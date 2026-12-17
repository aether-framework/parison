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

package de.splatgames.parison.server.platform.mcp.tool.edit;

import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns a tool's object and cell edits of one document into the live operations a person's editor sends.
 *
 * <p>An agent's change to a map goes the way a colleague's stroke goes: through the live channel, with its base
 * checks, budgets, painting notices and broadcast. This class only translates; the encodings are the live
 * operations' own:
 * <ul>
 *   <li>an object creation becomes {@code objects.create} with {@code part}, {@code layer}, {@code id} and
 *       {@code object};</li>
 *   <li>an update becomes {@code objects.update} with {@code changes} and the {@code base} the tool read;</li>
 *   <li>a move becomes {@code objects.move} with the new anchor's {@code x} and {@code y} and the {@code base};</li>
 *   <li>a deletion becomes {@code objects.delete} with the {@code base};</li>
 *   <li>cells become {@code grid.set} operations, one per grid kind and layer with at most {@value #MAX_CELLS}
 *       cells each, as the flat array {@code [x, y, value, ...]}, with each cell's base in {@code expect}. The live
 *       channel writes a cell only while it still holds its base and leaves it otherwise (reporting it in the
 *       acknowledgment's {@code kept}), so an agent's cell edit, judged an addition because the tool read the cell
 *       empty, never overwrites a stroke a person made since.</li>
 * </ul>
 * Object operations keep the order of their edits and come first; the cell operations follow, grouped by kind and
 * layer in the order each group first appears. Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveOps {

    /**
     * The most cells one {@code grid.set} carries, the live channel's own limit.
     */
    public static final int MAX_CELLS = 4096;

    /**
     * Not instantiable.
     */
    private LiveOps() {
    }

    /**
     * Translates edits of one document.
     *
     * @param edits object and cell edits, all of one document
     * @return the operations with the number of edits each carries, in the order described on the type
     * @throws IllegalArgumentException if an edit is neither an object nor a cell edit
     * @throws NullPointerException     if {@code edits} or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Batch> of(@NotNull final List<? extends Edit> edits) {
        final List<Batch> ops = new ArrayList<>();
        final Map<String, List<Edit.CellEdit>> cells = new LinkedHashMap<>();
        for (final Edit edit : edits) {
            switch (Objects.requireNonNull(edit, "edit")) {
                case final Edit.ObjectEdit object -> ops.add(new Batch(object(object), 1));
                case final Edit.CellEdit cell -> cells.computeIfAbsent(cell.part() + '\n' + cell.layer(),
                        key -> new ArrayList<>()).add(cell);
                default -> throw new IllegalArgumentException("Only object and cell edits travel live: " + edit);
            }
        }
        for (final List<Edit.CellEdit> group : cells.values()) {
            for (int start = 0; start < group.size(); start += MAX_CELLS) {
                final List<Edit.CellEdit> slice = group.subList(start, Math.min(group.size(), start + MAX_CELLS));
                ops.add(new Batch(cells(slice), slice.size()));
            }
        }
        return List.copyOf(ops);
    }

    /**
     * Returns the payload of an object edit, as its live operation carries it.
     *
     * @param edit the edit
     * @return the payload
     */
    @NotNull
    public static ObjectNode payload(@NotNull final Edit.ObjectEdit edit) {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("part", edit.part());
        data.put("layer", edit.layer());
        data.put("id", edit.id());
        final JsonNode content = edit.content();
        switch (edit.action()) {
            case CREATE -> data.set("object", Objects.requireNonNull(content, "content").deepCopy());
            case UPDATE -> data.set("changes", Objects.requireNonNull(content, "content").deepCopy());
            case MOVE -> {
                data.set("x", Objects.requireNonNull(content, "content").path("x").deepCopy());
                data.set("y", content.path("y").deepCopy());
            }
            case DELETE -> {
                // A deletion carries only what the tool read.
            }
        }
        if (edit.base() != null) {
            data.set("base", edit.base().deepCopy());
        }
        return data;
    }

    /**
     * Translates one object edit.
     *
     * @param edit the edit
     * @return the operation
     */
    @NotNull
    private static SubmittedOp object(@NotNull final Edit.ObjectEdit edit) {
        return new SubmittedOp(edit.action().liveKind(), payload(edit));
    }

    /**
     * Translates cells of one grid kind and layer.
     *
     * @param cells the cells, at most {@value #MAX_CELLS}
     * @return the operation
     */
    @NotNull
    private static SubmittedOp cells(@NotNull final List<Edit.CellEdit> cells) {
        final ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("part", cells.getFirst().part());
        data.put("layer", cells.getFirst().layer());
        final ArrayNode flat = data.putArray("cells");
        final ArrayNode expect = data.putArray("expect");
        for (final Edit.CellEdit cell : cells) {
            flat.add(cell.x()).add(cell.y()).add(cell.value());
            expect.add(cell.base());
        }
        return new SubmittedOp("grid.set", data);
    }

    /**
     * One live operation and how many of the tool's edits it carries.
     *
     * @param op    the operation
     * @param edits how many edits it carries, at least 1
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Batch(@NotNull SubmittedOp op, int edits) {

        /**
         * Validates the components.
         *
         * @throws IllegalArgumentException if {@code edits} is below 1
         * @throws NullPointerException     if {@code op} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Batch {
            Objects.requireNonNull(op, "op");
            if (edits < 1) {
                throw new IllegalArgumentException("An operation carries at least one edit");
            }
        }
    }
}
