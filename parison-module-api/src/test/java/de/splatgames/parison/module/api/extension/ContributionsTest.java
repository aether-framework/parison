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

package de.splatgames.parison.module.api.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.fixture.maps.MapsModule;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests what a host sees of contributions: {@link Contributed}, {@link Extensions}, {@link ContributionFailure} and
 * {@link ModulePresence}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributionsTest {

    /**
     * The NPC module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * The merchant module.
     */
    private static final ModuleId MERCHANTS = ModuleId.of("acme.merchants");

    @Test
    @DisplayName("a call returns the result, turns null into empty, and contains a throwing extension")
    void containsFailures() {
        final List<ContributionFailure> failures = new ArrayList<>();
        final Contributed<SpawnKind> working = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> "NPC")
                .reportingTo(failures::add);
        final Contributed<SpawnKind> silent = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> null);
        final Contributed<SpawnKind> throwing = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> {
            throw new IllegalStateException("no cast");
        }).reportingTo(failures::add);
        final Contributed<SpawnKind> unlinked = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> {
            throw new NoClassDefFoundError("acme/maps/api/Spawn");
        }).reportingTo(failures::add);

        assertThat(working.call(SpawnKind::label)).contains("NPC");
        assertThat(silent.call(SpawnKind::label)).isEmpty();
        assertThat(throwing.call(SpawnKind::label)).isEmpty();
        assertThat(unlinked.call(SpawnKind::label)).isEmpty();
        assertThat(failures).extracting(ContributionFailure::message).containsExactly(
                "The contribution of acme.npc to acme.maps/spawn-kinds@1 failed: java.lang.IllegalStateException: "
                        + "no cast",
                "The contribution of acme.npc to acme.maps/spawn-kinds@1 failed: java.lang.NoClassDefFoundError: "
                        + "acme/maps/api/Spawn");
        assertThat(failures.getFirst().contributor()).isEqualTo(NPC);
        assertThat(failures.getFirst().point()).isEqualTo("acme.maps/spawn-kinds@1");
        assertThat(working).hasToString("Contributed[acme.maps/spawn-kinds@1 by acme.npc]");
        assertThat(working.extension().label()).isEqualTo("NPC");
    }

    @Test
    @DisplayName("an error that is not a runtime exception or a linkage error is not contained")
    void passesOtherErrors() {
        final Contributed<SpawnKind> failing = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> {
            throw new StackOverflowError();
        });

        assertThatThrownBy(() -> failing.call(SpawnKind::label)).isInstanceOf(StackOverflowError.class);
    }

    @Test
    @DisplayName("refuses an extension of the wrong type and nulls")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void refusesWrongTypes() {
        assertThatThrownBy(() -> Contributed.of((ExtensionPoint) MapsApi.SPAWN_KINDS, NPC, "kind"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The contribution of acme.npc to acme.maps/spawn-kinds@1 is a java.lang.String, not a "
                        + SpawnKind.class.getName());
        assertThatThrownBy(() -> Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> "x").call(null))
                .isInstanceOf(NullPointerException.class).hasMessage("call");
    }

    @Test
    @DisplayName("extensions list the contributions to one point by contributor id, keeping each contributor's order")
    void ordersContributions() {
        final Contributed<SpawnKind> npcFirst = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> "NPC");
        final Contributed<SpawnKind> npcSecond = Contributed.of(MapsApi.SPAWN_KINDS, NPC, () -> "Guard");
        final Contributed<SpawnKind> merchant = Contributed.of(MapsApi.SPAWN_KINDS, MERCHANTS, () -> "Merchant");
        final Contributed<SpawnKind> newer = Contributed.of(MapsApi.SPAWN_KINDS_2, MERCHANTS, () -> "Trader");
        final Extensions extensions = Extensions.from(List.of(npcFirst, newer, merchant, npcSecond));

        assertThat(extensions.of(MapsApi.SPAWN_KINDS)).containsExactly(merchant, npcFirst, npcSecond);
        assertThat(extensions.of(MapsApi.SPAWN_KINDS_2)).containsExactly(newer);
        assertThat(extensions.of(ExtensionPoint.of(MapsApi.ID, "weather", 1, SpawnKind.class))).isEmpty();
        assertThat(Extensions.none().of(MapsApi.SPAWN_KINDS)).isEmpty();
        assertThat(Extensions.from(List.of(npcFirst))).hasToString(
                "Extensions[Contributed[acme.maps/spawn-kinds@1 by acme.npc]]");
        assertThatThrownBy(() -> extensions.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a presence lists the points of its module, finds them by id and refuses foreign or repeated points")
    void describesPresence() {
        final ModulePresence maps = ModulePresence.of(ModuleDefinition.of(new MapsModule()));

        assertThat(maps.id()).isEqualTo(MapsApi.ID);
        assertThat(maps.version()).isEqualTo(SemanticVersion.parse("1.2.0"));
        assertThat(maps.displayName()).isEqualTo("Maps");
        assertThat(maps.extensionPoints()).containsExactly(MapsApi.SPAWN_KINDS, MapsApi.SPAWN_KINDS_2);
        assertThat(maps.offers(MapsApi.SPAWN_KINDS)).isTrue();
        assertThat(maps.offers(ExtensionPoint.of(MapsApi.ID, "spawn-kinds", 1, Object.class))).isFalse();
        assertThat(maps.find("acme.maps/spawn-kinds@2")).contains(MapsApi.SPAWN_KINDS_2);
        assertThat(maps.find("acme.maps/spawn-kinds@3")).isEmpty();
        assertThatThrownBy(() -> new ModulePresence(NPC, SemanticVersion.parse("1.0.0"), "Characters",
                List.of(MapsApi.SPAWN_KINDS)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The extension point acme.maps/spawn-kinds@1 belongs to acme.maps, not to acme.npc");
        assertThatThrownBy(() -> new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.0.0"), "Maps",
                List.of(MapsApi.SPAWN_KINDS, MapsApi.SPAWN_KINDS)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The extension point acme.maps/spawn-kinds@1 is listed twice");
    }
}
