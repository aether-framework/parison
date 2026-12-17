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

package de.splatgames.parison.cutscene.export;

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * The formats of one project: the open one first, then those the modules turned on contribute, by name. A
 * contributed format that takes the open format's name is left out, so the open format is always the one meant, and so
 * are formats that share one name, so the format an export gets never depends on the order the modules load in. Both
 * are kept as clashes, so the list of formats and a refused export can name the modules.
 *
 * @param formats the formats
 * @param clashes the names left out, each with the modules that contribute a format under it, sorted
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ProjectExports(@NotNull List<SceneFormat> formats, @NotNull Map<String, List<ModuleId>> clashes)
        implements SceneExports {

    /**
     * Copies the formats and the clashes.
     */
    @SuppressWarnings("RequireJavadocComplete")
    ProjectExports {
        formats = List.copyOf(formats);
        final Map<String, List<ModuleId>> copied = new TreeMap<>();
        clashes.forEach((name, modules) -> copied.put(name, List.copyOf(modules)));
        clashes = Collections.unmodifiableMap(copied);
    }

    /**
     * Creates the formats of a project in which no name clashes.
     *
     * @param formats the formats
     */
    ProjectExports(@NotNull final List<SceneFormat> formats) {
        this(formats, Map.of());
    }

    /**
     * Returns the formats of a project.
     *
     * @param extensions what the modules turned on contribute
     * @return the formats
     */
    @NotNull
    static ProjectExports of(@NotNull final Extensions extensions) {
        final KnownSteps kinds = KnownSteps.of(extensions);
        final Map<String, List<Contributed<SceneFormat>>> byName = new TreeMap<>();
        extensions.of(CutsceneApi.FORMATS).forEach(contribution -> byName.computeIfAbsent(contribution.extension()
                .name(), ignored -> new ArrayList<>()).add(contribution));
        final List<SceneFormat> formats = new ArrayList<>();
        formats.add(new OpenSceneFormat(kinds));
        final Map<String, List<ModuleId>> clashes = new TreeMap<>();
        byName.forEach((name, contributions) -> {
            if (name.equals(OPEN) || contributions.size() > 1) {
                clashes.put(name, contributions.stream().map(Contributed::contributor)
                        .sorted(Comparator.comparing(ModuleId::toString)).toList());
            } else {
                formats.add(contributions.getFirst().extension());
            }
        });
        return new ProjectExports(formats, clashes);
    }

    /**
     * Returns the clashes with the ids of their modules as text.
     *
     * @return each left-out name with its modules, sorted
     */
    @NotNull
    @Override
    public Map<String, List<String>> leftOut() {
        final Map<String, List<String>> left = new TreeMap<>();
        this.clashes.forEach((name, modules) -> left.put(name, modules.stream().map(ModuleId::toString).toList()));
        return Collections.unmodifiableMap(left);
    }
}
