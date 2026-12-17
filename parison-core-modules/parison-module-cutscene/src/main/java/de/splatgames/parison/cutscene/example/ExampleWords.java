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
package de.splatgames.parison.cutscene.example;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the example says and where it stands, read from the one file that the browser's copy of the example is
 * checked against.
 *
 * @param scene  the name of the scene by language
 * @param map    the name of the map by language
 * @param people the two characters
 * @param steps  the steps in order
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ExampleWords(@NotNull @Unmodifiable Map<String, String> scene, @NotNull @Unmodifiable Map<String, String> map,
                    @NotNull @Unmodifiable List<Person> people, @NotNull @Unmodifiable List<Step> steps) {

    /**
     * The languages the example is written in; the first is the fallback.
     */
    @NotNull
    @Unmodifiable
    static final List<String> LANGUAGES = List.of("en", "de", "ja");

    /**
     * The file in the jar.
     */
    @NotNull
    static final String FILE = "words.json";

    /**
     * The Tiled file of the example's map in the jar, whose named points are the places of the people.
     */
    @NotNull
    static final String MAP_FILE = "pier.tmx";

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a component is or contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ExampleWords {
        scene = Map.copyOf(scene);
        map = Map.copyOf(map);
        people = List.copyOf(people);
        steps = List.copyOf(steps);
    }

    /**
     * One of the two characters.
     *
     * @param id   the id in the scene's cast
     * @param name the name of its document by language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Person(@NotNull String id, @NotNull @Unmodifiable Map<String, String> name) {

        /**
         * Copies the name.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Person {
            name = Map.copyOf(name);
        }
    }

    /**
     * One step.
     *
     * @param id     the step's id
     * @param type   {@code line} or {@code wait}
     * @param who    the id in the cast of who speaks; empty for a wait
     * @param millis how long a wait lasts; 0 for a line
     * @param says   the step in words by language: a line's own text, otherwise a sentence about the step
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Step(@NotNull String id, @NotNull String type, @NotNull String who, int millis,
                @NotNull @Unmodifiable Map<String, String> says) {

        /**
         * Copies the words.
         *
         * @throws NullPointerException if a component is or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Step {
            says = Map.copyOf(says);
        }
    }

    /**
     * Reads the file of the jar.
     *
     * @return the words
     * @throws UncheckedIOException if the file is missing or unreadable, which is a broken jar
     */
    @NotNull
    static ExampleWords read() {
        try (InputStream in = ExampleWords.class.getResourceAsStream(FILE)) {
            if (in == null) {
                throw new UncheckedIOException(new IOException("The example's words are missing: " + FILE));
            }
            return of(JsonMapper.builder().build().readTree(in));
        } catch (final IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    /**
     * Reads the Tiled file of the example's map.
     *
     * @return the file's text
     * @throws UncheckedIOException if the file is missing or unreadable, which is a broken jar
     */
    @NotNull
    static String mapFile() {
        try (InputStream in = ExampleWords.class.getResourceAsStream(MAP_FILE)) {
            if (in == null) {
                throw new UncheckedIOException(new IOException("The example's map is missing: " + MAP_FILE));
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    /**
     * Reads the words from their JSON.
     *
     * @param json the JSON
     * @return the words
     */
    @NotNull
    static ExampleWords of(@NotNull final JsonNode json) {
        final List<Person> people = new ArrayList<>();
        for (final JsonNode person : json.get("people")) {
            people.add(new Person(person.get("id").asString(), texts(person.get("name"))));
        }
        final List<Step> steps = new ArrayList<>();
        for (final JsonNode step : json.get("steps")) {
            steps.add(new Step(step.get("id").asString(), step.get("type").asString(), step.path("who").asString(""),
                    step.path("millis").asInt(0), texts(step.get("says"))));
        }
        return new ExampleWords(texts(json.get("scene")), texts(json.get("map")), people, steps);
    }

    /**
     * Picks the text of a language, or the English one when the example has none for it.
     *
     * @param words    the texts by language
     * @param language the language tag, such as {@code de} or {@code ja-JP}
     * @return the text
     */
    @NotNull
    static String in(@NotNull final Map<String, String> words, @NotNull final String language) {
        final String base = language.toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        return words.getOrDefault(base, words.get(LANGUAGES.get(0)));
    }

    /**
     * Reads an object of texts by language.
     *
     * @param node the object
     * @return the texts
     */
    @NotNull
    private static Map<String, String> texts(@NotNull final JsonNode node) {
        final Map<String, String> texts = new LinkedHashMap<>();
        for (final String language : LANGUAGES) {
            texts.put(language, node.get(language).asString());
        }
        return texts;
    }
}
