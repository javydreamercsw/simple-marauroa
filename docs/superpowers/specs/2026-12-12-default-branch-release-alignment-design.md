# Default Branch and Release Alignment Design

**Intent:** Make the default branch contain the existing 0.02.06 release code while preserving current 0.03.00-SNAPSHOT development.

**Goals:** Rename the default branch to `main`, point it at `Simple-Marauroa-0.02.06` (`ddc5728c`), preserve development as `release/0.3.0`, and retarget all currently open PRs to that development branch.

**Non-goals:** Rewriting commit hashes, changing release tags or source code, rebasing the Java 21 work, merging PRs, or publishing new artifacts.

**Constraints:** Preserve every commit, leave `.idea/` and `target/` untouched, and retain a rollback branch named `archive/master-before-release-realignment` at the former master commit.

**Approaches:** Rebase was rejected because it unnecessarily rewrites hundreds of commits and disrupts existing PRs. Resetting without a development branch was rejected because it loses the conventional pointer to ongoing work. The approved approach creates new references at verified existing commits and changes PR target branches.

**Design:** First verify that local and remote master agree and capture the four open PRs. Push current master to both the archive and release branches. Push the verified release-tag commit to a new `main`. Retarget open PR numbers 6, 7, 12, and 13 to `release/0.3.0`, verifying each result. Set GitHub's default branch to `main`, then delete the old remote `master`. Rename the local master branch to `main`, move it to the release-tag commit, preserve a local `release/0.3.0` pointer, and update upstream/origin HEAD references. Leave `chore/java-21` checked out and otherwise unchanged.

**Verification:** `main` and `origin/main` must identify the release-tag commit. Release and archive branches must identify the former master commit. All previously open PRs must remain open with their existing heads and `release/0.3.0` as base. No source-code tests are needed because no file content or commit changes are involved.
