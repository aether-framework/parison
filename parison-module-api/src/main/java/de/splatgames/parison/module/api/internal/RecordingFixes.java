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

import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Collects the fixes a bootstrap registers, to check them without building a data fixer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingFixes implements FixRegistrar {

    /**
     * The registered fixes in registration order.
     */
    @NotNull
    final List<DataFix<?>> fixes = new ArrayList<>();

    /**
     * The type references the fixes are registered under, in registration order.
     */
    @NotNull
    final List<TypeReference> types = new ArrayList<>();

    /**
     * Creates an empty registrar.
     */
    RecordingFixes() {
    }

    /**
     * Records a fix.
     *
     * @param type the type reference the fix is registered under
     * @param fix  the fix
     */
    @Override
    public void register(@NotNull final TypeReference type, @NotNull final DataFix<?> fix) {
        this.fixes.add(fix);
        this.types.add(type);
    }

    /**
     * Records several fixes.
     *
     * @param type  the type reference the fixes are registered under
     * @param fixes the fixes
     */
    @Override
    public void registerAll(@NotNull final TypeReference type,
                            @NotNull final Iterable<? extends DataFix<?>> fixes) {
        for (final DataFix<?> fix : fixes) {
            this.register(type, fix);
        }
    }
}
