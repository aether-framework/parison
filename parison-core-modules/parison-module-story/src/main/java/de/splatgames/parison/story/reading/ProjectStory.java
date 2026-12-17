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

package de.splatgames.parison.story.reading;

import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.StoryService;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.Surroundings;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The {@link StoryService} for one call: it reads the story's documents the caller's person may see, once, when they
 * are first asked for.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProjectStory implements StoryService {

    /**
     * The call.
     */
    @NotNull
    private final ServiceCall call;

    /**
     * The reading, {@code null} until it is first asked for; guarded by this object.
     */
    @Nullable
    private Reading reading;

    /**
     * Creates the service.
     *
     * @param call the call
     */
    private ProjectStory(@NotNull final ServiceCall call) {
        this.call = call;
    }

    /**
     * Opens the service for a call; the module declares this as the service's provider.
     *
     * @param call the call
     * @return the service
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public static StoryService open(@NotNull final ServiceCall call) {
        return new ProjectStory(Objects.requireNonNull(call, "call"));
    }

    /**
     * Reads the story from documents.
     *
     * @param documents    the documents; what is not among them is not in the reading
     * @param surroundings names what lies outside the story
     * @return the reading
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Reading read(@NotNull final ProjectDocuments documents, @NotNull final Surroundings surroundings) {
        Objects.requireNonNull(documents, "documents");
        return Reading.of(documents.documents(StoryApi.STORY).stream().findFirst().orElse(null),
                documents.documents(StoryApi.POINT), documents.documents(StoryApi.ARC), surroundings);
    }

    /**
     * Returns the whole story with every name resolved.
     *
     * @return the reading
     */
    @NotNull
    @Override
    public synchronized Reading reading() {
        Reading read = this.reading;
        if (read == null) {
            read = read(this.call.documents(), ProjectSurroundings.of(this.call.services()));
            this.reading = read;
        }
        return read;
    }
}
