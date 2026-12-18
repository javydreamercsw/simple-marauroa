# Marauroa Runtime Follow-up Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Marauroa's Maven artifact consumable, drain queued DB work before shutdown, and initialize configured HTTP/WebSocket support from SimpleServer.

**Architecture:** Preserve the exact two bundled JARs with explicit local-repository bootstrap goals before dependency resolution, then install normal dependency metadata. Keep the existing DB worker and its grace period but block `finish()` until it exits. Add the existing reflective web-startup call to Simple's successful init path without changing its entry point or game/version setup.

**Tech Stack:** Java 21, Maven, JUnit 4, H2 2.2.220, Jakarta/Tomcat, TypeScript/tsup, JDK HTTP/WebSocket clients, and Node.js 22 for local verification.

**Spec:** `docs/superpowers/specs/2026-12-12-marauroa-runtime-follow-up-design.md`

## Global Constraints

- Do not change the exact bundled Log4j/JNLP JAR contents, coordinates, or declared versions.
- No external artifact publication, Git push, Graphify work, or production configuration/data changes.
- Preserve Simple's existing `server.init()` entry point and its game/version setup; do not substitute upstream `marauroad.main()`.
- Preserve the DB worker's existing grace period; do not reintroduce legacy H2 flags.
- Use the established parent branch `spike/marauroa-3.9.8` and nested branch `chore/upstream-3.9.8`.
- Never delete the parent-level `target/`, `.idea/`, or existing untracked administration/Graphify material. Scratch files belong under `.superpowers/`.
- When committing a nested-repository change, commit it first; the parent records that exact Gitlink. Commit appropriate fixes separately.
- Use ordinary Maven `install` locally; any future remote repository choice/new publication is out of scope.

## Review Focus

- Missing bundled artifacts in a fresh Maven repository: Task 1 must build using a newly created local repository, then compile and run an unrelated consumer from it.
- A queue worker already terminated versus repeated `finish()` calls: Task 2 explicitly calls `finish()` again after normal termination.
- Shutdown initiated in a DB command callback: Task 2 covers worker-thread self-invocation; it must not self-join or deadlock.
- Optional web integration startup and one-JAR resource discovery: Task 3 runs real core, HTTP, and JDK WebSocket initialization in a test-owned child process; Task 4 verifies the actual one-JAR with native persistence and a JavaScript client.
- Existing production-state migration and full browser gameplay are not represented by tests or the supplied disposable data: do not claim these were verified. Task 4 verifies only a fresh H2 file and its persisted account plus web connectivity.

---

### Task 1: Bootstrap Exact Bundled JARs as Normal Maven Dependencies

**Files:**
- Modify: `marauroa/pom.xml` (two system-scoped dependencies; add explicit Maven install-plugin bootstrap executions)
- Test input: existing committed `marauroa/libs/log4j.jar` and `marauroa/libs/jnlp.jar`
- Test input: `.superpowers/verification/consumer/pom.xml` and `Consumer.java` from prior runtime verification (scratch only; do not commit)

**Interfaces:**
- Consumes: `log4j:log4j-lts:1.2.18`, `javax.jnlp:jnlp-api:7.0`, exact bundled JAR paths.
- Produces: ordinary compile dependencies and `maven-install-plugin:install-file` executions with no lifecycle phase, invoked explicitly before the build using default Maven local-repository settings and no external publication.

- [ ] **Step 1: Reproduce consumer failure from the committed baseline**

Install the current Marauroa artifact into a new scratch `.m2` repository using the committed POM, then run the existing scratch consumer with the same scratch repository. Use a newly named directory that does not already exist; do not delete any prior repository.

Expected: invalid-POM warnings for both system paths, discarded transitive dependencies, and `NoClassDefFoundError: org/apache/log4j.Logger`.

- [ ] **Step 2: Replace system scope with local bootstrap**

Remove only `<scope>system</scope>` and `<systemPath>...</systemPath>` from the Log4j/JNLP dependencies; leave their identifiers and versions unchanged.

Add two executions, `install-bundled-log4j` and `install-bundled-jnlp`, to plugin `org.apache.maven.plugins:maven-install-plugin` version `3.1.2`. Each runs `install-file` with the same GAV and file path as its removed system-scoped entry. Give them no lifecycle phase because normal dependency resolution precedes `validate`; fresh builds must invoke the execution IDs as direct goals first. Do not override `localRepositoryPath`: Maven, including command-line `-Dmaven.repo.local`, must choose the repository. Do not add a repository URL or deploy operation.

