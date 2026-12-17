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
package de.splatgames.parison.story.reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.KeptFields;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.point.Agreement;
import de.splatgames.parison.story.api.point.PointContent;
import de.splatgames.parison.story.api.reading.Finding;
import de.splatgames.parison.story.api.reading.FindingKind;
import de.splatgames.parison.story.api.reading.Reading;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What the Story module points out, sentence by sentence, and what of it reaches the problems list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoryChecksTest {

    /**
     * The names of the cases.
     */
    @NotNull
    static final List<String> CASES = GraphCase.NAMES;

    /**
     * Returns every kind of finding with a case that shows it and its sentence in every language.
     *
     * @return the case, the code, and the English, German and Japanese sentence
     */
    @NotNull
    static Stream<Arguments> sentences() {
        return Stream.of(
                arguments("flags", "flag-not-set",
                        "\"Gate\" needs the flag has_key, but no point sets it and the game does not start with it.",
                        "„Gate“ braucht das Flag has_key, aber kein Punkt setzt es, und das Spiel beginnt nicht "
                                + "damit.",
                        "「Gate」にはフラグ has_key が必要ですが、それを立てるポイントがなく、ゲーム開始時にも立っていません。"),
                arguments("flags", "flag-not-needed",
                        "\"Village\" sets the flag saw_bird, but no point needs it. That is fine if only the game "
                                + "uses it.",
                        "„Village“ setzt das Flag saw_bird, aber kein Punkt braucht es. Das passt, wenn nur das "
                                + "Spiel es nutzt.",
                        "「Village」はフラグ saw_bird を立てますが、それを必要とするポイントはありません。"
                                + "ゲーム側だけで使うなら問題ありません。"),
                arguments("deleted-references", "flag-gone",
                        "A flag of \"Village\" is no longer there, or you may not see it.",
                        "Ein Flag von „Village“ gibt es nicht mehr, oder du darfst es nicht sehen.",
                        "「Village」のフラグがなくなっているか、あなたには表示できません。"),
                arguments("point-without-thread", "point-loose",
                        "\"New point\" is in no thread and no part of the story yet.",
                        "„New point“ gehört noch zu keinem Strang und keinem Abschnitt der Geschichte.",
                        "「New point」はまだどの筋にも、物語のどの場面にも入っていません。"),
                arguments("deleted-references", "slot-gone",
                        "\"Village\" was in a part that has been removed from the story.",
                        "„Village“ stand in einem Abschnitt, der aus der Geschichte entfernt wurde.",
                        "「Village」が入っていた場面は、物語から取り除かれました。"),
                arguments("deleted-references", "thread-gone",
                        "\"Village\" was in a thread that has been removed from the story.",
                        "„Village“ gehörte zu einem Strang, der aus der Geschichte entfernt wurde.",
                        "「Village」が入っていた筋は、物語から取り除かれました。"),
                arguments("thread-with-one-point", "thread-one-point",
                        "The thread \"The rival\" has only one point so far: \"Departure\".",
                        "Der Strang „The rival“ hat bisher nur einen Punkt: „Departure“.",
                        "筋「The rival」のポイントは、いまのところ「Departure」だけです。"),
                arguments("people", "person-without-arc",
                        "Oskar is in \"Village\" and has no arc yet. Not everyone needs one.",
                        "Oskar kommt in „Village“ vor und hat noch keinen Figurenbogen. Nicht jede Figur braucht "
                                + "einen.",
                        "Oskar は「Village」に登場しますが、まだキャラクターアークがありません。"
                                + "全員に必要なわけではありません。"),
                arguments("people", "person-in-no-point",
                        "Tessa has an arc and is in no point yet.",
                        "Tessa hat einen Figurenbogen und kommt noch in keinem Punkt vor.",
                        "Tessa にはキャラクターアークがありますが、まだどのポイントにも登場していません。"),
                arguments("deleted-references", "person-gone",
                        "A character of \"Village\" is no longer there, or you may not see them.",
                        "Eine Figur von „Village“ gibt es nicht mehr, oder du darfst sie nicht sehen.",
                        "「Village」の登場人物がいなくなっているか、あなたには表示できません。"),
                arguments("deleted-references", "arc-person-gone",
                        "The character of the arc \"Arc of Mira\" is no longer there, or you may not see them.",
                        "Die Figur zum Figurenbogen „Arc of Mira“ gibt es nicht mehr, oder du darfst sie nicht "
                                + "sehen.",
                        "キャラクターアーク「Arc of Mira」の人物がいなくなっているか、あなたには表示できません。"));
    }

    @Test
    @DisplayName("every kind of finding has its sentences tested")
    void testsEverySentence() {
        assertThat(sentences().map(sentence -> sentence.get()[1])).containsExactlyInAnyOrderElementsOf(
                Stream.of(FindingKind.values()).map(FindingKind::code).toList());
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("sentences")
    @DisplayName("a finding says the same in English, German and Japanese")
    void speaksEveryLanguage(@NotNull final String name, @NotNull final String code, @NotNull final String english,
                             @NotNull final String german, @NotNull final String japanese) {
        final StoryProject project = GraphCase.load(name).project();
        final Finding finding = reading(project).findings().stream()
                .filter(candidate -> candidate.kind().code().equals(code)).findFirst().orElseThrow();

        assertThat(finding.text("en")).isEqualTo(english);
        assertThat(finding.text("de")).isEqualTo(german);
        assertThat(finding.text("ja")).isEqualTo(japanese);
    }

    @ParameterizedTest(name = "{0}")
    @FieldSource("CASES")
    @DisplayName("the problems list gets only the parts and threads that are gone, in every language")
    void reportsWhatIsBrokenInside(@NotNull final String name) {
        final StoryProject project = GraphCase.load(name).project();
        final List<Finding> broken = reading(project).findings().stream()
                .filter(finding -> Set.of("slot-gone", "thread-gone").contains(finding.kind().code())).toList();

        final List<Problem> problems = project.problems();

        assertThat(problems).allSatisfy(problem -> assertThat(problem.severity()).isEqualTo(Severity.INFO));
        assertThat(problems).extracting(Problem::code)
                .containsExactlyElementsOf(broken.stream().map(finding -> finding.kind().code()).toList());
        for (final String language : List.of("en", "de", "ja")) {
            assertThat(problems).extracting(problem -> problem.text(language))
                    .containsExactlyElementsOf(broken.stream().map(finding -> finding.text(language)).toList());
        }
    }

    @Test
    @DisplayName("somebody who may not see the story's document sees no problem of it, and nothing else decides that")
    void withholdsWithoutTheStory() {
        final StoryProject project = GraphCase.load("deleted-references").project();
        final DocumentRef story = reading(project).story().orElseThrow();
        final List<Problem> problems = project.problems();

        assertThat(problems).isNotEmpty().allSatisfy(problem -> {
            assertThat(problem.text(document -> !document.equals(story))).isEmpty();
            assertThat(problem.text(story::equals)).contains(problem.text());
        });
        assertThat(project.hiding(story.id()).problems()).isEmpty();
    }

    @Test
    @DisplayName("a long name is shortened to one line, never within a character, and may hold braces")
    void shortensNames() {
        final String title = "A {point}\nof " + "x".repeat(46) + "😀😀😀";
        final StoryProject project = new StoryProject(List.of(new ProjectDocument<>(StoryApi.POINT, "p1", "Doc",
                new PointContent(title, "", "", "1", List.of(), List.of(), List.of(), Agreement.IDEA, List.of(),
                        List.of(), KeptFields.NONE))), true, true, List.of());

        final String text = reading(project).findings().getFirst().text("en");

        assertThat(text).startsWith("\"A {point} of xxx").endsWith("…\" is in no thread and no part of the story yet.")
                .doesNotContain("\n");
        assertThat(text.chars().filter(unit -> Character.isHighSurrogate((char) unit)).count())
                .isEqualTo(text.chars().filter(unit -> Character.isLowSurrogate((char) unit)).count());
        assertThat(text.codePointCount(1, text.indexOf('"', 1))).isLessThanOrEqualTo(60);
    }

    /**
     * Reads a project the way the tools do.
     *
     * @param project the project
     * @return the reading
     */
    @NotNull
    private static Reading reading(@NotNull final StoryProject project) {
        return ProjectStory.read(project.held(), ProjectSurroundings.of(project.services(),
                project.listedCharacters()));
    }
}
