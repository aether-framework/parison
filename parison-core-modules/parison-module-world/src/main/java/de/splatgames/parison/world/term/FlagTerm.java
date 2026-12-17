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

import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.extension.TermContext;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The term {@code core.world/flag}: a declared flag is on, in the situation or, if the situation does not name it,
 * by its start value.
 *
 * <p>The flag is found by its stable id; there is one world per project, so the world document the reference names
 * does not decide.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlagTerm extends BuiltInTerm {

    /**
     * Creates the term.
     */
    FlagTerm() {
        super("flag", Texts.of("Flag is on", "Schalter ist an", "フラグがオン"), FieldSchema.of(
                Field.of(Terms.FLAG_PARAM, Texts.of("Flag", "Schalter", "フラグ"),
                        FieldType.custom("core.world/flag")).asMandatory()));
    }

    /**
     * Finds the faults: no flag named, or one that is not declared.
     *
     * @param params   the parameters
     * @param settings the world settings
     * @return the faults
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        final Optional<FlagRef> flag = TermParams.decode(FlagRef.CODEC, params, Terms.FLAG_PARAM);
        if (flag.isEmpty()) {
            return List.of("The term names no flag");
        }
        if (settings.flag(flag.get().flag()).isEmpty()) {
            return List.of("The flag " + flag.get().flag() + " is not declared");
        }
        return List.of();
    }

    /**
     * Decides whether the flag is on.
     *
     * @param context the situation, the settings and the parameters
     * @return the verdict
     */
    @NotNull
    @Override
    Verdict decide(@NotNull final TermContext context) {
        final String id = TermParams.decode(FlagRef.CODEC, context.params(), Terms.FLAG_PARAM).orElseThrow().flag();
        final FlagDeclaration flag = context.settings().flag(id).orElseThrow();
        final boolean on = context.flag(id).orElseThrow();
        final String key = flag.key();
        return Verdict.of(on, Texts.of("The flag " + key + " is on", "Der Schalter " + key + " ist an",
                        "フラグ " + key + " はオンです"),
                Texts.of("The flag " + key + " is off", "Der Schalter " + key + " ist aus",
                        "フラグ " + key + " はオフです"));
    }
}