- [ ] **Step 3: Verify a fresh cache and external consumer**

Run, selecting a new scratch repository:

```bash
JAVA_HOME=$(/usr/libexec/java_home -v 21) PATH=$(/usr/libexec/java_home -v 21)/bin:$PATH \
mvn --batch-mode -Dmaven.repo.local="$PWD/.superpowers/follow-up/repository" \
  -f marauroa/pom.xml \
  org.apache.maven.plugins:maven-install-plugin:3.1.2:install-file@install-bundled-log4j \
  org.apache.maven.plugins:maven-install-plugin:3.1.2:install-file@install-bundled-jnlp

mvn --batch-mode -Dmaven.repo.local="$PWD/.superpowers/follow-up/repository" \
  -f marauroa/pom.xml install
```

Then build and run the existing scratch consumer with the same repository.

Expected: Marauroa and both bundled JARs install successfully as normal dependencies; dependency tree includes `log4j-lts` and `jnlp-api`; consumer prints `Independent consumer RPObject round trip: ok`; there are no invalid-POM/systemPath warnings.

Verify installed artifact SHA-256 values equal their input JARs.

- [ ] **Step 4: Run upstream unit and functional tests**

Run `mvn --batch-mode -f marauroa/pom.xml test`.

Expected: current 143 tests succeed, with one skipped; no missing bundled artifacts.

- [ ] **Step 5: Commit the nested packaging fix**

Stage only `marauroa/pom.xml`. Commit in the nested repository as `build: bootstrap bundled Maven dependencies`.

### Task 2: Wait for Database Work Before Returning from Finish

**Files:**
- Modify: `marauroa/src/main/java/marauroa/server/db/command/DBCommandQueue.java`
- Create: `marauroa/tests/marauroa/server/db/command/DBCommandQueueTest.java`

**Interfaces:**
- Consumes: existing `DBCommandQueue.get()`, `enqueue(DBCommand)`, `finish()`; existing `DBCommand.execute(DBTransaction)`.
- Produces: public `void finish()` with the same call semantics except it waits for worker termination; no new API or checked exception.

- [ ] **Step 1: Write a deterministic failing drain test**

Create JUnit 4 `DBCommandQueueTest`. Set up a `TransactionPool` subclass that overrides `beginWork()` to return `null` and `commit(null)`/`rollback(null)` as no-ops, so command execution can be controlled without SQL; register it using `registerGlobally()`. Save/restore the existing global pool and queue singleton with reflection in setup/teardown. A test command can implement `DBCommand` directly with counters/latches and no transaction access.

Test `finishWaitsForPendingCommandsBeforeReturning`:
- Enqueue one command that counts down a `firstStarted` latch and waits on an `allowCompletion` latch; wait until it starts.
- Enqueue a second command incrementing an `AtomicInteger` completed count.
- Start `finish()` in a separate thread and join that thread for 250 ms.
- Assert it is still alive (the pre-fix code returns immediately, so this assertion must fail).
- Release the first command, join shutdown up to 10 seconds, and assert it terminated, both commands completed, and a repeated `finish()` returns.

Use `@Test(timeout=15000)`, final cleanup releasing blockers, and restore singleton state so later tests do not inherit a finished queue or fake pool.

Run `mvn --batch-mode -f marauroa/pom.xml -Dtest=DBCommandQueueTest test`.

Expected: FAIL because `finish()` returns before pending work is drained.

- [ ] **Step 2: Add the worker-self-call regression case**

Add `finishCanBeCalledFromWorkerWithoutDeadlock`: a queued command calls `DBCommandQueue.get().finish()` during execution and increments a completion flag. Wait on the command's latch, return from the command, and call `finish()` from the test thread to collect the worker.

Preserve this bounded, no-self-join behavior. This case protects an edge introduced by adding a join; it need not fail on the original asynchronous implementation.

- [ ] **Step 3: Implement bounded, joining shutdown**

In `DBCommandQueue`, retain the worker `Thread` reference in a field and mark the existing `finished` boolean `volatile`.

