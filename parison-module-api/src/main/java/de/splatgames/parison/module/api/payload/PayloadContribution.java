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

package de.splatgames.parison.module.api.payload;

import de.splatgames.aether.datafixers.api.DataVersion;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A contribution that stands for data its module keeps in another module's documents, such as an aspect of a
 * character: it names the payload type and the data version it writes.
 *
 * <p>The host keeps the contributor's payloads in that version and reads them only in it, so the version must be the
 * one the contributor declares with {@link de.splatgames.parison.module.api.ModuleSpec#payload}. When a module loads,
 * a contribution whose payload type the contributing module does not declare, or whose version differs from the
 * declared current version, is refused with a reason that names both versions, so a forgotten version step shows up
 * at load and not as aspects that are silently no longer read.
 *
 * <p>A contribution that knows all of that itself, its codec and its data fixes included, returns it from
 * {@link #declaration()}. The contributing module then declares nothing: Parison takes the payload type up as if
 * {@code ModuleSpec.payload} had been called, once the integration ran.
 *
 * <p>An extension point's type implements this interface when its contributions carry payloads; a module author only
 * passes the version their payload declares:
 *
 * <pre>{@code
 * module.payload(SHOP, ShopData.CURRENT, new ShopData());
 * spec.contribute(NpcApi.ASPECTS, CharacterAspect.of(SHOP, ShopData.CURRENT, LocalizedText.of("Shop")));
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContributedPayload
 */
public interface PayloadContribution {

    /**
     * Returns the payload type the contribution stands for.
     *
     * @return the payload type, owned by the contributing module
     */
    @NotNull
    PayloadType type();

    /**
     * Returns the data version the contribution writes its payloads in.
     *
     * @return the version, the contributor's current version of the payload type
     */
    @NotNull
    DataVersion version();

    /**
     * Returns the declaration of the payload type, if the contribution brings it, so that the contributing module does
     * not repeat it with {@link de.splatgames.parison.module.api.ModuleSpec#payload}.
     *
     * <p>The declaration is checked by the rules of {@code ModuleSpec.payload} when the integration runs, and a bad
     * one refuses the contribution. If the module declares the same type itself, the module's declaration is the one
     * that counts, and the version rules of this interface apply. Several contributions may bring the declaration of
     * one type: the first counts, and the others have to have its version.
     *
     * <p>The payload type is declared only while the integration runs, that is while its target is installed. A
     * payload whose type is not declared is kept as it is.
     *
     * @return the declaration of {@link #type()} in {@link #version()}; empty by default, for a payload type the
     *         module declares itself
     * @since 0.1.0
     */
    @NotNull
    default Optional<PayloadDefinition> declaration() {
        return Optional.empty();
    }
}
