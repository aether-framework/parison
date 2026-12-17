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

package de.splatgames.parison.examples.work;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import de.splatgames.parison.examples.tilemap.TileMap;
import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.examples.tilemap.Tileset;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples for activities, work queues and work counts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorkExamplesTest {

    @Test
    @DisplayName("the map editor declares three activities, the last one done per language")
    void declaresActivities() {
        final ModuleDefinition definition = ModuleDefinition.of(new TilemapModule());

        assertThat(definition.activities()).extracting(ActivityDefinition::id)
                .containsExactly("paint-maps", "place-objects", "letter-signs");
        final ActivityDefinition paint = definition.activity("paint-maps").orElseThrow();
        assertThat(paint.displayName().in("ja")).isEqualTo("マップを描く");
        assertThat(paint.areas()).containsExactly(TilemapModule.MAP, TilemapModule.TILESET);
        assertThat(paint.perLanguage()).isFalse();
        assertThat(definition.activity("letter-signs").orElseThrow().perLanguage()).isTrue();
    }

    @Test
    @DisplayName("the map declares named queues and counts them per region")
    void countsTheMap() {
        final ModuleDefinition definition = ModuleDefinition.of(new TilemapModule());
        final TileMap map = new TileMap(Map.of("Forest", 0, "Cave", 5), 2);

        assertThat(definition.document(TilemapModule.MAP).orElseThrow().workQueues())
                .extracting(WorkQueue::id, WorkQueue::state, WorkQueue::activities)
                .containsExactly(
                        tuple("unplaced-spawns", ProgressState.PROBLEM,
                                Set.of("place-objects")),
                        tuple("empty-chunks", ProgressState.MISSING,
                                Set.of("paint-maps")));
        assertThat(WorkExamples.checkWork(definition, map)).containsExactly(
                WorkCount.of("unplaced-spawns", 2),
                WorkCount.of("empty-chunks", WorkScope.of("Cave"), 5));
    }

    @Test
    @DisplayName("the tileset reports progress only and gets the default queues counted from its breakdown")
    void tilesetUsesDefaultQueues() {
        final DocumentDefinition<Tileset> tileset = ModuleDefinition.of(new TilemapModule())
                .document(TilemapModule.TILESET).orElseThrow();

        assertThat(tileset.usesDefaultQueues()).isTrue();
        assertThat(tileset.workQueues()).extracting(WorkQueue::id)
                .containsExactly("missing", "in-progress", "attention", "problem");
        assertThat(tileset.workOf(new Tileset(10, 4))).containsExactly(
                WorkCount.of("missing", new WorkScope(ProgressFacet.Kind.PLAIN, "tiles"), 4));
    }

    @Test
    @DisplayName("the work written in place counts the cave only")
    void declaresWorkInPlace() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(TilemapModule.ID).version("1.0.0").requiresHost("^0.1").displayName("Tilemap");
            WorkExamples.declareWork(module);
        });

        assertThat(WorkExamples.checkWork(definition, new TileMap(Map.of("Cave", 3, "Forest", 9), 0)))
                .containsExactly(WorkCount.of("empty-chunks", WorkScope.of("Cave"), 3));
    }

    @Test
    @DisplayName("the scope and count examples build what they say")
    void buildsScopesAndCounts() {
        assertThat(WorkExamples.workScopes()).containsExactly(
                new WorkScope(ProgressFacet.Kind.LANGUAGE, "ja"),
                new WorkScope(ProgressFacet.Kind.PLAIN, "Cave"));
        assertThat(WorkExamples.workCounts()).extracting(WorkCount::count).containsExactly(2, 5);
    }

    @Test
    @DisplayName("the manifest carries the activities and the declared queues, but not the default ones")
    void writesTheManifest() {
        final ModuleManifest manifest = ModuleManifest.of(ModuleDefinition.of(new TilemapModule()),
                TilemapModule.class);

        assertThat(manifest.activities().orElseThrow()).extracting(ModuleManifest.Activity::id)
                .containsExactly("paint-maps", "place-objects", "letter-signs");
        assertThat(manifest.documents().get(0).queues().orElseThrow()).extracting(ModuleManifest.Queue::id)
                .containsExactly("unplaced-spawns", "empty-chunks");
        assertThat(manifest.documents().get(1).queues()).isEmpty();
        assertThat(ModuleManifest.parse(manifest.toJson())).isEqualTo(manifest);
        assertThat(List.of(manifest.toJson().split("\n"))).contains("  \"activities\" : [ {");
    }
}
