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

package de.splatgames.parison.world.document;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Checks the world document: a variant binding to a flag that is not declared is an error, one to a situation input
 * no active module contributes a warning, a flag or variable without a description a hint.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldCheck implements DocumentCheck<WorldSettings> {

    /**
     * Creates the check.
     */
    public WorldCheck() {
        // Stateless.
    }

    /**
     * Checks the world document.
     *
     * @param document the document
     * @param context  where problems go, and the world service for the active inputs
     */
    @Override
    public void check(@NotNull final ProjectDocument<WorldSettings> document, @NotNull final CheckContext context) {
        final WorldSettings settings = document.content();
        final Optional<World> world = context.services().find(WorldApi.WORLD_SERVICE);
        final Place bindings = Place.of(document, DocumentPath.ROOT.property("bindings"));
        for (final VariantBinding binding : settings.bindings()) {
            final String name = binding.name().orElse("");
            switch (binding.source()) {
                case FLAG -> {
                    if (settings.flag(name).isEmpty()) {
                        context.report(Problem.error("unknown-flag", bindings, "The variant dimension "
                                + binding.dimension() + " follows the flag " + name + ", which is not declared")
                                .translated("de", "Die Variantendimension " + binding.dimension()
                                        + " folgt dem Schalter " + name + ", der nicht deklariert ist")
                                .translated("ja", "バリアント次元 " + binding.dimension() + " はフラグ " + name
                                        + " に従いますが、そのフラグは宣言されていません"));
                    }
                }
                case INPUT -> {
                    if (world.isPresent() && !world.get().inputs().containsKey(name)) {
                        context.report(Problem.warning("unknown-input", bindings, "The variant dimension "
                                + binding.dimension() + " follows the input " + name
                                + ", which no active module provides")
                                .translated("de", "Die Variantendimension " + binding.dimension()
                                        + " folgt der Eingabe " + name + ", die kein aktives Modul liefert")
                                .translated("ja", "バリアント次元 " + binding.dimension() + " は入力 " + name
                                        + " に従いますが、それを提供する有効なモジュールがありません"));
                    }
                }
                case PERIOD, WEEKDAY -> {
                    // The calendar always has weekdays; a year without periods leaves the dimension at its base.
                }
            }
        }
        for (final FlagDeclaration flag : settings.flags()) {
            if (flag.description().isBlank()) {
                context.report(Problem.info("missing-description",
                        Place.of(document, DocumentPath.ROOT.property("flags").element(flag.id())),
                        "The flag " + flag.key() + " has no description")
                        .translated("de", "Der Schalter " + flag.key() + " hat keine Beschreibung")
                        .translated("ja", "フラグ " + flag.key() + " に説明がありません"));
            }
        }
        for (final VariableDeclaration variable : settings.variables()) {
            if (variable.description().isBlank()) {
                context.report(Problem.info("missing-description",
                        Place.of(document, DocumentPath.ROOT.property("variables").element(variable.id())),
                        "The variable " + variable.key() + " has no description")
                        .translated("de", "Die Variable " + variable.key() + " hat keine Beschreibung")
                        .translated("ja", "変数 " + variable.key() + " に説明がありません"));
            }
        }
    }
}
