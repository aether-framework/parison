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

import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Drives a document whose items carry payloads through long random sequences of what happens to it: contributors are
 * installed, removed, downgraded or break, the host moves, adds and removes items and payloads, readable payloads are
 * edited and migrated, and the document goes through an archive. After every step the reference rows must equal what
 * the model expects, point at their targets, and stay the same when the document is indexed again; an archive
 * round trip must change nothing in the content but the ids it re-points.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AbsentAspectChaosTest {

    /**
     * How many steps one run takes.
     */
    private static final int STEPS = 80;

    /**
     * The contributor states a spot can be in.
     */
    private static final List<PayloadModel.Mode> SPOT_MODES = List.of(PayloadModel.Mode.values());

    /**
     * The contributor states a mark can be in; it has one data version.
     */
    private static final List<PayloadModel.Mode> MARK_MODES = List.of(PayloadModel.Mode.ABSENT,
            PayloadModel.Mode.CURRENT, PayloadModel.Mode.FAILING, PayloadModel.Mode.THROWING);

    /**
     * Returns the seeds of {@link #sequences(long)}.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream sequencesSeeds() {
        return ChaosRun.seeds(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("sequencesSeeds")
    @DisplayName("rows of payloads follow every step while their contributors come, go, age and break")
    void sequences(final long seed) {
        final ChaosRun run = new ChaosRun("payload references through contributor changes, edits and archives", seed);
        final PayloadModel model = new PayloadModel(run);
        for (int index = 1 + run.below(4); index > 0; index--) {
            model.items.add(model.randomItem());
        }
        model.modes.put(PayloadModel.SPOT, run.pick(SPOT_MODES));
        model.modes.put(PayloadModel.MARK, run.pick(MARK_MODES));
        run.step("start with " + model.modes);
        model.indexAndCheck();
        for (int step = 0; step < STEPS; step++) {
            this.step(run, model);
            model.indexAndCheck();
        }
    }

    /**
     * Takes one random step.
     *
     * @param run   the run's choices
     * @param model the document
     */
    private void step(@NotNull final ChaosRun run, @NotNull final PayloadModel model) {
        final List<PayloadModel.Item> items = model.items;
        switch (run.below(11)) {
            case 0 -> {
                final PayloadModel.Mode mode = run.pick(SPOT_MODES);
                run.step("spot contributor " + mode);
                model.modes.put(PayloadModel.SPOT, mode);
            }
            case 1 -> {
                final PayloadModel.Mode mode = run.pick(MARK_MODES);
                run.step("mark contributor " + mode);
                model.modes.put(PayloadModel.MARK, mode);
            }
            case 2 -> {
                if (items.size() > 1) {
                    final int a = run.below(items.size());
                    final int b = run.below(items.size());
                    run.step("swap items " + a + " and " + b);
                    Collections.swap(items, a, b);
                }
            }
            case 3 -> {
                if (items.size() > 1) {
                    final int at = run.below(items.size());
                    run.step("remove item " + at);
                    items.remove(at);
                }
            }
            case 4 -> {
                final int at = run.below(items.size() + 1);
                run.step("add an item at " + at);
                items.add(at, model.randomItem());
            }
            case 5 -> {
                final PayloadModel.Item item = run.pick(items);
                run.step("reverse the payloads of " + item.id);
                Collections.reverse(item.aspects);
            }
            case 6 -> {
                final PayloadModel.Item from = run.pick(items);
                final PayloadModel.Item to = run.pick(items);
                if (!from.aspects.isEmpty()) {
                    final PayloadModel.Load load = from.aspects.remove(run.below(from.aspects.size()));
                    run.step("move payload " + load.name + " from " + from.id + " to " + to.id);
                    to.aspects.add(run.below(to.aspects.size() + 1), load);
                }
            }
            case 7 -> this.edit(run, model);
            case 8 -> {
                final PayloadModel.Item item = run.pick(items);
                run.step("change the image of " + item.id);
                item.image = run.chance(0.3) ? null : model.randomFile();
            }
            case 9 -> {
                run.step("save in a project that uses the contributors");
                model.eachReachable(load -> {
                    if (load.type.equals(PayloadModel.SPOT) && load.version == 1
                            && model.modes.get(PayloadModel.SPOT) == PayloadModel.Mode.CURRENT) {
                        load.version = 2;
                    }
                });
            }
            default -> {
                run.step("export into an archive and import as a new document");
                model.archiveRoundTrip();
            }
        }
    }

    /**
     * Edits a payload its contributor reads, as the contributor's editor would.
     *
     * @param run   the run's choices
     * @param model the document
     */
    private void edit(@NotNull final ChaosRun run, @NotNull final PayloadModel model) {
        final List<PayloadModel.Load> readable = new ArrayList<>();
        model.eachReachable(load -> {
            if (model.readable(load) && !(load.type.equals(PayloadModel.SPOT) && load.version == 1
                    && model.modes.get(PayloadModel.SPOT) == PayloadModel.Mode.CURRENT)) {
                readable.add(load);
            }
        });
        if (readable.isEmpty()) {
            return;
        }
        final PayloadModel.Load load = run.pick(readable);
        run.step("edit payload " + load.name);
        load.name = load.name + "'";
        if (!load.files.isEmpty() && run.chance(0.5)) {
            load.files.remove(run.below(load.files.size()));
        } else if (!load.type.equals(PayloadModel.MARK) || load.files.isEmpty()) {
            load.files.add(model.randomFile());
        }
        if (load.type.equals(PayloadModel.MARK) && run.chance(0.5)) {
            load.inner.add(model.randomLoad(1));
        }
    }
}
