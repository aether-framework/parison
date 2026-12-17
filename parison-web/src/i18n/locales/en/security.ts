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
 * The English texts for second factors and passkeys: the second step of a sign-in, setting one up, confirming who
 * is at the keyboard, the account's security, and the administrator's side.
 *
 * @packageDocumentation
 */

/**
 * The English security texts, the reference every other language must match key for key.
 */
export const security = {
  secondStep: {
    title: "Confirm it is you",
    intro: "Signing in as {{name}}.",
    ended: "The sign-in took too long or saw too many wrong codes. Enter your password again.",
    notYou: "Not you?",
    startOver: "Start over",
    totpLabel: "Code from your authenticator app",
    totpHint: "Six digits. The app shows a new one every 30 seconds.",
    recoveryLabel: "Recovery code",
    recoveryHint: "Each code works once. Type it with or without the dash.",
    passkeyText: "Use the passkey on this device, or on your phone.",
    canceled: "Canceled. Try again, or choose another way below.",
    usePasskey: "Use your passkey",
    submit: "Sign in",
    switch: {
      TOTP: "Use your authenticator app",
      PASSKEY: "Use your passkey",
      RECOVERY_CODE: "Use a recovery code",
    },
    lostAll: "None of these at hand? An administrator of this server can remove your second factor.",
  },
  setUpStep: {
    title: "Set up a second factor",
    intro: "Signing in as {{name}}. This server asks for a second factor besides your password; setting one up "
      + "takes a minute.",
    choose: "Choose a second factor",
    nothingPossible: "This browser cannot set up any second factor this server accepts. Try another browser.",
    TOTP: {
      name: "Authenticator app",
      text: "A six-digit code from an app on your phone.",
    },
    PASSKEY: {
      name: "Passkey",
      text: "Your fingerprint, face or device PIN, on this device or your phone.",
    },
    totpSubmit: "Turn on and sign in",
    passkeySubmit: "Create passkey and sign in",
    codesTitle: "Keep your recovery codes",
    codesIntro: "If you lose your phone or passkey, a recovery code signs you in instead.",
    codesNote: "These codes are shown only now. You can make new ones in Your account.",
    continue: "Continue to Parison",
    change: "Change",
  },
  factors: {
    deviceLabel: "{{browser}} on {{system}}",
    passkeyName: "Name of the passkey",
    passkeyNamePlaceholder: "For example, work laptop",
    passkeyNameHint: "So you can tell your passkeys apart later.",
    canceled: "Canceled. Nothing was changed.",
    nothingSaved: "Canceled. Nothing was saved.",
    scanStep: "1. Scan this code with your authenticator app",
    typeStep: "1. Add this key to your authenticator app",
    keyOnlyLabel: "Key",
    qrLabel: "QR code for your authenticator app",
    keyLabel: "Or type this key",
    keyCopy: "Copy",
    keyCopied: "Copied",
    openInApp: "On this phone? Open it in your authenticator app",
    codeStep: "2. Enter the code the app shows",
    code: "Six-digit code",
    codesFileHeading: "Parison recovery codes",
    codesIntro_one: "Each code works once. Keep it where you keep your passwords, not on the phone you sign in with.",
    codesIntro_other: "Each of the {{count}} codes works once. Keep them where you keep your passwords, not on the phone "
      + "you sign in with.",
    codesLabel: "Recovery codes",
    codesCopy: "Copy all",
    codesCopied: "Copied",
    codesSave: "Save as a text file",
    codesSaved: "Saved",
  },
  confirmIdentity: {
    title: "Confirm it is you",
    description: "This is a sensitive change, so Parison checks once more that it is really you.",
    wrong: "That did not match. Try again.",
    usePasskey: "Use your passkey",
    confirm: "Confirm",
    password: "Your password",
    passkeyText: "Use the passkey on this device, or on your phone.",
    switch: {
      passkey: "Use your passkey",
      password: "Use your password",
      code: "Use a code from your authenticator app",
    },
  },
  accountSecurity: {
    title: "Sign-in and security",
    hint: "A second factor keeps your account safe even if someone learns your password.",
    standing: {
      due: "This server asks you to set up a second factor by {{time}}. After that, signing in asks for it.",
      required: "Your account has a second factor, as this server requires.",
      protected: "Your account has a second factor. A password alone does not sign anyone in.",
      passwordOnly: "Only your password protects your account.",
    },
    totp: "Authenticator app",
    totpOn: "On",
    totpSince: "On since {{time}}",
    totpOff: "A six-digit code from an app on your phone, asked after your password.",
    totpSetUp: "Set up",
    totpTurnOn: "Turn on",
    totpTurnedOn: "Your authenticator app is on",
    totpRemoveTitle: "Turn off the authenticator app?",
    totpRemoveText: "Signing in no longer asks for a code from the app.",
    totpRemoveConfirm: "Turn off",
    totpRemoved: "The authenticator app is off",
    passkeys: "Passkeys",
    passkeysNone: "Sign in with your fingerprint, face or device PIN instead of typing a password.",
    passkeyAdd: "Add a passkey",
    passkeysUnavailable: "Passkeys need the address of this server. An administrator sets it in Server settings.",
    passkeysUnsupported: "This browser cannot create passkeys.",
    passkeyCreate: "Create passkey",
    passkeyAdded: "{{name}} is added",
    passkeyRemoveTitle: "Remove {{name}}?",
    passkeyRemoveText: "You can no longer sign in with {{name}}.",
    passkeyRemoveConfirm: "Remove passkey",
    passkeyRemoved: "{{name}} is removed",
    passkeyRemovedUnnamed: "The passkey is removed",
    passkeyLine: "Added {{added}} · last used {{used}}",
    passkeyUsed: "Last used {{used}}",
    neverUsed: "never",
    rename: "Rename",
    renameNamed: "Rename {{name}}",
    remove: "Remove",
    removeNamed: "Remove {{name}}",
    codes: "Recovery codes",
    codesNone: "None yet. Make them so you can still sign in if you lose your phone or passkey.",
    codesLater: "They come with your first second factor.",
    codesFew_one: "Only {{count}} of {{total}} left. Make new ones before they run out.",
    codesFew_other: "Only {{count}} of {{total}} left. Make new ones before they run out.",
    codesLeft_one: "{{count}} of {{total}} left, made {{made}}",
    codesLeft_other: "{{count}} of {{total}} left, made {{made}}",
    codesMake: "Make codes",
    codesNew: "Make new codes",
    codesNewTitle: "Make new recovery codes?",
    codesNewText: "Your current recovery codes stop working at once.",
    codesNewConfirm: "Make new codes",
    codesKept: "I have kept them",
  },
  secondFactorNotice: {
    text: "This server asks you to set up a second factor by {{time}}.",
    setUp: "Set it up",
  },
  secondFactorRemoval: {
    action: "Remove second factor…",
    title: "Remove {{name}}'s second factor?",
    text: "For someone who lost their phone or passkeys and has no recovery code left. Make sure it is really "
      + "{{name}} asking.",
    consequence: "Their authenticator app, recovery codes and passkeys are removed. They sign in with their password and can set up a new second factor.",
    consequenceNoPassword: "Their authenticator app, recovery codes and passkeys are removed. Without a password they need a reset link to sign in; it is created next.",
    confirm: "Remove second factor",
    done: "{{name}}'s second factor is removed",
    confirmAndLink: "Remove and create reset link",
  },
  secondFactorPolicy: {
    title: "Second factor",
    hint: "Whether people must use an authenticator app or a passkey besides their password.",
    who: "Required for",
    options: {
      NOBODY: "Nobody",
      ADMINISTRATORS: "Administrators",
      EVERYONE: "Everyone",
    },
    descriptions: {
      NOBODY: "Everyone can turn one on for their own account.",
      ADMINISTRATORS: "Server administrators must set one up.",
      EVERYONE: "Every person must set one up.",
    },
    grace: "Time to set it up, in hours",
    graceHint_one: "After {{count}} hour, signing in asks for the setup.",
    graceHint_other: "After {{count}} hours, signing in asks for the setup.",
    graceInvalid: "Enter 0 to 720 hours.",
    graceBlocked: "Fix the time to set it up first.",
    providers: "People who sign in through a provider, such as your company's single sign-on, use the provider's "
      + "second factor instead.",
    save: "Save rule",
    saved: "The second-factor rule is saved",
    graceNow: "From the next sign-in.",
    affects_one: "This asks {{count}} person without a second factor: {{names}}.",
    affects_other: "This asks {{count}} people without a second factor: {{names}}.",
    affectsMore_one: "{{count}} more",
    affectsMore_other: "{{count}} more",
    you: "you",
    affectsNobody: "Everyone it covers has a second factor already.",
    youOnly: "This asks only you: you have no second factor yet.",
    youToo: "You have none yet either.",
    setUpYours: "Set yours up under Your account",
    affectsNow: "Their next sign-in asks them to set one up.",
    affectsGrace_one: "They have {{count}} hour from their next sign-in.",
    affectsGrace_other: "They have {{count}} hours from their next sign-in.",
  },
  passkeySignIn: {
    button: "Sign in with a passkey",
    canceled: "Canceled. Sign in with your password, or try the passkey again.",
    failed: "This passkey does not belong to an account on this server.",
  },
  joinPasskey: {
    text: "Your browser creates a passkey and keeps it on this device or your phone. You sign in with your "
      + "fingerprint, face or device PIN.",
    submit: "Create passkey and join",
    introOne: "You join as {{displayName}}, with the login name {{username}}. Create a passkey to finish joining.",
  },
};
