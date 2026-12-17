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
package de.splatgames.parison.glazz2d.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The input and output of {@link Glazz2dAgent#CONTRACT_PROBLEMS_READ}: whether a map follows the Glazz2D engine's
 * contract, and what breaks it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContractReading {

    /**
     * The most problems one answer lists.
     */
    public static final int MAX_PROBLEMS = 500;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private ContractReading() {
    }

    /**
     * The input of {@link Glazz2dAgent#CONTRACT_PROBLEMS_READ}.
     *
     * @param map   the map's id
     * @param limit the most problems to return; empty for {@value #MAX_PROBLEMS}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadContract(@ToolField(value = "Id of the map", maxLength = 200) String map,
                               @ToolField(value = "The most problems to return; absent for 500", min = 1,
                                       max = MAX_PROBLEMS, example = "100") Optional<Integer> limit) {
    }

    /**
     * The output of {@link Glazz2dAgent#CONTRACT_PROBLEMS_READ}.
     *
     * @param map      the map's id
     * @param name     the map's name
     * @param checked  whether the engine's contract applies to the map and was checked
     * @param why      why the contract was or was not checked, in English
     * @param errors   how many errors the checks found
     * @param warnings how many warnings the checks found
     * @param problems the problems, errors first, at most the limit
     * @param more     whether there are more problems than the limit let through
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ContractRead(@ToolField("Id of the map") String map,
                               @ToolField("Name of the map") String name,
                               @ToolField("Whether the engine's contract applies to the map and was checked")
                               boolean checked,
                               @ToolField("Why the contract was or was not checked") String why,
                               @ToolField("How many errors the checks found") int errors,
                               @ToolField("How many warnings the checks found") int warnings,
                               @ToolField("The problems, errors first") List<Problem> problems,
                               @ToolField("Whether there are more problems than the limit let through")
                               boolean more) {
    }

    /**
     * One problem the engine's checks found.
     *
     * @param severity {@code error} for what the engine cannot load or misreads, {@code warning} for what it
     *                 reads but probably not as meant
     * @param code     what is wrong, such as {@code missing-property}
     * @param message  the explanation people read, in English
     * @param layer    the id of the layer it is on; empty for the map as a whole
     * @param object   the id of the object it is about; empty for none
     * @param column   the column of the cell it is at; empty for none
     * @param row      the row of the cell it is at; empty for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Problem(@ToolField("error or warning") String severity,
                          @ToolField("What is wrong, as a code") String code,
                          @ToolField("The explanation people read") String message,
                          @ToolField("Id of the layer it is on; absent for the map as a whole")
                          Optional<String> layer,
                          @ToolField("Id of the object it is about; absent for none") Optional<String> object,
                          @ToolField("Column of the cell it is at; absent for none") Optional<Integer> column,
                          @ToolField("Row of the cell it is at; absent for none") Optional<Integer> row) {
    }
}
