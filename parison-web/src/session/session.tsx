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

/**
 * Who is using the shell: whether the server still needs its setup, whether someone is logged in, and as whom.
 *
 * @packageDocumentation
 */

import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactElement, type ReactNode } from "react";
import type { ConfirmRequest } from "@parison/module-sdk";

import { ApiError, setUnauthorizedHandler, setWriter } from "@/api/client";
import { completeSetup, getSetup, logOut } from "@/api/parison";
import { readSession, signIn, type SignInStep } from "@/api/security";
import type { NewUser, User } from "@/api/types";
import i18next from "@/i18n/i18n";
import { toastStore } from "@parison/ui/shell";
import { clearResources } from "@/data/resource";
import { endDocuments, resumeDocuments, signOutDocuments, suspendDocuments, worksFor } from "@/modules/runtime/runtime";
import { followOtherTabs, keepTextFor } from "@/session/keptText";
import { adoptWorkspace } from "@/session/personalStorage";

/**
 * The state of the session.
 */
export type SessionState =
  | {
      /** The server has not answered yet. */
      kind: "loading";
    }
  | {
      /** The server could not be reached. */
      kind: "unreachable";
    }
  | {
      /** The server has no account yet and waits for its first administrator. */
      kind: "setup";
    }
  | {
      /** Nobody is logged in. */
      kind: "anonymous";
    }
  | {
      /** Someone gave the right password and the sign-in waits for its second step. */
      kind: "step";
      /** What the step asks for, and of whom. */
      step: SignInStep;
    }
  | {
      /** Someone is logged in. */
      kind: "user";
      /** The logged-in user. */
      user: User;
    };

/**
 * What the session offers to the screens.
 */
export interface Session {
  /** The current state. */
  state: SessionState;
  /**
   * Logs in with a password; when the server asks for a second step, the session waits in the `step` state instead.
   *
   * @param username - the login name
   * @param password - the password
   * @returns `"user"` once the user is logged in, `"step"` when a second step is pending
   * @throws {@link ApiError} if the server refuses the login
   */
  logIn: (username: string, password: string) => Promise<"user" | "step">;
  /**
   * Takes a person the server has signed in by other means: a passkey, a finished second step, or an invitation
   * accepted with a passkey. Lets the documents that waited for a new sign-in continue saving.
   *
   * @param user - the person the server answered with
   */
  signedIn: (user: User) => void;
  /**
   * Abandons a pending second step on the server and returns to the sign-in.
   *
   * @returns when the server has forgotten the step
   * @throws {@link ApiError} if the server could not be reached
   */
  startOver: () => Promise<void>;
  /**
   * Returns to the sign-in after the server ended a pending step itself, because it expired or saw too many wrong
   * codes.
   */
  stepEnded: () => void;
  /**
   * Creates the first administrator and logs in as that user.
   *
   * @param user - the new account and the server's public address
   * @returns the command that prints a recovery link on the host, once the administrator is logged in
   * @throws {@link ApiError} if the server refuses the account
   */
  completeSetup: (user: NewUser) => Promise<string>;
  /**
   * Saves the open documents, asks before discarding changes that could not be saved, logs out, closes the documents
   * and forgets every cached resource. When the server names a provider to sign out of as well, the whole page goes
   * there afterwards.
   *
   * @param ask - asks whether to discard the changes, for a step that covers the shell's own questions
   * @returns a promise of `true` once logged out, or `false` when the user chose to stay signed in to keep unsaved
   *   changes
   * @throws {@link ApiError} if the server could not be reached to log out; the user then stays signed in
   */
  logOut: (ask?: (request: ConfirmRequest) => Promise<boolean>) => Promise<boolean>;
  /**
   * Asks the server again, for example after it was unreachable.
   */
  reload: () => void;
}

/** The session of the shell; only {@link SessionProvider} provides it. */
const SessionContext = createContext<Session | null>(null);

/**
 * Asks the server which state the session is in.
 *
 * @param signal - aborts the requests
 * @returns the state
 */
async function readState(signal: AbortSignal): Promise<SessionState> {
  try {
    if ((await getSetup(signal)).required) {
      return { kind: "setup" };
    }
    const answer = await readSession(signal);
    if (answer.kind === "step") {
      return { kind: "step", step: answer.step };
    }
    return { kind: "user", user: answer.user };
  } catch (reason) {
    if (reason instanceof ApiError && reason.status === 401) {
      return { kind: "anonymous" };
    }
    if (reason instanceof ApiError) {
      return { kind: "unreachable" };
    }
    throw reason;
  }
}

/**
 * Makes the page work for a person before anything of it is shown to them: whatever still runs for somebody else is
 * held back first.
 *
 * @param username - the person the server knows
 */
