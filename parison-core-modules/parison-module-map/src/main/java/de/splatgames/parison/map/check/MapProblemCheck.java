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

package de.splatgames.parison.map.check;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reports a map's problems to the project: every problem {@link Maps#problems(String)} finds for the map, the
 * contributed map checks included, as a problem of the map document.
 *
 * <p>The Map module's problems keep their code, severity and English message. A code that the project's rules for
 * problem codes do not admit, such as one with two hyphens in a row or one longer than
 * {@value Problem#MAX_CODE_LENGTH} characters, is shortened to fit; a message longer than
 * {@value Problem#MAX_MESSAGE_LENGTH} characters ends with an ellipsis. Each problem is placed on the whole document,
 * since a layer, object or cell has no path in the document's parts.
 *
 * <p>The check asks the module's own service for the problems, as the project's caller, so it sees the maps and
 * tilesets the project holds and what the modules enabled in it contribute.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapProblemCheck implements DocumentCheck<TileMap> {

    /**
     * The service versions whose problems the check reads.
     */
    @NotNull
    private static final String RANGE = "^1.0";

    /**
     * Creates the check.
     */
    public MapProblemCheck() {
        // Nothing to prepare: a run asks the service.
    }

    /**
     * Reports the problems of one map.
     *
     * @param document the map document
     * @param context  the run
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void check(@NotNull final ProjectDocument<TileMap> document, @NotNull final CheckContext context) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(context, "context");
        final Optional<Maps> maps = context.services().find(MapApi.MAPS, RANGE);
        if (maps.isEmpty()) {
            return;
        }
        final Place place = Place.of(document, DocumentPath.ROOT);
        for (final MapProblem problem : maps.get().problems(document.id())) {
            context.report(problem(problem, place));
        }
    }

    /**
     * Turns a problem of the Map module into a project problem.
     *
     * @param problem the map's problem
     * @param place   where it is placed
     * @return the project problem
     */
    @NotNull
    static Problem problem(@NotNull final MapProblem problem, @NotNull final Place place) {
        final String code = code(problem.code());
        final String message = message(problem.message().in("en"));
        return switch (problem.severity()) {
            case ERROR -> new Problem(code, Severity.ERROR, message, place, List.of());
            case WARNING -> new Problem(code, Severity.WARNING, message, place, List.of());
            case INFO -> new Problem(code, Severity.INFO, message, place, List.of());
        };
    }

    /**
     * Fits a Map module problem code to the project's rules: no two hyphens in a row, none at the end, at most
     * {@value Problem#MAX_CODE_LENGTH} characters.
     *
     * @param code the Map module's code, lower-case letters, digits and hyphens starting with a letter
     * @return the code
     */
    @NotNull
    static String code(@NotNull final String code) {
        String fitted = code.toLowerCase(Locale.ROOT).replaceAll("-{2,}", "-");
        if (fitted.length() > Problem.MAX_CODE_LENGTH) {
            fitted = fitted.substring(0, Problem.MAX_CODE_LENGTH);
        }
        while (fitted.endsWith("-")) {
            fitted = fitted.substring(0, fitted.length() - 1);
        }
        return fitted;
    }

    /**
     * Fits a message to the project's rules: on one line, at most {@value Problem#MAX_MESSAGE_LENGTH} characters.
     *
     * @param message the message
     * @return the message
     */
    @NotNull
    static String message(@NotNull final String message) {
        final String line = message.replaceAll("[\\r\\n]+", " ").strip();
        final String text = line.isEmpty() ? "The map has a problem." : line;
        return text.length() <= Problem.MAX_MESSAGE_LENGTH ? text
                : text.substring(0, Problem.MAX_MESSAGE_LENGTH - 1) + "…";
    }
}
