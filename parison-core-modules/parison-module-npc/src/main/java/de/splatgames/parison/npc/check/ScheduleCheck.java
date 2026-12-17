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

package de.splatgames.parison.npc.check;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.npc.api.schedule.Stop;
import de.splatgames.parison.npc.schedule.ScheduleService;
import de.splatgames.parison.npc.schedule.explain.ScheduleWords;
import de.splatgames.parison.npc.schedule.explain.Words;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.WorldApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks the characters' schedules by simulating their days: stops no way leads to and stops too far for the day, per
 * variant value; walks that overlap the next departure; days without a home; days without a plan; plans whose reuse
 * is broken.
 *
 * <p>The check simulates the days {@link CheckDays} chooses with the same simulation the map's live view and the
 * {@code npc.simulate} action use, and reports one problem per character and stop (or plan set, plan or home) with the
 * variant values and an example day it happened on. It needs the world and the maps; without them it reports nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScheduleCheck implements ProjectCheck {

    /**
     * How many variant values a message names before it counts the rest.
     */
    static final int NAMED_VALUES = 4;

    /**
     * Creates the check.
     */
    public ScheduleCheck() {
        // No state: every run reads the documents and services it is given.
    }

    /**
     * Checks the project's schedules.
     *
     * @param context the project's documents and services, and where to report
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    public void check(@NotNull final CheckContext context) {
        Objects.requireNonNull(context, "context");
        final Optional<World> world = context.services().find(WorldApi.WORLD_SERVICE);
        final Optional<Maps> maps = context.services().find(MapApi.MAPS);
        if (world.isEmpty() || maps.isEmpty()) {
            return;
        }
        problems(context.documents(), world.get(), maps.get()).forEach(context::report);
    }

    /**
     * Returns the problems of a project's schedules.
     *
     * @param documents the project's documents
     * @param world     the world
     * @param maps      the maps
     * @return one problem per finding, in the order found
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Problem> problems(@NotNull final ProjectDocuments documents, @NotNull final World world,
                                         @NotNull final Maps maps) {
        final ScheduleService schedules = ScheduleService.of(documents, world, maps);
        final List<CheckDay> days = CheckDays.of(world);
        final ScheduleWords words = ScheduleWords.mentioning(documents, world, maps);
        final SchedulePlaces places = SchedulePlaces.of(documents);
        final List<Problem> problems = new ArrayList<>();
        for (final ScheduleFinding finding : ScheduleFindings.of(schedules, days,
                ScheduleFindings.scheduled(documents))) {
            problems.add(words.problem(finding.kind().code(), finding.kind().severity(),
                    message(finding, words, places, days.size()), places.of(finding)));
        }
        return List.copyOf(problems);
    }

    /**
     * Returns a finding's message.
     *
     * @param finding the finding
     * @param words   the project's words
     * @param places  the project's schedules
     * @param checked how many days were checked
     * @return the message
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Words message(@NotNull final ScheduleFinding finding, @NotNull final ScheduleWords words,
                                @NotNull final SchedulePlaces places, final int checked) {
        final Words who = words.character(finding.character());
        final Words under = values(finding.values(), words);
        final Words example = words.day(finding.days().getFirst().day());
        final Words stop = finding.subject().flatMap(places::stop).map(Stop::at).map(words::place)
                .orElse(new Words("a stop", "einem Halt", "立ち寄り先"));
        return switch (finding.kind()) {
            case UNREACHABLE -> new Words(
                    who.en() + " cannot reach the stop at " + stop.en() + " under " + under.en() + ", for example on "
                            + example.en() + ". Open a way there or move the stop.",
                    who.de() + " kommt unter " + under.de() + " nicht zum Halt bei " + stop.de() + ", zum Beispiel an "
                            + example.de() + ". Öffne einen Weg dorthin oder verlege den Halt.",
                    under.ja() + "の条件では" + who.ja() + "は" + stop.ja() + "に行けません（例：" + example.ja()
                            + "）。道を開くか、立ち寄り先を移してください。");
            case TOO_FAR -> new Words(
                    who.en() + " would reach the stop at " + stop.en() + " only after the day ends under " + under.en()
                            + ", for example on " + example.en() + ", and skips it. Make the time earlier or the way"
                            + " shorter.",
                    who.de() + " käme unter " + under.de() + " erst nach Tagesende beim Halt bei " + stop.de()
                            + " an, zum Beispiel an " + example.de() + ", und lässt ihn aus. Leg die Zeit früher oder"
                            + " verkürze den Weg.",
                    under.ja() + "の条件では" + who.ja() + "は一日の終わりまでに" + stop.ja() + "に着けず、立ち寄りを"
                            + "飛ばします（例：" + example.ja() + "）。時刻を早めるか、道を短くしてください。");
            case PLACE_MISSING -> finding.subject().isPresent() ? new Words(
                    "A stop in the schedule of " + who.en() + " leads to a place that no longer exists, so "
                            + who.en() + " skips it, for example on " + example.en() + ". Choose another place for the"
                            + " stop.",
                    "Ein Halt im Tagesablauf von " + who.de() + " führt zu einem Ort, den es nicht mehr gibt, und"
                            + " fällt deshalb aus, zum Beispiel an " + example.de() + ". Wähle einen anderen Ort für"
                            + " den Halt.",
                    who.ja() + "の予定の立ち寄り先が、もう存在しない場所を指しているため、飛ばされます（例："
                            + example.ja() + "）。別の場所を選んでください。") : new Words(
                    "The home of " + who.en() + " is at a place that no longer exists, so the day starts at the first"
                            + " stop, for example on " + example.en() + ". Choose another place for the home.",
                    "Das Zuhause von " + who.de() + " liegt an einem Ort, den es nicht mehr gibt, deshalb beginnt der"
                            + " Tag am ersten Halt, zum Beispiel an " + example.de() + ". Wähle einen anderen Ort für"
                            + " das Zuhause.",
                    who.ja() + "の家が、もう存在しない場所を指しているため、一日は最初の立ち寄り先から始まります（例："
                            + example.ja() + "）。家の場所を選び直してください。");
            case NOT_A_PLACE -> finding.subject().isPresent() ? new Words(
                    "A stop in the schedule of " + who.en() + " is at " + stop.en() + ", but that object is no longer"
                            + " a place, so " + who.en() + " skips it, for example on " + example.en() + ". Give the"
                            + " object a name on the map, turn on the module its kind comes from, or choose another"
                            + " place for the stop.",
                    "Ein Halt im Tagesablauf von " + who.de() + " liegt bei " + stop.de() + ", aber dieses Objekt ist"
                            + " kein Ort mehr, deshalb fällt er aus, zum Beispiel an " + example.de() + ". Gib dem"
                            + " Objekt auf der Karte einen Namen, schalte das Modul ein, von dem seine Art stammt,"
                            + " oder wähle einen anderen Ort für den Halt.",
                    who.ja() + "の予定の立ち寄り先は" + stop.ja() + "ですが、そのオブジェクトは場所ではなくなったため、"
                            + "飛ばされます（例：" + example.ja() + "）。マップでオブジェクトに名前を付けるか、その種類を"
                            + "提供するモジュールを有効にするか、別の場所を選んでください。") : new Words(
                    "The home of " + who.en() + " is at an object on the map that is no longer a place, so the day"
                            + " starts at the first stop, for example on " + example.en() + ". Give the object a name"
                            + " on the map, turn on the module its kind comes from, or choose another place for the"
                            + " home.",
                    "Das Zuhause von " + who.de() + " liegt bei einem Objekt auf der Karte, das kein Ort mehr ist,"
                            + " deshalb beginnt der Tag am ersten Halt, zum Beispiel an " + example.de() + ". Gib dem"
                            + " Objekt auf der Karte einen Namen, schalte das Modul ein, von dem seine Art stammt,"
                            + " oder wähle einen anderen Ort für das Zuhause.",
                    who.ja() + "の家が指すマップのオブジェクトは場所ではなくなったため、一日は最初の立ち寄り先から"
                            + "始まります（例：" + example.ja() + "）。マップでオブジェクトに名前を付けるか、その種類を"
                            + "提供するモジュールを有効にするか、家の場所を選び直してください。");
            case OVERLAP -> new Words(
                    who.en() + " arrives at the previous place too late to leave for " + stop.en() + " on time and"
                            + " sets out up to " + finding.late() + " minutes late under " + under.en()
                            + ", for example on " + example.en() + ".",
                    who.de() + " kommt unter " + under.de() + " zu spät am vorigen Ort an, um rechtzeitig nach "
                            + stop.de() + " aufzubrechen, und geht bis zu " + finding.late() + " Minuten später los,"
                            + " zum Beispiel an " + example.de() + ".",
                    under.ja() + "の条件では" + who.ja() + "は前の場所への到着が遅れ、" + stop.ja() + "へ最大"
                            + finding.late() + "分遅れて出発します（例：" + example.ja() + "）。");
            case NO_HOME -> new Words(
                    who.en() + " should be at home under " + under.en() + ", but no home applies, or its place is"
                            + " gone or no longer a place, so it is nowhere, for example on " + example.en() + ".",
                    who.de() + " sollte unter " + under.de() + " zu Hause sein, aber kein Zuhause passt, oder sein"
                            + " Ort fehlt oder ist kein Ort mehr, also ist die Figur nirgends, zum Beispiel an "
                            + example.de() + ".",
                    under.ja() + "の条件では" + who.ja() + "は家にいるはずですが、当てはまる家がないか、その場所が"
                            + "消えたか場所ではなくなったため、どこにもいません（例：" + example.ja() + "）。");
            case NO_PLAN -> noPlan(finding, who, example, places, checked);
            case STOPS_ALL_MISSED -> {
                final Words plan = Words.same("'" + finding.subject().flatMap(places::name).orElse("?") + "'");
                yield new Words(
                        who.en() + " reaches none of the stops of the plan " + plan.en() + " under " + under.en()
                                + ", for example on " + example.en() + ", and so spends all day where the day"
                                + " begins. Open a way to a stop or move the stops.",
                        who.de() + " erreicht unter " + under.de() + " keinen Halt des Plans " + plan.de()
                                + ", zum Beispiel an " + example.de() + ", und bleibt deshalb den ganzen Tag dort, wo"
                                + " der Tag beginnt. Öffne einen Weg zu einem Halt oder verlege die Halte.",
                        under.ja() + "の条件では" + who.ja() + "は予定" + plan.ja() + "のどの立ち寄り先にも行けず、"
                                + "一日中、一日が始まる場所にいます（例：" + example.ja() + "）。道を開くか、立ち寄り先を"
                                + "移してください。");
            }
            case REUSE_BROKEN -> {
                final Words plan = Words.same("'" + finding.subject().flatMap(places::name).orElse("?") + "'");
                yield new Words(
                        who.en() + " cannot follow the plan " + plan.en() + ", for example on " + example.en()
                                + ": it reuses a plan that is gone or leads back to itself.",
                        who.de() + " kann dem Plan " + plan.de() + " nicht folgen, zum Beispiel an " + example.de()
                                + ": er übernimmt einen Plan, den es nicht mehr gibt oder der auf sich selbst"
                                + " zurückführt.",
                        who.ja() + "は予定" + plan.ja() + "に従えません（例：" + example.ja() + "）。存在しない予定か、"
                                + "自分自身に戻る予定を再利用しています。");
            }
        };
    }

    /**
     * Returns the message of days without a plan.
     *
     * @param finding the finding
     * @param who     the character
     * @param example the first day it happened on
     * @param places  the project's schedules
     * @param checked how many days were checked
     * @return the message
     */
    @NotNull
    private static Words noPlan(@NotNull final ScheduleFinding finding, @NotNull final Words who,
                                @NotNull final Words example, @NotNull final SchedulePlaces places,
                                final int checked) {
        final int count = finding.days().size();
        final Optional<String> set = finding.subject().flatMap(places::name);
        final Words why = set.map(name -> new Words("no plan of the plan set '" + name + "' applies",
                        "kein Plan der Planreihe „" + name + "“ passt", "プランセット「" + name + "」のどの予定も当てはまりません"))
                .orElse(new Words("no plan set applies", "keine Planreihe passt", "どのプランセットも当てはまりません"));
        return new Words(
                who.en() + " has no plan on " + count + " of " + checked + " checked days, for example on "
                        + example.en() + ": " + why.en() + ".",
                who.de() + " hat an " + count + " von " + checked + " geprüften Tagen keinen Plan, zum Beispiel an "
                        + example.de() + ": " + why.de() + ".",
                who.ja() + "は確認した" + checked + "日のうち" + count + "日、予定がありません（例：" + example.ja()
                        + "）。" + why.ja() + "。");
    }

    /**
     * Returns variant values in words: at most {@value #NAMED_VALUES} named, the rest counted.
     *
     * @param values the values
     * @param words  the project's words
     * @return the words
     */
    @NotNull
    @Contract(pure = true)
    static Words values(@NotNull final List<VariantValues> values, @NotNull final ScheduleWords words) {
        final List<Words> named = new ArrayList<>();
        for (int index = 0; index < Math.min(NAMED_VALUES, values.size()); index++) {
            named.add(words.values(values.get(index)));
        }
        final int more = values.size() - named.size();
        final Words list = new Words(String.join("; ", named.stream().map(Words::en).toList()),
                String.join("; ", named.stream().map(Words::de).toList()),
                String.join("／", named.stream().map(Words::ja).toList()));
        if (more == 0) {
            return list;
        }
        return new Words(list.en() + " and " + more + " more", list.de() + " und " + more + " weiteren",
                list.ja() + "ほか" + more + "件");
    }

    /**
     * Fits a message into a problem: at most {@value Problem#MAX_MESSAGE_LENGTH} characters.
     *
     * @param message the message
     * @return the message, shortened with an ellipsis if needed
     */
    @NotNull
    static String fit(@NotNull final String message) {
        return ScheduleWords.fit(message);
    }
}
