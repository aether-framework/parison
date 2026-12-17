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

package de.splatgames.parison.server.workspace.project.enabling;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.server.content.document.service.DocumentService;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What turning a module on in a project does: the modules that go on, the module itself last, and the documents
 * that are created.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module    the id of the module the person turns on
 * @param modules   the modules that go on, each after the modules it needs, the module itself last; empty if the
 *                  project uses the module already
 * @param documents the documents that are created, in the order of {@code modules}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleEnabling
 */
public record EnablePlan(@NotNull String module,
                         @NotNull @Unmodifiable List<Step> modules,
                         @NotNull @Unmodifiable List<DocumentService.PlannedOne> documents) {

    /**
     * Copies the parts.
     *
     * @throws NullPointerException if a part or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EnablePlan {
        Objects.requireNonNull(module, "module");
        modules = List.copyOf(modules);
        documents = List.copyOf(documents);
    }

    /**
     * Returns the ids of the modules that go on, in order.
     *
     * @return the ids
     */
    @NotNull
    @Unmodifiable
    public List<String> moduleIds() {
        return this.modules.stream().map(Step::module).toList();
    }

    /**
     * One module that goes on.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param module   the module id
     * @param neededBy the module that needs it and brought it in, or {@code null} for the module the person turns on
     * @param reason   what {@code neededBy} uses the module for, as it declared it, or {@code null} if it declared
     *                 nothing or {@code neededBy} is {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Step(@NotNull String module, @Nullable String neededBy, @Nullable LocalizedText reason) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code module} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Step {
            Objects.requireNonNull(module, "module");
        }
    }
}
