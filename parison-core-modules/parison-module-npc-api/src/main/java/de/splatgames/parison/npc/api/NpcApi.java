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

package de.splatgames.parison.npc.api;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import de.splatgames.parison.npc.api.extension.CharacterCheck;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The id, the document types, the reference kinds, the payload type, the extension points, the services and the
 * export view of the Characters module, for modules that read characters, refer to them or add to them.
 *
 * <h2>Usage</h2>
 * A module that reads characters declares the Characters module as a dependency, names it by its id text in its
 * {@code define} ({@code ModuleId.of("core.npc")}), and asks for {@link #CHARACTERS} or {@link #WHEREABOUTS} where it
 * runs. A record that names a character holds a {@link de.splatgames.parison.npc.api.reference.CharacterRef}.
 *
 * <p>A module that adds data to characters declares its payload type with its codec, so references inside it are
 * tracked, depends on the Characters module and contributes its aspects, checks and export formats from an
 * integration. A module that keeps shops also offers a condition term to the World module when that is installed:
 *
 * {@snippet lang=java id=declareAspectPayload :
 * module.payload(SHOP, ShopData.CURRENT, new ShopData(), Shop.CODEC);
 * final ModuleId characters = ModuleId.of("core.npc");
 * module.dependsOn(characters, "^0.1")
 *         .integration(characters, () -> new ShopsCharacters());
 * final ModuleId world = ModuleId.of("core.world");
 * module.optionalDependency(world, "^0.1")
 *         .integration(world, () -> new ShopsWorld());
 * }
 *
 * <h2>Contract</h2>
 * The constants never change their meaning; one that has to change is added under a new name or major.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CharacterContent
 */
public final class NpcApi {

    /**
     * The id of the Characters module, {@code core.npc}.
     *
     * <p>A module's {@code define} names the Characters module as {@code ModuleId.of("core.npc")} instead, because
     * reading this constant loads this class, which is missing when the Characters module is not installed.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.npc");

    /**
     * Characters, {@code core.npc:character}: one document per character, see {@link CharacterContent}.
     */
    @NotNull
    public static final DocumentType<CharacterContent> CHARACTER = DocumentType.of(ID, "character",
            CharacterContent.class);

    /**
     * Archetypes, {@code core.npc:archetype}: characters that others are made from and inherit values from, with the
     * same content as {@link #CHARACTER}.
     */
    @NotNull
    public static final DocumentType<CharacterContent> ARCHETYPE = DocumentType.of(ID, "archetype",
            CharacterContent.class);

    /**
     * Rigs, {@code core.npc:rig}: the frames, bodies, slots and parts characters are dressed from, see
     * {@link RigContent}.
     */
    @NotNull
    public static final DocumentType<RigContent> RIG = DocumentType.of(ID, "rig", RigContent.class);

    /**
     * The cast, {@code core.npc:cast}: one document per project with the roles, activities and expressions, see
     * {@link CastContent}.
     */
    @NotNull
    public static final DocumentType<CastContent> CAST = DocumentType.of(ID, "cast", CastContent.class);

    /**
     * References to a character, {@code core.npc/character}; the target id is the character document's id.
     */
    @NotNull
    public static final ReferenceKind CHARACTER_KIND = ReferenceKind.of(ID, "character",
            LocalizedText.of("Character", Map.of("de", "Figur", "ja", "キャラクター"))).targets(CHARACTER);

    /**
     * References to an archetype, {@code core.npc/archetype}; the target id is the archetype document's id.
     */
    @NotNull
    public static final ReferenceKind ARCHETYPE_KIND = ReferenceKind.of(ID, "archetype",
            LocalizedText.of("Archetype", Map.of("de", "Vorlage", "ja", "テンプレート"))).targets(ARCHETYPE);

    /**
     * References to a rig, {@code core.npc/rig}; the target id is the rig document's id.
     */
    @NotNull
    public static final ReferenceKind RIG_KIND = ReferenceKind.of(ID, "rig",
            LocalizedText.of("Rig", Map.of("de", "Rig", "ja", "リグ"))).targets(RIG);

    /**
     * References to a part of a rig, {@code core.npc/part}; the target id is
     * {@code <rig document id>#<part's stable id>}.
     */
    @NotNull
    public static final ReferenceKind PART_KIND = ReferenceKind.of(ID, "part",
            LocalizedText.of("Part", Map.of("de", "Teil", "ja", "パーツ"))).targets(RIG);

    /**
     * References to an activity, {@code core.npc/activity}; the target id is
     * {@code <cast document id>#<activity's stable id>}.
     */
    @NotNull
    public static final ReferenceKind ACTIVITY_KIND = ReferenceKind.of(ID, "activity",
            LocalizedText.of("Activity", Map.of("de", "Tätigkeit", "ja", "行動"))).targets(CAST);

    /**
     * References to an expression, {@code core.npc/expression}; the target id is
     * {@code <cast document id>#<expression's stable id>}.
     */
    @NotNull
    public static final ReferenceKind EXPRESSION_KIND = ReferenceKind.of(ID, "expression",
            LocalizedText.of("Expression", Map.of("de", "Ausdruck", "ja", "表情"))).targets(CAST);

    /**
     * References to a plan of a schedule, {@code core.npc/plan}; the target id is
     * {@code <character or archetype document id>#<plan's stable id>}.
     */
    @NotNull
    public static final ReferenceKind PLAN_KIND = ReferenceKind.of(ID, "plan",
            LocalizedText.of("Plan", Map.of("de", "Plan", "ja", "予定"))).targets(CHARACTER, ARCHETYPE);

    /**
     * The payload of a map object that places a character, {@code core.npc:placement}; see
     * {@link de.splatgames.parison.npc.api.placement.Placement}.
     */
    @NotNull
    public static final PayloadType PLACEMENT = PayloadType.of(ID, "placement");

    /**
     * Data modules add to characters, {@code core.npc/aspects@1}: see {@link CharacterAspect}.
     */
    @NotNull
    public static final ExtensionPoint<CharacterAspect> ASPECTS = ExtensionPoint.of(ID, "aspects", 1,
            CharacterAspect.class);

    /**
     * Checks of characters, {@code core.npc/checks@1}: see {@link CharacterCheck}.
     */
    @NotNull
    public static final ExtensionPoint<CharacterCheck> CHECKS = ExtensionPoint.of(ID, "checks", 1,
            CharacterCheck.class);

    /**
     * The characters of the project, {@code core.npc/characters@1}; see {@link Characters}.
     */
    @NotNull
    public static final ServiceRef<Characters> CHARACTERS = ServiceRef.of(ID, "characters", 1, Characters.class);

    /**
     * Where characters are at a moment of the game, {@code core.npc/whereabouts@1}; see {@link Whereabouts}.
     */
    @NotNull
    public static final ServiceRef<Whereabouts> WHEREABOUTS = ServiceRef.of(ID, "whereabouts", 1,
            Whereabouts.class);

    /**
     * Characters as formats export them, {@code core.npc:character/character} version 1; see
     * {@link ExportedCharacter}. An exporter add-on declares its format for the range {@code ^1}.
     */
    @NotNull
    public static final ExportViewRef<CharacterContent, ExportedCharacter> EXPORT_VIEW = ExportViewRef.of(CHARACTER,
            "character", 1, ExportedCharacter.class);

    /**
     * The current data version of {@link #CHARACTER} and {@link #ARCHETYPE} content: a payload or a document stored by
     * this version of the Characters module carries it.
     */
    @NotNull
    public static final DataVersion CHARACTER_VERSION = new DataVersion(2);

    /**
     * The version {@link #EXPORT_VIEW} is offered in by this version of the Characters module.
     */
    @NotNull
    public static final SemanticVersion EXPORT_VIEW_VERSION = SemanticVersion.of(1, 0, 0);

    /**
     * Returns the Characters module as a contributor's integration sees it, for the test of an integration with
     * {@link de.splatgames.parison.module.api.testing.ModuleTester#integrate(ModulePresence)}.
     *
     * <p>The presence holds what contributors use: the extension points {@link #ASPECTS} and {@link #CHECKS}, and
     * {@link #CHARACTER} in {@link #CHARACTER_VERSION} with {@link #EXPORT_VIEW} in {@link #EXPORT_VIEW_VERSION}. It
     * leaves out the other document types and the names of the module's own formats.
     *
     * {@snippet lang=java :
     * final IntegrationOutcome outcome = ModuleTester.of(ShopsModule.class)
     *         .integrate(NpcApi.presence(SemanticVersion.of(0, 1, 0)));
     * }
     *
     * @param version the version of the Characters module the test pretends is installed
     * @return the presence
     * @throws NullPointerException if {@code version} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> new")
    public static ModulePresence presence(@NotNull final SemanticVersion version) {
        return new ModulePresence(ID, version, "Characters", List.of(ASPECTS, CHECKS),
                List.of(new ModulePresence.Document(CHARACTER, CHARACTER_VERSION, List.of(),
                        List.of(new ModulePresence.View(EXPORT_VIEW, EXPORT_VIEW_VERSION)))));
    }

    /**
     * Prevents instantiation; the class only holds constants and the presence factory.
     */
    private NpcApi() {
    }
}
