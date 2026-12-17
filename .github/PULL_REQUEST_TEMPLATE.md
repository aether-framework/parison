## Summary

What this pull request changes, and why.

## Type of Change

- [ ] Bug fix
- [ ] New feature
- [ ] Module API change
- [ ] Breaking change
- [ ] Refactoring
- [ ] Documentation
- [ ] Build / CI

## Related Issues

Closes #…

## Changes

- …
- …

## Verification

- [ ] `mvn -B clean verify` passes (the gate: Error Prone, doclint, Checkstyle, JavaDoc, all tests, and the web
      checks and builds)
- [ ] Tests were added or updated for the behavior this changes, and a fix's test fails without the fix
- [ ] If stored data can be lost or changed by this: a test states the invariant and checks it on failure paths
- [ ] Every new or changed Java member carries JavaDoc, every TypeScript export TSDoc, every REST endpoint its
      OpenAPI description
- [ ] If the browser application changed: checked with the keyboard, at narrow widths and in both color schemes;
      screenshot attached

## Project Rules

Confirm none of these was worked around:

- [ ] No test was deleted, skipped or weakened, and no compiler check was disabled
- [ ] A change to the stored data format comes with its migration
- [ ] The module API (`parison-module-api`, `@parison/module-sdk`, `@parison/ui`) still exposes no Spring or servlet
      type
- [ ] No `module-info.java` was added

## Breaking Changes

Any breaking change (module API, REST API, data format) and the step a module author or an administrator has to
take. Write "None" if there is none.

## AI Disclosure

- [ ] This pull request contains AI-generated or AI-assisted content
- If checked, which parts and which tool: …

See [AI Usage Guidelines](/AI_USAGE.md).

## Checklist

- [ ] The commit messages say what changed and why
- [ ] Commits are signed off (`git commit -s`), per the [DCO](/DCO)
- [ ] No new dependency was added, or the pull request explains why one is needed
- [ ] `CHANGELOG.md` has an entry under `Unreleased` for a change people notice
