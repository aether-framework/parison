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

package de.splatgames.parison.story.catalog;

import de.splatgames.parison.module.api.LocalizedText;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Everything the Story module asks: the starter questions, the endings to choose from, and the shapes with their slots.
 *
 * <p>The catalog is a data file of the module, {@code catalog.json}, which the web interface shows as well. Every text
 * is present in English, German and Japanese; a text without one of them is refused when the file is read. The order in
 * the file is the order in which the module asks and shows.
 *
 * <p>A story keeps ids from here and may outlive them, so the lookups answer an unknown id with an empty result.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param questions the starter questions in the order they are asked
 * @param endings   the choices for the question of the kind {@link AnswerKind#ENDING}
 * @param shapes    the shapes in the order they are offered
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StoryCatalog(@NotNull @Unmodifiable List<StarterQuestion> questions,
                           @NotNull @Unmodifiable List<Ending> endings,
                           @NotNull @Unmodifiable List<Shape> shapes) {

    /**
     * The name of the data file beside the class.
     */
    @NotNull
    private static final String FILE = "catalog.json";

    /**
     * The catalog the module ships, read once.
     */
    @NotNull
    private static final StoryCatalog SHIPPED = read();

    /**
     * Copies the lists and checks that the ids fit together.
     *
     * @throws NullPointerException if a list or an element is {@code null}
     * @throws IllegalArgumentException if two questions, two endings, two shapes or two slots of any shapes share an
     *                                  id, or an ending suggests a shape that does not exist
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StoryCatalog {
        questions = List.copyOf(questions);
        endings = List.copyOf(endings);
        shapes = List.copyOf(shapes);
        distinct("question", questions.stream().map(StarterQuestion::id).toList());
        distinct("ending", endings.stream().map(Ending::id).toList());
        final List<String> shapeIds = shapes.stream().map(Shape::id).toList();
        distinct("shape", shapeIds);
        distinct("slot", shapes.stream().flatMap(shape -> shape.slots().stream()).map(ShapeSlot::id).toList());
        for (final Ending ending : endings) {
            if (!shapeIds.contains(ending.shape())) {
                throw new IllegalArgumentException("The ending \"" + ending.id() + "\" suggests the unknown shape \""
                        + ending.shape() + "\"");
            }
        }
    }

    /**
     * Returns the catalog the module ships.
     *
     * @return the catalog
     */
    @NotNull
    public static StoryCatalog shipped() {
        return SHIPPED;
    }

    /**
     * Returns the starter question with an id.
     *
     * @param id the id
     * @return the question, or empty if the catalog has none with this id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<StarterQuestion> question(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.questions.stream().filter(question -> question.id().equals(id)).findFirst();
    }

    /**
     * Returns the shape with an id.
     *
     * @param id the id
     * @return the shape, or empty if the catalog has none with this id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<Shape> shape(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.shapes.stream().filter(shape -> shape.id().equals(id)).findFirst();
    }

    /**
     * Returns the slot with an id, whichever shape it belongs to.
     *
     * <p>A story keeps the answers of a shape it no longer uses, so a slot is looked up without its shape.
     *
     * @param id the id
     * @return the slot, or empty if no shape has a slot with this id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<ShapeSlot> slot(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.shapes.stream().flatMap(shape -> shape.slots().stream()).filter(slot -> slot.id().equals(id))
                .findFirst();
    }

    /**
     * Builds a catalog from its data file's JSON.
     *
     * @param root the JSON
     * @return the catalog
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalArgumentException if a value is missing, a text lacks a language, or the ids do not fit together
     */
    @NotNull
    static StoryCatalog parse(@NotNull final JsonNode root) {
        final List<StarterQuestion> questions = new ArrayList<>();
        for (final JsonNode node : root.path("questions")) {
            questions.add(new StarterQuestion(value(node, "id"), AnswerKind.of(value(node, "kind")),
                    text(node, "question"), text(node, "hint"), text(node, "example")));
        }
        final List<Ending> endings = new ArrayList<>();
        for (final JsonNode node : root.path("endings")) {
            endings.add(new Ending(value(node, "id"), value(node, "shape"), text(node, "label")));
        }
        final List<Shape> shapes = new ArrayList<>();
        for (final JsonNode node : root.path("shapes")) {
            final List<ShapeSlot> slots = new ArrayList<>();
            for (final JsonNode slot : node.path("slots")) {
                slots.add(new ShapeSlot(value(slot, "id"), text(slot, "label"), text(slot, "question"),
                        text(slot, "example")));
            }
            shapes.add(new Shape(value(node, "id"), text(node, "name"), text(node, "fits"),
                    text(node, "exampleGame"), slots));
        }
        return new StoryCatalog(questions, endings, shapes);
    }

    /**
     * Reads the shipped catalog.
     *
     * @return the catalog
     * @throws UncheckedIOException if the data file cannot be read
     * @throws IllegalStateException if the data file is missing
     */
    @NotNull
    private static StoryCatalog read() {
        try (InputStream in = StoryCatalog.class.getResourceAsStream(FILE)) {
            if (in == null) {
                throw new IllegalStateException("The module's " + FILE + " is missing");
            }
            return parse(JsonMapper.builder().build().readTree(in));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads a text in its three languages.
     *
     * @param node the object that holds the text
     * @param name the name of the text
     * @return the text, English with its German and Japanese translations
     * @throws IllegalArgumentException if a language is missing or blank, or the text is too long
     */
    @NotNull
    private static LocalizedText text(@NotNull final JsonNode node, @NotNull final String name) {
        final JsonNode languages = node.path(name);
        return LocalizedText.of(value(languages, "en"),
                Map.of("de", value(languages, "de"), "ja", value(languages, "ja")));
    }

    /**
     * Reads a string.
     *
     * @param node the object that holds the string
     * @param name the name of the string
     * @return the string
     * @throws IllegalArgumentException if the object has no string of this name
     */
    @NotNull
    private static String value(@NotNull final JsonNode node, @NotNull final String name) {
        final JsonNode value = node.path(name);
        if (!value.isString()) {
            throw new IllegalArgumentException("The string \"" + name + "\" is missing in " + node);
        }
        return value.stringValue();
    }

    /**
     * Checks that no id occurs twice.
     *
     * @param what what the ids belong to, for the message
     * @param ids  the ids
     * @throws IllegalArgumentException if an id occurs twice
     */
    private static void distinct(@NotNull final String what, @NotNull final List<String> ids) {
        final Set<String> seen = new HashSet<>();
        for (final String id : ids) {
            if (!seen.add(id)) {
                throw new IllegalArgumentException("Two " + what + "s have the id \"" + id + "\"");
            }
        }
    }
}
