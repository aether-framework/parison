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

package de.splatgames.parison.world.api;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.world.api.evaluation.EvaluateRequest;
import de.splatgames.parison.world.api.evaluation.EvaluateResult;
import de.splatgames.parison.world.api.extension.CalendarPreset;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.SituationInput;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The id, the document type, the reference kinds, the extension points and the service of the World module, for
 * modules that read the game calendar, flags and variables, or evaluate conditions.
 *
 * <h2>Usage</h2>
 * A module that reads the world declares the World module as a dependency, names it by its id text in its
 * {@code define} ({@code ModuleId.of("core.world")}), and asks for {@link #WORLD_SERVICE} where it runs. A record
 * that names a flag holds a {@link de.splatgames.parison.world.api.declaration.FlagRef}, one that names a variable a
 * {@link de.splatgames.parison.world.api.declaration.VariableRef}; a condition is a
 * {@link de.splatgames.parison.world.api.condition.Condition}.
 *
 * <h2>Contract</h2>
 * The constants never change their meaning; one that has to change is added under a new name or major.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorldSettings
 */
public final class WorldApi {

    /**
     * The id of the World module, {@code core.world}.
     *
     * <p>A module's {@code define} names the World module as {@code ModuleId.of("core.world")} instead, because
     * reading this constant loads this class, which is missing when the World module is not installed.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.world");

    /**
     * The world settings, {@code core.world:world}: one document per project, see {@link WorldSettings}.
     */
    @NotNull
    public static final DocumentType<WorldSettings> WORLD = DocumentType.of(ID, "world", WorldSettings.class);

    /**
     * References to a flag, {@code core.world/flag}. The target id is {@code <world document id>#<flag's stable id>}.
     */
    @NotNull
    public static final ReferenceKind FLAG_KIND = ReferenceKind.of(ID, "flag",
            LocalizedText.of("Flag", Map.of("de", "Schalter", "ja", "フラグ"))).targets(WORLD);

    /**
     * References to a variable, {@code core.world/variable}. The target id is
     * {@code <world document id>#<variable's stable id>}.
     */
    @NotNull
    public static final ReferenceKind VARIABLE_KIND = ReferenceKind.of(ID, "variable",
            LocalizedText.of("Variable", Map.of("de", "Variable", "ja", "変数"))).targets(WORLD);

    /**
     * Kinds of tests conditions make, {@code core.world/condition-terms@1}: see {@link ConditionTerm}.
     */
    @NotNull
    public static final ExtensionPoint<ConditionTerm> CONDITION_TERMS = ExtensionPoint.of(ID, "condition-terms", 1,
            ConditionTerm.class);

    /**
     * Values of the game's state a situation carries, {@code core.world/situation-inputs@1}: see
     * {@link SituationInput}.
     */
    @NotNull
    public static final ExtensionPoint<SituationInput> SITUATION_INPUTS = ExtensionPoint.of(ID, "situation-inputs",
            1, SituationInput.class);

    /**
     * Whole calendars to start from, {@code core.world/calendar-presets@1}: see {@link CalendarPreset}.
     */
    @NotNull
    public static final ExtensionPoint<CalendarPreset> CALENDAR_PRESETS = ExtensionPoint.of(ID, "calendar-presets",
            1, CalendarPreset.class);

    /**
     * The world settings of the project, {@code core.world/world@1}; see {@link World}.
     */
    @NotNull
    public static final ServiceRef<World> WORLD_SERVICE = ServiceRef.of(ID, "world", 1, World.class);

    /**
     * The action that evaluates a condition and explains the outcome, a read the browser runs for the condition
     * editor's "why" and the time control.
     */
    @NotNull
    public static final ActionRef<EvaluateRequest, EvaluateResult> EVALUATE = ActionRef.of(ID, "evaluate", 1,
            EvaluateRequest.class, EvaluateResult.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private WorldApi() {
    }
}
