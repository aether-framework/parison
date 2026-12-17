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

package de.splatgames.parison.story.format;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.reading.ProjectStory;
import de.splatgames.parison.story.reading.ProjectSurroundings;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Writes a file about the story for the person who asks, {@code core.story.story_export}.
 *
 * <p>The action only reads. The file holds what this person may see, and says at its top how much could not be read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoryExport {

    /**
     * The most days one request names: as many as a project reads points.
     */
    static final int MAX_CHANGED = 10_000;

    /**
     * The action, {@code core.story.story_export}.
     */
    @NotNull
    public static final ActionRef<Request, Exported> EXPORT = ActionRef.of(StoryApi.ID, "story_export", 1,
            Request.class, Exported.class);

    /**
     * Not instantiated: the action is a function.
     */
    private StoryExport() {
    }

    /**
     * Declares the action.
     *
     * @param module the module specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(EXPORT, StoryExport::export)
                .title("Write the story into a file")
                .intent(ToolIntent.READ)
                .documents(StoryApi.STORY, StoryApi.POINT, StoryApi.ARC);
    }

    /**
     * Writes the file.
     *
     * @param call the call
     * @return the file
     * @throws ActionFailure if there is no such file, or a day is none or there are too many
     */
    @NotNull
    static Exported export(@NotNull final ActionCall<Request> call) throws ActionFailure {
        final Request request = call.input();
        final StoryFile file = file(request.file());
        final Reading reading = ProjectStory.read(call.documents(), ProjectSurroundings.of(call.services(),
                call.listed(NpcApi.CHARACTER)));
        final StoryPage.Written written = file.write(new StorySource(reading, unread(call, StoryApi.STORY),
                unread(call, StoryApi.POINT), unread(call, StoryApi.ARC), days(request.changed())),
                FileLanguage.of(request.language()));
        return new Exported(file.path(), written.text(), written.complete());
    }

    /**
     * Finds the file a request names.
     *
     * @param name the name
     * @return the file
     * @throws ActionFailure if there is no such file
     */
    @NotNull
    private static StoryFile file(@NotNull final String name) throws ActionFailure {
        for (final StoryFile file : StoryFile.values()) {
            if (file.name().toLowerCase(Locale.ROOT).equals(name)) {
                return file;
            }
        }
        throw new ActionFailure("The story can be exported as \"pitch\", \"bible\" or \"status\".");
    }

    /**
     * Counts the documents of a type that are there for the person and could not be read.
     *
     * @param call the call
     * @param type the type
     * @return how many
     */
    private static int unread(@NotNull final ActionCall<Request> call, @NotNull final DocumentType<?> type) {
        return call.listed(type).size() - call.documents().documents(type).size();
    }

    /**
     * Reads the days.
     *
     * @param changed the days as the request names them
     * @return the days by the id of the point
     * @throws ActionFailure if one is none, or there are too many
     */
    @NotNull
    private static Map<String, LocalDate> days(@NotNull final List<Changed> changed) throws ActionFailure {
        if (changed.size() > MAX_CHANGED) {
            throw new ActionFailure("One request names at most " + MAX_CHANGED + " days, not " + changed.size() + ".");
        }
        final Map<String, LocalDate> days = new HashMap<>();
        for (final Changed change : changed) {
            try {
                days.put(change.id(), LocalDate.parse(change.day()));
            } catch (final DateTimeParseException none) {
                throw new ActionFailure("A day is written like 2026-01-31.");
            }
        }
        return days;
    }

    /**
     * What a person asks for.
     *
     * @param file     {@code pitch}, {@code bible} or {@code status}
     * @param language the tag of the language of everything nobody typed; English if the file has no such language
     * @param changed  the day each point was last changed on the calendar of the person, for the overview; may be
     *                 empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Request(@NotNull String file,
                          @NotNull String language,
                          @NotNull @Unmodifiable List<Changed> changed) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Request {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(language, "language");
            changed = List.copyOf(changed);
        }
    }

    /**
     * The day a point was last changed.
     *
     * @param id  the id of the point
     * @param day the day, such as {@code 2026-01-31}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Changed(@NotNull String id, @NotNull String day) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Changed {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(day, "day");
        }
    }

    /**
     * The file.
     *
     * @param name     its name
     * @param text     its text, with {@code \n} as the line end
     * @param complete whether nothing is missing in it; what is missing is said at its top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Exported(@NotNull String name, @NotNull String text, boolean complete) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Exported {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(text, "text");
        }
    }
}
