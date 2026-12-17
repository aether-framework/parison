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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Level;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of activities, work queues and work functions, the checks of {@link ModuleDefinition}, the
 * counts of {@link DocumentDefinition#workOf(Object)} and their place in the manifest, with a map editor as the
 * module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class WorkDeclarationTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.maps");

    /**
     * The map document type.
     */
    private static final DocumentType<Level> MAP = DocumentType.of(ID, "map", Level.class);

    /**
     * The notes document type, a second type for areas.
     */
    private static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * The queue of unplaced spawn points.
     */
    private static final WorkQueue SPAWNS = WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM,
            "Unplaced spawn points");

    /**
     * The queue of unpainted tiles.
     */
    private static final WorkQueue HOLES = WorkQueue.of("holes", ProgressState.MISSING, "Tiles to paint");

    @Test
    @DisplayName("a module without activities and queues declares nothing new and writes the manifest as before")
    void absentIsQuiet() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            map(module);
        });

        final DocumentDefinition<Level> map = definition.document(MAP).orElseThrow();
        assertThat(definition.activities()).isEmpty();
        assertThat(map.queues()).isEmpty();
        assertThat(map.workQueues()).isEmpty();
        assertThat(map.reportsWork()).isFalse();
        assertThat(map.usesDefaultQueues()).isFalse();
        assertThat(map.workOf(new Level(List.of("a"), Map.of()))).isEmpty();
        final String json = ModuleManifest.of(definition, Entry.class).toJson();
        assertThat(json).doesNotContain("activities", "queues");
        assertThat(ModuleManifest.parse(json).activities()).isEmpty();
    }

    @Test
    @DisplayName("collects activities with their translations, areas and language binding")
    void collectsActivities() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.activity("paint-maps").displayName("Paint maps").displayName("de", "Karten malen")
                    .description("Lay out the terrain").description("ja", "地形を配置する").areas(MAP);
            module.activity("keep-notes").displayName("Keep notes").perLanguage().perLanguage();
            map(module);
            notes(module);
        });

        final ActivityDefinition paint = definition.activity("paint-maps").orElseThrow();
        assertThat(paint.displayName()).isEqualTo(LocalizedText.of("Paint maps", Map.of("de", "Karten malen")));
        assertThat(paint.description()).contains(LocalizedText.of("Lay out the terrain", Map.of("ja", "地形を配置する")));
        assertThat(paint.areas()).containsExactly(MAP);
        assertThat(paint.perLanguage()).isFalse();
        final ActivityDefinition notes = definition.activity("keep-notes").orElseThrow();
        assertThat(notes.areas()).as("all types, in declaration order").containsExactly(MAP, NOTES);
        assertThat(notes.description()).isEmpty();
        assertThat(notes.perLanguage()).isTrue();
        assertThat(definition.activities()).extracting(ActivityDefinition::id)
                .containsExactly("paint-maps", "keep-notes");
        assertThat(definition.activity("record-voice")).isEmpty();
    }

    @Test
    @DisplayName("reports every problem of the activities together")
    void checksActivities() {
        final DocumentType<Notes> foreign = DocumentType.of(ModuleId.of("acme.other"), "notes", Notes.class);
        final DocumentType<Notes> undeclared = DocumentType.of(ID, "sketch", Notes.class);

        assertThat(problems(module -> {
            identity(module);
            map(module);
            module.activity("Paint").displayName("Paint");
            module.activity("paint-maps").displayName("Paint maps");
            module.activity("paint-maps").displayName("Paint maps again");
            module.activity("unnamed").description("No name");
            module.activity("areas").displayName("Areas").areas(foreign, undeclared, MAP, MAP);
        })).containsExactly(
                "The activity id \"Paint\" is invalid; use 1 to 64 lower-case letters a-z, digits and single inner "
                        + "hyphens, starting with a letter, for example module.activity(\"paint-maps\")",
                "The activity paint-maps is declared more than once; declare each activity once",
                "Missing the display name of activity unnamed; declare it with module.activity(\"unnamed\")"
                        + ".displayName(\"What people do\")",
                "Activity areas names the document type acme.other:notes of module acme.other as an area; name "
                        + "document types of acme.maps",
                "Activity areas names the document type acme.maps:sketch as an area, which the module does not "
                        + "declare; declare it with module.document(...)",
                "Activity areas names the area acme.maps:map more than once");
    }

    @Test
    @DisplayName("refuses more activities than a person can be shown at once")
    void limitsActivities() {
        final IntFunction<Consumer<ModuleSpec>> declaring = count -> module -> {
            identity(module);
            for (int i = 0; i < count; i++) {
                module.activity("work-" + (char) ('a' + i)).displayName("Work " + i);
            }
        };

        assertThat(ModuleDefinition.of(declaring.apply(ModuleDefinition.MAX_ACTIVITIES)::accept).activities())
                .hasSize(ModuleDefinition.MAX_ACTIVITIES);
        assertThat(problems(declaring.apply(ModuleDefinition.MAX_ACTIVITIES + 1))).containsExactly(
                "The module declares 17 activities; the maximum is 16, so group work that belongs together into "
                        + "one activity");
    }

    @Test
    @DisplayName("collects queues in declaration order with their work function")
    void collectsQueues() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.activity("place-objects").displayName("Place objects");
            map(module).queue(SPAWNS.forActivities("place-objects")).queue(HOLES).work(WorkDeclarationTest::work);
        });

        final DocumentDefinition<Level> map = definition.document(MAP).orElseThrow();
        assertThat(map.queues()).containsExactly(SPAWNS.forActivities("place-objects"), HOLES);
        assertThat(map.workQueues()).isEqualTo(map.queues());
        assertThat(map.reportsWork()).isTrue();
        assertThat(map.usesDefaultQueues()).isFalse();
        assertThat(map.queue("holes")).contains(HOLES);
        assertThat(map.queue("missing")).isEmpty();
        assertThat(map.workOf(new Level(List.of("north", "south"), Map.of("Cave", 3, "Lake", 0))))
                .containsExactly(WorkCount.of("unplaced-spawns", 2),
                        WorkCount.of("holes", WorkScope.of("Cave"), 3));
    }

    @Test
    @DisplayName("reports every problem of queues and work functions together")
    void checksQueues() {
        assertThat(problems(module -> {
            identity(module);
            module.activity("paint-maps").displayName("Paint maps");
            map(module)
                    .queue(WorkQueue.of("Spawns", ProgressState.PROBLEM, "Spawns"))
                    .queue(HOLES)
                    .queue(HOLES)
                    .queue(WorkQueue.of("finished", ProgressState.DONE, "Finished"))
                    .queue(WorkQueue.of("record", ProgressState.MISSING, "Record").forActivities("paint-maps",
                            "record-voice"))
                    .queue(WorkQueue.of("nobody", ProgressState.MISSING, "Nobody").exclusiveToActivities())
                    .work(WorkDeclarationTest::work)
                    .work(WorkDeclarationTest::work);
            notes(module).work(content -> List.of());
        })).containsExactly(
                "The work queue id \"Spawns\" of document type acme.maps:map is invalid; use 1 to 64 lower-case "
                        + "letters a-z, digits and single inner hyphens, starting with a letter, for example "
                        + "\"unplaced-spawns\"",
                "Document type acme.maps:map declares the work queue holes more than once; declare each queue once",
                "The work queue finished of document type acme.maps:map has the state DONE, which is not open work; "
                        + "use MISSING, IN_PROGRESS, ATTENTION or PROBLEM",
                "The work queue record of document type acme.maps:map serves the activity record-voice, which the "
                        + "module does not declare; declare it with module.activity(\"record-voice\")",
                "The work queue nobody of document type acme.maps:map is exclusive to its activities but serves "
                        + "none; name them with .forActivities(...), or drop .exclusiveToActivities() so everybody "
                        + "sees it",
                "Document type acme.maps:map declares its work 2 times; declare it once",
                "Document type acme.maps:notes declares its work but no work queue; declare the queues it counts "
                        + "with .queue(WorkQueue.of(...))");
        assertThat(problems(module -> {
            identity(module);
            map(module).queue(HOLES);
        })).containsExactly("Document type acme.maps:map declares work queues but no work function to count them; "
                + "declare it with .work(...)");
    }

    @Test
    @DisplayName("strict work throws on the first broken count and names the document type")
    void strictWorkThrows() {
        final DocumentDefinition<Level> undeclared = mapWith(level -> List.of(WorkCount.of("holes", 1),
                WorkCount.of("lost", 2)));
        final DocumentDefinition<Level> twice = mapWith(level -> List.of(WorkCount.of("holes",
                WorkScope.language("ja"), 1), WorkCount.of("holes", WorkScope.language("ja"), 2)));
        final DocumentDefinition<Level> nothing = mapWith(level -> null);
        final DocumentDefinition<Level> holes = mapWith(level -> Arrays.asList(WorkCount.of("holes", 1), null));

        assertThatThrownBy(() -> undeclared.workOf(Level.empty())).isInstanceOf(IllegalStateException.class)
                .hasMessage("The work function of acme.maps:map counted the queue lost, which the document type does "
                        + "not declare; declare it with .queue(WorkQueue.of(\"lost\", ...)) or remove the count");
        assertThatThrownBy(() -> twice.workOf(Level.empty())).isInstanceOf(IllegalStateException.class)
                .hasMessage("The work function of acme.maps:map counted the queue holes in the scope LANGUAGE ja more "
                        + "than once; add the counts up into one");
        assertThatThrownBy(() -> nothing.workOf(Level.empty())).isInstanceOf(IllegalStateException.class)
                .hasMessage("The work function of acme.maps:map returned null; return an empty list when nothing is "
                        + "open");
        assertThatThrownBy(() -> holes.workOf(Level.empty())).isInstanceOf(IllegalStateException.class)
                .hasMessage("The work function of acme.maps:map returned a list containing null");
        assertThatThrownBy(() -> holes.workOf(null)).isInstanceOf(NullPointerException.class).hasMessage("content");
        assertThatThrownBy(() -> holes.workOf(Level.empty(), null)).isInstanceOf(NullPointerException.class)
                .hasMessage("dropped");
    }

    @Test
    @DisplayName("lenient work drops broken counts, reports each, keeps the rest and leaves out zeros")
    void lenientWorkDrops() {
        final DocumentDefinition<Level> map = mapWith(level -> List.of(
                WorkCount.of("lost", 4),
                WorkCount.of("holes", 2),
                WorkCount.of("holes", 7),
                WorkCount.of("holes", WorkScope.of("Cave"), 0),
                WorkCount.of("holes", WorkScope.language("de"), 1)));
        final List<String> dropped = new ArrayList<>();

        final List<WorkCount> kept = map.workOf(Level.empty(), dropped::add);

        assertThat(kept).containsExactly(WorkCount.of("holes", 2), WorkCount.of("holes", WorkScope.language("de"), 1));
        assertThat(dropped).containsExactly(
                "The work function of acme.maps:map counted the queue lost, which the document type does not "
                        + "declare; declare it with .queue(WorkQueue.of(\"lost\", ...)) or remove the count",
                "The work function of acme.maps:map counted the queue holes for the whole document more than once; "
                        + "add the counts up into one");
    }

    @Test
    @DisplayName("a type with progress breakdowns and no queues gets the default queues, counted per facet")
    void defaultQueues() {
        final DocumentDefinition<Level> map = ModuleDefinition.of(module -> {
            identity(module);
            map(module).progress(level -> List.of(
                    ProgressFacet.of("Cave", Map.of(ProgressState.DONE, 3, ProgressState.MISSING, 2,
                            ProgressState.PROBLEM, 1)),
                    ProgressFacet.language("ja", Map.of(ProgressState.ATTENTION, 4, ProgressState.IN_PROGRESS, 5)),
                    ProgressFacet.of("Lake", 1, 6)));
        }).document(MAP).orElseThrow();

        assertThat(map.usesDefaultQueues()).isTrue();
        assertThat(map.reportsWork()).isTrue();
        assertThat(map.queues()).isEmpty();
        assertThat(map.workQueues()).isEqualTo(WorkQueue.defaults());
        assertThat(map.workOf(Level.empty())).containsExactly(
                WorkCount.of("missing", WorkScope.of("Cave"), 2),
                WorkCount.of("problem", WorkScope.of("Cave"), 1),
                WorkCount.of("in-progress", WorkScope.language("ja"), 5),
                WorkCount.of("attention", WorkScope.language("ja"), 4));
    }

    @Test
    @DisplayName("declaring one queue replaces the default queues")
    void namedQueuesReplaceDefaults() {
        final DocumentDefinition<Level> map = ModuleDefinition.of(module -> {
            identity(module);
            map(module).progress(level -> List.of(ProgressFacet.of("Cave", Map.of(ProgressState.MISSING, 2))))
                    .queue(HOLES).work(level -> List.of(WorkCount.of("holes", 9)));
        }).document(MAP).orElseThrow();

        assertThat(map.usesDefaultQueues()).isFalse();
        assertThat(map.workQueues()).containsExactly(HOLES);
        assertThat(map.workOf(Level.empty())).containsExactly(WorkCount.of("holes", 9));
    }

    @Test
    @DisplayName("the manifest carries activities and declared queues and reads them back")
    void manifestCarriesWork() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.activity("place-objects").displayName("Place objects").displayName("de", "Objekte platzieren")
                    .areas(MAP).perLanguage();
            map(module).queue(SPAWNS.named("de", "Spawnpunkte").forActivities("place-objects"))
                    .work(WorkDeclarationTest::work);
            notes(module).progress(content -> List.of());
        });

        final ModuleManifest manifest = ModuleManifest.of(definition, Entry.class);

        assertThat(manifest.activities()).contains(List.of(new ModuleManifest.Activity("place-objects",
                LocalizedText.of("Place objects", Map.of("de", "Objekte platzieren")), Optional.empty(),
                List.of("map"), true)));
        assertThat(manifest.documents().get(0).queues()).contains(List.of(new ModuleManifest.Queue("unplaced-spawns",
                LocalizedText.of("Unplaced spawn points", Map.of("de", "Spawnpunkte")), ProgressState.PROBLEM,
                List.of("place-objects"))));
        assertThat(manifest.documents().get(1).queues()).as("default queues are not written").isEmpty();
        assertThat(manifest.toJson()).contains("""
                  "activities" : [ {
                    "id" : "place-objects",
                    "displayName" : {
                      "text" : "Place objects",
                      "translations" : {
                        "de" : "Objekte platzieren"
                      }
                    },
                    "areas" : [ "map" ],
                    "perLanguage" : true
                  } ]
                """).contains("""
                    "queues" : [ {
                      "id" : "unplaced-spawns",
                      "name" : {
                        "text" : "Unplaced spawn points",
                        "translations" : {
                          "de" : "Spawnpunkte"
                        }
                      },
                      "state" : "PROBLEM",
                      "activities" : [ "place-objects" ]
                    } ]
                """);
        assertThat(ModuleManifest.parse(manifest.toJson())).isEqualTo(manifest);
    }

    @Test
    @DisplayName("a manifest refuses activities and queues that do not fit its document types")
    void manifestChecksReferences() {
        final ModuleManifest.Document map = new ModuleManifest.Document("map", 1, List.of(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(List.of(new ModuleManifest.Queue("holes",
                        LocalizedText.of("Holes"), ProgressState.MISSING, List.of("paint")))));
        final ModuleManifest.Activity paint = new ModuleManifest.Activity("paint", LocalizedText.of("Paint"),
                Optional.empty(), List.of("map"), false);
        final ModuleManifest.Activity sketch = new ModuleManifest.Activity("sketch", LocalizedText.of("Sketch"),
                Optional.empty(), List.of("sketch"), false);

        assertThat(manifest(List.of(map), List.of(paint)).activities()).contains(List.of(paint));
        assertThatThrownBy(() -> manifest(List.of(map), List.of())).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The work queue holes of map serves the activity paint, which the module does not list");
        assertThatThrownBy(() -> manifest(List.of(map), List.of(paint, sketch)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The activity sketch names the area sketch, which is not a document type of the module");
        assertThatThrownBy(() -> manifest(List.of(map), List.of(paint, paint)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The activity paint is listed twice");
        assertThatThrownBy(() -> new ModuleManifest.Document("map", 1, List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(List.of(map.queues().orElseThrow().getFirst(),
                        map.queues().orElseThrow().getFirst()))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The work queue holes of map is listed twice");
    }

    @Test
    @DisplayName("an activity specification kept after define rejects further calls")
    void activitySpecIsConfined() {
        final AtomicReference<ActivitySpec> kept = new AtomicReference<>();
        ModuleDefinition.of(module -> {
            identity(module);
            kept.set(module.activity("paint").displayName("Paint"));
        });

        assertThatThrownBy(() -> kept.get().perLanguage()).isInstanceOf(IllegalStateException.class)
                .hasMessage("The module specification is only valid during define(ModuleSpec); do not keep it");
        assertThatThrownBy(() -> kept.get().areas((DocumentType<?>) null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("the new specification methods reject null arguments")
    void rejectsNulls() {
        final List<Throwable> thrown = new ArrayList<>();
        ModuleDefinition.of(module -> {
            identity(module);
            final ActivitySpec activity = module.activity("paint").displayName("Paint");
            final DocumentSpec<Level> map = map(module);
            for (final Runnable call : List.<Runnable>of(() -> module.activity(null).perLanguage(),
                    () -> activity.displayName(null), () -> activity.displayName("de", null),
                    () -> activity.description(null), () -> activity.description(null, "x"),
                    () -> activity.areas((DocumentType<?>[]) null), () -> activity.areas(MAP, null),
                    () -> map.queue(null), () -> map.work(null))) {
                try {
                    call.run();
                } catch (final NullPointerException exception) {
                    thrown.add(exception);
                }
            }
        });

        assertThat(thrown).extracting(Throwable::getMessage).containsExactly("id", "name", "name", "description",
                "languageTag", "types", "type", "queue", "work");
    }

    /**
     * Counts a test map: the unplaced spawn points of the whole map and the unpainted tiles per region.
     *
     * @param level the map
     * @return the counts
     */
    @NotNull
    private static List<WorkCount> work(@NotNull final Level level) {
        final List<WorkCount> counts = new ArrayList<>();
        counts.add(WorkCount.of("unplaced-spawns", level.unplacedSpawns().size()));
        level.holes().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                counts.add(WorkCount.of("holes", WorkScope.of(entry.getKey()), entry.getValue())));
        return counts;
    }

    /**
     * Returns the map definition of a module whose map declares the {@code holes} queue and the given work.
     *
     * @param work the work function
     * @return the definition of the map
     */
    @NotNull
    private static DocumentDefinition<Level> mapWith(@NotNull final java.util.function.Function<Level,
            List<WorkCount>> work) {
        return ModuleDefinition.of(module -> {
            identity(module);
            map(module).queue(HOLES).work(work);
        }).document(MAP).orElseThrow();
    }

    /**
     * Builds a manifest with the given document types and activities.
     *
     * @param documents  the document types
     * @param activities the activities
     * @return the manifest
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final List<ModuleManifest.Document> documents,
                                           @NotNull final List<ModuleManifest.Activity> activities) {
        final ModuleManifest base = ModuleManifest.of(ModuleDefinition.of(WorkDeclarationTest::identity),
                Entry.class);
        return new ModuleManifest(base.formatVersion(), base.id(), base.version(), base.displayName(), base.icon(),
                base.requiresHost(), base.dependencies(), documents, base.entryPoint(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(activities));
    }

    /**
     * Declares the identity of the test module.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Maps");
    }

    /**
     * Declares the map document type.
     *
     * @param module the specification
     * @return the specification of the type
     */
    @NotNull
    private static DocumentSpec<Level> map(@NotNull final ModuleSpec module) {
        return module.document(MAP).data(new DataVersion(1), TestBootstraps.schemas(MAP.typeReference(), 1))
                .initial(Level::empty);
    }

    /**
     * Declares the notes document type.
     *
     * @param module the specification
     * @return the specification of the type
     */
    @NotNull
    private static DocumentSpec<Notes> notes(@NotNull final ModuleSpec module) {
        return module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * Returns the problems of a declaration that must fail.
     *
     * @param declaration the declaration
     * @return the problems
     */
    @NotNull
    private static List<String> problems(@NotNull final Consumer<ModuleSpec> declaration) {
        try {
            ModuleDefinition.of(declaration::accept);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration was expected to fail");
    }

    /**
     * A module class to name in the manifest.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Entry implements ParisonModule {

        /**
         * Creates the module.
         */
        Entry() {
        }

        /**
         * Declares the identity.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            identity(module);
        }
    }
}
