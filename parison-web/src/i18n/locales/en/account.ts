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
 * The English texts for first-run setup and sign-in screens.
 *
 * @packageDocumentation
 */

/**
 * The English account texts, the reference every other language must match key for key.
 */
export const account = {
  setup: {
    title: "Set up Parison",
    intro: "This server has no accounts yet. Create the first administrator; you can invite everyone else afterwards.",
    username: "Login name",
    displayName: "Display name",
    password: "Password",
    submit: "Create administrator",
    note: "Next: a command that brings you back in if you ever lose your password.",
    displayNameHint: "What your team sees next to your changes.",
    usernameHint: "You type it to sign in. Made from your name; change it if you like.",
    passwordHint: "At least 12 characters. A short sentence you will remember works well.",
    publicUrlLocal: "Only this computer can open this address. Use the address your team reaches, so invitation links work for them.",
    publicUrl: "Address of this server",
    publicUrlHint: "Where your team opens Parison. Invitation links start with it; you can change it later.",
    problems: {
      displayName: { missing: "Enter the name your team will see." },
      username: {
        missing: "Enter a login name.",
        invalid: "Use 3 to 32 lower-case letters, digits, “.”, “_” and “-”, starting with a letter or digit.",
      },
      password: { missing: "Choose a password.", short: "Use at least 12 characters." },
    },
  },
  recovery: {
    title: "Keep your way back in",
    intro: "If you ever cannot sign in, run this on the computer that runs Parison. It prints a one-time link that "
      + "lets you choose a new password. Parison shows it only now.",
    stop: "With the built-in database, stop Parison before you run it.",
    copyFailed: "Could not copy. The command is selected; press Ctrl+C or ⌘C.",
    command: "Recovery command",
    copy: "Copy",
    copied: "Copied",
    note: "Keep it with your other notes about this server, where you will find it in a year.",
    continue: "Continue to Parison",
  },
  login: {
    title: "Sign in to Parison",
    intro: "Use the login name and the password you chose when you accepted your invitation.",
    username: "Login name",
    password: "Password",
    submit: "Sign in",
    help: "Can't sign in?",
    noAccount: "No account yet? People join by invitation: ask an administrator of this server to add you.",
    failed: "The login name or the password is wrong, or the account is disabled.",
  },
};
