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
package de.splatgames.parison.npc.schedule;

import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.schedule.Schedule;
import de.splatgames.parison.npc.inherit.Archetypes;
import de.splatgames.parison.npc.inherit.Inheritance;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Refuses a save of a character or an archetype that makes one of its plans reuse its way into a loop.
 *
 * <p>The save is judged on the project as the writer sees it, with the saved document's new content in place of the
 * stored one, so a character inheriting from a changed archetype follows the change. Only plans the save sets or
 * alters can refuse it, as {@link PlanReuse#refusal(String, Schedule, Schedule, java.util.function.Function)} says; a
 * loop that got in another way stays a problem the checks report and a "no plan" reason of the simulation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReuseGuard {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ReuseGuard() {
    }

    /**
     * Tells why a save is refused: a plan whose body it sets or alters would reuse plans in a loop.
     *
     * @param edit the save of a character or an archetype, with the project as the writer sees it
     * @return the sentence to show, ending in "Nothing was changed.", or {@code null} if the save may be stored
     */
    @Nullable
    public static String refusal(@NotNull final GuardedEdit<CharacterContent> edit) {
        final CharacterContent before = edit.before();
        final CharacterContent after = edit.after();
        if (before.values().schedule().equals(after.values().schedule())
                && before.inherits().equals(after.inherits())) {
            return null;
        }
        final String id = edit.document().id();
        final Map<String, CharacterContent> archetypes = new LinkedHashMap<>();
        for (final ProjectDocument<CharacterContent> archetype : edit.documents().documents(NpcApi.ARCHETYPE)) {
            archetypes.putIfAbsent(archetype.id(), archetype.content());
        }
        final Archetypes stored = Archetypes.of(archetypes);
        if (archetypes.containsKey(id)) {
            archetypes.put(id, after);
        }
        final Archetypes saved = Archetypes.of(archetypes);
        final Map<String, CharacterContent> characters = new LinkedHashMap<>();
        for (final ProjectDocument<CharacterContent> character : edit.documents().documents(NpcApi.CHARACTER)) {
            characters.putIfAbsent(character.id(), character.content());
        }
        if (characters.containsKey(id)) {
            characters.put(id, after);
        }
        final Map<String, Optional<Schedule>> resolved = new HashMap<>();
        final Optional<String> refusal = PlanReuse.refusal(id, schedule(id, before, stored),
                schedule(id, after, saved), other -> resolved.computeIfAbsent(other, key -> Optional
                        .ofNullable(characters.get(key)).or(() -> Optional.ofNullable(archetypes.get(key)))
                        .map(content -> schedule(key, content, saved))));
        return refusal.map(reason -> reason + " Nothing was changed.").orElse(null);
    }

    /**
     * Returns a document's schedule after inheritance.
     *
     * @param id         the document's id
     * @param content    its content
     * @param archetypes the archetypes it may inherit from
     * @return the schedule, empty if it has none
     */
    @NotNull
    private static Schedule schedule(@NotNull final String id, @NotNull final CharacterContent content,
                                     @NotNull final Archetypes archetypes) {
        return Inheritance.resolve(id, content, archetypes).values().schedule().orElse(Schedule.EMPTY);
    }
}