`finish()` must:
- Set `finished = true`.
- Return without joining if invoked by the worker itself, or if the worker already terminated.
- Otherwise join the worker, handling `InterruptedException` by continuing to wait and restoring interrupt status before return.

Leave the existing queuing/priorities and three-empty-poll grace period unchanged. Do not add a JDBC timeout, H2 URL workaround, or `System.exit` behavior.

- [ ] **Step 4: Verify the focused and complete Marauroa tests**

Run `mvn --batch-mode -f marauroa/pom.xml test`.

Expected: both new queue tests plus the existing 143 tests pass; no deadlocks or leftover fake global state.

- [ ] **Step 5: Commit the nested shutdown fix**

Stage only the two Task 2 files. Commit in the nested repository as `fix: drain database queue before shutdown`.

### Task 3: Add Simple's Web-startup Handoff and Regression Test

**Files:**
- Modify: `Simple Marauroa Parent/Simple-Server/src/main/java/simple/server/SimpleServer.java` (successful init branch around line 112)
- Create: `Simple Marauroa Parent/Simple-Server/src/test/java/simple/server/SimpleServerWebSocketTestApplication.java`
- Create: `Simple Marauroa Parent/Simple-Server/src/test/java/simple/server/SimpleServerWebSocketStartupTest.java`

**Interfaces:**
- Consumes: upstream public static `WebSocketServer.startWebSocketServer()`, which already honors `http_port` and `http_host`.
- Produces: after successful `server.init(String[])`, Simple calls the same reflective class/method used by `marauroad.main`. `ReflectiveOperationException` is logged as a warning and does not abort the existing core startup.

- [ ] **Step 1: Write a failing real-runtime startup test**

Add a test-only child-process entry point that generates a disposable configuration, uses in-memory H2, an ephemeral native port, loopback HTTP, and disables the CLI before invoking `SimpleServer.main`. Have the child finish through `SimpleServer.server.finish()` and exit only after a shutdown request file appears.

In `SimpleServerWebSocketStartupTest`, launch that child with the test classpath and its test directory as the working directory. Wait for its startup marker, then assert that a real HTTP request to a missing JavaScript resource returns 404 and a JDK WebSocket client opens and closes against `/ws/`. In `finally`, request shutdown, wait for the owned child to exit, and check its marker and absence of `Database is already closed`. Do not assert mock invocations.

Expected: core initialization succeeds, then the test fails because `http_port` is configured but no HTTP process answers. Correct any fixture/bootstrap error first so RED demonstrates the missing web handoff itself.

- [ ] **Step 2: Invoke the existing configured web-init mechanism**

After `server.init(new String[0])` succeeds, call `Class.forName("marauroa.server.net.web.WebSocketServer").getMethod("startWebSocketServer").invoke(null)` through a small private helper. Catch `ReflectiveOperationException`, log its cause at warning level, and continue to `startCLI()`.

Do not change the earlier rule-processor setup, the `init` structure, call argument shape, `main`, or `stopServer`.

- [ ] **Step 3: Verify the focused test**

Run, from the reactor parent:

