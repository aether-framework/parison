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

package de.splatgames.parison.world.term;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The term {@code core.world/at}: the subject is at a location, a named object on a map.
 *
 * <p>Where the subject is comes from the scope; a scope that does not know it leaves the term unknown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AtTerm extends BuiltInTerm {

    /**
     * Creates the term.
     */
    AtTerm() {
        super("at", Texts.of("Is at a place", "Ist an einem Ort", "場所にいる"), FieldSchema.of(
                Field.of(Terms.LOCATION_PARAM, Texts.of("Place", "Ort", "場所"),
                        FieldType.custom("core.world/location")).asMandatory()));
    }

    /**
     * Finds the faults: no location named.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        return TermParams.decode(LocationRef.CODEC, params, Terms.LOCATION_PARAM).isEmpty()
                ? List.of("The term names no place") : List.of();
    }

    /**
     * Decides whether the subject is at the location.
     *
     * @param context the scope, the subject and the parameters
     * @return the verdict; unknown if the scope does not know where the subject is
     */
    @NotNull
    @Override
    Verdict decide(@NotNull final TermContext context) {
        final LocationRef location = TermParams.decode(LocationRef.CODEC, context.params(), Terms.LOCATION_PARAM)
                .orElseThrow();
        final Optional<LocationRef> where = context.subjectLocation();
        final String place = location.object();
        if (where.isEmpty()) {
            return Verdict.unknown(Texts.of("Where the subject is is not known", "Wo das Subjekt ist, ist unbekannt",
                    "対象の居場所は不明です"));
        }
        return Verdict.of(where.get().equals(location),
                Texts.of("The subject is at " + place, "Das Subjekt ist bei " + place, "対象は " + place + " にいます"),
                Texts.of("The subject is not at " + place, "Das Subjekt ist nicht bei " + place,
                        "対象は " + place + " にいません"));
    }
}
