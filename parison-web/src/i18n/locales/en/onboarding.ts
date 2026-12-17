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
 * The English texts of the welcome pages: the first project, the page of a person without a project, and a project's
 * onboarding.
 *
 * @packageDocumentation
 */

/**
 * The English welcome texts, the reference every other language must match key for key.
 */
export const onboarding = {
  welcome: {
    back: "Back",
    later: "Later",
    continue: "Continue",
    step: "Step {{index}} of {{count}}",
    emptyTitle: "No project yet",
    emptyIntro: "A project holds everything your game is made of. Start one whenever you are ready.",
    createProject: "Create a project",
    inTitle: "You're in, {{name}}",
    inIntro: "Nobody has added you to a project yet.",
    whoCan: "An administrator of this server or the owner of a project can add you. As soon as they do, the project opens here.",
    checkAgain: "Check again",
    stillNothing: "Checked just now, still nothing. This page keeps looking on its own.",
    ownProject: "Create a project of your own",
    signedInAs: "Signed in as {{name}}.",
  },
  motion: {
    pauseLabel: "Pause motion",
    playLabel: "Play motion",
  },
  onboarding: {
    confirm: "That's right",
    turnedOn: "{{name}} is on.",
    turnedOnWith: "{{name}} is on, together with {{modules}}.",
    turnedOnCreated: "It created {{documents}}. When you are done here, the Modules page links to them.",
    start: "Start",
    activitiesTitle: "What do you do in {{project}}?",
    activitiesIntro: "Choose everything that is yours. Parison opens your areas and lists your work first; everything else stays a click away. You can change it any time under How I work here.",
    newTitle: "New here: {{modules}}",
    newIntro: "Do you work on this in {{project}}? Choose what is yours, or leave it for later.",
    prefillCreated: "You probably do all of it for now. Untick what isn't yours.",
    prefillSuggestion: "The person who added you suggested this. Change it if it isn't right.",
    prefillTeam: "Your team {{team}} suggested this. Change it if it isn't right.",
    prefillPrevious: "This is what you do in {{project}}. Same here?",
    chooseAll: "I do all of it",
    chooseNone: "Clear the choice",
    languageTitle: "Which language do you work in?",
    languageIntro: "Your work in this language comes first. You can switch at any time.",
    readTitle: "Which language do you read {{project}} in?",
    sourceLanguage: "The game's source",
    readIntro: "Where the project stands is then shown for this language first.",
    moduleTitle: "A few details for {{module}}",
    moduleIntro: "So that what you need is at hand from the start.",
    noDocuments: "There is nothing to choose yet. You can come back to this under How I work here.",
    pinned: "Kept at hand for you",
    yes: "Yes",
    no: "No",
    pageFailed: "This part of {{module}} could not be shown. You can go on; nothing is lost.",
    previewTitle: "This is how {{project}} is set up for you",
    previewIntro: "Check it once. Each part can be changed here or later under How I work here.",
    previewWork: "Your work first",
    previewNothingOpen: "Nothing open for you right now.",
    previewNothingYet: "Nothing in the project yet. What you create comes first here.",
    languageNeeded: "Choose a language to go on.",
    previewAreas: "Opened in your explorer",
    previewAllAreas: "Everything, as long as you have not said what you do.",
    previewNoAreas: "Nothing in particular; every area stays a click away.",
    previewLanguage: "Your language",
    previewPinned: "At hand",
    previewPlaces: "The folders with your documents open first: {{places}}",
    previewPlacesMore_one: "{{count}} more folder",
    previewPlacesMore_other: "{{count}} more folders",
    previewTop: "the top of the project",
    previewLater: "Left for later: {{items}}. The project's start page asks again.",
    laterLanguage: "your language",
    change: "Change",
    changeLabel: "Change: {{part}}",
  },
  firstProject: {
    context: "New project",
    firstTitle: "Set up your first project",
    firstIntro: "Name it and say what the game is made of. Parison turns on what fits and sets it up for you.",
    title: "New project",
    intro: "Name it and say what the game is made of, or just create it with its name.",
    notNow: "Not now",
    cancel: "Cancel",
    name: "Project name",
    nameMissing: "Give the project a name.",
    justName: "Just create it",
    import: "Import an archive",
    modulesTitle: "What will {{project}} hold?",
    modulesIntro: "Choose everything the game needs here. Each choice turns its area on; you can add or remove areas later.",
    create: "Create project",
    needs: "Needs {{names}} and brings it along.",
    createEmpty: "Nothing chosen yet: the project starts empty, and areas can be turned on later.",
    languagesTitle: "Which languages does {{project}} ship in?",
    languagesIntro: "The language the game is written in, and the ones it is translated into.",
    source: "Written in",
    others: "Also ships in",
    othersChosen: "Languages it also ships in",
    removeLanguage: "Remove {{language}}",
    addLanguage: "Add a language",
    languagesHint: "Languages can be added or removed at any time on the project's Languages page.",
  },
};
