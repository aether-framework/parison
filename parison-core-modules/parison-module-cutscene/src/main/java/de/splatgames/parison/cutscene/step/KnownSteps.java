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

package de.splatgames.parison.cutscene.step;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepKinds;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The kinds of steps that can be understood in one project: those Parison brings, and those of the modules switched
 * on there.
 *
 * <p>A step of any other kind stays in the scene as it is. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KnownSteps {

    /**
     * The kinds by what their steps are stored as, Parison's own first.
     */
    @NotNull
    @Unmodifiable
    private final Map<PayloadType, StepKind> kinds;

    /**
     * Creates the collection.
     *
     * @param kinds the kinds; not copied
     */
    private KnownSteps(@NotNull final Map<PayloadType, StepKind> kinds) {
        this.kinds = Collections.unmodifiableMap(kinds);
    }

    /**
     * Returns the kinds of a project.
     *
     * @param extensions what the modules of the project contribute
     * @return the kinds
     * @throws NullPointerException if {@code extensions} is {@code null}
     */
    @NotNull
    public static KnownSteps of(@NotNull final Extensions extensions) {
        final Map<PayloadType, StepKind> kinds = new LinkedHashMap<>();
        CoreStepKinds.all().forEach(kind -> kinds.put(kind.type(), kind));
        extensions.of(CutsceneApi.STEP_KINDS).stream().map(Contributed::extension)
                .forEach(kind -> kinds.putIfAbsent(kind.type(), kind));
        return new KnownSteps(kinds);
    }

    /**
     * Returns the kinds of steps a service of this module told.
     *
     * @param kinds the kinds, each type once
     * @return them, by their types
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    @NotNull
    public static KnownSteps of(@NotNull final StepKinds kinds) {
        final Map<PayloadType, StepKind> known = new LinkedHashMap<>();
        kinds.all().forEach(kind -> known.put(kind.type(), kind));
        return new KnownSteps(known);
    }

    /**
     * Declares how the steps Parison brings are stored.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        for (final StepKind kind : CoreStepKinds.all()) {
            final PayloadDefinition stored = kind.declaration().orElseThrow();
            module.payload(stored.type(), stored.current(), stored.bootstrap(), kind.stepType().codec());
        }
    }

    /**
     * Returns every kind.
     *
     * @return the kinds, Parison's own first
     */
    @NotNull
    @Unmodifiable
    public Collection<StepKind> all() {
        return this.kinds.values();
    }

    /**
     * Returns the kind of a step, whether or not the step can be read.
     *
     * @param step the step's payload
     * @return the kind, or empty when no switched-on module has it
     */
    @NotNull
    public Optional<StepKind> kindOf(@NotNull final ContributedPayload step) {
        return Optional.ofNullable(this.kinds.get(step.type()));
    }

    /**
     * Returns the kind of a step whose data can be read.
     *
     * @param step the payload of the step
     * @return the kind; empty if no module of the project knows it, or if its data is broken or newer than the module
     */
    @NotNull
    public Optional<StepKind> reading(@NotNull final ContributedPayload step) {
        return Optional.ofNullable(this.kinds.get(step.type()))
                .filter(kind -> kind.stepType().read(step).isPresent());
    }
}
