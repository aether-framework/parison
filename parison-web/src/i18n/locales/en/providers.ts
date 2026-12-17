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
 * The English texts for signing in through providers.
 *
 * @packageDocumentation
 */

/**
 * The English texts of signing in through providers: the buttons on the sign-in and invitation pages, the connected
 * accounts under Your account, and the Sign-in place of the Server area.
 */
export const providers = {
  providerSignIn: {
    intro: "Sign in with an account you already have, or with your login name and password.",
    button: "Sign in with {{name}}",
    orPassword: "or with your password",
    leaving: "Opening {{name}}…",
    theProvider: "the provider",
    matched: "{{name}} says your verified email address is {{email}}, and an account here already has it. Sign in to "
      + "that account with its password; then Parison takes you to Your account to connect {{name}}.",
    list: "Sign in through a provider",
  },
  providerProblems: {
    unknown: "{{name}} knows you, but no account on this server is connected to it. Ask an administrator of this "
      + "server for an invitation, then accept it with {{name}}.",
    "link-existing": "Your email address is already used by an account here. Sign in to that account with its "
      + "password; then Parison takes you to Your account to connect {{name}}.",
    "not-allowed": "{{name}} signed you in, but this server only lets in people who meet its conditions. Ask an "
      + "administrator of this server.",
    disabled: "Your account on this server is turned off. Ask an administrator of this server.",
    removed: "Your account was removed from this server. Ask an administrator of this server if that is a mistake.",
    taken: "This {{name}} account is connected to someone else's account here. Sign out at {{name}} first, then use "
      + "another {{name}} account, or ask an administrator of this server.",
    already: "You already connected another {{name}} account. Disconnect it first to connect this one.",
    mismatch: "That was not the {{name}} account you connected. Sign in there with the account you connected.",
    failed: "The answer of {{name}} did not check out, so nobody was signed in. Try again; if it keeps happening, tell "
      + "an administrator of this server.",
    canceled: "The sign-in at {{name}} was canceled. Nothing changed.",
    expired: "That took too long, or it finished in another browser. Start again.",
    "provider-off": "{{name}} is turned off on this server for now. Sign in another way, or ask an administrator.",
    link: "This invitation no longer works. Ask the person who invited you for a new link.",
    "second-factor": "{{name}} signed you in without a second factor, and this server only takes {{name}} sign-ins "
      + "that used one. Sign in at {{name}} with your second factor, or ask an administrator of this server.",
    "not-fresh": "{{name}} did not ask you to sign in again just now, so it cannot confirm it is you. Try again, and "
      + "sign in at {{name}} when it asks.",
    "no-address": "Signing in with {{name}} is not ready yet: an administrator has to set this server's public "
      + "address in Server settings first.",
  },
  providerJoin: {
    introOne: "You join as {{displayName}}, with the login name {{username}}. Sign in with {{name}} to finish joining.",
    text: "{{name}} opens and asks you to sign in there. Then you come back, signed in to Parison.",
    submit: "Continue with {{name}}",
  },
  identities: {
    title: "Accounts you sign in with",
    hint: "Connect an account you already have, such as your studio's, and sign in with it.",
    connectedAs: "Connected as {{name}}",
    connected: "Connected",
    line: "Connected {{linked}}, last used {{used}}",
    lineNeverUsed: "Connected {{linked}}, not used to sign in yet",
    off: "Turned off on this server for now, so it signs nobody in.",
    connect: "Connect {{name}}",
    disconnect: "Disconnect",
    disconnectNamed: "Disconnect {{name}}",
    onlyWay: "This is how you sign in, so it stays connected. To disconnect it, add a passkey first.",
    disconnectTitle: "Disconnect {{name}}?",
    disconnectText: "You can no longer sign in with {{name}}. You can connect it again at any time.",
    disconnectConfirm: "Disconnect",
    disconnected: "{{name}} is disconnected.",
    justConnected: "{{name}} is connected. From now on you can sign in with it.",
    justConfirmed: "You confirmed it is you with {{name}}. Start the change again now; for a few minutes it needs no "
      + "further confirmation.",
    connectNow: "Connect {{name}} now, so you can sign in with it from now on.",
    noPassword: "You have no password on this server: you sign in through {{names}}.",
    noPasswordPasskeys: "You have no password on this server: you sign in with a passkey.",
  },
  confirmProvider: {
    text: "{{name}} opens and asks you to sign in. You come back to this page; then start the change again.",
    textResume: "{{name}} opens and asks you to sign in. You come back to this page, and Parison carries on with the "
      + "change.",
    done: "You confirmed it is you with {{name}}. Start the change again now; for a few minutes it needs no further "
      + "confirmation.",
    button: "Continue with {{name}}",
    switch: "Confirm with {{name}} instead",
  },
  providerStanding: {
    providersOnly: "You sign in through {{names}}. Your account is protected by the provider's own sign-in.",
    passwordAndProviders: "Your password protects signing in here; signing in through {{names}} is protected by "
      + "its own sign-in.",
  },
  serverSignIn: {
    place: "Sign-in",
    purpose: "How people get in, and who may.",
    add: "Add a sign-in method",
    methods: "Ways to sign in",
    methodsHint: "Each way someone can sign in to this server. A method that is turned off shows no button.",
    password: "Password",
    passwordEveryone: "Everyone who has one.",
    passwordRestricted: "Only people who connected no provider, and administrators.",
    passwordRule: "People who connected a provider must sign in with it",
    passwordRuleHint: "Their password stops working on the sign-in page. Administrators always keep theirs, so "
      + "nobody is locked out when a provider is down.",
    passwordRuleSaved: "Saved who may sign in with a password.",
    passwordRuleConfirmTitle: "Make people sign in with their provider?",
    passwordRuleConfirmText: "Everyone who connected a provider signs in only with it from now on; their password stops working on the sign-in page. Administrators keep theirs.",
    passwordRuleConfirm: "Require the provider",
    passwordRuleAffects_one: "This affects {{count}} user: {{names}}.",
    passwordRuleAffects_other: "This affects {{count}} users: {{names}}.",
    passwordRuleAffectsNobody: "Nobody loses a way in now.",
    on: "On",
    off: "Turned off",
    people_one: "{{count}} person connected",
    people_other: "{{count}} people connected",
    nobody: "Nobody connected yet",
    none: "No provider yet",
    noneHint: "People sign in with a password or a passkey. Add a provider such as your studio's Keycloak, Microsoft "
      + "Entra ID or Discord, and they can sign in with the account they already have.",
    typeNames: {
      OIDC: "OpenID Connect",
      ENTRA: "Microsoft Entra ID",
      DISCORD: "Discord",
    },
    typeTexts: {
      OIDC: "Keycloak, Authentik, Google and other providers that speak OpenID Connect.",
      ENTRA: "The work and school accounts of a Microsoft 365 organization.",
      DISCORD: "The members of your community's Discord server.",
    },
    notFound: "There is no such sign-in method. It may have been removed.",
    passkeys: "Passkeys",
    passkeysEveryone: "Everyone adds their own under Your account and signs in with a fingerprint, face or device PIN.",
    passkeysRestricted: "Only people who connected no provider, and administrators. People add their own under Your "
      + "account.",
    passkeysNeedAddress: "A passkey belongs to the server's address, so passkeys need the public address first.",
    passkeysSetAddress: "Set the public address",
  },
  newProvider: {
    unsavedName: "the new sign-in method",
    title: "Add a sign-in method",
    purpose: "Connect a provider your people already have an account at. It starts turned off.",
    typeStep: "What do your people sign in with?",
    nameStep: "Name the button",
    label: "Button text",
    labelHint: "People see “Sign in with …” and this text.",
    labelPlaceholder: {
      OIDC: "Studio Keycloak",
      ENTRA: "Microsoft",
      DISCORD: "Discord",
    },
    key: "Address name",
    keyHint: "Part of the addresses below. It cannot be changed later.",
    keyInvalid: "Use 1 to 64 lowercase letters, digits, dots, dashes or underscores.",
    addressesStep: "Paste these addresses into {{target}}",
    addressesHint: "Create a client (also called application or app registration) there and give it these addresses.",
    connectStep: "Paste what {{target}} gave you",
    targets: {
      OIDC: "your provider",
      ENTRA: "Microsoft Entra ID",
      DISCORD: "the Discord Developer Portal",
    },
    save: "Save, turned off",
    incomplete: "To save, fill in step 4: the client id and, for OpenID Connect, the issuer.",
    created: "{{name}} is saved, turned off. Test it next.",
    keyLine: "Its addresses use",
    keyChange: "Change",
  },
  addresses: {
    redirect: "Redirect address",
    redirectHint: {
      OIDC: "Also called valid redirect URI or callback URL.",
      ENTRA: "Under Authentication, a Web platform with this redirect URI.",
      DISCORD: "Under OAuth2, Redirects.",
    },
    backChannel: "Back-channel logout address",
    backChannelHint: "Lets the provider end someone's Parison sessions when they sign out there or are removed.",
    signOutReturn: "Address after signing out",
    signOutReturnHint: "Also called post-logout redirect URI.",
    copy: "Copy",
    copied: "Copied",
    noPublicUrl: "The addresses start with the server's public address, which is not set. Set it in Server settings "
      + "first.",
    toSettings: "Open Server settings",
  },
  connection: {
    title: "Connection",
    hint: "What Parison needs to talk to the provider. Only you see these values.",
    issuer: "Issuer",
    issuerHint: "The address of the realm or application, such as https://id.example.com/realms/studio. Parison reads "
      + "the rest from it.",
    authority: "Sign-in address",
    authorityHint: "Leave it empty for Microsoft's own, login.microsoftonline.com.",
    base: "Discord address",
    baseHint: "Leave it empty for discord.com.",
    otherAddress: "Use another address",
    tenant: "Tenant",
    tenantHint: "A tenant id or domain for one organization; “organizations” or “common” to let in people of several.",
    allowedTenants: "Allowed tenant ids",
    allowedTenantsHint: "One per line. With “organizations” or “common”, only people of these tenants get in.",
    clientId: "Client id",
    clientIdHint: "Also called application id.",
    secret: "Client secret",
    secretHint: {
      OIDC: "Leave it empty for a public client.",
      ENTRA: "Under Certificates and secrets. Copy its value, not its id.",
      DISCORD: "Under OAuth2, Client Secret.",
    },
    secretStored: "A secret is stored. Type a new one to replace it.",
    save: "Save the connection",
    saved: "Saved the connection.",
    blockedClientId: "Type the client id first.",
    blockedIssuer: "Type the issuer first.",
    blockedTenants: "List the allowed tenant ids first.",
  },
  providerDetail: {
    movedOn: "on",
    movedOff: "off",
    movedNone: "empty",
    moved: "Someone else saved this meanwhile: {{value}}. Saving now replaces it with what you typed.",
    movedSecret: "Someone else changed this connection meanwhile, and its client secret may have been changed as well. Saving now replaces it with yours.",
    gone: "Someone else removed this sign-in method, so this can't be saved. What you typed stays here until you leave the page.",
    purpose: "{{type}}. How people sign in with it, and who may.",
    turnOn: "Turn on",
    turnOff: "Turn off",
    turnedOn: "{{name}} is on: its button is on the sign-in page.",
    turnedOff: "{{name}} is turned off. Nobody can sign in with it until it is on again.",
    stateOn: "On: people see “Sign in with {{name}}”.",
    stateOff: "Turned off: nobody sees its button.",
    steps: "Before you turn it on",
    stepTest: "Test it with your own account",
    stepGroups: "Map groups to teams, if you like",
    remove: "Remove this sign-in method",
    removeTitle: "Remove {{name}}?",
    removeText_one: "{{count}} person loses this way to sign in, and its group mappings are removed. This cannot be "
      + "undone.",
    removeText_other: "{{count}} people lose this way to sign in, and its group mappings are removed. This cannot be "
      + "undone.",
    removeConfirm: "Remove",
    removed: "{{name}} is removed.",
    removeHint: "To stop it for now, turn it off instead.",
    stepTested: "Tested with your own account",
    stepWhoExisting: "Who may use it: people who already have an account here",
    stepWhoNew: "Who may use it: also people without an account, if they meet the conditions",
    turnOnTitle: "Turn on {{name}}?",
    turnOnExisting: "Everyone sees “Sign in with {{name}}”. People who already have an account here can use it; everyone else is turned away.",
    turnOnNew: "Everyone sees “Sign in with {{name}}”. People without an account get one if they meet the conditions.",
    turnOnTested: "The last test went through.",
    turnOnUntested: "Nobody has tested it yet.",
  },
  providerTest: {
    title: "Test sign-in",
    hint: "Sign in at {{name}} with your own account and see what it tells Parison. Nobody is signed in or connected.",
    start: "Test sign-in",
    again: "Test again",
    waiting: "Sign in at {{name}} in the window that opened. This page shows the result when you come back.",
    popupNote: "If no window opens, your browser blocked it; the test then opens in this tab.",
    opening: "Opening {{name}} for a test…",
    closing: "The result is in the other window. You can close this one.",
    received: "What {{name}} said",
    by: "{{name}} tested it {{time}}",
    name: "Name",
    email: "Email",
    verified: "Verified",
    notVerified: "Not verified",
    notVerifiedHint: "Parison never matches an unverified address to an account.",
    noEmail: "No address",
    username: "User name there",
    groups: "Groups",
    roles: "Roles",
    noGroups: "No groups. If you expected some, check the groups claim below and the provider's mapper.",
    tenant: "Tenant",
    member: "In the required Discord server",
    notMember: "Not in the required Discord server",
    outcome: {
      "signs-in": "A real sign-in would sign in {{account}}.",
      "creates-account": "A real sign-in would create a new account for this person.",
      "link-existing": "An account with this verified address exists ({{account}}). That person would first sign "
        + "in with their password, then connect {{name}}.",
      unknown: "A real sign-in would let nobody in: no account is connected, and people without one are not let in.",
      "not-allowed": "A real sign-in would be refused: {{unmet}}.",
      disabled: "A real sign-in would be refused: the account {{account}} is turned off.",
      removed: "A real sign-in would be refused: the account {{account}} was removed.",
    },
    unmet: {
      domain: "the address is not in an allowed email domain",
      group: "the person is not in the required group",
      server: "the person is not in the required Discord server",
      role: "the person lacks the required Discord role",
    },
    refused: "The test did not go through",
    details: "Details",
    issuer: "Issuer",
    subject: "Subject",
    claims: "Everything it sent",
    serverSaid: "The server said: {{message}}",
    notConfirmed: "The test did not start: you did not confirm it is you. Close this window and try again.",
  },
  who: {
    title: "Who may use it",
    hint: "Conditions apply to everyone who signs in with {{name}}.",
    choice: "Who may sign in with {{name}}",
    existing: "People who already have an account here",
    existingText: "Including people you invite. Everyone else is turned away. The safe choice.",
    newAccounts: "Also people without an account",
    newAccountsText: "They get an account at their first sign-in, with no project yet. Needs at least one condition "
      + "below.",
    domains: "Email domains",
    domainsHint: "One per line, such as studio.example. Only verified addresses count. Empty lets in any address.",
    domainsEntra: "Entra ID does not verify addresses, so it cannot be limited by email domain; its allowed tenants "
      + "are the condition.",
    group: "Required group",
    groupHint: "Only people in this group get in. Empty for no group.",
    guild: "Discord server id",
    guildHint: "Only members of this server get in. Right-click the server in Discord with developer mode on, then "
      + "Copy Server ID.",
    role: "Required role id",
    roleHint: "Only members with this role get in. Needs the server id.",
    needsCondition: "Before people without an account may sign in, name who: an email domain, a group or a Discord "
      + "server.",
    save: "Save who may use it",
    saved: "Saved who may use {{name}}.",
    blocked: "Name a condition above first.",
  },
  groups: {
    title: "Groups and teams",
    hint: "When someone signs in, their groups put them in teams. People you add to a team by hand stay.",
    claim: "Groups claim",
    claimHint: "The claim of the token that lists the groups. Empty for “{{default}}”.",
    removeOnLoss: "Remove people from a team when they leave its group",
    removeOnLossHint: "Checked at each sign-in.",
    mappings: "Teams filled from groups",
    noMappings: "No group fills a team yet.",
    mappingIn: "{{team}} in {{organization}}",
    unmap: "Remove",
    unmapNamed: "Stop filling {{team}} from {{group}}",
    newGroup: "Group",
    newTeam: "Team",
    chooseTeam: "Choose a team",
    map: "Add",
    mapped: "People in {{group}} join {{team}} at their next sign-in.",
    noTeams: "There is no team you own yet. Create one under Organizations.",
    notOwner: "Teams of organizations you do not own are not listed; their owners map them.",
    admin: "Let a group administer this server",
    adminHint: "Everyone {{name}} puts in this group becomes an administrator here at their next sign-in.",
    adminWarning: "Everyone {{name}} puts in this group controls this server: people, settings, sign-in and every "
      + "project. Choose a group only a few trusted people are in.",
    adminGroup: "Administrator group",
    save: "Save groups",
    saved: "Saved the groups of {{name}}.",
    seen: "Seen in the test:",
    adminGroupNeeded: "Name the group, or pick one the test showed.",
    adminConfirmTitle: "Make everyone in “{{group}}” an administrator?",
    adminConfirm: "Make them administrators",
    blocked: "Name the administrator group first.",
    mapBlocked: "Type a group and choose a team to add the mapping.",
  },
  button: {
    title: "Button",
    hint: "How the button looks on the sign-in page.",
    icon: "Icon",
    iconNames: {
      key: "Key",
      building: "Building",
      gamepad: "Gamepad",
      shield: "Shield",
      users: "People",
      globe: "Globe",
    },
    preview: "Preview",
    save: "Save the button",
    saved: "Saved the button.",
    blocked: "Type the button's text first.",
  },
  providerFactor: {
    title: "Second factor",
    hint: "Who asks for the second factor when someone signs in with {{name}}.",
    checks: "{{name}} checks a second factor itself",
    checksOn: "Parison asks for no second factor of its own, and refuses a sign-in whose answer from {{name}} does "
      + "not show one. Turn this on only when {{name}} asks everybody for a code, a key or an app.",
    checksOff: "After {{name}}, Parison asks for the person's own second factor, when they have one or this server "
      + "requires one. Turn this on when {{name}} already asks for a code, a key or an app.",
    values: "Values that show it",
    valuesHint: "One amr or acr value per line, as {{name}} sends it. Empty uses the usual ones: {{defaults}}.",
    discord: "Discord never tells whether it checked a second factor, so after a Discord sign-in Parison asks for the "
      + "person's own second factor, when they have one or this server requires one.",
    save: "Save second factor",
    saved: "Saved who checks the second factor with {{name}}.",
  },
  signOut: {
    title: "Signing out",
    hint: "What signing out here does at {{name}}, and what signing out there does here.",
    logout: "Also sign out of {{name}}",
    logoutHint: "Signing out of Parison then signs the person out there too. Leave it off for accounts people also use "
      + "elsewhere.",
    save: "Save signing out",
    saved: "Saved how signing out works with {{name}}.",
    unavailable: "{{name}} names no sign-out address, so signing out of Parison cannot sign people out there too.",
    backChannel: "When someone signs out at {{name}}, they are signed out here too, once the back-channel logout "
      + "address under Connection is pasted into {{name}}.",
    backChannelNoAddress: "Signing out at {{name}} can sign people out here too; set the server's public address to "
      + "get the address to paste into {{name}}.",
    backChannelDiscord: "Discord does not tell Parison when someone signs out there, so they stay signed in here.",
  },
  unsaved: {
    marker: "Unsaved changes",
    waiting: "Another change is being saved.",
    title: "Leave without saving?",
    text_one: "Your changes to {{sections}} are not saved and will be lost.",
    text_other: "Your changes to {{sections}} are not saved and will be lost.",
    leave: "Leave without saving",
    stay: "Stay",
  },
};
