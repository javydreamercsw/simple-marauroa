# Marauroa 3.9.8 Runtime Follow-up Design

## Intent and why

Continue the requested remediation after committing the verified upstream
Marauroa 3.9.8 Maven proof of concept. Fix three demonstrated defects without
broad framework changes, an external publication, or changes to user data and
production configuration.

## Goals and non-goals

Goals:
- Make a fresh Maven build and an external consumer work without the invalid
  system-scoped Log4j/JNLP paths.
- Make Simple's configured HTTP/WebSocket support reachable from its existing
  init-based startup, retaining its game/version configuration.
- Drain queued database work before shutdown returns instead of allowing H2 to
  close underneath it.

Non-goals:
- External artifact publication, pushing branches, Graphify work, unrelated
  dependency upgrades, or broad application refactoring.
- Restoring incompatible legacy H2 flags to hide shutdown ordering problems.

## Approaches

For legacy bundled dependencies, preserve the exact upstream jars and install
them into the local Maven repository before compilation, then use ordinary
Maven dependencies. This is the selected minimal approach: it preserves the
verified binaries and supports fresh local/CI builds and local installed-artifact
consumption without requiring a new hosted service. Replacing them with other
public libraries was rejected because that would introduce new logging/JNLP
behavior and compatibility work. Remote publication remains future,
separately controlled deployment work, not part of this change.

For Simple startup, invoke the same existing web-startup mechanism after a
successful `marauroad.init()` as the normal Marauroa `main()` entry point does;
this is smaller than moving startup behavior into the core `init()` contract and
preserves Simple's custom rule-processor setup rather than replacing its
entry point.

For the packaged one-JAR, register the known WebSocket endpoint explicitly through Tomcat's initializer and exclude the duplicate discovered initializer. This preserves normal lifecycle setup without depending on one-JAR annotation discovery or replacing the existing packaging. The legacy OneJar class loader provides malformed nested resource URLs for standard Tomcat MBean descriptors; explicitly disable that descriptor registry only for this class loader rather than treating resource paths as hosts. Standard class-path deployments retain normal JMX descriptor loading; legacy one-JAR operation intentionally does not offer those component MBeans.

For database shutdown, wait for the existing queue worker to finish rather than
silently terminating or discarding queued writes. Preserve its existing grace
period. Replacing the queue was rejected as unnecessarily broad. The worker
closes the transaction pool once after draining, so worker-self shutdown cannot
close the database during its current command. Ordinary owned H2 connections
disable H2's independent JVM-close hook and use this explicit closure instead.
H2's `AUTO_SERVER` mode forbids that combination and retains its unchanged legacy
behavior; signal-shutdown safety for that shared-database mode is not claimed.
Both normal CLI quit and SIGTERM are verified for the ordinary owned-H2 case.

## Implementation constraints

- Preserve the source identity and repository coordinates of the exact bundled
  jars. Derive artifact coordinates from their JARs/POM metadata, not an assumed
  Maven Central publication. Do not publish to external repositories.
- Keep no-op behavior when HTTP is not configured.
- Account for repeated finish calls and chains that might originate on the queue
  worker itself, avoiding self-join deadlocks.
- Add a deterministic regression test for draining pending queue work and
  exercise real Simple HTTP/WebSocket startup with loopback-only configuration.
- Re-run the full Java 21 reactor, the clean-repository dependency/consumer
  check, persistence after restart, and actual shutdown. Do not claim migration
  of pre-existing production data; only a disposable fresh H2 database is
  available for this test.
- Keep scratch artifacts under `.superpowers/`, unrelated workspaces untouched,
  and retain all original uncommitted user/administration files.

## Verification and delivery

Run focused red/green tests, the full Maven reactor, and the fresh-repository
and real-application smoke checks. Only claim a web runtime fix if the actual
Simple application answers HTTP/WebSocket requests, not merely if compilation
passes. Commit separately after verification; do not push.
