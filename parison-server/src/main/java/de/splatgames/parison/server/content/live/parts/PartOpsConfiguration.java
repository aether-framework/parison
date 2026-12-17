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

package de.splatgames.parison.server.content.live.parts;

import org.jetbrains.annotations.NotNull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers one live operation handler per kind of operation on grids and object sets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class PartOpsConfiguration {

    /**
     * Creates the configuration.
     */
    public PartOpsConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the handler of {@value PartOps#GRID_SET}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler gridSetHandler(@NotNull final PartOps ops,
                                        @NotNull final CellWriters writers,
                                        @NotNull final ObjectPlaces places,
                                        @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.GRID_SET, ops, writers, places, budget);
    }

    /**
     * Returns the handler of {@value PartOps#GRID_FILL}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler gridFillHandler(@NotNull final PartOps ops,
                                         @NotNull final CellWriters writers,
                                         @NotNull final ObjectPlaces places,
                                         @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.GRID_FILL, ops, writers, places, budget);
    }

    /**
     * Returns the handler of {@value PartOps#GRID_CLEAR}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler gridClearHandler(@NotNull final PartOps ops,
                                          @NotNull final CellWriters writers,
                                          @NotNull final ObjectPlaces places,
                                          @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.GRID_CLEAR, ops, writers, places, budget);
    }

    /**
     * Returns the handler of {@value PartOps#OBJECTS_CREATE}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler objectsCreateHandler(@NotNull final PartOps ops,
                                              @NotNull final CellWriters writers,
                                              @NotNull final ObjectPlaces places,
                                              @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.OBJECTS_CREATE, ops, writers, places, budget);
    }

    /**
     * Returns the handler of {@value PartOps#OBJECTS_UPDATE}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler objectsUpdateHandler(@NotNull final PartOps ops,
                                              @NotNull final CellWriters writers,
                                              @NotNull final ObjectPlaces places,
                                              @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.OBJECTS_UPDATE, ops, writers, places, budget);
    }

    /**
     * Returns the handler of {@value PartOps#OBJECTS_MOVE}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler objectsMoveHandler(@NotNull final PartOps ops,
                                            @NotNull final CellWriters writers,
                                            @NotNull final ObjectPlaces places,
                                            @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.OBJECTS_MOVE, ops, writers, places, budget);
    }

    /**
     * Returns the handler of {@value PartOps#OBJECTS_DELETE}.
     *
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @return the handler
     */
    @NotNull
    @Bean
    public PartOpHandler objectsDeleteHandler(@NotNull final PartOps ops,
                                              @NotNull final CellWriters writers,
                                              @NotNull final ObjectPlaces places,
                                              @NotNull final OpBudget budget) {
        return new PartOpHandler(PartOps.OBJECTS_DELETE, ops, writers, places, budget);
    }
}
