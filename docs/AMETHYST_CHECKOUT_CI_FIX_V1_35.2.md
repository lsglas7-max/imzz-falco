# AXIS v1.35.2 — Amethyst checkout CI fix

## Scope

This patch changes only the GitHub Actions checkout behavior for the pinned
Amethyst Android engine source and adds a regression test for that workflow.
No AXIS screen, stylesheet, menu, navigation, user-facing feature, or game
behavior is modified.

## Change

- Fetch the upstream `v3_openjdk` branch history, then detach at the existing
  pinned commit `9423d60` and verify that the resolved commit matches the pin.
- Disable submodule handling inside `actions/checkout` so the main repository
  checkout and dependency checkout fail separately with clearer logs.
- Initialize recursive Amethyst submodules in a dedicated shell step.
- Rewrite GitHub SSH/scp/git transport URLs to HTTPS for public CI dependencies.
- Retry transient submodule fetch failures up to three times and print recursive
  submodule status before failing.

## Validation

The local validation checks workflow YAML and the regression test assertions.
The actual upstream fetch and Android build still must run in GitHub Actions;
this environment has no network access to clone GitHub repositories and no
Android SDK/NDK.
