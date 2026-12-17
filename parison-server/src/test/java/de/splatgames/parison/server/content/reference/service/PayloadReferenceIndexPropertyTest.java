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


package de.splatgames.parison.server.content.reference.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests the rows of the references inside payloads on random documents: a payload its contributor reads has exactly
 * the rows its contributor's codec finds, one nobody reads keeps the rows it had, a payload never read has the rows of
 * its reference-shaped maps, and an import re-points every reference without touching anything else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PayloadReferenceIndexPropertyTest {

    /**
     * How many documents one seed tries.
     */
    private static final int DOCUMENTS = 60;

    /**
     * Returns the seeds of {@link #randomDocuments(long)}.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream randomDocumentsSeeds() {
        return ChaosRun.seeds(2, 7, 11, 17, 19, 23, 29);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("randomDocumentsSeeds")
    @DisplayName("rows equal what present contributors find and what absent ones had, before and after an import")
    void randomDocuments(final long seed) {
        final ChaosRun run = new ChaosRun("payload rows of random documents", seed);
        for (int document = 0; document < DOCUMENTS; document++) {
            final PayloadModel model = new PayloadModel(run);
            for (int index = 1 + run.below(5); index > 0; index--) {
                model.items.add(model.randomItem());
            }
            for (int round = 0; round < 3; round++) {
                model.modes.put(PayloadModel.SPOT, run.pick(List.of(PayloadModel.Mode.values())));
                model.modes.put(PayloadModel.MARK, run.pick(List.of(PayloadModel.Mode.ABSENT,
                        PayloadModel.Mode.CURRENT, PayloadModel.Mode.THROWING)));
                run.step("document " + document + " round " + round + " with " + model.modes);
                model.indexAndCheck();
            }
            run.step("document " + document + " through an archive with " + model.modes);
            model.archiveRoundTrip();
            model.indexAndCheck();
        }
    }

    @Test
    @DisplayName("a payload keeps its rows when its contributor goes and it moves, and they name its type and place")
    void keepsRowsWhileAbsent() {
        final ChaosRun run = new ChaosRun("an absent payload that moves", 1);
        final PayloadModel model = new PayloadModel(run);
        final PayloadModel.Item first = new PayloadModel.Item("a");
        final PayloadModel.Item second = new PayloadModel.Item("b");
        final PayloadModel.Load spot = new PayloadModel.Load(PayloadModel.SPOT, 2, "spot");
        final UUID sprite = new UUID(1, 2);
        spot.files.add(new AssetRef(sprite, 3));
        spot.note.put("document", "not a reference");
        first.aspects.add(spot);
        model.items.add(first);
        model.items.add(second);
        model.modes.put(PayloadModel.SPOT, PayloadModel.Mode.CURRENT);
        model.indexAndCheck();
        assertThat(model.store).singleElement().satisfies(row -> {
            assertThat(row.path()).startsWith("/items/0/aspects/0/$payload=acme.spot:spot#")
                    .endsWith("/data/sprites/0");
            assertThat(PayloadRows.typeOf(row.path())).isEqualTo(PayloadModel.SPOT);
            assertThat(PayloadRows.pointerOf(row.path())).isEqualTo("/items/0/aspects/0/data/sprites/0");
            assertThat(row.target()).isEqualTo(sprite.toString());
            assertThat(row.revision()).isEqualTo(3);
        });
        model.modes.put(PayloadModel.SPOT, PayloadModel.Mode.ABSENT);
        model.items.remove(first);
        second.aspects.add(spot);
        model.indexAndCheck();
        assertThat(model.store).singleElement().extracting(ReferenceStore.Row::path)
                .satisfies(path -> assertThat(PayloadRows.pointerOf(path))
                        .isEqualTo("/items/0/aspects/0/data/sprites/0"));
    }

    @Test
    @DisplayName("a payload never read gets the rows of its reference-shaped maps, its note included")
    void shapeRowsWhenNeverRead() {
        final ChaosRun run = new ChaosRun("a payload never read", 2);
        final PayloadModel model = new PayloadModel(run);
        final PayloadModel.Item item = new PayloadModel.Item("a");
        final PayloadModel.Load spot = new PayloadModel.Load(PayloadModel.SPOT, 2, "spot");
        spot.note.put("document", "d1");
        item.aspects.add(spot);
        model.items.add(item);
        model.indexAndCheck();
        assertThat(model.store).singleElement().satisfies(row -> {
            assertThat(PayloadRows.pointerOf(row.path())).isEqualTo("/items/0/aspects/0/data/note");
            assertThat(row.target()).isEqualTo("d1");
        });
        model.modes.put(PayloadModel.SPOT, PayloadModel.Mode.CURRENT);
        model.indexAndCheck();
        assertThat(model.store).isEmpty();
    }

    @Test
    @DisplayName("a payload's last rows are found by its type and data wherever they were, not by a prefix of either")
    void groupFindsLastRowsAnywhere() {
        final List<ReferenceStore.Row> previous = List.of(
                row("/a/0/$payload=x.y:m#00ff/data/icon"),
                row("/a/0/$payload=x.y:m#00ff/data/inner/1/$payload=x.y:s#11/data/k"),
                row("/b/$payload=x.y:s#111/data/k"));
        assertThat(PayloadRows.group("/$payload=x.y:s#11/data", previous))
                .isEqualTo("/a/0/$payload=x.y:m#00ff/data/inner/1/$payload=x.y:s#11/data");
        assertThat(PayloadRows.group("/$payload=x.y:m#00ff/data", previous)).isEqualTo("/a/0/$payload=x.y:m#00ff/data");
        assertThat(PayloadRows.group("/$payload=x.y:s#1/data", previous)).isNull();
    }

    /**
     * Returns a row of a file at a path.
     *
     * @param path the path
     * @return the row
     */
    @NotNull
    private static ReferenceStore.Row row(@NotNull final String path) {
        return new ReferenceStore.Row(ReferenceIndex.WHOLE, path, "asset", new UUID(0, 1).toString(), null);
    }
}
