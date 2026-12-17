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

package de.splatgames.parison.module.api.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Level;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of illustrations, scenes, the cover and the new activity declarations, and the checks
 * {@link ModuleDefinition} applies to them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class IllustrationDeclarationTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.maps");

    /**
     * The map document type.
     */
    private static final DocumentType<Level> MAP = DocumentType.of(ID, "map", Level.class);

    @Test
    @DisplayName("a module without illustrations declares none and keeps its manifest")
    void absentIsQuiet() {
        final ModuleDefinition definition = ModuleDefinition.of(IllustrationDeclarationTest::identity);

        assertThat(definition.illustrations()).isEmpty();
        assertThat(definition.coverIllustration()).isEmpty();
        assertThat(ModuleManifest.of(definition, Entry.class).toJson()).doesNotContain("illustration");
    }

    @Test
    @DisplayName("collects still pictures and scenes with fixed durations, the cover and the activity's picture")
    void collects() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            map(module);
            module.illustration("sign");
            module.illustration("place").pointTo("tile").click().layerIn("pin").still().hold(1000)
                    .swap("short", "long").layerOut("pin").hold(100);
            module.coverIllustration("sign");
            module.activity("place-objects").displayName("Place objects").illustration("place");
            module.activity("write-signs").displayName("Write signs").inSourceLanguage().inSourceLanguage();
        });

        assertThat(definition.illustrations()).extracting(IllustrationDefinition::name)
                .containsExactly("sign", "place");
        final IllustrationDefinition sign = definition.illustration("sign").orElseThrow();
        assertThat(sign.scene()).isFalse();
        assertThat(sign.millis()).isZero();
        assertThat(sign.stillAfter()).isZero();
        assertThat(sign.entry()).isEqualTo("META-INF/parison/illustrations/sign.svg");
        final IllustrationDefinition place = definition.illustration("place").orElseThrow();
        assertThat(place.scene()).isTrue();
        assertThat(place.steps()).containsExactly(
                new SceneStep(SceneStep.Kind.POINT_TO, "tile", null, 600),
                new SceneStep(SceneStep.Kind.CLICK, null, null, 300),
                new SceneStep(SceneStep.Kind.LAYER_IN, "pin", null, 400),
                new SceneStep(SceneStep.Kind.STILL, null, null, 0),
                new SceneStep(SceneStep.Kind.HOLD, null, null, 1000),
                new SceneStep(SceneStep.Kind.SWAP, "short", "long", 500),
                new SceneStep(SceneStep.Kind.LAYER_OUT, "pin", null, 400),
                new SceneStep(SceneStep.Kind.HOLD, null, null, 100));
        assertThat(place.millis()).isEqualTo(3300);
        assertThat(place.stillAfter()).isEqualTo(3);
        assertThat(place.layers()).containsExactly("tile", "pin", "short", "long");
        assertThat(place.hiddenAtStart()).containsExactly("pin", "long");
        assertThat(definition.illustration("missing")).isEmpty();
        assertThat(definition.coverIllustration()).contains("sign");
        final ActivityDefinition placing = definition.activity("place-objects").orElseThrow();
        assertThat(placing.illustration()).contains("place");
        assertThat(placing.inSourceLanguage()).isFalse();
        final ActivityDefinition writing = definition.activity("write-signs").orElseThrow();
        assertThat(writing.inSourceLanguage()).isTrue();
        assertThat(writing.perLanguage()).isFalse();
        assertThat(writing.illustration()).isEmpty();
    }

    @Test
    @DisplayName("a layer first moved out starts visible, and a layer swapped in later than it appears stays hidden")
    void hiddenAtStartFollowsTheFirstMention() {
        final IllustrationDefinition scene = new IllustrationDefinition("swap", List.of(
                new SceneStep(SceneStep.Kind.LAYER_OUT, "old", null, 400),
                new SceneStep(SceneStep.Kind.LAYER_IN, "old", null, 400),
                new SceneStep(SceneStep.Kind.SWAP, "a", "b", 500),
                new SceneStep(SceneStep.Kind.SWAP, "b", "a", 500)));

        assertThat(scene.hiddenAtStart()).containsExactly("b");
    }

    @Test
    @DisplayName("reports every problem of illustrations, scenes, the cover and the activities together")
    void checks() {
        assertThat(problems(module -> {
            identity(module);
            map(module);
            module.illustration("Bad Name");
            module.illustration("twice");
            module.illustration("twice");
            module.illustration("only-holds").hold(500).still();
            module.illustration("early-click").click().layerIn("x");
            module.illustration("short-hold").layerIn("x").hold(99);
            module.illustration("long-hold").layerIn("x").hold(4001);
            module.illustration("self-swap").swap("a", "a");
            module.illustration("bad-layer").layerIn("Layer");
            module.illustration("two-stills").layerIn("x").still().still();
            module.coverIllustration("nowhere");
            module.activity("both").displayName("Both").perLanguage().inSourceLanguage();
            module.activity("two-pictures").displayName("Two").illustration("twice").illustration("twice");
            module.activity("unknown-picture").displayName("Unknown").illustration("nowhere");
        })).containsExactlyInAnyOrder(
                "The illustration name \"Bad Name\" is invalid; use 1 to 64 lower-case letters, digits and single "
                        + "inner hyphens, starting with a letter, for example module.illustration(\"paint-maps\")",
                "The illustration twice is declared more than once; declare each illustration once",
                "The scene of illustration only-holds has no step that moves anything; add pointTo, click, "
                        + "layerIn, layerOut or swap, or declare no steps for a still picture",
                "The scene of illustration early-click clicks before the pointer points anywhere; put a "
                        + "pointTo(...) before click()",
                "The scene of illustration short-hold holds for 99 ms; a hold lasts 100 to 4000 ms",
                "The scene of illustration long-hold holds for 4001 ms; a hold lasts 100 to 4000 ms",
                "The scene of illustration self-swap swaps the layer a with itself; name two different layers",
                "The scene of illustration bad-layer names the layer \"Layer\", which is no layer name; use "
                        + "lower-case letters, digits and single inner hyphens, starting with a letter, as in "
                        + "data-scene=\"spawn-point\"",
                "The scene of illustration two-stills marks 2 still frames; mark one",
                "The cover illustration \"nowhere\" is not an illustration of the module; declare it with "
                        + "module.illustration(\"nowhere\")",
                "Activity both is declared both perLanguage() and inSourceLanguage(); an activity done in the "
                        + "source language is done in one language already, so declare only inSourceLanguage()",
                "Activity two-pictures declares 2 illustrations; declare one",
                "Activity unknown-picture names the illustration \"nowhere\", which the module does not declare; "
                        + "declare it with module.illustration(\"nowhere\")");
    }

    @Test
    @DisplayName("an activity names one live demo of the contribution id's form, beside its illustration")
    void namesADemo() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            map(module);
            module.illustration("place").pointTo("tile").click().layerIn("pin");
            module.activity("place-objects").displayName("Place objects").illustration("place").demo("place-a-pin");
            module.activity("write-signs").displayName("Write signs");
        });

        assertThat(definition.activity("place-objects").orElseThrow().demo()).contains("place-a-pin");
        assertThat(definition.activity("write-signs").orElseThrow().demo()).isEmpty();
        assertThat(problems(module -> {
            identity(module);
            map(module);
            module.illustration("place");
            module.activity("two-demos").displayName("Two").illustration("place").demo("a").demo("b");
            module.activity("bad-demo").displayName("Bad").illustration("place").demo("Place Pin");
            module.activity("long-demo").displayName("Long").illustration("place").demo("a" + "b".repeat(48));
            module.activity("bare-demo").displayName("Bare").demo("place-a-pin");
        })).containsExactlyInAnyOrder(
                "Activity two-demos names 2 demos; name one",
                "Activity bad-demo names the demo \"Place Pin\"; a demo's name is a lower-case letter, then up to 47 "
                        + "lower-case letters, digits or hyphens, as its contribution id in shell/demo@1",
                "Activity long-demo names the demo \"a" + "b".repeat(48) + "\"; a demo's name is a lower-case "
                        + "letter, then up to 47 lower-case letters, digits or hyphens, as its contribution id in "
                        + "shell/demo@1",
                "Activity bare-demo names a demo but no illustration; the illustration is what people see where the "
                        + "demo cannot run, so declare one with illustration(...)");
    }

    @Test
    @DisplayName("a scene may have 24 steps and last 12 seconds, not one step or one millisecond more")
    void limitsTheScene() {
        final ModuleDefinition atLimit = ModuleDefinition.of(module -> {
            identity(module);
            final IllustrationSpec scene = module.illustration("long").layerIn("x");
            for (int index = 0; index < 23; index++) {
                scene.hold(index < 2 ? 4000 : 100);
            }
        });
        assertThat(atLimit.illustration("long").orElseThrow().steps()).hasSize(24);
        assertThat(atLimit.illustration("long").orElseThrow().millis()).isEqualTo(400 + 8000 + 2100);

        assertThat(problems(module -> {
            identity(module);
            final IllustrationSpec scene = module.illustration("many").layerIn("x");
            for (int index = 0; index < 24; index++) {
                scene.hold(100);
            }
        })).containsExactly("The scene of illustration many has 25 steps; the maximum is 24");
        assertThat(problems(module -> {
            identity(module);
            module.illustration("slow").layerIn("x").hold(4000).hold(4000).hold(3601);
        })).containsExactly("The scene of illustration slow lasts 12001 ms; one pass lasts at most 12000 ms, so "
                + "shorten its holds or steps");
        final ModuleDefinition exactly = ModuleDefinition.of(module -> {
            identity(module);
            module.illustration("slow").layerIn("x").hold(4000).hold(4000).hold(3600);
        });
        assertThat(exactly.illustration("slow").orElseThrow().millis()).isEqualTo(12_000);
    }

    @Test
    @DisplayName("a module declares at most 64 illustrations")
    void limitsTheCount() {
        final ModuleDefinition atLimit = ModuleDefinition.of(module -> {
            identity(module);
            for (int index = 0; index < 64; index++) {
                module.illustration("picture-" + index);
            }
        });
        assertThat(atLimit.illustrations()).hasSize(64);
        assertThat(problems(module -> {
            identity(module);
            for (int index = 0; index < 65; index++) {
                module.illustration("picture-" + index);
            }
        })).containsExactly("The module declares 65 illustrations; the maximum is 64");
    }

    @Test
    @DisplayName("rejects null arguments right away and calls after define")
    void rejectsNullsAndLateCalls() {
        final AtomicReference<IllustrationSpec> kept = new AtomicReference<>();
        final AtomicReference<ActivitySpec> keptActivity = new AtomicReference<>();
        ModuleDefinition.of(module -> {
            identity(module);
            assertThatThrownBy(() -> module.illustration(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> module.coverIllustration(null)).isInstanceOf(NullPointerException.class);
            final IllustrationSpec scene = module.illustration("scene");
            assertThatThrownBy(() -> scene.pointTo(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> scene.layerIn(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> scene.layerOut(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> scene.swap(null, "b")).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> scene.swap("a", null)).isInstanceOf(NullPointerException.class);
            final ActivitySpec activity = module.activity("act").displayName("Act");
            assertThatThrownBy(() -> activity.illustration(null)).isInstanceOf(NullPointerException.class);
            kept.set(scene);
            keptActivity.set(activity);
        });
        assertThatThrownBy(() -> kept.get().click()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> kept.get().still()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> keptActivity.get().inSourceLanguage()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("a step checks that its layers and duration fit its kind")
    void checksSteps() {
        assertThatThrownBy(() -> new SceneStep(SceneStep.Kind.CLICK, "x", null, 300))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("A click step takes no layer");
        assertThatThrownBy(() -> new SceneStep(SceneStep.Kind.LAYER_IN, "x", "y", 400))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("A layerIn step takes no second layer");
        assertThatThrownBy(() -> new SceneStep(SceneStep.Kind.SWAP, "x", null, 500))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SceneStep(SceneStep.Kind.POINT_TO, "x", null, 601))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("A pointTo step cannot last 601 ms");
        assertThatThrownBy(() -> new SceneStep(SceneStep.Kind.HOLD, null, null, 50))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("A hold step cannot last 50 ms");
        assertThat(SceneStep.Kind.LAYER_OUT.wireName()).isEqualTo("layerOut");
        assertThat(SceneStep.Kind.POINT_TO.wireName()).isEqualTo("pointTo");
        assertThat(SceneStep.Kind.STILL.wireName()).isEqualTo("still");
        assertThat(new ActivityDefinition("a", LocalizedText.of("A", java.util.Map.of()), Optional.empty(),
                List.of(), true).inSourceLanguage()).isFalse();
    }

    /**
     * Declares the identity of the test module.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Maps");
    }

    /**
     * Declares the map document type.
     *
     * @param module the specification
     */
    private static void map(@NotNull final ModuleSpec module) {
        module.document(MAP).data(new DataVersion(1), TestBootstraps.schemas(MAP.typeReference(), 1))
                .initial(Level::empty);
    }

    /**
     * Returns the problems of a declaration that must fail.
     *
     * @param declaration the declaration
     * @return the problems
     */
    @NotNull
    private static List<String> problems(@NotNull final Consumer<ModuleSpec> declaration) {
        try {
            ModuleDefinition.of(declaration::accept);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration was expected to fail");
    }

    /**
     * A module class to name in the manifest.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Entry implements ParisonModule {

        /**
         * Creates the module.
         */
        Entry() {
        }

        /**
         * Declares the identity.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            identity(module);
        }
    }
}
