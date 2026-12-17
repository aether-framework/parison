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

package de.splatgames.parison.module.api.fixture;

import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;

/**
 * The seeds of a seeded test: the first few in the gate, every one in the long run.
 *
 * <p>The system property {@value #PROPERTY} selects the share: empty or {@code gate} runs the first {@code gate}
 * seeds of the list, {@code all} runs every seed. Every run of the same share runs the same seeds, so a failure names
 * its seed and repeats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Seeds {

    /**
     * The system property that selects the share of seeds.
     */
    @NotNull
    public static final String PROPERTY = "parison.seeds";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Seeds() {
    }

    /**
     * Returns the seeds to run.
     *
     * @param gate  how many seeds the gate runs, at least one
     * @param seeds every seed of the suite
     * @return the first {@code gate} seeds, or all of them in the long run
     * @throws IllegalArgumentException if {@code gate} is below one
     * @throws IllegalStateException    if the property has another value than {@code gate} or {@code all}
     */
    @NotNull
    public static LongStream of(final int gate, @NotNull final long... seeds) {
        if (gate < 1) {
            throw new IllegalArgumentException("a seeded test runs at least one seed, not " + gate);
        }
        final String run = System.getProperty(PROPERTY, "");
        return switch (run) {
            case "", "gate" -> LongStream.of(seeds).limit(gate);
            case "all" -> LongStream.of(seeds);
            default -> throw new IllegalStateException(PROPERTY + " is \"" + run + "\"; it must be \"gate\" or "
                    + "\"all\"");
        };
    }
}
