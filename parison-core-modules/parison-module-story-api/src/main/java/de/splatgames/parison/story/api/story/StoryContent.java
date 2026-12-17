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

package de.splatgames.parison.story.api.story;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.internal.Checks;
import de.splatgames.parison.story.api.internal.KeepingCodec;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The head of the story, the content of a project's one {@code core.story:story} document.
 *
 * <p>Every text is the author's own; nothing is filled in. Choosing another shape adds slots and never removes one,
 * so no answer is lost. Threads, slots and answers are elements of their own, so what two people change at the same
 * time in different ones is merged.
 *
 * <p>A text has at most 100,000 characters, a key or an id at most 128 and a list at most 10,000 elements; a value
 * past a limit is refused, never shortened.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param logline the story in a sentence or two; may be empty
 * @param setting where and when it takes place; may be empty
 * @param ending  the key of the ending the author aims for, such as {@value #ENDS_WELL}, or empty if not decided; an
 *                unknown key is carried along
 * @param shape   the key of the chosen shape in the catalog, or empty if none is chosen
 * @param threads the threads, in the order they are shown; distinct ids
 * @param slots   the slots of the chosen shape and of earlier ones; distinct ids
 * @param answers the author's answers by the key of the starter question, in stored order
 * @param kept    the stored fields this version does not know, {@link KeptFields#NONE} for a new value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StoryContent(@NotNull String logline,
                           @NotNull String setting,
                           @NotNull String ending,
                           @NotNull String shape,
                           @NotNull @Unmodifiable List<StoryThread> threads,
                           @NotNull @Unmodifiable List<StorySlot> slots,
                           @NotNull @Unmodifiable Map<String, String> answers,
                           @NotNull KeptFields kept) {

    /**
     * The key of an ending that goes well.
     */
    public static final String ENDS_WELL = "well";

    /**
     * The key of an ending that goes badly.
     */
    public static final String ENDS_BADLY = "badly";

    /**
     * The key of an ending that stays open.
     */
    public static final String ENDS_OPEN = "open";

    /**
     * A story nobody has written anything about yet.
     */
    @NotNull
    public static final StoryContent EMPTY = new StoryContent("", "", "", "", List.of(), List.of(), Map.of(),
            KeptFields.NONE);

    /**
     * Reads and writes the components by name and keeps unknown fields beside them.
     */
    @NotNull
    public static final Codec<StoryContent> CODEC = KeepingCodec.derive(StoryContent.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component breaks the rules the type names
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StoryContent {
        Checks.text(logline, "logline");
        Checks.text(setting, "setting");
        Checks.optionalKey(ending, "ending");
        Checks.optionalKey(shape, "shape");
        threads = List.copyOf(threads);
        Checks.elements(threads, StoryThread::id, "threads");
        slots = List.copyOf(slots);
        Checks.elements(slots, StorySlot::id, "slots");
        answers = Collections.unmodifiableMap(new LinkedHashMap<>(answers));
        Checks.size(answers.size(), "answers");
        answers.forEach((question, answer) -> {
            Checks.key(question, "question key");
            Checks.text(answer, "answer");
        });
        Objects.requireNonNull(kept, "kept");
    }
}
