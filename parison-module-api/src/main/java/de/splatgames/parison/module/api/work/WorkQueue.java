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

package de.splatgames.parison.module.api.work;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A kind of open work in documents of one type, named in the words of the people who do it.
 *
 * <p>A queue answers "what needs me here?": {@code Unplaced spawn points}, {@code Lines to record},
 * {@code Characters without a portrait}. A document type declares its queues with {@link DocumentSpec#queue(WorkQueue)}
 * and counts them per document with {@link DocumentSpec#work(java.util.function.Function)}. The start page lists every
 * queue with its sum over the project's documents, in the color of its {@link #state() state}, and opens a document on
 * the queue; the explorer marks a document by its most urgent queue.
 *
 * <p>Progress and work are two things: progress says how far a document is (the bar), work says what is left to do
 * next (the list). A type may declare either, or both.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=declareQueues :
 * module.document(MAP)
 *         .data(TilemapData.CURRENT, new TilemapData())
 *         .initial(TileMap::empty)
 *         .queue(WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM, "Unplaced spawn points")
 *                 .named("de", "Nicht platzierte Spawnpunkte")
 *                 .named("ja", "未配置のスポーン地点")
 *                 .forActivities("place-objects"))
 *         .queue(WorkQueue.of("empty-chunks", ProgressState.MISSING, "Chunks to paint")
 *                 .named("de", "Zu malende Abschnitte")
 *                 .named("ja", "未描画のチャンク")
 *                 .forActivities("paint-maps"))
 *         .work(TileMap::openWork);
 * }
 *
 * <h2>Contract</h2>
 * The record checks only that its components are present and that the name is a valid {@link LocalizedText}.
 * {@link ModuleDefinition#of(ParisonModule)} checks the rest and reports every problem together:
 * <ul>
 *   <li>The id has 1 to {@value DocumentType#MAX_NAME_LENGTH} characters: lower-case letters {@code a-z}, digits and
 *       single inner hyphens, starting with a letter, like a document type name. It is unique within the document
 *       type and stays the same across releases, because views are opened on it and people's views remember it.</li>
 *   <li>The state is one of the open states; {@link ProgressState#DONE} is not a kind of open work.</li>
 *   <li>Every activity is the id of an activity the module declares with {@link ModuleSpec#activity(String)}. An empty
 *       set means the queue concerns everybody who works with the type, whatever they chose to do.</li>
 *   <li>A queue {@linkplain #exclusiveToActivities() exclusive to its activities} serves at least one.</li>
 * </ul>
 *
 * <h2>Who sees a queue</h2>
 * A person who told Parison what they do sees the queues of their activities first and the others under "other work",
 * so nobody loses sight of work that is open. A queue that only the people doing it can act on, and that would read
 * as noise to everybody else, is {@linkplain #exclusiveToActivities() exclusive}: only a person who chose one of its
 * activities sees it, on the start page, in the explorer and in the views, and nobody else, not even under "other
 * work". Notes a writer still owes the translators are such a queue: a translator cannot write them.
 *
 * <h2>Default queues</h2>
 * A document type that declares {@linkplain DocumentSpec#progress(java.util.function.Function) progress} but no queue
 * gets the {@linkplain #defaults() default queues}, one per open state, and its counts are derived from the breakdowns
 * of its progress facets. Named queues are the better path as soon as a module can say what the work is.
 *
 * <p>Instances are immutable and thread-safe. Two queues are equal when all components are equal; the order of the
 * activities does not matter.
 *
 * @param id         the id of the queue, unique within its document type
 * @param name       what the open work is called, in the module's own language and with its translations
 * @param state      the state of the open items, which gives the queue its color and its urgency
 * @param activities the ids of the module's activities the queue serves, in declaration order; empty if it serves
 *                   everybody
 * @param exclusive  whether only a person who chose one of the activities sees the queue
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkCount
 * @see ActivitySpec
 */
public record WorkQueue(@NotNull String id,
                        @NotNull LocalizedText name,
                        @NotNull ProgressState state,
                        @NotNull @Unmodifiable Set<String> activities,
                        boolean exclusive) {

    /**
     * The names of the default queues by state, with their translations.
     */
    private static final Map<ProgressState, LocalizedText> DEFAULT_NAMES = defaultNames();

    /**
     * The default queues in the order of {@link ProgressState}.
     */
    private static final List<WorkQueue> DEFAULTS = DEFAULT_NAMES.entrySet().stream()
            .map(entry -> new WorkQueue(defaultId(entry.getKey()), entry.getValue(), entry.getKey(), Set.of(), false))
            .toList();

    /**
     * Validates the components and copies the activities.
     *
     * @throws NullPointerException if a component is {@code null} or {@code activities} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorkQueue {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(state, "state");
        final Set<String> copy = new LinkedHashSet<>();
        for (final String activity : Objects.requireNonNull(activities, "activities")) {
            copy.add(Objects.requireNonNull(activity, "activity"));
        }
        activities = Collections.unmodifiableSet(copy);
    }

    /**
     * Creates a queue that every person who works with the type sees, first or under "other work".
     *
     * @param id         the id of the queue, unique within its document type
     * @param name       what the open work is called
     * @param state      the state of the open items
     * @param activities the ids of the module's activities the queue serves; empty if it serves everybody
     * @throws NullPointerException if an argument is {@code null} or {@code activities} contains {@code null}
     */
    public WorkQueue(@NotNull final String id, @NotNull final LocalizedText name, @NotNull final ProgressState state,
                     @NotNull final Set<String> activities) {
        this(id, name, state, activities, false);
    }

    /**
     * Returns a queue that serves everybody, with a name in the module's own language.
     *
     * @param id    the id of the queue, for example {@code unplaced-spawns}
     * @param state the state of the open items, for example {@link ProgressState#PROBLEM}
     * @param name  what the open work is called, for example {@code Unplaced spawn points}; the rules of
     *              {@link LocalizedText} apply
     * @return the queue
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank, longer than {@value LocalizedText#MAX_LENGTH}
     *                                  characters or contains a control character
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static WorkQueue of(@NotNull final String id, @NotNull final ProgressState state,
                               @NotNull final String name) {
        return new WorkQueue(id, LocalizedText.of(Objects.requireNonNull(name, "name")), state, Set.of(), false);
    }

    /**
     * Returns a copy of the queue with its name in one more language.
     *
     * <p>A translation for a tag the name already has, ignoring case, replaces it.
     *
     * @param languageTag the BCP 47 language tag, for example {@code de}
     * @param translation the name in that language
     * @return the copy
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code languageTag} is not a well-formed language tag or
     *                                  {@code translation} breaks a rule of {@link LocalizedText}
     */
    @NotNull
    @Contract("_, _ -> new")
    public WorkQueue named(@NotNull final String languageTag, @NotNull final String translation) {
        Objects.requireNonNull(languageTag, "languageTag");
        Objects.requireNonNull(translation, "translation");
        final Map<String, String> translations = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        translations.putAll(this.name.translations());
        translations.remove(languageTag);
        final Map<String, String> next = new TreeMap<>(translations);
        next.put(languageTag, translation);
        return new WorkQueue(this.id, LocalizedText.of(this.name.text(), next), this.state, this.activities,
                this.exclusive);
    }

    /**
     * Returns a copy of the queue that serves the given activities of the module instead of its current ones.
     *
     * <p>A person who told Parison what they do sees the queues of their activities first and the others under
     * "other work"; a queue without activities is always among the first.
     *
     * @param activityIds the ids of activities the module declares with {@link ModuleSpec#activity(String)}; none for a
     *                    queue that serves everybody
     * @return the copy
     * @throws NullPointerException if {@code activityIds} or one of its elements is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public WorkQueue forActivities(@NotNull final String... activityIds) {
        Objects.requireNonNull(activityIds, "activityIds");
        return new WorkQueue(this.id, this.name, this.state, new LinkedHashSet<>(Arrays.asList(activityIds)),
                this.exclusive);
    }

    /**
     * Returns a copy of the queue that only a person who chose one of its activities sees.
     *
     * <p>Everybody else never sees it: not first, not under "other work", not in the explorer's marks. Use it for work
     * only the people of those activities can do and that would only distract the rest, such as notes a writer owes
     * the translators; {@link ModuleDefinition#of(ParisonModule)} reports an exclusive queue without activities.
     *
     * {@snippet lang=java :
     * WorkQueue.of("without-note", ProgressState.MISSING, "Notes to write")
     *         .forActivities("write-source")
     *         .exclusiveToActivities();
     * }
     *
     * @return the copy
     */
    @NotNull
    @Contract("-> new")
    public WorkQueue exclusiveToActivities() {
        return new WorkQueue(this.id, this.name, this.state, this.activities, true);
    }

    /**
     * Returns the default queues: one per open state, with Parison's generic words.
     *
     * <p>They are, in the order of {@link ProgressState}: {@code missing} (Missing), {@code in-progress}
     * (In progress), {@code attention} (Needs attention) and {@code problem} (Problems), each translated into German
     * and Japanese and serving everybody. A document type that declares progress but no queue gets them; see the
     * class comment.
     *
     * @return the four default queues
     */
    @NotNull
    @Unmodifiable
    public static List<WorkQueue> defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the id of the default queue of an open state.
     *
     * @param state an open state
     * @return {@code missing}, {@code in-progress}, {@code attention} or {@code problem}
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalArgumentException if {@code state} is {@link ProgressState#DONE}, which has no queue
     */
    @NotNull
    public static String defaultId(@NotNull final ProgressState state) {
        return switch (Objects.requireNonNull(state, "state")) {
            case MISSING -> "missing";
            case IN_PROGRESS -> "in-progress";
            case ATTENTION -> "attention";
            case PROBLEM -> "problem";
            case DONE -> throw new IllegalArgumentException("DONE is not open work and has no queue");
        };
    }

    /**
     * Builds the names of the default queues.
     *
     * @return the names by state, in the order of {@link ProgressState}
     */
    @NotNull
    private static Map<ProgressState, LocalizedText> defaultNames() {
        final Map<ProgressState, LocalizedText> names = new EnumMap<>(ProgressState.class);
        names.put(ProgressState.MISSING, LocalizedText.of("Missing", Map.of("de", "Fehlt", "ja", "未着手")));
        names.put(ProgressState.IN_PROGRESS, LocalizedText.of("In progress", Map.of("de", "In Arbeit",
                "ja", "作業中")));
        names.put(ProgressState.ATTENTION, LocalizedText.of("Needs attention", Map.of("de", "Zu überprüfen",
                "ja", "要確認")));
        names.put(ProgressState.PROBLEM, LocalizedText.of("Problems", Map.of("de", "Probleme", "ja", "問題あり")));
        return Collections.unmodifiableMap(names);
    }
}
