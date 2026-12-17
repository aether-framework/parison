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

package de.splatgames.parison.npc.api.export;

import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.social.Social;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A character as formats export it: the record of the export view {@code core.npc:character/character}, version 1.
 *
 * <p>Exporters, such as an engine add-on, write against this record instead of the stored character, so they keep
 * working when the way characters are stored changes. Within version 1 the record only grows: a later 1.x adds
 * components and never removes or retypes one, so an exporter compiled against 1.0 runs unchanged.
 *
 * <p>Every value is the effective one: what the character holds itself, else what its archetypes give it, with
 * switched-off parts of the cast (relations, social) read as empty. These are exactly the values the
 * {@link de.splatgames.parison.npc.api.Characters#resolved(de.splatgames.parison.npc.api.reference.CharacterRef)
 * Characters service} gives; the view adds what a game needs to load them without Parison:
 * <ul>
 *   <li>ids and keys side by side: a reference names its target's stable id, which never changes, and the key it
 *       has now ({@link ExportedRef}); former export keys are listed, so a game can still find a character saved
 *       under an old key;</li>
 *   <li>texts with their translation string and the text per language ({@link ExportedText});</li>
 *   <li>the appearance as a recipe ({@link #appearance()}) and as a sprite sheet baked on demand
 *       ({@link #sheet()});</li>
 *   <li>the schedule with reused plans followed to their stops ({@link ExportedPlan});</li>
 *   <li>relations on both characters, stated and inverse ({@link ExportedRelation});</li>
 *   <li>the team's own fields that are marked "included in export", and no others;</li>
 *   <li>the aspects of the modules installed in the project; aspects of absent modules stay stored and are left
 *       out;</li>
 *   <li>licenses and credits of the rig parts the character wears.</li>
 * </ul>
 *
 * <p>An exporter add-on reads the view in its format, declared for the range {@code ^1}:
 * {@snippet lang=java id=aspectViewFormat :
 * @NotNull
 * @Override
 * public FileSet write(@NotNull final ExportedCharacter character) {
 *     return ContributedPayload.find(character.aspects(), ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC)
 *             .map(shop -> FileSet.builder().text(character.key() + ".shop.txt", shop.wares().stream()
 *                     .map(ware -> ware.item() + "=" + ware.price() + "\n").collect(Collectors.joining()))
 *                     .build())
 *             .orElse(FileSet.empty());
 * }
 * }
 *
 * <h2>Compatibility</h2>
 * Within major {@code 1} the record only grows: a minor version adds components and never removes or reorders one. A
 * format reads it through its accessors, and a test builds one with {@link #minimal(String, String)} and the
 * {@code with} methods; neither deconstructs it with a record pattern nor calls the canonical constructor, which
 * changes with every added component.
 *
 * {@snippet lang=java :
 * final ExportedCharacter character = ExportedCharacter.minimal("019a", "baker")
 *         .withAspects(List.of(new ContributedPayload(SHOP, new DataVersion(1), shopData)));
 * final FileSet files = format.write(character);
 * }
 *
 * <p>Instances are immutable and thread-safe, apart from the sheet, which bakes once on first use.
 *
 * @param id           the character document's stable id
 * @param key          the current export key
 * @param formerKeys   the keys the character had before, oldest first
 * @param documentName the name of the character's document in the project
 * @param archetype    the archetype the character inherits from, or empty
 * @param name         the character's name text, or empty
 * @param description  the character's description text, or empty
 * @param role         the key of the character's role, or empty
 * @param roleName     the cast's name for the role, or empty if there is no role or the cast lacks it
 * @param homes        where the character lives, in the order they are tried
 * @param appearance   the look and its variants as a recipe, or empty
 * @param sheet        the composed sprite sheet of the look, baked on demand
 * @param portraits    the portraits, in the cast's order of expressions; portraits of expressions the cast no longer
 *                     has come last
 * @param schedule     the plan sets of the schedule, in the order they are tried
 * @param relations    the relations, stated ones first
 * @param social       how the player can befriend the character, or empty
 * @param walkSpeed    how fast the character walks, in tiles per second, or empty for the default
 * @param fields       the team's own fields marked "included in export", by field id
 * @param aspects      the aspects of installed modules, one per payload type: the character's own, else the one it
 *                     inherits; own ones first, then those inherited. A format reads its own with
 *                     {@link ContributedPayload#find(List, de.splatgames.parison.module.api.payload.PayloadType,
 *                     de.splatgames.aether.datafixers.api.DataVersion,
 *                     de.splatgames.aether.datafixers.api.codec.Codec)}
 * @param credits      the licenses and credits of the parts the character wears
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedCharacter(@NotNull String id,
                                @NotNull String key,
                                @NotNull @Unmodifiable List<String> formerKeys,
                                @NotNull String documentName,
                                @NotNull Optional<ExportedRef> archetype,
                                @NotNull Optional<ExportedText> name,
                                @NotNull Optional<ExportedText> description,
                                @NotNull Optional<String> role,
                                @NotNull Optional<String> roleName,
                                @NotNull @Unmodifiable List<Home> homes,
                                @NotNull Optional<Appearance> appearance,
                                @NotNull ExportedSheet sheet,
                                @NotNull @Unmodifiable List<ExportedPortrait> portraits,
                                @NotNull @Unmodifiable List<ExportedPlanSet> schedule,
                                @NotNull @Unmodifiable List<ExportedRelation> relations,
                                @NotNull Optional<Social> social,
                                @NotNull Optional<Double> walkSpeed,
                                @NotNull @Unmodifiable Map<String, JsonNode> fields,
                                @NotNull @Unmodifiable List<ContributedPayload> aspects,
                                @NotNull @Unmodifiable List<ExportedCredit> credits) {

    /**
     * Validates and copies the components; field values are copied deeply, so the view never shares a mutable node
     * with the stored character.
     *
     * @throws NullPointerException if a component, an element, a field id or a field value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExportedCharacter {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        formerKeys = List.copyOf(Objects.requireNonNull(formerKeys, "formerKeys"));
        Objects.requireNonNull(documentName, "documentName");
        Objects.requireNonNull(archetype, "archetype");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(roleName, "roleName");
        homes = List.copyOf(Objects.requireNonNull(homes, "homes"));
        Objects.requireNonNull(appearance, "appearance");
        Objects.requireNonNull(sheet, "sheet");
        portraits = List.copyOf(Objects.requireNonNull(portraits, "portraits"));
        schedule = List.copyOf(Objects.requireNonNull(schedule, "schedule"));
        relations = List.copyOf(Objects.requireNonNull(relations, "relations"));
        Objects.requireNonNull(social, "social");
        Objects.requireNonNull(walkSpeed, "walkSpeed");
        final Map<String, JsonNode> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> field : Objects.requireNonNull(fields, "fields").entrySet()) {
            copy.put(Objects.requireNonNull(field.getKey(), "field id"),
                    Objects.requireNonNull(field.getValue(), "field value").deepCopy());
        }
        fields = Collections.unmodifiableMap(copy);
        aspects = List.copyOf(Objects.requireNonNull(aspects, "aspects"));
        credits = List.copyOf(Objects.requireNonNull(credits, "credits"));
    }

    /**
     * Returns a character with only an id and a key, for a test of a format: its document is named after the key, and
     * every other component is empty, with no sheet.
     *
     * @param id  the character document's stable id
     * @param key the current export key
     * @return the character
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ExportedCharacter minimal(@NotNull final String id, @NotNull final String key) {
        return new ExportedCharacter(id, key, List.of(), key, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), ExportedSheet.none(), List.of(),
                List.of(), List.of(), Optional.empty(), Optional.empty(), Map.of(), List.of(), List.of());
    }

    /**
     * Returns this character with another name text.
     *
     * @param text the name text, or {@code null} for none
     * @return the changed copy
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedCharacter withName(@Nullable final ExportedText text) {
        return new ExportedCharacter(this.id, this.key, this.formerKeys, this.documentName, this.archetype,
                Optional.ofNullable(text), this.description, this.role, this.roleName, this.homes, this.appearance,
                this.sheet, this.portraits, this.schedule, this.relations, this.social, this.walkSpeed, this.fields,
                this.aspects, this.credits);
    }

    /**
     * Returns this character with other fields marked "included in export".
     *
     * @param values the field values by field id
     * @return the changed copy
     * @throws NullPointerException if {@code values}, a field id or a field value is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedCharacter withFields(@NotNull final Map<String, JsonNode> values) {
        return new ExportedCharacter(this.id, this.key, this.formerKeys, this.documentName, this.archetype, this.name,
                this.description, this.role, this.roleName, this.homes, this.appearance, this.sheet, this.portraits,
                this.schedule, this.relations, this.social, this.walkSpeed, values, this.aspects, this.credits);
    }

    /**
     * Returns this character with other aspects.
     *
     * @param payloads the aspects, at most one per payload type
     * @return the changed copy
     * @throws NullPointerException if {@code payloads} or an element is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedCharacter withAspects(@NotNull final List<ContributedPayload> payloads) {
        return new ExportedCharacter(this.id, this.key, this.formerKeys, this.documentName, this.archetype, this.name,
                this.description, this.role, this.roleName, this.homes, this.appearance, this.sheet, this.portraits,
                this.schedule, this.relations, this.social, this.walkSpeed, this.fields, payloads, this.credits);
    }
}
