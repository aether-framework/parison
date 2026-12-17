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

package de.splatgames.parison.module.api.extension;

import de.splatgames.parison.module.api.format.FormatContext;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a host reads when it uses one of its extension points: the contributions of the modules enabled in the
 * project at hand.
 *
 * <p>A host gets an {@code Extensions} from the context Parison passes it, such as
 * {@link FormatContext#extensions()} when a document is exported, and asks it for the contributions to one point each
 * time it needs them:
 * {@snippet lang=java id=useExtensions :
 * final List<String> kinds = new ArrayList<>();
 * for (final Contributed<SpawnKind> kind : context.extensions().of(MapsApi.SPAWN_KINDS)) {
 *     kind.call(SpawnKind::label).ifPresent(kinds::add);
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #of(ExtensionPoint)} lists only contributions of modules that are enabled in the project the context
 *       belongs to. A module turned off in a project contributes nothing there.</li>
 *   <li>The order is stable: by contributor id, and within one contributor in the order its integration contributed.
 *       </li>
 *   <li>The answer may differ between two calls, because modules are turned on and off in a project while the
 *       server runs; a host asks again for every use instead of keeping the list.</li>
 *   <li>A point nobody contributed to, and a point of another module, gives an empty list; absence is normal.</li>
 * </ul>
 *
 * <p>Implementations are thread-safe. Parison implements the interface; a host's tests use {@link #from(Collection)}
 * or {@link #none()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExtensionPoint
 * @see Contributed
 */
@ApiStatus.NonExtendable
public interface Extensions {

    /**
     * Returns the contributions to an extension point.
     *
     * @param <T>   the type of the point
     * @param point the point
     * @return the contributions of the modules enabled in the project, in the order of the class comment
     * @throws NullPointerException if {@code point} is {@code null}
     */
    @NotNull
    @Unmodifiable
    <T> List<Contributed<T>> of(@NotNull final ExtensionPoint<T> point);

    /**
     * Returns extensions without any contribution.
     *
     * @return extensions whose {@link #of(ExtensionPoint)} is always empty
     */
    @NotNull
    @Contract(pure = true)
    static Extensions none() {
        return from(List.of());
    }

    /**
     * Returns extensions holding exactly the given contributions, for a host's tests.
     *
     * @param contributions the contributions, to any points; copied
     * @return extensions whose {@link #of(ExtensionPoint)} lists the contributions to a point equal to the given
     *         one, ordered by contributor id and otherwise in the given order
     * @throws NullPointerException if {@code contributions} is {@code null} or contains {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    static Extensions from(@NotNull final Collection<? extends Contributed<?>> contributions) {
        final List<Contributed<?>> sorted = new ArrayList<>(List.copyOf(Objects.requireNonNull(contributions,
                "contributions")));
        sorted.sort(Comparator.comparing(contribution -> contribution.contributor().value()));
        return new HeldExtensions(sorted);
    }
}
