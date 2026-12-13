# GitHub Actions Tests Design

**Intent:** Replace CircleCI test execution for Java 21 development with GitHub Actions.

**Goals:** Run the complete existing Maven test reactor on Java 21 for active development branches and their PRs, including the Marauroa submodule.

**Non-goals:** Migrate unrelated Travis/Sonar checks, test the older 0.02.06 release under Java 21, alter CircleCI organization integrations, or add deployment workflows.

**Constraints:** Minimal workflow-only change; preserve all existing application code. Use safe PR events, read-only `contents` permissions, no secrets, official actions, and a bounded job timeout.

**Approaches:** Reusing only one CI run does not address missing test configuration. A multi-version matrix would unnecessarily attempt unsupported combinations. The approved single-job Java 21 workflow fits the current release development line.

**Design:** Add Maven Tests with `workflow_dispatch`, push triggers for `release/*`, and PR triggers targeting `release/*`. Checkout recursively so the submodule commit supplied by the parent is present. Use Ubuntu, Temurin Java 21, and Maven dependency caching. Run `mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" test`.

**Verification:** Parse/validate workflow syntax, run the identical test command locally using Java 21, commit and push only the requested workflow and implementation record, and watch PR 13's real GitHub Actions test job to completion.

**CircleCI scope:** The external CircleCI check has no repository configuration and is not branch-protected. Any continuing external error status requires separate CircleCI or GitHub App administration; it is not required for this PR.
