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
package de.splatgames.parison.server.platform.modules.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.action.dto.ActionViews;
import de.splatgames.parison.server.platform.modules.action.web.v1.ActionController;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * The action endpoint: it reads the body within its limit, refuses a body it cannot read before any module code runs,
 * and runs the action as the signed-in person.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The action endpoint reads the body within its limit and runs as the signed-in person")
final class ActionControllerTest {

    /**
     * The body limit of the controller under test.
     */
    private static final int LIMIT = 256;

    /**
     * The runner over fakes.
     */
    private final ActionRig rig = new ActionRig();

    /**
     * Creates the test.
     */
    ActionControllerTest() {
    }

    /**
     * Returns a controller over the rig whose signed-in person is the rig's person.
     *
     * @return the controller
     */
    @NotNull
    private ActionController controller() {
        final CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.require()).thenReturn(this.rig.person);
        return new ActionController(this.rig.runner(), currentUser, LIMIT);
    }

    /**
     * Returns a request with a JSON body.
     *
     * @param body the body
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest request(@NotNull final String body) {
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    /**
     * Runs an action of the bench through the controller.
     *
     * @param name the action's name
     * @param body the body
     * @return the answer
     * @throws IOException if the body cannot be read
     */
    @NotNull
    private ActionViews.Answer post(@NotNull final String name, @NotNull final String body) throws IOException {
        return this.controller().run(ActionRig.PROJECT, Workbench.Bench.ID.value(), name, request(body));
    }

    /**
     * Returns the body of a run that sets the bench's title.
     *
     * @param version the version the caller names
     * @return the body
     */
    @NotNull
    private static String titleBody(final int version) {
        return "{\"version\":" + version + ",\"input\":{\"document\":\"" + Workbench.BENCH_DOC
                + "\",\"title\":\"Oak\"}}";
    }

    /**
     * Asserts that a call is refused with a status and that nothing was written.
     *
     * @param call   the call
     * @param status the status
     */
    private void refused(@NotNull final ThrowingCallable call,
                         @NotNull final HttpStatus status) {
        assertThatThrownBy(call).isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).status()).isEqualTo(status));
        verifyNoInteractions(this.rig.patches);
        assertThat(this.rig.transactions.committed()).isZero();
    }

    @Test
    @DisplayName("a body with version and input runs the action and answers with output and stored count")
    void runsTheAction() throws IOException {
        final ActionViews.Answer answer = this.post("both", titleBody(1));

        assertThat(answer.stored()).isEqualTo(2);
        assertThat(answer.output().get("text").asString()).isEqualTo("both");
        assertThat(this.rig.transactions.committed()).isEqualTo(1);
    }

    @Test
    @DisplayName("a body over the limit is refused as too large before the action runs")
    void refusesABodyOverTheLimit() {
        final String padded = "{\"version\":1,\"input\":{\"document\":\"" + Workbench.BENCH_DOC + "\",\"title\":\""
                + "x".repeat(LIMIT) + "\"}}";

        this.refused(() -> this.post("both", padded), HttpStatus.CONTENT_TOO_LARGE);
    }

    @Test
    @DisplayName("a body that is no JSON object, or names no version, is a bad request")
    void refusesAnUnreadableBody() {
        this.refused(() -> this.post("both", "not json"), HttpStatus.BAD_REQUEST);
        this.refused(() -> this.post("both", "[1,2]"), HttpStatus.BAD_REQUEST);
        this.refused(() -> this.post("both", "{\"input\":{}}"), HttpStatus.BAD_REQUEST);
        this.refused(() -> this.post("both", titleBody(0)), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("an action the module does not have, or a project the person is not in, is not found")
    void refusesWhatDoesNotExist() {
        this.refused(() -> this.post("missing", titleBody(1)), HttpStatus.NOT_FOUND);
        this.rig.access.role(null);
        this.refused(() -> this.post("both", titleBody(1)), HttpStatus.NOT_FOUND);
    }
}
