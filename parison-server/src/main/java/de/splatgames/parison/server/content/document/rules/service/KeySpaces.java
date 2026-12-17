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

package de.splatgames.parison.server.content.document.rules.service;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.server.content.document.rules.persistence.KeyStore;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Moves the unique keys documents hold into the key space their type holds them in now, before the server takes a
 * request.
 *
 * <p>A unique key a type shares with other types is held in one key space for the whole group. Keys a document took
 * while its type held the key alone stay in the type's own space until the document is saved again, and until then a
 * document of another type of the group could take the same key. The move runs once every bean is created, which is
 * before the web server starts, so there is no moment in which such a key is not guarded. A key whose value the
 * group's space already holds, taken twice while the types were apart, stays in the old space and is logged; the
 * next save of its document is refused until one of the two gives the key up.
 *
 * <p>The class is thread-safe; it holds no state of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class KeySpaces implements SmartInitializingSingleton {

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(KeySpaces.class);

    /**
     * The rows of the keys.
     */
    @NotNull
    private final KeyStore store;

    /**
     * The modules of the server.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Creates the component.
     *
     * @param store    the rows of the keys
     * @param registry the modules of the server
     * @throws NullPointerException if an argument is {@code null}
     */
    public KeySpaces(@NotNull final KeyStore store, @NotNull final ModuleRegistry registry) {
        this.store = Objects.requireNonNull(store, "store");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Moves the keys once the server's beans exist.
     */
    @Override
    public void afterSingletonsInstantiated() {
        this.reclaim();
    }

    /**
     * Moves every key held in a type's own space into the space of the group the type shares the key with now.
     *
     * @return the number of rows moved
     */
    public int reclaim() {
        int moved = 0;
        for (final InstalledModule module : this.registry.modules()) {
            if (module.definition() == null) {
                continue;
            }
            for (final DocumentDefinition<?> definition : Objects.requireNonNull(module.definition()).documents()) {
                moved += this.reclaim(definition);
            }
        }
        if (moved > 0) {
            LOG.info("Moved {} unique keys into the key space their type shares with others", moved);
        }
        return moved;
    }

    /**
     * Moves the keys of one type.
     *
     * @param definition the type's definition
     * @param <T>        the type's content
     * @return the number of rows moved
     */
    private <T> int reclaim(@NotNull final DocumentDefinition<T> definition) {
        int moved = 0;
        for (final UniqueKey<T> unique : definition.uniqueKeys()) {
            final String own = DocumentKeys.typeOf(definition.type().module().value(), definition.type().name());
            final String space = DocumentKeys.space(definition, unique);
            if (own.equals(space)) {
                continue;
            }
            moved += this.store.move(own, space, unique.name());
            final int left = this.store.count(own, unique.name());
            if (left > 0) {
                LOG.warn("{} keys \"{}\" of {} are taken by another type that shares them; the documents holding "
                        + "them are refused on their next save until one gives the key up", left, unique.name(),
                        definition.type().id());
            }
        }
        return moved;
    }
}
