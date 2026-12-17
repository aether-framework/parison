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

package de.splatgames.parison.server.content.live.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.IntNode;

/**
 * Checks the small values of the live channel: verdicts and limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveValuesTest {

    @Test
    @DisplayName("a verdict carries data or a reason of hyphenated words, never both or neither")
    void checksVerdicts() {
        assertThat(LiveVerdict.accept(IntNode.valueOf(1)).accepted()).isTrue();
        assertThat(LiveVerdict.reject("layer-locked").accepted()).isFalse();
        assertThat(LiveVerdict.reject("layer-locked").reason()).isEqualTo("layer-locked");
        assertThatThrownBy(() -> new LiveVerdict(IntNode.valueOf(1), "both"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LiveVerdict(null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LiveVerdict.reject("Not Words")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LiveVerdict.reject("a" + "b".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(LiveVerdict.reject("a" + "b".repeat(63)).accepted()).isFalse();
    }

    @Test
    @DisplayName("every limit must be positive")
    void checksLimits() {
        final LiveLimits base = LiveLimits.defaults();
        assertThat(base.messageBytes()).isEqualTo(65_536);
        assertThatThrownBy(() -> new LiveLimits(0, base.presenceBytes(), base.opBytes(), base.subscriptions(),
                base.watches(), base.connectionsPerPerson(), base.queueMessages(), base.queueBytes(),
                base.ratePerSecond(), base.burst(), base.heartbeat(), base.idleTimeout(), base.sweepInterval(),
                base.accessRecheck(), base.presenceInterval(), base.overviewInterval(), base.retainedOps(),
                base.retainedBytes(), base.streamRetention(), base.totalRetainedBytes(), base.membersPerPerson()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LiveLimits(base.messageBytes(), base.presenceBytes(), base.opBytes(),
                base.subscriptions(), base.watches(), base.connectionsPerPerson(), base.queueMessages(),
                base.queueBytes(), base.ratePerSecond(), base.burst(), Duration.ZERO, base.idleTimeout(),
                base.sweepInterval(), base.accessRecheck(), base.presenceInterval(), base.overviewInterval(),
                base.retainedOps(), base.retainedBytes(), base.streamRetention(), base.totalRetainedBytes(),
                base.membersPerPerson())).isInstanceOf(IllegalArgumentException.class);
        assertThat(base.retainedOps()).as("a whole catch-up fits into half the queue")
                .isLessThanOrEqualTo(base.queueMessages() / 2);
        assertThat(base.retainedBytes()).isLessThanOrEqualTo(base.queueBytes() / 2);
    }
}
