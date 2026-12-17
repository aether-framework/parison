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

package de.splatgames.parison.module.api.internal;

import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceProvider;
import de.splatgames.parison.module.api.service.ServiceRef;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One published service, before its version is parsed.
 *
 * @param <S>      the interface of the service
 * @param ref      the service
 * @param version  the version text as declared
 * @param provider the provider
 * @author Erik Pförtner
 * @since 0.1.0
 */
record DeclaredService<S>(@NotNull ServiceRef<S> ref,
                                  @NotNull String version,
                                  @NotNull ServiceProvider<? extends S> provider) {

    /**
     * Checks the version and builds the definition.
     *
     * @param problems receives the problem of an invalid version
     * @return the definition, or {@code null} if the version is invalid
     */
    @Nullable
    ServiceDefinition<S> check(@NotNull final List<String> problems) {
        try {
            return ServiceDefinition.of(this.ref, this.version, this.provider);
        } catch (final IllegalArgumentException exception) {
            problems.add("The version \"" + this.version + "\" of service " + this.ref.id() + " is not valid: "
                    + exception.getMessage() + "; publish it as " + this.ref.major() + ".0, " + this.ref.major()
                    + ".1 and so on");
            return null;
        }
    }
}
