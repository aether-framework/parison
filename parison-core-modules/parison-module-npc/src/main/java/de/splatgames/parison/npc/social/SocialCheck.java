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

package de.splatgames.parison.npc.social;

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.social.Birthday;
import de.splatgames.parison.npc.service.CharacterService;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.calendar.Period;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Checks the birthdays of characters and archetypes against the game's calendar, when the cast has social values
 * switched on.
 *
 * <ul>
 *   <li>{@value #PERIOD_UNKNOWN}: the birthday's period is not a period of the calendar, for example after a season
 *       was renamed.</li>
 *   <li>{@value #DAY_OUTSIDE}: the birthday's day is past the end of its period.</li>
 * </ul>
 *
 * <p>The birthday is kept as it is in both cases. Without the world's calendar, or with social values switched off,
 * the check reports nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SocialCheck implements ProjectCheck {

    /**
     * The code of a birthday in a period the calendar does not have.
     */
    @NotNull
    public static final String PERIOD_UNKNOWN = "birthday-period-unknown";

    /**
     * The code of a birthday past the end of its period.
     */
    @NotNull
    public static final String DAY_OUTSIDE = "birthday-day-outside";

    /**
     * The path of a character's birthday.
     */
    @NotNull
    private static final DocumentPath BIRTHDAY = DocumentPath.ROOT.property("values").property("social")
            .property("birthday");

    /**
     * Creates the check.
     */
    public SocialCheck() {
        // Stateless.
    }

    /**
     * Checks the birthday of every character and archetype.
     *
     * @param context the check's context
     */
    @Override
    public void check(@NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        if (!CharacterService.cast(context.documents()).social()) {
            return;
        }
        final Optional<World> world = context.services().find(WorldApi.WORLD_SERVICE);
        if (world.isEmpty()) {
            return;
        }
        final List<Period> periods = world.get().settings().calendar().periods();
        for (final DocumentType<CharacterContent> type : List.of(NpcApi.CHARACTER, NpcApi.ARCHETYPE)) {
            for (final ProjectDocument<CharacterContent> document : context.documents().documents(type)) {
                document.content().values().social().flatMap(social -> social.birthday())
                        .ifPresent(birthday -> checkBirthday(document, birthday, periods, context));
            }
        }
    }

    /**
     * Checks one birthday.
     *
     * @param document the character or archetype
     * @param birthday its birthday
     * @param periods  the calendar's periods
     * @param context  the check's context
     */
    static void checkBirthday(@NotNull final ProjectDocument<CharacterContent> document,
                              @NotNull final Birthday birthday, @NotNull final List<Period> periods,
                              @NotNull final CheckContext context) {
        final Optional<Period> period = periods.stream().filter(found -> found.key().equals(birthday.period()))
                .findFirst();
        if (period.isEmpty()) {
            context.report(Problem.warning(PERIOD_UNKNOWN, Place.of(document, BIRTHDAY.property("period")),
                    "The calendar has no period \"" + birthday.period() + "\". The birthday is kept; choose a period"
                            + " of the calendar.")
                    .translated("de", "Der Kalender hat keine Jahreszeit und keinen Monat „" + birthday.period()
                            + "“. Der Geburtstag bleibt; wähle eine Jahreszeit oder einen Monat des Kalenders.")
                    .translated("ja", "カレンダーに期間「" + birthday.period() + "」がありません。誕生日はそのまま"
                            + "残ります。カレンダーの期間を選んでください。"));
        } else if (birthday.day() > period.get().days()) {
            context.report(Problem.warning(DAY_OUTSIDE, Place.of(document, BIRTHDAY.property("day")),
                    "The period " + period.get().name() + " has " + period.get().days() + " days, so day "
                            + birthday.day() + " never comes. The birthday is kept; choose a day of the period.")
                    .translated("de", period.get().name() + " hat " + period.get().days()
                            + " Tage, Tag " + birthday.day() + " kommt also nie. Der Geburtstag bleibt; wähle einen "
                            + "Tag darin.")
                    .translated("ja", "期間 " + period.get().name() + " は " + period.get().days() + " 日なので、"
                            + birthday.day() + " 日目は来ません。誕生日はそのまま残ります。期間内の日を選んでください。"));
        }
    }
}
