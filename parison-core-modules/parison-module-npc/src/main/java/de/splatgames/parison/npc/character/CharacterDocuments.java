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

package de.splatgames.parison.npc.character;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.npc.agent.TextLinks;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.cast.CastContent;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.character.ExportKeys;
import de.splatgames.parison.npc.appearance.AppearanceCheck;
import de.splatgames.parison.npc.appearance.PortraitCheck;
import de.splatgames.parison.npc.format.CharacterExport;
import de.splatgames.parison.npc.format.CharacterJsonFormat;
import de.splatgames.parison.npc.format.CharacterSheetFormat;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import de.splatgames.parison.npc.inherit.InheritanceCheck;
import de.splatgames.parison.npc.inherit.Takeover;
import de.splatgames.parison.npc.schedule.ReuseGuard;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares the character, archetype and cast documents of the module and the kinds of references into them.
 *
 * <p>Characters and archetypes share their content, codec and data versions; each type keeps the export keys of its
 * documents unique in a project, current and former keys alike, trashed documents included, and
 * {@link CharacterCheck} reports a key a character and an archetype share. Both types also run the checks other modules
 * contribute, through {@link ContributedChecks}. The cast exists once per project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterDocuments {

    /**
     * The name of the unique key of characters and archetypes, which share it: no character and no archetype hold
     * the same export key.
     */
    @NotNull
    public static final String EXPORT_KEY = "export_key";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private CharacterDocuments() {
    }

    /**
     * Refuses a save of a character or an archetype that drops an export key it held: games and migrations find the
     * document by every key it ever had. A creation holds no key yet: the type's initial content it is judged
     * against was never stored, and its random key is nobody's.
     *
     * @param edit the save or creation
     * @return the sentence to show, or {@code null} if the save keeps every key or creates the document
     */
    @Nullable
    static String keysKept(@NotNull final GuardedEdit<CharacterContent> edit) {
        if (edit.creation()) {
            return null;
        }
        final String refusal = ExportKeys.refusal(edit.before(), edit.after());
        return refusal == null ? null : refusal + " Nothing was changed.";
    }

    /**
     * Refuses a save of an archetype that drops an export key, that makes it inherit from itself, directly or
     * through the archetypes the writer sees, that makes one of its plans reuse plans in a loop, or that points its
     * name or description at another document's row.
     *
     * @param edit the save, with the project as the writer sees it
     * @return the sentence to show, or {@code null} if the save may be stored
     */
    @Nullable
    static String archetypeKept(@NotNull final GuardedEdit<CharacterContent> edit) {
        final String keys = keysKept(edit);
        if (keys != null) {
            return keys;
        }
        if (!edit.before().inherits().equals(edit.after().inherits())) {
            final String cycle = Inheritance.refusal(edit.document().id(), edit.before(), edit.after(),
                    Archetypes.of(edit.documents()));
            if (cycle != null) {
                return cycle;
            }
        }
        final String reuse = ReuseGuard.refusal(edit);
        return reuse != null ? reuse : TextLinks.refusal(edit);
    }

    /**
     * Refuses a save of a character that drops an export key, that makes one of its plans reuse plans in a loop, or
     * that points its name or description at a Translation row another character or archetype holds.
     *
     * @param edit the save, with the project as the writer sees it
     * @return the sentence to show, or {@code null} if the save may be stored
     */
    @Nullable
    static String characterKept(@NotNull final GuardedEdit<CharacterContent> edit) {
        final String keys = keysKept(edit);
        if (keys != null) {
            return keys;
        }
        final String reuse = ReuseGuard.refusal(edit);
        return reuse != null ? reuse : TextLinks.refusal(edit);
    }

    /**
     * Declares the reference kinds and the character, archetype and cast documents.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.referenceKind(NpcApi.CHARACTER_KIND);
        module.referenceKind(NpcApi.ARCHETYPE_KIND);
        module.referenceKind(NpcApi.ACTIVITY_KIND);
        module.referenceKind(NpcApi.EXPRESSION_KIND);
        module.referenceKind(NpcApi.PLAN_KIND);
        module.document(NpcApi.CHARACTER)
                .displayName("Character")
                .displayName("de", "Figur")
                .displayName("ja", "キャラクター")
                .description("One character: who it is, how it looks, where it lives and goes")
                .description("de", "Eine Figur: wer sie ist, wie sie aussieht, wo sie wohnt und hingeht")
                .description("ja", "一人のキャラクター：人物、見た目、住まいと行き先")
                .icon("user")
                .codec(CharacterContent.CODEC)
                .data(CharacterData.CURRENT, new CharacterData(NpcApi.CHARACTER.typeReference()))
                .initial(() -> fresh("character"))
                .uniqueKeys(EXPORT_KEY, ExportKeys::held, Set.of(NpcApi.ARCHETYPE))
                .guard(CharacterDocuments::characterKept)
                .heldBy(NpcApi.PLAN_KIND)
                .letsGo(Takeover::letGo)
                .check(new CharacterCheck(NpcApi.ARCHETYPE))
                .check(new ContributedChecks())
                .check(new InheritanceCheck())
                .check(new AppearanceCheck())
                .check(new PortraitCheck())
                .exportView(NpcApi.EXPORT_VIEW, "1.0", CharacterExport::map)
                .format(new CharacterJsonFormat(NpcApi.CHARACTER))
                .format(new CharacterSheetFormat());
        module.document(NpcApi.ARCHETYPE)
                .displayName("Archetype")
                .displayName("de", "Vorlage")
                .displayName("ja", "テンプレート")
                .description("A kind of character others inherit from, which maps can place many times")
                .description("de", "Eine Art Figur, von der andere erben und die Karten oft platzieren können")
                .description("ja", "他のキャラクターが継承し、マップに何度も配置できる種類")
                .icon("users")
                .codec(CharacterContent.CODEC)
                .data(CharacterData.CURRENT, new CharacterData(NpcApi.ARCHETYPE.typeReference()))
                .initial(() -> fresh("archetype"))
                .uniqueKeys(EXPORT_KEY, ExportKeys::held, Set.of(NpcApi.CHARACTER))
                .guard(CharacterDocuments::archetypeKept)
                .heldBy(NpcApi.ARCHETYPE_KIND, NpcApi.PLAN_KIND)
                .letsGo(Takeover::letGo)
                .check(new CharacterCheck(NpcApi.CHARACTER))
                .check(new ContributedChecks())
                .check(new InheritanceCheck())
                .check(new AppearanceCheck())
                .check(new PortraitCheck())
                .format(new CharacterJsonFormat(NpcApi.ARCHETYPE));
        module.document(NpcApi.CAST)
                .displayName("Cast")
                .displayName("de", "Ensemble")
                .displayName("ja", "キャスト")
                .description("What every character chooses from: roles, activities, expressions, relations, fields")
                .description("de", "Woraus jede Figur wählt: Rollen, Tätigkeiten, Ausdrücke, Beziehungen, Felder")
                .description("ja", "全キャラクターが選ぶもの：役割、行動、表情、関係、フィールド")
                .icon("settings")
                .codec(CastContent.CODEC)
                .data(CastData.CURRENT, new CastData())
                .initial(() -> CastContent.INITIAL)
                .onePerProject();
    }

    /**
     * Makes the content of a new character or archetype: nothing set, and an export key of its own until the person
     * names it, so two new documents never claim the same key.
     *
     * @param prefix the start of the key, {@code character} or {@code archetype}
     * @return the content
     */
    @NotNull
    static CharacterContent fresh(@NotNull final String prefix) {
        final String id = StableIds.next();
        return new CharacterContent(prefix + "_" + id.substring(id.length() - 12), List.of(), Optional.empty(),
                CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty());
    }
}
