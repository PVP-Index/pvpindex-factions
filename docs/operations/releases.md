---
title: Release publishing
parent: Operations
---

# Release publishing

Run the **Release** workflow from GitHub Actions on the commit to release. It builds and verifies the shaded JAR, extracts the matching changelog section and creates a GitHub release. The version defaults to the Maven version without `-SNAPSHOT`. An explicit version changes the release tag and notes selection only, so keep the Maven version in sync before running.

## Modrinth

Set the repository Actions variable `MODRINTH_PROJECT_ID` and secret `MODRINTH_TOKEN` with permission to publish versions. Leave **Publish to Modrinth** enabled to upload. The workflow lists verified Modrinth projects as optional dependencies. Integrations without a matching Modrinth project remain optional in the plugin and are documented in the [integration guide](../integrations.md).

## Hangar

Create the project on Hangar first. The workflow targets [PvPIndex-Factions](https://hangar.papermc.io/PvPIndex/PvPIndex-Factions). Set the secret `HANGAR_TOKEN` to an API token with upload permission. Enable **Publish to Hangar** when dispatching the workflow. It defaults to off. The Paper artifact is published to the `Release` channel, or `Beta` when pre-release is selected. Create the `Beta` channel on the project before publishing a pre-release.

The workflow does not create projects or credentials. If a publishing step fails after the GitHub release is created, check the destination for an existing version before rerunning to avoid duplicate uploads.