```bash
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl :Marauroa-Simple-Server -am -Dtest=SimpleServerWebSocketStartupTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: the new test passes. Existing modules with no matching test are not spurious failures.

- [ ] **Step 4: Commit the parent Simple startup fix**

Stage only the three Task 3 files. Commit in the parent repository as `fix: initialize Simple WebSocket support`.

### Task 4: End-to-end Verification and Final Pointer/Documentation Commit

**Files:**
- Modify parent Gitlink: `marauroa` (points to the latest nested fixes)
- Modify: `marauroa/src/main/java/marauroa/server/net/web/WebSocketServer.java` (explicit one-JAR WebSocket registration discovered during verification)
- Commit: `docs/superpowers/specs/2026-12-12-marauroa-runtime-follow-up-design.md`
- Commit: `docs/superpowers/plans/2026-12-12-marauroa-runtime-follow-up.md`
- Scratch only: `.superpowers/follow-up/**`

**Interfaces:**
- Consumes: both normal bundled dependencies, joined queue shutdown, and Simple's configured web startup.
- Produces: consistency between installed metadata, actual package behavior, and parent's tracked nested revision.

- [ ] **Step 1: Run the complete Java 21 reactor**

Run `mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" test`.

Expected: all 14 modules succeed; 221 tests, zero failures/errors, one skipped (218 baseline tests confirmed from Surefire XML plus two queue tests and one Simple startup test). The earlier 360/363 figure was a draft error, and no tests were removed to reconcile it. If actual test discovery differs, investigate rather than editing tests merely to reach the number.

- [ ] **Step 2: Repeat clean-repository installed-consumer verification**

Use a new empty `-Dmaven.repo.local` directory. Run `install` for the full Marauroa module and execute the unrelated scratch consumer against that same repository.

Expected: both supplied JARs are present by their unchanged SHA-256 checksums, dependency metadata is valid, and the consumer succeeds.

- [ ] **Step 3: Exercise real Simple DB and web behavior**

Use a new scratch working directory, a fresh `DefaultINIGenerator`-created persistent H2 file, newly allocated loopback HTTP/TCP ports, and `http_host=127.0.0.1`. Keep the existing sandboxed/native-client test setup to avoid exposing the native listener externally. Run the actual packaged `SimpleServer` one-JAR, not direct `marauroad.main()`.

Verify all of the following:
- Startup connects the log-identified application classpath to H2 `2.2.220`.
- Actual client-protocol account creation and login succeed.
- An HTTP request returns the expected 404 for an unused resource.
- An actual JavaScript `WebSocket` opens, receives the initial server message, and closes with code 1000.
- Restart the same Simple process/one-JAR and authenticate the persisted account again: this proves preservation of Simple's game/version settings alongside the new HTTP hook.
- Stop the test-owned processes through Simple's documented `quit` command, verify orderly queue completion, and verify both verification ports are closed.
- Review logs for DB-closed-under-queue errors: none should occur once queue shutdown has returned. Direct OS-signal/H2 shutdown-hook concurrency is a separate remaining concern, not a clean `finish()`-return verification.

If the one-JAR HTTP upgrade returns 404 while its class-path test works, inspect the actual protocol response and endpoint registration. Register `WebSocketChannel` explicitly through Tomcat's `WsSci` initializer with a class set, and exclude the discovered `WsSci` with `context.setContainerSciFilter(WsSci.class.getName())` so it cannot initialize the WebSocket container twice. Rerun the focused test and the packaged check; do not hide the separate one-JAR/MBean descriptor warnings.

- [ ] **Step 4: Commit the one-JAR WebSocket registration**

Stage only `marauroa/src/main/java/marauroa/server/net/web/WebSocketServer.java` in the nested repository and commit as `fix: register WebSocket endpoint in one-JAR deployments`. Record this nested SHA in the final parent Gitlink.

- [ ] **Step 5: Review task coverage and working-tree scope**

Confirm no Graphify artifacts, unrelated documents, `.idea/`, root `target/`, or `.superpowers/` scratch are staged. The nested repository must contain only the intended new fixes on top of `75bcf455`.

- [ ] **Step 6: Finally synchronize the parent pointer and commit documentation**

Stage only `marauroa` and the two Task 4 documentation files in the parent. Commit as `build: finish Marauroa 3.9.8 follow-up`.

Do not amend the baseline commits, force-push, or push any commits externally. Report verified behavior separately from the remaining untested legacy-state/browser-production risks.

## Final review fixes

- The worker closes the transaction pool once after draining, including after a worker-self `finish()` call. Ordinary owned H2 connections disable H2's autonomous close-on-exit hook, while legacy `AUTO_SERVER` configuration remains unchanged because H2 forbids disabling automatic close in that mode. Do not rely on this flag alone to hide closed-connection errors: it is paired with explicit worker-owned pool closure, and signal-shutdown safety in shared `AUTO_SERVER` mode is not claimed.
- Direct Log4j declarations in `Simple-Server/pom.xml` and `Card Game Extension/pom.xml` use the exact existing `log4j:log4j-lts:1.2.18` coordinate and bundled bytes, eliminating the competing legacy 1.2.17 JAR.
- For the existing legacy OneJar class loader only, standard Tomcat MBean descriptor loading is explicitly disabled because its malformed nested resource URLs otherwise cause unintended resolution attempts. This intentionally omits those MBeans from one-JAR operation; normal class-path deployments retain them.
- Verify the full reactor and the actual one-JAR with a fresh persistent H2 database, normal CLI shutdown, SIGTERM, one Log4j JAR, no MBean host-resolution errors, and both testing ports closed. Repeated `finish()` must not close the pool more than once.
