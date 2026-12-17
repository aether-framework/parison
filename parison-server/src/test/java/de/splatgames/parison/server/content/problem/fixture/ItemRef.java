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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A reference to an item on a shelf.
 *
 * @param shelf the shelf's document id
 * @param item  the item's id
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ItemRef(@NotNull String shelf, @NotNull String item) {

    /**
     * The codec, marked with the item kind.
     */
    public static final Codec<ItemRef> CODEC = LedgerModule.ITEM.codec(RecordCodecs.derive(ItemRef.class),
            ref -> ref.shelf() + "#" + ref.item());

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ItemRef {
        Objects.requireNonNull(shelf, "shelf");
        Objects.requireNonNull(item, "item");
    }
}
