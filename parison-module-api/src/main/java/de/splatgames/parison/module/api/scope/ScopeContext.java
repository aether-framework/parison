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
package de.splatgames.parison.module.api.scope;

import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * What a module sees of a project when it lists the values of a scope.
 *
 * <p>Instances are confined to the call. Parison implements the interface; a module's tests pass their own values to
 * {@link de.splatgames.parison.module.api.testing.ModuleTester#scopeValues}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeValues
 */
@ApiStatus.NonExtendable
public interface ScopeContext {

    /**
     * Returns the project.
     *
     * @return the project's id
     */
    @NotNull
    String project();

    /**
     * Returns the languages of the project.
     *
     * @return the languages
     */
    @NotNull
    ProjectLanguages languages();

    /**
     * Returns the module's own documents in the project, as the person who sets the rules may read them.
     *
     * @return the documents
     */
    @NotNull
    ProjectDocuments documents();
}
