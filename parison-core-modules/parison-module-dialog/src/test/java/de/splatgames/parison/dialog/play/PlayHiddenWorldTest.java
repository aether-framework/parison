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
package de.splatgames.parison.dialog.play;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.document.DialogNode;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.api.condition.Comparison;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that playing a conversation tells nothing about the flags and variables of a world the person may not read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Playing with a world the person may not read")
final class PlayHiddenWorldTest {

    /**
     * The document that declares the flags and the variable of the test world.
     */
    private static final DocumentRef WORLD = DocumentRef.of("world");

    /**
     * Loads the module once.
     */
    private static final ModuleTester TESTER = ModuleTester.of(DialogModule.class);

    /**
     * A conversation that asks a flag in a condition and in an answer, and a variable after adding to it.
     */
    private static final List<DialogNode> NODES = List.of(
            Talk.changes("earn", Talk.earn(5)),
            Talk.when("rich", Terms.variable(VariableRef.of("world", Talk.COINS), Comparison.GREATER,
                    new IntegerValue(7))),
            Talk.line("rich-yes").within(Talk.in("rich", "then")),
            Talk.choice("ask", Talk.answer("secret", Talk.is(0)), Talk.answer("plain")),
            Talk.when("flag", Talk.is(0)),
            Talk.line("flag-yes").within(Talk.in("flag", "then")),
            Talk.line("flag-no").within(Talk.in("flag", "otherwise")));

    /**
     * Plays the conversation for a person.
     *
     * @param readable whether the person may read the world
     * @param on       whether the flag is on and the person has coins at the start
     * @param picks    the picks
     * @return the answer
     */
    @NotNull
    private static Played play(final boolean readable, final boolean on, @NotNull final String... picks) {
        final WorldOverride world = WorldOverride.builder().flag(FlagRef.of("world", Talk.FLAGS.get(0)), on)
                .variable(VariableRef.of("world", Talk.COINS), new IntegerValue(on ? 3 : 0)).build();
        final DialogDocument dialog = Talk.dialog(NODES);
        final PlayRequest request = new PlayRequest(Optional.empty(),
                Optional.of(new Sent((ObjectNode) DialogDocument.CODEC.encodeStart(JsonNodeOps.INSTANCE, dialog)
                        .result().orElseThrow())), Optional.empty(), Talk.picks(picks),
                Optional.of(new Sent((ObjectNode) WorldOverride.CODEC.encodeStart(JsonNodeOps.INSTANCE, world)
                        .result().orElseThrow())));
        final ActionRun<PlayRequest, Played> run = TESTER.action(PlayAction.PLAY).services(TalkServices.playing());
        return (readable ? run.rights(WORLD, DocumentRights.read(WorldApi.ID)) : run.unreadable(WORLD))
                .run(request).requireOutput();
    }

    @Test
    @DisplayName("the path, the options, the notes and the state are the same whatever the hidden world holds")
    void hidden() {
        for (final String[] picks : List.of(new String[0], new String[]{"ask:plain"},
                new String[]{"rich:then", "ask:plain"}, new String[]{"rich:otherwise", "ask:plain", "flag:then"})) {
            final Played off = play(false, false, picks);
            final Played on = play(false, true, picks);

            assertThat(on).usingRecursiveComparison().ignoringFields("of").isEqualTo(off);
            assertThat(on.now().keySet()).noneMatch(key -> key.startsWith("flag:") || key.startsWith("variable:"));
            assertThat(on.changed()).noneMatch(key -> key.startsWith("flag:") || key.startsWith("variable:"));
            final WorldOverride next = WorldOverride.CODEC.parse(JsonNodeOps.INSTANCE, on.start().json()).result()
                    .orElseThrow();
            assertThat(next.flags()).isEmpty();
            assertThat(next.variables()).isEmpty();
        }
        assertThat(play(false, true).stop().why()).isEqualTo("ask");
    }

    @Test
    @DisplayName("a world the person may read decides as before")
    void readable() {
        final Played rich = play(true, true, "ask:plain");
        final Played poor = play(true, false, "ask:plain");

        assertThat(rich.stop().why()).isNotEqualTo("ask");
        assertThat(rich.steps()).isNotEqualTo(poor.steps());
        assertThat(rich.now()).containsKey("variable:" + Talk.COINS);
        assertThat(WorldOverride.CODEC.parse(JsonNodeOps.INSTANCE, rich.start().json()).result().orElseThrow()
                .variables()).containsEntry(VariableRef.of("world", Talk.COINS), new IntegerValue(8));
    }
}
