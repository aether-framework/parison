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

package de.splatgames.parison.server.testing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;

/**
 * Checks which test classes the H2 run leaves to the PostgreSQL run, and which platforms that run has binaries for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class H2DeferralTest {

    /**
     * A selection in the form the build passes: package trees and single classes.
     */
    private static final String SELECTION =
            "de/splatgames/parison/server/content/asset/**/*Test,**/DocumentPreferenceApiTest";

    @Test
    @DisplayName("a class in a package tree of both selections is left to PostgreSQL")
    void packageTreeIsDeferred() {
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.asset.AssetApiTest",
                SELECTION, SELECTION)).isTrue();
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.asset.store.web.v1.AssetStoreApiTest",
                SELECTION, SELECTION)).isTrue();
    }

    @Test
    @DisplayName("a single class named with **/ is left to PostgreSQL in any package")
    void namedClassIsDeferred() {
        assertThat(H2Deferral.deferredTo(
                "de.splatgames.parison.server.content.document.web.v1.DocumentPreferenceApiTest", SELECTION, SELECTION))
                .isTrue();
        assertThat(H2Deferral.deferredTo("DocumentPreferenceApiTest", SELECTION, SELECTION)).isTrue();
    }

    @Test
    @DisplayName("classes outside the selection, or only similar to it, stay on H2")
    void otherClassesStay() {
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.identity.account.AccountApiTest",
                SELECTION, SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.assets.AssetApiTest",
                SELECTION, SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.asset.AssetFixture",
                SELECTION, SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.document.OtherDocumentPreferenceApiTest",
                SELECTION, SELECTION)).isFalse();
    }

    @Test
    @DisplayName("a class the PostgreSQL run does not select stays on H2")
    void narrowedPostgresRunKeepsTheRestOnH2() {
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.asset.AssetApiTest", SELECTION,
                "**/DocumentPreferenceApiTest")).isFalse();
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.identity.account.AccountApiTest", SELECTION,
                "**/*Test")).isFalse();
        assertThat(H2Deferral.deferredTo("de.splatgames.parison.server.content.asset.AssetApiTest",
                SELECTION, "**/*Test")).isTrue();
    }

    @Test
    @DisplayName("without a selection, or with a form it does not read, nothing is deferred")
    void unknownSelectionsDeferNothing() {
        final String asset = "de.splatgames.parison.server.content.asset.AssetApiTest";
        assertThat(H2Deferral.deferredTo(asset, null, SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo(asset, " ", SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo(asset, SELECTION, null)).isFalse();
        assertThat(H2Deferral.deferredTo(asset, SELECTION, "")).isFalse();
        assertThat(H2Deferral.deferredTo(asset, SELECTION, "%regex[.*Asset.*]")).isFalse();
        assertThat(H2Deferral.deferredTo(asset, SELECTION, "**/*Test,!**/AccountApiTest")).isFalse();
        assertThat(H2Deferral.deferredTo(asset, SELECTION, "**/AssetApiTest#lists")).isFalse();
        assertThat(H2Deferral.deferredTo(asset, ",", SELECTION)).isFalse();
    }

    @Test
    @DisplayName("? stands for one character, and .class or .java endings are ignored")
    void wildcardsAndEndings() {
        final String asset = "de.splatgames.parison.server.content.asset.AssetApiTest";
        assertThat(H2Deferral.deferredTo(asset, "**/Asset?piTest", SELECTION)).isTrue();
        assertThat(H2Deferral.deferredTo(asset, "**/Asset??piTest", SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo(asset, "**/AssetApiTest.class", SELECTION)).isTrue();
        assertThat(H2Deferral.deferredTo(asset, "**/AssetApiTest.java", SELECTION)).isTrue();
        assertThat(H2Deferral.deferredTo(asset, "de/splatgames/*/AssetApiTest", SELECTION)).isFalse();
        assertThat(H2Deferral.deferredTo(asset, "de/splatgames/**", SELECTION)).isTrue();
    }

    @Test
    @DisplayName("the build has PostgreSQL binaries for Linux and macOS on amd64 and arm64 only")
    void binariesForPlatforms() {
        assertThat(PostgresRequirements.binariesFor("Linux", "amd64")).isTrue();
        assertThat(PostgresRequirements.binariesFor("Linux", "aarch64")).isTrue();
        assertThat(PostgresRequirements.binariesFor("Mac OS X", "x86_64")).isTrue();
        assertThat(PostgresRequirements.binariesFor("Mac OS X", "aarch64")).isTrue();
        assertThat(PostgresRequirements.binariesFor("Windows 11", "amd64")).isFalse();
        assertThat(PostgresRequirements.binariesFor("Linux", "ppc64le")).isFalse();
        assertThat(PostgresRequirements.binariesFor("FreeBSD", "amd64")).isFalse();
    }

    @Test
    @DisplayName("a class or method switched off on PostgreSQL holds on H2 only; other switches do not count")
    void h2OnlyTestsAreRecognized() throws NoSuchMethodException {
        assertThat(H2Deferral.onlyOnH2(H2Only.class)).isTrue();
        assertThat(H2Deferral.onlyOnH2(Mixed.class)).isFalse();
        assertThat(H2Deferral.onlyOnH2(Mixed.class.getDeclaredMethod("h2Only"))).isTrue();
        assertThat(H2Deferral.onlyOnH2(Mixed.class.getDeclaredMethod("anywhere"))).isFalse();
        assertThat(H2Deferral.onlyOnH2(Mixed.class.getDeclaredMethod("otherProperty"))).isFalse();
        assertThat(H2Deferral.onlyOnH2(Mixed.class.getDeclaredMethod("otherDatabase"))).isFalse();
    }

    /**
     * A fixture class that holds on H2 only.
     */
    @DisabledIfSystemProperty(named = "parison.test.database", matches = "postgresql", disabledReason = "fixture")
    static final class H2Only {
    }

    /**
     * A fixture class with one method that holds on H2 only and methods switched off otherwise.
     */
    static final class Mixed {

        /**
         * Holds on H2 only.
         */
        @DisabledIfSystemProperty(named = "parison.test.database", matches = "postgres.*", disabledReason = "fixture")
        void h2Only() {
            // A fixture: never runs.
        }

        /**
         * Holds anywhere.
         */
        void anywhere() {
            // A fixture: never runs.
        }

        /**
         * Switched off by another property.
         */
        @DisabledIfSystemProperty(named = "os.name", matches = "postgresql", disabledReason = "fixture")
        void otherProperty() {
            // A fixture: never runs.
        }

        /**
         * Switched off on another database.
         */
        @DisabledIfSystemProperty(named = "parison.test.database", matches = "h2", disabledReason = "fixture")
        void otherDatabase() {
            // A fixture: never runs.
        }
    }
}
