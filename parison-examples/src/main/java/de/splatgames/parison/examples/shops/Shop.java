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

package de.splatgames.parison.examples.shops;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The shop a character keeps, the data of the {@link ShopsModule#SHOP} aspect in its current version.
 *
 * @param open  whether the shop sells now
 * @param wares what it sells, in the order the shop lists it
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Shop(boolean open, @NotNull List<Ware> wares) {

    /**
     * The codec of the aspect's data in its current version.
     */
    @NotNull
    public static final Codec<Shop> CODEC = RecordCodecs.derive(Shop.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if {@code wares} or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Shop {
        wares = List.copyOf(Objects.requireNonNull(wares, "wares"));
    }

    /**
     * One thing a shop sells.
     *
     * @param item  the name of the item
     * @param price the price in coins; below zero is a mistake the check reports
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ware(@NotNull String item, int price) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code item} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ware {
            Objects.requireNonNull(item, "item");
        }
    }
}
