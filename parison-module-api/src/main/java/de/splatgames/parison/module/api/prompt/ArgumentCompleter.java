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
package de.splatgames.parison.module.api.prompt;

import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Suggests values for one argument of a prompt while the person types it in their client.
 *
 * <p>The completer sees what the person typed so far and the module's documents as the person may read them, and
 * returns at most a hundred values that start with or contain the prefix, best first. It is quick, free of side effects
 * and thread-safe. A completer that throws offers nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptSpec#complete(String, ArgumentCompleter)
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ArgumentCompleter {

    /**
     * Suggests values.
     *
     * @param prefix    what the person typed so far, possibly empty
     * @param documents the module's documents, as the person may read them
     * @return the suggested values, best first
     */
    @NotNull
    @Unmodifiable
    List<String> complete(@NotNull final String prefix, @NotNull final ProjectDocuments documents);
}
