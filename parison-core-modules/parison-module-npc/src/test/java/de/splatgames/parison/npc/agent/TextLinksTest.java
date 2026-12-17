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


package de.splatgames.parison.npc.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.inherit.Slot;
import de.splatgames.parison.translation.api.StringRef;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The rule that keeps a character's texts its own: a save from outside the Characters module may not point a name or
 * description at another document's row, while removing a link or restoring a free one stays allowed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextLinksTest {

    /**
     * Saves the character with a name link.
     *
     * @param source the writer
     * @param name   the new name link, if any
     * @return the refusal, or {@code null}
     */
    @Nullable
    private static String save(@NotNull final EditSource source, @NotNull final Optional<StringRef> name) {
        final ProjectDocument<CharacterContent> mira = AgentProject.mira();
        final CharacterContent after = new CharacterContent(mira.content().key(), mira.content().formerKeys(),
                mira.content().inherits(), Slot.NAME.with(mira.content().values(), name), mira.content().aspects(),
                mira.content().fields(), mira.content().instanceLimit());
        return TextLinks.refusal(new GuardedEdit<>(DocumentRef.of(AgentProject.MIRA), mira.content(), after, source,
                ProjectDocuments.of(List.of(AgentProject.villager(), mira))));
    }

    /**
     * Refuses pointing the name at the archetype's row, with a pointer to the right tool.
     */
    @Test
    @DisplayName("a generic save that points the name at another document's row is refused with a pointer")
    void foreignRow() {
        assertThat(save(EditSource.direct(), Optional.of(AgentProject.VILLAGER_NAME)))
                .contains("npc__character_change", "Villager", "Nothing was changed");
        assertThat(save(EditSource.of(ModuleId.of("core.translation")), Optional.of(AgentProject.VILLAGER_NAME)))
                .isNotNull();
    }

    /**
     * Lets the Characters module itself link rows, and lets anyone remove a link or restore a free one.
     */
    @Test
    @DisplayName("the module's own writes, removing a link and restoring a free row pass")
    void allowed() {
        assertThat(save(EditSource.of(NpcApi.ID), Optional.of(AgentProject.VILLAGER_NAME))).isNull();
        assertThat(save(EditSource.direct(), Optional.empty())).isNull();
        assertThat(save(EditSource.direct(), Optional.of(new StringRef(DocumentRef.of(AgentProject.TABLE),
                "0190a1b2-c3d4-7e5f-8a9b-0000000000ff")))).isNull();
        assertThat(save(EditSource.direct(), Optional.of(AgentProject.MIRA_NAME))).isNull();
    }
}
