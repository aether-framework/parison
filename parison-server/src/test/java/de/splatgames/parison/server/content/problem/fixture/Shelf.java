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

package de.splatgames.parison.server.content.problem.fixture;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A shelf: the items it holds, by id.
 *
 * @param items the item ids
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Shelf(@NotNull List<String> items) {

    /**
     * The codec of a shelf.
     */
    public static final Codec<Shelf> CODEC = RecordCodecs.derive(Shelf.class);

    /**
     * Copies the items.
     *
     * @throws NullPointerException if {@code items} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Shelf {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /**
     * Returns an empty shelf.
     *
     * @return the shelf
     */
    @NotNull
    public static Shelf empty() {
        return new Shelf(List.of());
    }
}