function workFor(username: string): void {
  // A copy of the page that is gone already never names another person than the documents of this one have.
  setWriter(null);
  adoptWorkspace(username);
  keepTextFor(username);
  if (worksFor(username)) {
    // Modules send the moment their person is back, and what they send names the person.
    setWriter(username);
  }
  const resumed = resumeDocuments(username);
  setWriter(username);
  void resumed;
}

/**
 * Tells the person who was signed in that somebody else signed in meanwhile in this browser, if so.
 *
 * @param username - the person who was signed in
 */
async function explainOther(username: string): Promise<void> {
  try {
    const answer = await readSession();
    if (answer.kind === "user" && answer.user.username !== username) {
      toastStore.show({ kind: "info", message: i18next.t("save.otherPerson", { name: username }) });
    }
  } catch {
    // Nobody is signed in: the sign-in page says enough.
  }
}

/**
 * Provides the session to everything below it.
 *
 * @param props - the children
 * @returns the provider
 */
export function SessionProvider({ children }: { children: ReactNode }): ReactElement {
  const [state, setState] = useState<SessionState>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    readState(controller.signal).then((next) => {
      if (controller.signal.aborted) {
        return;
      }
      if (next.kind === "user") {
        workFor(next.user.username);
      }
      setState(next);
    }, () => undefined);
    return () => controller.abort();
  }, [attempt]);

  const username = state.kind === "user" ? state.user.username : null;
  useEffect(() => {
    setUnauthorizedHandler(() => {
      // Nothing of the person is sent any more until they are back, whoever signs in meanwhile.
      suspendDocuments();
      setWriter(null);
      clearResources();
      setState({ kind: "anonymous" });
      if (username !== null) {
        void explainOther(username);
      }
    });
    return () => setUnauthorizedHandler(null);
  }, [username]);

  useEffect(() => followOtherTabs((left) => {
    if (left === username) {
      // Signed out in another tab: this one goes back to the sign-in too, and what still ran in it ends.
      endDocuments();
      setWriter(null);
      clearResources();
      setState({ kind: "anonymous" });
    }
  }), [username]);

  const reload = useCallback(() => {
    setState({ kind: "loading" });
    setAttempt((value) => value + 1);
  }, []);

  const session = useMemo<Session>(() => {
    const signedIn = (user: User): void => {
      clearResources();
      workFor(user.username);
      setState({ kind: "user", user });
    };
    return {
      state,
      reload,
      signedIn,
      logIn: async (username, password) => {
        const answer = await signIn(username, password);
        if (answer.kind === "step") {
          setState({ kind: "step", step: answer.step });
          return "step";
        }
        signedIn(answer.user);
        return "user";
      },
      startOver: async () => {
        await logOut();
        setState({ kind: "anonymous" });
      },
      stepEnded: () => setState({ kind: "anonymous" }),
      completeSetup: async (user) => {
        const result = await completeSetup(user);
        const answer = await signIn(user.username, user.password);
        if (answer.kind === "user") {
          workFor(answer.user.username);
        }
        setState(answer.kind === "step" ? { kind: "step", step: answer.step } : { kind: "user", user: answer.user });
        return result.recoveryCommand;
      },
      logOut: async (ask) => {
        const provider: { logout: string | null } = { logout: null };
        const before = new Set(toastStore.getSnapshot().map((toast) => toast.id));
        const signOut = async (): Promise<void> => {
          provider.logout = await logOut();
        };
        if (!(await signOutDocuments(state.kind === "user" ? state.user.username : "", signOut, ask))) {
          return false;
        }
        // What the person did leaves with them; what the sign-out itself reports is for the page that follows.
        const made = toastStore.getSnapshot().filter((toast) => !before.has(toast.id));
        setWriter(null);
        clearResources();
        for (const toast of made) toastStore.show(toast);
        setState({ kind: "anonymous" });
        if (provider.logout !== null) {
          // The provider signs the person out there too, then sends the browser back to the sign-in page.
          window.location.assign(provider.logout);
        }
        return true;
      },
    };
  }, [state, reload]);

  return <SessionContext value={session}>{children}</SessionContext>;
}

/**
 * Returns the session of the shell.
 *
 * @returns the session
 * @throws Error if called outside {@link SessionProvider}
 */
export function useSession(): Session {
  const session = useContext(SessionContext);
  if (session === null) {
    throw new Error("useSession needs a SessionProvider above it");
  }
  return session;
}

/**
 * Returns the logged-in user; for screens that are only shown to a logged-in user.
 *
 * @returns the user
 * @throws Error if nobody is logged in
 */
export function useUser(): User {
  const { state } = useSession();
  if (state.kind !== "user") {
    throw new Error("useUser needs a logged-in user");
  }
  return state.user;
}
