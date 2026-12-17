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

package de.splatgames.parison.module.api.tool.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.fixture.Seeds;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Applies random sequences of edits, fresh and stale, and checks the applier's invariants after every edit: the input
 * is never changed, a refused or already-applied edit changes nothing, an applied edit changes exactly its place, an
 * edit applied once is already there the second time, and applying a call at once equals applying it edit by edit.
 * Objects and cells are checked against a model of the plot, with the plot's rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditApplierPropertyTest {

    /**
     * The edits per seed.
     */
    private static final int STEPS = 300;

    /**
     * The node factory.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The whole document.
     */
    @NotNull
    private static final DocumentRef DOC = DocumentRef.of("doc");

    /**
     * The parted document.
     */
    @NotNull
    private static final DocumentRef PLOT = DocumentRef.of("plot");

    /**
     * The applier under test.
     */
    @NotNull
    private static final JsonEditApplier APPLIER = new JsonEditApplier(new PartedContext(PLOT, "created-"));

    /**
     * The term ids the generator uses.
     */
    @NotNull
    private static final String[] TERMS = {"sword", "shield", "bow", "a/b", "{x}", "~"};

    /**
     * The object ids the generator uses.
     */
    @NotNull
    private static final String[] IDS = {"019a0000-0000-7000-8000-000000000001", "019a0000-0000-7000-8000-000000000002",
        "019a0000-0000-7000-8000-000000000003", "019a0000-0000-7000-8000-000000000004"};

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 7L, 1_001L, 65_537L, 424_242L, 9_999_991L, 31L, 777L, 123_456_789L);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("path edits keep every invariant, edit by edit and as one call")
    void pathEditsKeepTheirInvariants(final long seed) {
        final Random random = new Random(seed);
        JsonNode document = randomDocument(random);
        final JsonNode start = document.deepCopy();
        final List<Edit> all = new ArrayList<>();
        final List<EditApplier.Kind> kinds = new ArrayList<>();
        for (int step = 0; step < STEPS; step++) {
            final Edit.PathEdit edit = randomPathEdit(random, document);
            final JsonNode before = document.deepCopy();
            final EditApplier.Applied applied = APPLIER.apply(Map.of(DOC, document), List.of(edit));
            final EditApplier.Outcome outcome = applied.outcomes().getFirst();
            final JsonNode after = applied.documents().get(DOC);
            final String where = "seed " + seed + ", step " + step + ", " + edit;

            assertThat(document).as("input untouched, %s", where).isEqualTo(before);
            final JsonNode current = read(before, edit.path());
            assertThat(sameOrBothAbsent(outcome.current(), current)).as("current, %s", where).isTrue();
            switch (outcome.kind()) {
                case REFUSED -> {
                    assertThat(after).as("refused changes nothing, %s", where).isEqualTo(before);
                    assertThat(!sameOrBothAbsent(current, edit.base()) || !fits(before, edit.path())
                            || renamesAnElement(edit.path()) || edit.path().segments().getLast().element())
                            .as("refused for a reason, %s", where).isTrue();
                }
                case ALREADY -> {
                    assertThat(after).as("already changes nothing, %s", where).isEqualTo(before);
                    assertThat(sameOrBothAbsent(current, edit.value())).as("already there, %s", where).isTrue();
                }
                case APPLIED -> {
                    assertThat(sameOrBothAbsent(current, edit.base())).as("base held, %s", where).isTrue();
                    assertThat(sameOrBothAbsent(read(after, edit.path()), edit.value()))
                            .as("value set, %s", where).isTrue();
                    assertThat(leavesOutside(after, edit.path())).as("nothing else changed, %s", where)
                            .isEqualTo(leavesOutside(before, edit.path()));
                    final EditApplier.Kind again = APPLIER.apply(Map.of(DOC, after), List.of(edit)).outcomes()
                            .getFirst().kind();
                    assertThat(again).as("second time already, %s", where).isEqualTo(EditApplier.Kind.ALREADY);
                }
            }
            all.add(edit);
            kinds.add(outcome.kind());
            document = after;
        }
        final EditApplier.Applied once = APPLIER.apply(Map.of(DOC, start), all);
        assertThat(once.documents().get(DOC)).as("seed %d: one call equals edit by edit", seed).isEqualTo(document);
        assertThat(once.outcomes().stream().map(EditApplier.Outcome::kind).toList()).isEqualTo(kinds);
        assertThat(kinds).as("seed %d: every outcome occurs", seed).contains(EditApplier.Kind.APPLIED,
                EditApplier.Kind.ALREADY, EditApplier.Kind.REFUSED);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("object and cell edits agree with a model of the plot and its rules")
    void partEditsAgreeWithAModel(final long seed) {
        final Random random = new Random(seed);
        final Map<String, Plot.Spot> spots = new TreeMap<>();
        final Map<Long, Long> cells = new HashMap<>();
        JsonNode document = Plot.PARTS.toJson(new Plot(new Plot.Head(64, 48), new Grid(), new ObjectSet<>()))
                .getOrThrow(AssertionError::new);
        final JsonNode start = document.deepCopy();
        final List<Edit> all = new ArrayList<>();
        final List<EditApplier.Kind> kinds = new ArrayList<>();
        for (int step = 0; step < STEPS; step++) {
            final boolean cell = random.nextBoolean();
            final Edit edit = cell ? randomCellEdit(random, cells) : randomObjectEdit(random, spots);
            final EditApplier.Kind expected = cell ? expectCell((Edit.CellEdit) edit, cells)
                    : expectObject((Edit.ObjectEdit) edit, spots);
            final JsonNode before = document.deepCopy();
            final EditApplier.Applied applied = APPLIER.apply(Map.of(PLOT, document), List.of(edit));
            final String where = "seed " + seed + ", step " + step + ", " + edit;

            assertThat(document).as("input untouched, %s", where).isEqualTo(before);
            assertThat(applied.outcomes().getFirst().kind()).as(where).isEqualTo(expected);
            document = applied.documents().get(PLOT);
            if (expected != EditApplier.Kind.APPLIED) {
                assertThat(document).as("unchanged, %s", where).isEqualTo(before);
            }
            final Plot plot = Plot.PARTS.fromJson(document).getOrThrow(message -> new AssertionError(where + ": "
                    + message));
            assertThat(plot.spots().objects()).as(where).isEqualTo(spots);
            for (final Map.Entry<Long, Long> entry : cells.entrySet()) {
                final int x = (int) (entry.getKey() >> 32);
                final int y = (int) (long) entry.getKey();
                assertThat(Integer.toUnsignedLong(plot.ground().get(x, y))).as(where).isEqualTo(entry.getValue());
            }
            assertThat(Plot.PARTS.toJson(plot).getOrThrow(AssertionError::new)).as("canonical, %s", where)
                    .isEqualTo(document);
            all.add(edit);
            kinds.add(expected);
        }
        final EditApplier.Applied once = APPLIER.apply(Map.of(PLOT, start), all);
        assertThat(once.documents().get(PLOT)).as("seed %d: one call equals edit by edit", seed).isEqualTo(document);
        assertThat(once.outcomes().stream().map(EditApplier.Outcome::kind).toList()).isEqualTo(kinds);
    }

    /**
     * Returns the outcome the model expects of a cell edit, and applies it to the model.
     *
     * @param edit  the edit
     * @param cells the model's cells
     * @return the expected outcome
     */
    @NotNull
    private static EditApplier.Kind expectCell(@NotNull final Edit.CellEdit edit,
                                               @NotNull final Map<Long, Long> cells) {
        if (!edit.layer().equals("ground") || edit.x() < 0 || edit.y() < 0 || edit.x() >= 64 || edit.y() >= 48) {
            return EditApplier.Kind.REFUSED;
        }
        final long key = ((long) edit.x() << 32) | (edit.y() & 0xFFFF_FFFFL);
        if (cells.getOrDefault(key, 0L) == edit.value()) {
            return EditApplier.Kind.ALREADY;
        }
        cells.put(key, edit.value());
        return EditApplier.Kind.APPLIED;
    }

    /**
     * Returns the outcome the model expects of an object edit, and applies it to the model.
     *
     * @param edit  the edit
     * @param spots the model's spots
     * @return the expected outcome
     */
    @NotNull
    private static EditApplier.Kind expectObject(@NotNull final Edit.ObjectEdit edit,
                                                 @NotNull final Map<String, Plot.Spot> spots) {
        final Plot.Spot now = spots.get(edit.id());
        final JsonNode content = edit.content();
        final JsonNode base = edit.base();
        return switch (edit.action()) {
            case CREATE -> {
                final Plot.Spot created = spot(content);
                if (now != null) {
                    yield now.equals(created) ? EditApplier.Kind.ALREADY : EditApplier.Kind.REFUSED;
                }
                if (created.name().length() > 8) {
                    yield EditApplier.Kind.REFUSED;
                }
                spots.put(edit.id(), created);
                yield EditApplier.Kind.APPLIED;
            }
            case DELETE -> {
                if (now == null) {
                    yield EditApplier.Kind.ALREADY;
                }
                if (!now.equals(spot(base))) {
                    yield EditApplier.Kind.REFUSED;
                }
                spots.remove(edit.id());
                yield EditApplier.Kind.APPLIED;
            }
            case UPDATE -> {
                if (now == null) {
                    yield EditApplier.Kind.REFUSED;
                }
                final String name = content.get("name").stringValue();
                final String seen = base.get("name").stringValue();
                if (!now.name().equals(seen) && !now.name().equals(name)) {
                    yield EditApplier.Kind.REFUSED;
                }
                if (now.name().equals(name)) {
                    yield EditApplier.Kind.ALREADY;
                }
                if (name.length() > 8) {
                    yield EditApplier.Kind.REFUSED;
                }
                spots.put(edit.id(), new Plot.Spot(name, now.x(), now.y()));
                yield EditApplier.Kind.APPLIED;
            }
            case MOVE -> {
                if (now == null) {
                    yield EditApplier.Kind.REFUSED;
                }
                final double x = content.get("x").doubleValue();
                final double y = content.get("y").doubleValue();
                final boolean xHolds = now.x() == base.get("x").doubleValue() || now.x() == x;
                final boolean yHolds = now.y() == base.get("y").doubleValue() || now.y() == y;
                if (!xHolds || !yHolds) {
                    yield EditApplier.Kind.REFUSED;
                }
                if (now.x() == x && now.y() == y) {
                    yield EditApplier.Kind.ALREADY;
                }
                spots.put(edit.id(), new Plot.Spot(now.name(), x, y));
                yield EditApplier.Kind.APPLIED;
            }
        };
    }

    /**
     * Reads a spot from its JSON.
     *
     * @param json the spot's fields
     * @return the spot
     */
    @NotNull
    private static Plot.Spot spot(@NotNull final JsonNode json) {
        return new Plot.Spot(json.get("name").stringValue(), json.get("x").doubleValue(), json.get("y").doubleValue());
    }

    /**
     * Generates a cell edit, its base read from the model or stale.
     *
     * @param random the source of chance
     * @param cells  the model's cells
     * @return the edit
     */
    @NotNull
    private static Edit.CellEdit randomCellEdit(@NotNull final Random random, @NotNull final Map<Long, Long> cells) {
        final int x = random.nextInt(70) - 3;
        final int y = random.nextInt(54) - 3;
        final long current = cells.getOrDefault(((long) x << 32) | (y & 0xFFFF_FFFFL), 0L);
        final long base = random.nextInt(4) == 0 ? random.nextInt(3) : current;
        final long value = switch (random.nextInt(5)) {
            case 0 -> 0;
            case 1 -> 0xFFFF_FFFFL;
            case 2 -> current;
            default -> 1 + random.nextInt(4);
        };
        return new Edit.CellEdit(PLOT, "tiles", random.nextInt(20) == 0 ? "roof" : "ground", x, y, base, value);
    }

    /**
     * Generates an object edit, its base read from the model or stale.
     *
     * @param random the source of chance
     * @param spots  the model's spots
     * @return the edit
     */
    @NotNull
    private static Edit.ObjectEdit randomObjectEdit(@NotNull final Random random,
                                                    @NotNull final Map<String, Plot.Spot> spots) {
        final String id = IDS[random.nextInt(IDS.length)];
        final Plot.Spot now = spots.getOrDefault(id, new Plot.Spot("Ghost", 1.0, 1.0));
        final boolean stale = random.nextInt(4) == 0;
        final String name = switch (random.nextInt(4)) {
            case 0 -> "Well";
            case 1 -> "Gate";
            case 2 -> "Very long name";
            default -> now.name();
        };
        final double x = random.nextBoolean() ? now.x() : random.nextInt(2000) - 1000 + random.nextInt(2) * 0.5;
        final double y = random.nextBoolean() ? now.y() : random.nextInt(2000) - 1000;
        return switch (random.nextInt(4)) {
            case 0 -> new Edit.ObjectEdit(PLOT, "spots", "spots", id, Edit.ObjectAction.CREATE,
                    spotJson(name, x, y), null);
            case 1 -> new Edit.ObjectEdit(PLOT, "spots", "spots", id, Edit.ObjectAction.UPDATE,
                    NODES.objectNode().put("name", name),
                    NODES.objectNode().put("name", stale ? "Stale" : now.name()));
            case 2 -> new Edit.ObjectEdit(PLOT, "spots", "spots", id, Edit.ObjectAction.MOVE,
                    NODES.objectNode().put("x", x).put("y", y),
                    NODES.objectNode().put("x", stale ? -7.0 : now.x()).put("y", now.y()));
            default -> new Edit.ObjectEdit(PLOT, "spots", "spots", id, Edit.ObjectAction.DELETE, null,
                    stale ? spotJson("Stale", now.x(), now.y()) : spotJson(now.name(), now.x(), now.y()));
        };
    }

    /**
     * Writes a spot as JSON.
     *
     * @param name the name
     * @param x    the column
     * @param y    the row
     * @return the object
     */
    @NotNull
    private static ObjectNode spotJson(@NotNull final String name, final double x, final double y) {
        return NODES.objectNode().put("name", name).put("x", x).put("y", y);
    }

    /**
     * Generates a document with terms, nested objects, a plain array and numbers.
     *
     * @param random the source of chance
     * @return the document
     */
    @NotNull
    private static JsonNode randomDocument(@NotNull final Random random) {
        final ObjectNode root = NODES.objectNode();
        final ArrayNode terms = root.putArray("terms");
        for (final String id : TERMS) {
            if (random.nextBoolean()) {
                terms.add(term(random, id));
            }
        }
        root.put("count", random.nextInt(3));
        root.putArray("tags").add("a").add(NODES.objectNode().put("id", "a"));
        root.putObject("meta").put("title", "T").putObject("inner").putNull("nothing");
        return root;
    }

    /**
     * Generates a term.
     *
     * @param random the source of chance
     * @param id     its id
     * @return the term
     */
    @NotNull
    private static ObjectNode term(@NotNull final Random random, @NotNull final String id) {
        final ObjectNode term = NODES.objectNode().put("id", id);
        final ObjectNode translations = term.putObject("translations");
        if (random.nextBoolean()) {
            translations.put("ja", "剣");
        }
        term.put("weight", random.nextInt(3));
        return term;
    }

    /**
     * Generates a path edit: a place that exists or not, a base that holds or is stale, a value or a removal.
     *
     * @param random   the source of chance
     * @param document the current document
     * @return the edit
     */
    @NotNull
    private static Edit.PathEdit randomPathEdit(@NotNull final Random random, @NotNull final JsonNode document) {
        final List<DocumentPath> places = new ArrayList<>(leaves(document, DocumentPath.ROOT, new TreeMap<>())
                .keySet().stream().map(DocumentPath::parse).toList());
        final String term = TERMS[random.nextInt(TERMS.length)];
        places.add(DocumentPath.ROOT.property("terms").element(term));
        places.add(DocumentPath.ROOT.property("terms").element(term).property("translations").property("de"));
        places.add(DocumentPath.ROOT.property("terms").element(term).property("weight"));
        places.add(DocumentPath.ROOT.property("meta").property("added"));
        places.add(DocumentPath.ROOT.property("missing").property("deep"));
        places.add(DocumentPath.ROOT.property("tags").element("a"));
        places.add(DocumentPath.ROOT.property("count").property("x"));
        final DocumentPath path = places.get(random.nextInt(places.size()));
        final JsonNode current = read(document, path);
        final JsonNode base = switch (random.nextInt(5)) {
            case 0 -> null;
            case 1 -> NODES.stringNode("stale");
            default -> current == null ? null : current.deepCopy();
        };
        final boolean element = path.segments().getLast().element();
        JsonNode value = switch (random.nextInt(6)) {
            case 0 -> null;
            case 1 -> NODES.nullNode();
            case 2 -> NODES.numberNode(new BigDecimal(random.nextInt(3) + ".0"));
            case 3 -> current == null ? NODES.stringNode("x") : current.deepCopy();
            default -> NODES.stringNode("v" + random.nextInt(3));
        };
        if (element && value != null && random.nextInt(4) != 0) {
            value = term(random, path.segments().getLast().name());
        }
        if (base == null && value == null) {
            value = NODES.stringNode("new");
        }
        return new Edit.PathEdit(DOC, path, base, value);
    }

    /**
     * Returns whether the parent of a place exists and can hold it: an object for a property, an array of objects
     * with ids for an element.
     *
     * @param document the document
     * @param path     the path
     * @return {@code true} if the place can be written
     */
    private static boolean fits(@NotNull final JsonNode document, @NotNull final DocumentPath path) {
        final List<DocumentPath.Segment> segments = path.segments();
        final JsonNode parent = read(document, new DocumentPath(segments.subList(0, segments.size() - 1)));
        if (parent == null) {
            return false;
        }
        return segments.getLast().element() ? parent.isArray() && idArray(parent) : parent.isObject();
    }

    /**
     * Returns whether a path names the id of an element, which identifies the element and never changes.
     *
     * @param path the path
     * @return {@code true} for {@code .../{x}/id}
     */
    private static boolean renamesAnElement(@NotNull final DocumentPath path) {
        final List<DocumentPath.Segment> segments = path.segments();
        return segments.size() >= 2 && !segments.getLast().element() && segments.getLast().name().equals("id")
                && segments.get(segments.size() - 2).element();
    }

    /**
     * Reads the value at a path, independently of the applier.
     *
     * @param document the document
     * @param path     the path
     * @return the value, or {@code null} if there is none
     */
    @Nullable
    private static JsonNode read(@NotNull final JsonNode document, @NotNull final DocumentPath path) {
        JsonNode node = document;
        for (final DocumentPath.Segment segment : path.segments()) {
            if (node == null) {
                return null;
            }
            if (segment.element()) {
                JsonNode found = null;
                if (node.isArray()) {
                    for (final JsonNode element : node) {
                        if (!element.isObject() || !element.path("id").isString()) {
                            return null;
                        }
                        if (element.get("id").stringValue().equals(segment.name())) {
                            found = element;
                        }
                    }
                }
                node = found;
            } else {
                node = node.isObject() ? node.get(segment.name()) : null;
            }
        }
        return node;
    }

    /**
     * Returns every leaf of a document outside a place, by path.
     *
     * @param document the document
     * @param place    the place to leave out, with everything below it
     * @return the leaves by path text
     */
    @NotNull
    private static Map<String, JsonNode> leavesOutside(@NotNull final JsonNode document,
                                                       @NotNull final DocumentPath place) {
        final Map<String, JsonNode> leaves = leaves(document, DocumentPath.ROOT, new TreeMap<>());
        leaves.keySet().removeIf(path -> DocumentPath.parse(path).isWithin(place)
                || place.isWithin(DocumentPath.parse(path)));
        return leaves;
    }

    /**
     * Collects the leaves of a value: everything that is not an object or an array of objects with ids.
     *
     * @param value  the value
     * @param at     its path
     * @param leaves receives the leaves by path text
     * @return {@code leaves}
     */
    @NotNull
    private static Map<String, JsonNode> leaves(@NotNull final JsonNode value, @NotNull final DocumentPath at,
                                                @NotNull final Map<String, JsonNode> leaves) {
        if (value.isObject() && !value.isEmpty()) {
            for (final Map.Entry<String, JsonNode> property : value.properties()) {
                leaves(property.getValue(), at.property(property.getKey()), leaves);
            }
        } else if (value.isArray() && !value.isEmpty() && idArray(value)) {
            for (final JsonNode element : value) {
                leaves(element, at.element(element.get("id").stringValue()), leaves);
            }
        } else {
            leaves.put(at.toString(), value);
        }
        return leaves;
    }

    /**
     * Returns whether an array's elements are objects with unique string ids.
     *
     * @param array the array
     * @return {@code true} for such an array
     */
    private static boolean idArray(@NotNull final JsonNode array) {
        final Set<String> ids = new HashSet<>();
        for (final JsonNode element : array) {
            if (!element.isObject() || !element.path("id").isString() || !ids.add(element.get("id").stringValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares two values at a path: absent equals only absent, numbers by value.
     *
     * @param left  a value, or {@code null}
     * @param right a value, or {@code null}
     * @return {@code true} if both are absent or equal
     */
    private static boolean sameOrBothAbsent(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        if (left == null || right == null) {
            return left == null && right == null;
        }
        if (left.isNumber() && right.isNumber()) {
            return left.decimalValue().compareTo(right.decimalValue()) == 0;
        }
        return left.equals(right);
    }
}
