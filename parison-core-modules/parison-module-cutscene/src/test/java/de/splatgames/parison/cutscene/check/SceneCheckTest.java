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

package de.splatgames.parison.cutscene.check;

import static de.splatgames.parison.cutscene.check.Checked.check;
import static de.splatgames.parison.cutscene.check.Checked.pause;
import static de.splatgames.parison.cutscene.check.Checked.scene;
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.SceneTrigger;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.Characters;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The scene check names what is gone, what is missing and where skipping may not give what watching gives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SceneCheckTest {

    /**
     * A flag or a variable deleted from the world is named once at each step that asks or changes it, also in the
     * trigger; one that is still there is not.
     */
    @Test
    @DisplayName("deleted flags and variables")
    void gone() {
        final Scene scene = Scene.builder("test").trigger(SceneTrigger.named()
                .when(Terms.flag(FlagRef.of("world", Checked.DELETED_FLAG)))).steps(List.of(
                change("set", Effect.flag(FlagRef.of("world", Checked.DELETED_FLAG), true),
                        Effect.flag(FlagRef.of("world", Checked.DELETED_FLAG), false)),
                change("add", Effect.variable(VariableRef.of("world", Checked.DELETED_VARIABLE), Effect.Change.SET,
                        new IntegerValue(1))),
                pause("w", 10).toBuilder().when(Terms.flag(FlagRef.of("world", Checked.DELETED_FLAG))).build(),
                change("fine", Effect.flag(FlagRef.of("world", Checked.FLAG), true)))).build();
        assertThat(check(scene, "flag-gone", "variable-gone")).containsExactly(
                "ERROR flag-gone /trigger", "ERROR flag-gone /steps/{set}", "ERROR variable-gone /steps/{add}",
                "ERROR flag-gone /steps/{w}");
    }

    /**
     * A character whose document was deleted is named in the cast; somebody a step names who is not in the cast is
     * named at the step.
     */
    @Test
    @DisplayName("missing people")
    void people() {
        final Scene scene = Scene.builder("test").cast(List.of(
                CastMember.of(Participant.character("mira", CharacterRef.of("mira"))),
                CastMember.of(Participant.character("tom", CharacterRef.of("tom"))))).steps(List.of(
                walk("a", "mira", Spot.near("tom")), walk("b", "ghost", Spot.near("mira")))).build();
        assertThat(check(scene, "character-gone", "cast-missing")).containsExactly(
                "ERROR character-gone /cast/{tom}", "ERROR cast-missing /steps/{b}");
    }

    /**
     * In Parison's problems list a check sees no documents of another module, so a character that exists is known
     * through the Characters module's service: a freshly copied example names no character as gone.
     */
    @Test
    @DisplayName("characters are known through the Characters service when the documents of another module are hidden")
    void charactersThroughTheService() {
        final Scene scene = Scene.builder("test").cast(List.of(
                CastMember.of(Participant.character("mira", CharacterRef.of("mira"))),
                CastMember.of(Participant.character("tom", CharacterRef.of("tom"))))).build();
        final Characters characters = new OneCharacter();
        final Services services = Services.of(ServiceCall.of("project", new ServiceCaller("person-1",
                        ModuleId.of("core.cutscene")), ProjectDocuments.none()),
                List.of(ServiceDefinition.of(NpcApi.CHARACTERS, "1.0", call -> characters)));
        final List<Problem> found = new ArrayList<>();
        new SceneCheck().check(new ProjectDocument<>(CutsceneApi.SCENE, "scene", "Scene", scene),
                CheckContext.of("project", ProjectDocuments.none(), services, Extensions.none(), found::add),
                Checked.KINDS);

        assertThat(found).filteredOn(problem -> problem.code().equals("character-gone"))
                .extracting(problem -> problem.place().path().toString()).containsExactly("/cast/{tom}");
    }

    /**
     * A map or a place that is gone is named where it is used; a place on a map that is gone is the map's problem.
     */
    @Test
    @DisplayName("missing maps and places")
    void places() {
        final Scene scene = Scene.builder("test").map(DocumentRef.of("cave"))
                .cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .trigger(SceneTrigger.enter(Spot.place(LocationRef.of("village", "gate")))).steps(List.of(
                        walk("a", "mira", Spot.place(LocationRef.of("village", "well"))),
                        walk("b", "mira", Spot.place(LocationRef.of("village", "pond"))),
                        walk("c", "mira", Spot.place(LocationRef.of("cave", "pond"))))).build();
        assertThat(check(scene, "map-gone", "place-gone")).containsExactly("ERROR map-gone /map",
                "ERROR place-gone /trigger", "ERROR place-gone /steps/{b}", "ERROR map-gone /steps/{c}");
    }

    /**
     * Where a step's changes are unknown, or its module is off, nobody can promise that skipping leaves what
     * watching leaves; a step behind the end never plays; a step whose container is gone has no place.
     */
    @Test
    @DisplayName("where skipping may differ from watching")
    void sameness() {
        final Scene scene = scene(SceneStep.builder("s", Checked.SCRIPT.step(new Checked.Script("x"))).build(),
                SceneStep.builder("m", new ContributedPayload(PayloadType.of(ModuleId.of("other.mod"), "dance"),
                        new DataVersion(1), JsonNodeFactory.instance.objectNode())).build(),
                SceneStep.builder("end", CoreSteps.END.step(new End())).build(), pause("late", 10),
                pause("lost", 10).toBuilder().inside(new Inside("nothing", "then")).build());
        assertThat(check(scene)).containsExactly("WARNING skip-unknown /steps/{s}", "WARNING module-off /steps/{m}",
                "WARNING never-plays /steps/{late}", "WARNING no-place /steps/{lost}");
    }

    /**
     * A scene that adds to a variable and can start again adds again each time.
     */
    @Test
    @DisplayName("adding in a scene that is not once")
    void addsAgain() {
        final SceneStep add = change("add", Effect.variable(VariableRef.of("world", Checked.COINS),
                Effect.Change.ADD, new IntegerValue(1)));
        assertThat(check(Scene.builder("test").trigger(SceneTrigger.named()).steps(List.of(add)).build()))
                .containsExactly("WARNING adds-again /steps/{add}");
        assertThat(check(Scene.builder("test").trigger(SceneTrigger.named().once(true)).steps(List.of(add))
                .build())).isEmpty();
    }

    /**
     * A step with a mandatory field left empty is named as unfinished.
     */
    @Test
    @DisplayName("holes")
    void holes() {
        final Scene scene = scene(SceneStep.builder("a", new ContributedPayload(CoreSteps.WALK.payload(),
                CoreSteps.WALK.version(), JsonNodeFactory.instance.objectNode())).build());
        assertThat(check(scene, "step-unfinished")).containsExactly("WARNING step-unfinished /steps/{a}");
    }

    /**
     * Returns a step that changes the world.
     *
     * @param id      its id
     * @param effects the changes
     * @return the step
     */
    @NotNull
    private static SceneStep change(@NotNull final String id, @NotNull final Effect... effects) {
        return SceneStep.builder(id, CoreSteps.CHANGE.step(Changes.of(List.of(effects)))).build();
    }

    /**
     * Returns a walk.
     *
     * @param id  its id
     * @param who who walks
     * @param to  where to
     * @return the step
     */
    @NotNull
    private static SceneStep walk(@NotNull final String id, @NotNull final String who, @NotNull final Spot to) {
        return SceneStep.builder(id, CoreSteps.WALK.step(Walk.of(who, to))).build();
    }

    /**
     * The Characters service of a project with the one character {@code mira}.
     */
    private static final class OneCharacter implements Characters {

        /**
         * Returns the one character of the project.
         *
         * @return {@code mira}
         */
        @Override
        @NotNull
        public List<CharacterRef> characters() {
            return List.of(CharacterRef.of("mira"));
        }

        /**
         * Resolves nothing; the check asks only which characters there are.
         *
         * @param character the character
         * @return nothing
         */
        @Override
        @NotNull
        public Optional<CharacterValues> resolved(@NotNull final CharacterRef character) {
            return Optional.empty();
        }

        /**
         * Knows no aspect; the check asks only which characters there are.
         *
         * @param character the character
         * @param type      the aspect's type
         * @return nothing
         */
        @Override
        @NotNull
        public Optional<ContributedPayload> aspect(@NotNull final CharacterRef character,
                                                   @NotNull final PayloadType type) {
            return Optional.empty();
        }
    }
}
