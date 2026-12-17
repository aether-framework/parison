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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.DataCodecs;
import de.splatgames.parison.module.api.data.DataFixers;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import de.splatgames.parison.module.api.payload.PayloadContribution;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how {@link IntegrationDefinition#run(ModuleId, ModulePresence)} checks contributions against the target and
 * contains a failing integration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IntegrationDefinitionTest {

    /**
     * The contributing module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * The map editor offering spawn kinds major 1.
     */
    private static final ModulePresence MAPS = new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.2.0"), "Maps",
            List.of(MapsApi.SPAWN_KINDS));

    /**
     * A spawn kind to contribute.
     */
    private static final SpawnKind NPC_KIND = () -> "NPC";

    @Test
    @DisplayName("keeps contributions that fit and explains each one that does not, in order")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void checksEveryContribution() {
        final ExtensionPoint<Object> otherType = ExtensionPoint.of(MapsApi.ID, "spawn-kinds", 1, Object.class);
        final ExtensionPoint<SpawnKind> undeclared = ExtensionPoint.of(MapsApi.ID, "weather", 1, SpawnKind.class);
        final ExtensionPoint<SpawnKind> foreign = ExtensionPoint.of(ModuleId.of("acme.quests"), "kinds", 1,
                SpawnKind.class);
        final IntegrationOutcome outcome = integration(spec -> {
            spec.contribute(MapsApi.SPAWN_KINDS, NPC_KIND);
            spec.contribute(MapsApi.SPAWN_KINDS_2, NPC_KIND);
            spec.contribute(undeclared, NPC_KIND);
            spec.contribute(foreign, NPC_KIND);
            spec.contribute(otherType, NPC_KIND);
            spec.contribute((ExtensionPoint) MapsApi.SPAWN_KINDS, "not a kind");
            spec.contribute(MapsApi.SPAWN_KINDS, () -> "Merchant");
        }).run(NPC, MAPS);

        assertThat(outcome.failed()).isFalse();
        assertThat(outcome.contributions()).extracting(contribution -> contribution.call(kind ->
                ((SpawnKind) kind).label()).orElseThrow()).containsExactly("NPC", "Merchant");
        assertThat(outcome.refused()).containsExactly(
                "The contribution to acme.maps/spawn-kinds@2 was refused: Maps 1.2.0 offers acme.maps/spawn-kinds@1; "
                        + "update acme.npc to a version built for it",
                "The contribution to acme.maps/weather@1 was refused: Maps 1.2.0 declares no extension point "
                        + "acme.maps/weather@1",
                "The contribution to acme.quests/kinds@1 was refused: the point belongs to acme.quests, not to "
                        + "acme.maps, the module this integration talks to",
                "The contribution to acme.maps/spawn-kinds@1 was refused: it names the type java.lang.Object from "
                        + "another class loader or version than acme.maps declares; depend on the API of acme.maps "
                        + "with provided scope instead of bundling it",
                "The contribution to acme.maps/spawn-kinds@1 was refused: it is a java.lang.String, not a "
                        + SpawnKind.class.getName());
    }

    @Test
    @DisplayName("refuses a payload contribution in another version than the contributor declares, or of a type it "
            + "does not declare")
    void checksPayloadVersions() {
        final PayloadType spot = PayloadType.of(NPC, "spot");
        final ExtensionPoint<Marker> markers = ExtensionPoint.of(MapsApi.ID, "markers", 1, Marker.class);
        final ModulePresence maps = new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.2.0"), "Maps",
                List.of(markers));
        final ModuleDefinition npc = ModuleDefinition.of(module -> {
            module.id(NPC).version("1.0.0").requiresHost("^0.1").displayName("Characters");
            module.payload(spot, new DataVersion(2), TestBootstraps.schemas(spot.typeReference(), 1, 2));
        });
        final IntegrationDefinition integration = integration(spec -> {
            spec.contribute(markers, new Marker(spot, new DataVersion(2)));
            spec.contribute(markers, new Marker(spot, new DataVersion(1)));
            spec.contribute(markers, new Marker(PayloadType.of(NPC, "flag"), new DataVersion(1)));
            spec.contribute(markers, new Marker(PayloadType.of(ModuleId.of("acme.quests"), "giver"),
                    new DataVersion(1)));
        });

        final IntegrationOutcome checked = integration.run(npc, maps);

        assertThat(checked.contributions()).hasSize(1);
        assertThat(checked.refused()).containsExactly(
                "The contribution to acme.maps/markers@1 was refused: it writes acme.npc:spot in data version 1, "
                        + "but acme.npc declares the payload in version 2; pass the declared current version",
                "The contribution to acme.maps/markers@1 was refused: acme.npc declares no payload type "
                        + "acme.npc:flag; declare it with ModuleSpec.payload",
                "The contribution to acme.maps/markers@1 was refused: its payload type acme.quests:giver belongs to "
                        + "acme.quests, not to acme.npc");
        assertThat(integration.run(NPC, maps).contributions()).as("without the definition nothing is checked")
                .hasSize(4);
    }

    @Test
    @DisplayName("takes up the payload type a contribution declares itself, checked like one of the module")
    void takesUpBroughtPayloads() {
        final PayloadType spot = PayloadType.of(NPC, "spot");
        final PayloadType flag = PayloadType.of(NPC, "flag");
        final PayloadDefinition declared = declaration(flag, 1, 1);
        final ExtensionPoint<Marker> markers = ExtensionPoint.of(MapsApi.ID, "markers", 1, Marker.class);
        final ModulePresence maps = new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.2.0"), "Maps",
                List.of(markers));
        final ModuleDefinition npc = ModuleDefinition.of(module -> {
            module.id(NPC).version("1.0.0").requiresHost("^0.1").displayName("Characters");
            module.payload(spot, new DataVersion(2), TestBootstraps.schemas(spot.typeReference(), 1, 2));
        });

        final IntegrationOutcome outcome = integration(spec -> {
            spec.contribute(markers, new Marker(flag, new DataVersion(1), Optional.of(declared)));
            spec.contribute(markers, new Marker(flag, new DataVersion(1), Optional.of(declaration(flag, 1, 1))));
            spec.contribute(markers, new Marker(flag, new DataVersion(2), Optional.of(declaration(flag, 2, 2))));
            spec.contribute(markers, new Marker(spot, new DataVersion(1), Optional.of(declaration(spot, 1, 1))));
            spec.contribute(markers, new Marker(PayloadType.of(NPC, "odd"), new DataVersion(1),
                    Optional.of(declared)));
            spec.contribute(markers, new Marker(PayloadType.of(NPC, "bad"), new DataVersion(2),
                    Optional.of(declaration(PayloadType.of(NPC, "bad"), 2, 1))));
        }).run(npc, maps);

        assertThat(outcome.contributions()).hasSize(2);
        assertThat(outcome.payloads()).containsExactly(declared);
        assertThat(outcome.refused()).containsExactly(
                "The contribution to acme.maps/markers@1 was refused: it writes acme.npc:flag in data version 2, "
                        + "but acme.npc declares the payload in version 1; pass the declared current version",
                "The contribution to acme.maps/markers@1 was refused: it writes acme.npc:spot in data version 1, "
                        + "but acme.npc declares the payload in version 2; pass the declared current version",
                "The contribution to acme.maps/markers@1 was refused: it declares the payload type acme.npc:flag, "
                        + "but stands for acme.npc:odd",
                "The contribution to acme.maps/markers@1 was refused: The bootstrap of payload type acme.npc:bad "
                        + "registers no schema for its current data version 2; registered are [1]");
        final ModuleDefinition with = npc.withPayloads(outcome.payloads());
        assertThat(with.payloads()).extracting(PayloadDefinition::type).containsExactly(spot, flag);
        assertThat(with.payloadCodec(flag)).contains(declared.codec().orElseThrow());
        assertThat(npc.withPayloads(List.of())).isSameAs(npc);
    }

    @Test
    @DisplayName("fails the whole integration when its supplier or define throws, or the supplier returns null")
    void containsFailingIntegrations() {
        final IntegrationOutcome throwing = integration(spec -> {
            spec.contribute(MapsApi.SPAWN_KINDS, NPC_KIND);
            throw new IllegalStateException("no cast");
        }).run(NPC, MAPS);
        final IntegrationOutcome linkage = IntegrationDefinition.of(MapsApi.ID, () -> {
            throw new NoClassDefFoundError("acme/maps/api/SpawnKind");
        }).run(NPC, MAPS);
        final IntegrationOutcome nothing = IntegrationDefinition.of(MapsApi.ID, () -> null).run(NPC, MAPS);

        assertThat(throwing.failure()).contains("java.lang.IllegalStateException: no cast");
        assertThat(throwing.contributions()).isEmpty();
        assertThat(linkage.failure()).contains("java.lang.NoClassDefFoundError: acme/maps/api/SpawnKind");
        assertThat(nothing.failure()).contains("its supplier returned null");
        assertThatThrownBy(() -> IntegrationDefinition.of(MapsApi.ID, () -> null).create())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The supplier of the integration with acme.maps returned null");
    }

    @Test
    @DisplayName("refuses use of a specification after define returned, and a run against another module")
    void guardsTheSpecification() {
        final AtomicReference<IntegrationSpec> kept = new AtomicReference<>();
        final IntegrationOutcome outcome = integration(kept::set).run(NPC, MAPS);

        assertThat(outcome.contributions()).isEmpty();
        assertThat(kept.get().target()).isEqualTo(MAPS);
        assertThatThrownBy(() -> kept.get().contribute(MapsApi.SPAWN_KINDS, NPC_KIND))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The integration specification is only valid during define(IntegrationSpec); do not "
                        + "keep it");
        assertThatThrownBy(() -> integration(spec -> { }).run(NPC, new ModulePresence(ModuleId.of("acme.other"),
                SemanticVersion.parse("1.0.0"), "Other", List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The integration talks to acme.maps, not to acme.other");
        assertThat(integration(spec -> { })).hasToString("IntegrationDefinition[acme.maps]");
    }

    @Test
    @DisplayName("an outcome is either failed or holds contributions and refusals")
    void validatesOutcomes() {
        assertThatThrownBy(() -> new IntegrationOutcome(List.of(), List.of("refused"), Optional.of("failed")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A failed integration has neither contributions nor refusals");
    }

    /**
     * Returns the definition of an integration with the map editor that runs the given code as its define.
     *
     * @param define the body of the integration's define
     * @return the definition
     */
    @NotNull
    private static IntegrationDefinition integration(@NotNull final ModuleIntegration define) {
        return IntegrationDefinition.of(MapsApi.ID, () -> define);
    }

    @NotNull
    private static PayloadDefinition declaration(@NotNull final PayloadType type, final int current,
                                                 final int schema) {
        return PayloadDefinition.of(type, new DataVersion(current), DataFixers.none(new DataVersion(schema)),
                DataCodecs.enumByName(Thread.State.class));
    }

    /**
     * A contribution that carries payloads.
     *
     * @param type        the payload type
     * @param version     the data version
     * @param declaration the declaration it brings
     */
    record Marker(@NotNull PayloadType type, @NotNull DataVersion version,
                  @NotNull Optional<PayloadDefinition> declaration) implements PayloadContribution {

        private Marker(@NotNull final PayloadType type, @NotNull final DataVersion version) {
            this(type, version, Optional.empty());
        }
    }
}
