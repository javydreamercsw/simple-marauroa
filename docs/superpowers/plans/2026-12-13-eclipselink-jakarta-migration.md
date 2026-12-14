# EclipseLink 5 / Jakarta Persistence Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Run the existing Simple card persistence stack on EclipseLink 5.0.2 and Jakarta Persistence 3.2 without changing its mappings, records, ID generation, relationships, or ordinary Simple JDBC behavior.

**Architecture:** Make one coordinated namespace/dependency/descriptor migration, keeping the current storage/controller structure and PU-selection lifecycle. Generate a genuine old-provider fixture and exercise the migrated mappings through real H2 databases before touching production source. Verify the actual standalone card library JAR; preserve Simple-Server's separate OneJar composition because it does not contain that library or a card PU.

**Tech Stack:** Java 21/Temurin, Maven 3.10.3, EclipseLink 5.0.2, Jakarta Persistence API 3.2.0, H2 2.2.220 for card tests, Marauroa H2 1.4.198 in the nested module, JUnit 4.13.2, existing NetBeans Lookup and JavaScript tests.

**Spec:** `docs/superpowers/specs/2026-12-13-eclipselink-jakarta-migration-design.md` (read both the design and this plan; the design includes the planning correction about the Simple OneJar dependency graph).

## Global Constraints

- Work on `feat/eclipselink-jakarta`, based on `release/0.3.0` at `dcf0f6d006ca593d66825153e14b304b087d3034`; the approved design commit is `fb1cb4e2fc9d9af24f313285ae8641ae55946350` for audit.
- Preserve actual project source and the Marauroa Gitlink at `bff1d78f00d39bf631bc8ece7f57d0a7f5ba1500`; do not modify the nested repository.
- Never open, alter, drop, copy, or delete production data or local `server.ini`. Every test database uses a JUnit temporary directory or another newly created scratch directory with an explicit absolute H2 URL.
- Existing PU names and checked-in JDBC URL values stay unchanged: `Card_Game_InterfacePU` uses `./Deck-Manager/data/card_manager`; `Card_Game_Interface_TestPU` uses `./data/deck_manager_test`.
- Change no table, column, join, query, generator, mapping, transaction, or lifecycle semantics. Keep `card_id`, `tablename`, `last_id`, allocation size 1, all keyed relationships, and required LOB values.
- Use `org.eclipse.persistence:eclipselink:5.0.2` and `jakarta.persistence:jakarta.persistence-api:3.2.0`. Preserve `org.eclipse.persistence.jpa.PersistenceProvider` and existing H2 platform/logging properties.
- Do not convert `javax.xml.bind`, other `javax` APIs, Marauroa H2, Simple's default JDBC selection, or unrelated dependencies. Do not add a `SimplePU`, another provider, a persistence framework, or a card database dependency to Simple-Server.
- Public JPA factory/manager types change packages. Downstream JPA consumers must rebuild and migrate their own sources, descriptors, and JDBC override keys; old Javax binary compatibility is not promised.
- No new test framework and no fake/mocked persistence provider or entity manager. Old-provider fixtures are generated from the existing model, not handwritten into an imagined old schema.
- Use `export JAVA_HOME="$(/usr/libexec/java_home -v 21)"; export PATH="$JAVA_HOME/bin:$PATH"` before Maven. The current default Maven runtime is Java 27; it is not valid verification for this work. Maven is 3.10.3.
- Run Maven serially. The parent reactor includes `../marauroa`, so one clean parent run covers both Java suites and the existing five JavaScript tests; do not launch a competing nested reactor.
- The previous complete baseline is 222 Java tests, 0 failures, 0 errors, 1 skipped, plus 5 JavaScript tests. Final totals must come from fresh reports, not this expected baseline.
- No migration/setup beyond the approved design commit has been executed yet. Commit commands below become available only after the owner explicitly approves implementation with local commits; none authorize push, PR creation, merge, history rewriting, or force-push. End local commit messages with `Co-Authored-By: Claude Code <noreply@anthropic.com>`.
- Save failing reports before changing a hypothesis. Stop, rather than silently converting schema/data, on any required data conversion, new mapped column/schema requirement, destructive legacy-file DDL, forced default-JDBC configuration change, or architectural packaging rewrite.

## File Structure

- **Modify:** `Simple Marauroa Parent/Card Game Interface/src/main/java/com/reflexit/magiccards/core/model/storage/db/IDataBaseCardStorage.java` — public factory type's Jakarta import.
- **Modify:** `Simple Marauroa Parent/Card Game Interface DataBase Implementation/src/main/java/com/reflexit/magiccards/core/storage/DataBaseCardStorage.java` — Jakarta bootstrap, transaction, and query types; no control-flow rewrite.
- **Modify:** the 23 scoped files under that module's `com/reflexit/magiccards/core/storage/database/`: nine entities, five embedded/key classes, and nine `controller/*JpaController.java` files. Only JPA names change, not their generated mappings or entity logic.
- **Modify:** `Simple Marauroa Parent/Simple-Server/src/main/java/simple/server/application/db/IDatabase.java` and `AbstractDatabase.java` — public/protected JPA types only; preserve static factory reset and optional-PU logic.
- **Modify:** the POMs for Card Game Interface, Card Game Interface DataBase Implementation, and Simple-Server — exactly the EclipseLink/API coordinates in scope.
- **Modify:** Card Game Interface DataBase Implementation `src/main/resources/META-INF/persistence.xml` — Jakarta 3.2 root and all eight standard JDBC property names.
- **Create:** `src/test/java/com/reflexit/magiccards/core/storage/CardDatabaseTestSupport.java` under the card module — isolated PU configuration, fixture loading, real entity seeding, and resource/schema snapshot helpers.
- **Create:** its sibling `LegacyCardFixtureTest.java` — JDBC validation of the old-provider fixture.
- **Create:** its sibling `CardDatabaseMigrationTest.java` — real CRUD, relationship, generator, query, and legacy compatibility tests.
- **Create:** its sibling `PackagedCardPersistenceSmoke.java` — a test-only, JDK-only-reflection `public static void main(String[] args)` harness that loads the actual card JAR plus Maven's runtime classpath, not `target/classes`.
- **Create:** `src/test/resources/legacy-card-database/eclipselink-2.7.7.sql` and `README.md` under the card module — the generated controlled fixture and its explicit provenance.
- **Do not modify:** `DefaultCardGameTest` solely to register its dormant inner game globally. New tests use explicit controller calls and real storage factories rather than hiding historical service-registration limitations.

## Review Focus

- **Empty versus selective property maps:** an empty map must take the existing no-override bootstrap branch; a selective URL map must never fall through to the real card file. Task 2 checks the URL path and Task 3 checks the existing empty-map `DefaultCardGameTest` alongside a repeat-initialization test.
- **Required/nullable and byte-level inputs:** required LOB nulls should be rejected, while embedded NULs, signed byte values, Unicode, and apostrophes in data survive parameter binding. Task 2 pins these with positive LOB round trips and a rejected null-text write.
- **Wrong-file targeting and schema drift:** legacy imports belong only in fresh temporary H2 files; the production DDL mode must retain columns, keys, original rows, and generator state. Task 2 imports into fresh paths and compares semantic schema snapshots and data before/after.
- **No configured Simple PU:** ordinary JDBC users should see no new persistence-unit requirement, while unexamined external PUs must not be claimed compatible. Task 4 verifies unchanged package composition without adding a PU, and Task 5 verifies Jakarta bytecode/API linkage and runs the complete existing JDBC/system suite.
- **Packaged resources and paths containing spaces:** a real consumer must find the card descriptor and entity metadata from the built JAR even in this `Simple Marauroa Parent` directory hierarchy. Task 4 uses `Path.toUri().toURL()` and an isolated `URLClassLoader`, then persists and queries a real entity.

---

### Task 1: Generate and Validate the Genuine Legacy Fixture

**Files:**
- Create: `Simple Marauroa Parent/Card Game Interface DataBase Implementation/src/test/java/com/reflexit/magiccards/core/storage/CardDatabaseTestSupport.java`
- Temporary during this task only: its sibling `LegacyCardFixtureGenerator.java`
- Create: `.../src/test/resources/legacy-card-database/eclipselink-2.7.7.sql`
- Create: `.../README.md` in that resource directory
- Test: `.../src/test/java/com/reflexit/magiccards/core/storage/LegacyCardFixtureTest.java`

**Interfaces:**
- Produces: `static DataBaseCardStorage<Object> open(Path databaseDirectory, String puName, String ddlMode)`; `null` DDL means preserve the selected descriptor's mode. Before migration it supplies `javax.persistence.jdbc.url`; Task 3 changes that one test key to Jakarta. It uses only URL/DDL overrides and inherits the other selected-PU settings.
- Produces: `static void importLegacyFixture(Path databaseDirectory)`, using the generated SQL resource, H2's public `RunScript`, and an isolated URL with the same root/card_manager test credentials used by the isolated main-PU fixture.
- Produces: a test-only record containing all nine mapped entities: `Game`, `CardType`, `CardSet`, `Card`, `CardAttribute`, `CardHasCardAttribute`, `CardCollectionType`, `CardCollection`, and `CardCollectionHasCard`, seeded through their actual controllers. Names are `Legacy Game`, `legacy-type`, `Legacy Set`, `Legacy Card`, `legacy-attribute`, `legacy-collection-type`, and `Legacy Collection`; use timestamp `new Date(0L)`, card external ID `LEGACY-EXT-1`, text bytes `{0, 1, 2, 127, -128, -1, 0}`, attribute value `legacy-value`, and collection amount 3. Establish every required parent/child reference and use each real generated/composite key.
- Produces: semantic JDBC snapshots of all mapped table columns plus primary/foreign-key column relationships. Exclude H2-generated catalog/identifier names; capture column order, type, nullability, size, key type, and referenced table/column mappings.

- [ ] **Step 1: Verify the old-source and environment preconditions**

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$JAVA_HOME/bin:$PATH"
mvn --version
git diff --quiet -- "Simple Marauroa Parent" marauroa
git -C marauroa diff --quiet
```

Expected: Maven/Java 21 and no tracked application changes. Do not start from a partially migrated or foreign classpath.

- [ ] **Step 2: Seed/export with the real EclipseLink 2.7.7 model**

Create the temporary generator and shared test support. The generator opens
`Card_Game_InterfacePU` with an explicit fresh scratch H2 URL and the existing
`drop-and-create-tables` mode, calls the seed helper, closes all entity managers
and the factory, and uses JDBC `Statement.executeQuery("SCRIPT")` to export the
actual old-provider schema/data as UTF-8 to the SQL resource. Set the Card's
required external `id` explicitly when seeding, and set all required relationship
references; persist the owning `CardSet.cardList` side to create
`card_set_has_card` rather than relying on the inverse `Card.cardSetList` side.

Use controllers, not mock persistence. Do not register or invoke the dormant
`DefaultCardGameImpl` service. Small embedded LOB values keep the script
self-contained. Do not hand-author schema to replace an exporter failure.
Write the provenance README with the exact old provider 2.7.7, H2 2.2.220,
source-base revision, Java 21, generation timestamp, explicit synthetic seed
values, resulting file SHA-256, and the fact that no real user file was read.

- [ ] **Step 3: Write the fixture integrity test**

`LegacyCardFixtureTest.importsLegacySchemaAndData()` must import into a fresh
`TemporaryFolder`, then assert: one `Legacy Card`; exact LOB bytes; both positive
parts of its generated `CardPK`; a positively valued `card` row in
`tablename`/`last_id`; matching real joins for `card_set_has_card`,
`card_has_card_attribute`, and `card_collection_has_card`; the `legacy-value`
attribute; collection amount 3; and primary/foreign-key metadata for the
composite relationships. Assert the file/resource exists before
importing so a missing artifact is not reported as provider incompatibility.

- [ ] **Step 4: Verify fixture reimport on the unmodified old provider**

```bash
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl "Card Game Interface DataBase Implementation" -am clean test \
  -Dtest=LegacyCardFixtureTest -Dsurefire.failIfNoSpecifiedTests=false
```

Expected: PASS. If this fails, fix fixture generation/resources before using the
fixture to judge the new provider. Do not alter production mappings to make the
fixture importer pass.

- [ ] **Step 5: Remove the transient generator and commit the fixture/test**

The shared support helpers remain; the one-time exporter must not remain as a
future command that could regenerate a purported old fixture under 5.0.2. Stage
only the SQL/provenance resources and the two retained test-support/test files.

```bash
git commit -m 'test: add controlled legacy card database fixture' \
  -m 'Co-Authored-By: Claude Code <noreply@anthropic.com>'
```

### Task 2: Add Real CRUD and Legacy Compatibility Tests Before Conversion

**Files:**
- Modify if required by shared coverage: `.../src/test/java/com/reflexit/magiccards/core/storage/CardDatabaseTestSupport.java`
- Create: `.../src/test/java/com/reflexit/magiccards/core/storage/CardDatabaseMigrationTest.java`
- Create: `.../src/test/java/com/reflexit/magiccards/core/storage/PackagedCardPersistenceSmoke.java`

**Interfaces:**
- Consumes: Task 1's `open`, `importLegacyFixture`, all-entity deterministic seed record, and schema snapshot helpers.
- Uses: `DataBaseCardStorage.setPU`, `setDataBaseProperties`, `initialize`, `getEntityManagerFactory`, `close`, `namedQuery`, `createdQuery`, and `nativeQuery`; actual JPA controllers for entity CRUD.
- Produces: repeatable test behavior against a new isolated H2 file per test; `TemporaryFolder` is deleted after close. Entity managers/transactions are closed/rolled back in `finally`, never leaked between cases.
- Produces: `PackagedCardPersistenceSmoke.main(String[] args)` accepting exactly the built card JAR path and Maven runtime classpath, using only JDK types in its own signature. It uses `Path.toUri().toURL()` and a `URLClassLoader` whose parent is `ClassLoader.getPlatformClassLoader()`. Reflection targets only public JPA/entity API; the harness never imports packaged JPA types itself.

- [ ] **Step 1: Write the focused behavior tests before production migration**

Use direct `new DataBaseCardStorage<Object>()` instances to avoid sharing a
Lookup singleton's initialized state. Do not add global NetBeans service mocks
or production game registration. Include these separately named JUnit 4 tests:

1. `freshProviderRoundTripsCardLobAndSequentialIds`: persist two valid cards
   through `CardJpaController` with a generated `CardType`; reread through a new
   entity manager; assert the exact `{0,1,2,127,-128,-1,0}` bytes, stable nonzero
   composite IDs, and cross-factory/next-card allocation by exactly one on the
   existing `card` generator row (`card_id`/`tablename`/`last_id`). Include an
   apostrophe and non-ASCII text in the card's name and query it by parameter.
2. `cardSetAndCompositeAttributeRelationsSurviveReopen`: use the deterministic
   seed, close the storage, reopen the same isolated file without dropping it,
   then inside a live entity manager assert `card_set_has_card` membership,
   the exact composite `CardHasCardAttributePK` plus attribute value, and the
   collection's composite key plus unchanged amount 3.
3. `updateAndDestroyOnlyNewlyCreatedCard`: edit the new card's body/field values,
   verify them after reread, remove only that new entity through the controller,
   and verify its ID no longer resolves. Never delete an original fixture record.
4. `legacyDataReadsAndExtendsWithNoDdl`: import the genuine old fixture, capture
   its semantic schema/data, bootstrap the main PU with a selective temporary
   URL plus `eclipselink.ddl-generation=none`, read the old
   card/set/attribute/collection relationships with named and dynamic JPQL,
   append one new card, and assert
   its unique/nonzero ID plus a one-row advancement of the `card` generator.
   Reassert all original IDs, values, relationships, and LOB bytes.
5. `productionDdlModePreservesLegacySchemaAndRows`: import a separate fresh copy,
   bootstrap `Card_Game_InterfacePU` with **only** its temporary URL overridden,
   close it, and compare semantic columns/PK/FK mappings and every original
   fixture row before/after. This tests the existing `create-or-extend-tables`
   mode against the copied fixture, never the checked-in main file.
6. `nativeQueryCommitsWithoutChangingTheInterface`: use the existing
   `DataBaseCardStorage.nativeQuery(String)` to insert and delete a fixed test
   `card_attribute` row (negative test ID, not an existing/generated row); use
   JDBC to verify both committed outcomes. Do not use an index-only or mocked
   substitute for the real ExecuteUpdate path.
7. `secondInitializeKeepsFactoryAndExistingRecords`: assert the identical
   `EntityManagerFactory` object before/after a second `initialize()` and that
   the persisted record count/content has not been reset.
8. `requiredCardTextCannotBeNull`: build an otherwise valid new card with null
   text and assert JPA persistence rejection, with transaction rollback/cleanup;
   assert no such record is subsequently readable.

Ensure URL property names are the current Javax ones at this stage. Verify each
helper closes JDBC statements/result sets before trying a write on the same
isolated H2 file. No test runs against the checked-in main URL.

- [ ] **Step 2: Establish the correct old-provider baseline**

```bash
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl "Card Game Interface DataBase Implementation" -am clean test \
  -Dtest=CardDatabaseMigrationTest,LegacyCardFixtureTest \
  -Dmaven.compiler.release=11 \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Expected: PASS on 2.7.7 for the historical behavior comparison. The JVM remains
Java 21, but the same unchanged source is temporarily compiled as Java 11
bytecode because actual legacy persistence revealed that EclipseLink 2.7.7's
metadata reader rejects class-file major 65; temporary release 17 also failed.
Do not claim ordinary Java 21 bytecode was a working old-provider CRUD baseline.
The provider workaround and H2 `NON_KEYWORDS=VALUE` setting are material
provenance, not changes to production classes/POM/configuration.

After this historical comparison, restore a clean ordinary Java 21 test-compile
state (without `-Dmaven.compiler.release=11`) before the provider-only RED. Its
Javax provider-discovery failure must remain distinct from the old provider's
already-documented class-format incompatibility. The later migrated GREEN must
be on ordinary Java 21 classfiles, not on a temporary compatible-bytecode flag.
Keep comparison-test syntax Java 11-compatible so both runs are possible. If
another existing bug is exposed, report its pre-existing baseline cause; do not
disguise it as an EclipseLink 5 regression or silently rewrite the expectation.

- [ ] **Step 3: Write the artifact-level Jakarta smoke test before production migration**

Find `META-INF/persistence.xml` through the isolated loader and assert its `jar`
protocol. Bootstrap the card Test PU through public
`jakarta.persistence.Persistence.createEntityManagerFactory(String, Map)` with a
temporary absolute URL and the normal test DDL. Reflectively construct a real
`CardType`, persist/commit it through a real entity manager, and query it through
`CardType.findAll`; assert a positive generated ID and that entity/class metadata
came from the isolated loader. Use public interface methods, not
`setAccessible`; unwrap `InvocationTargetException` to retain the provider error.
Restore the prior thread context classloader and close managers, factory, and
loader in `finally`. This is a `main` harness, not a silently skipped JUnit test.

- [ ] **Step 4: Run the artifact smoke against the old graph to verify RED**

Build/package the old card module and its reactor dependencies with
`-DskipTests`; resolve its actual test/runtime classpath using
`org.apache.maven.plugins:maven-dependency-plugin:3.10.0:build-classpath` and
`'-Dmdep.outputFile=${project.build.directory}/migration-test.classpath'` and
`-Dmdep.includeScope=runtime`.
Invoke the harness with Java 21, the actual card JAR, and the card module's
`target/migration-test.classpath` file contents; the main class itself comes
only from `target/test-classes`.

Expected: FAIL because `jakarta.persistence.Persistence` is unavailable/the
new provider is absent in the un-migrated 2.7.7 graph. Record the actual
exception and command before changing application dependencies.

- [ ] **Step 5: Verify the actual provider RED and restore the trial**

Temporarily change **only** the two EclipseLink versions to **5.0.2**, retaining
all Javax APIs/XML/source. Rerun the focused clean command with ordinary Java 21 bytecode and no compatible-bytecode override.

Expected: FAIL at `Persistence.createEntityManagerFactory` with
`No Persistence provider for EntityManager named Card_Game_Interface_TestPU`
(or the specific selected PU). Save the exception and report path in review
notes. Do not keep the dependency-only trial as a green destination.

Explicitly edit those two temporary version changes back to **2.7.7** after
capturing RED, verify the POM diff is empty again, then rerun the focused command
to confirm the baseline still passes. Do not use a broad Git restore command.

- [ ] **Step 6: Commit the pre-migration compatibility and artifact tests**

Stage only the test/support files changed by this task, including the smoke
harness. All production Java, POMs, XML, and real data files remain untouched.

```bash
git commit -m 'test: cover card database migration behavior' \
  -m 'Co-Authored-By: Claude Code <noreply@anthropic.com>'
```

### Task 3: Perform the Coordinated Jakarta/EclipseLink Migration

**Files:**
- Modify: all 27 production Java files listed in File Structure.
- Modify: `.../Card Game Interface/pom.xml`
- Modify: `.../Card Game Interface DataBase Implementation/pom.xml`
- Modify: `.../Simple-Server/pom.xml`
- Modify: `.../src/main/resources/META-INF/persistence.xml`
- Modify if needed: JPA imports/properties in the test files created in Tasks 1/2, so the tests use the same new API namespace as production; do not namespace-rewrite the old-provider fixture or provenance.

**Interfaces:**
- Consumes: the real tests and captured RED from Task 2; fixture resources remain immutable in this task.
- Produces: coherent EclipseLink 5.0.2/Jakarta Persistence 3.2 packages and resources, with the same public method names/entity classes and configuration surface except the required Jakarta types/keys.
- Produces: no altered Marauroa Gitlink, Simple PU, entry point, application mapping, transaction flow, or packaging dependency graph.

- [ ] **Step 1: Replace dependencies in exactly the three affected POMs**

Use these exact coordinates while preserving each POM's existing dependency
scope, ordering, annotations, NetBeans/JAXB dependencies, and reporting/build
configuration:

```xml
<groupId>org.eclipse.persistence</groupId>
<artifactId>eclipselink</artifactId>
<version>5.0.2</version>
```

```xml
<groupId>jakarta.persistence</groupId>
<artifactId>jakarta.persistence-api</artifactId>
<version>3.2.0</version>
```

EclipseLink is declared only in Card Game Interface and its database
implementation; the API replacement applies to those modules and Simple-Server.
Do not add dependency-management restructuring to the parent POM.

- [ ] **Step 2: Migrate the Java and test-support namespace without behavior changes**

Replace `javax.persistence` with `jakarta.persistence` in the 27 production
files and any new test support that uses its types/properties. Keep wildcard
imports where they existed to minimize diff noise; do not rename classes, query
strings, mappings, entity field names, or methods.

Specifically preserve `AbstractDatabase.setPersistenceUnitName` nulling its
static factory, `Persistence.createEntityManagerFactory(puName)` only for a
nonblank configured PU, `DataBaseCardStorage`'s empty versus override map
branches and idempotent initialization, and all existing exception/query flows.
Do not address dormant `DefaultCardGameImpl` behavior or change JAXB imports.

- [ ] **Step 3: Migrate the persistence descriptor, all eight JDBC names, and no more**

Set:

```xml
xmlns="https://jakarta.ee/xml/ns/persistence"
xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
xsi:schemaLocation="https://jakarta.ee/xml/ns/persistence https://jakarta.ee/xml/ns/persistence/persistence_3_2.xsd"
version="3.2"
```

Change all four standard JDBC properties in each PU (`url`, `driver`, `user`, and
`password`) to `jakarta.persistence.jdbc.*`: **eight names total**. Preserve the
two PU names, all nine `<class>` entries per unit, provider class, actual H2
paths/credentials, `eclipselink.*`, and original DDL modes. The legacy SQL and
provenance README must stay old-provider artifacts, not be namespace-rewritten.

- [ ] **Step 4: Run focused tests and inspect dependency namespace**

```bash
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl "Card Game Interface DataBase Implementation" -am clean test \
  -Dtest=CardDatabaseMigrationTest,LegacyCardFixtureTest,DefaultCardGameTest \
  -Dsurefire.failIfNoSpecifiedTests=false
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl ':Card-Game-Interface,:Card-Game-Interface-DataBase-Implementation,:Marauroa-Simple-Server' \
  dependency:tree -Dincludes=org.eclipse.persistence,jakarta.persistence
```

Expected: tests PASS on the real 5.0.2 provider, including the legacy read/extend
cases; dependency trees show 5.0.2 and 3.2.0, with no
`org.eclipse.persistence:javax.persistence` on the three modules. Existing
empty-map `DefaultCardGameTest` still passes; it is not counted as CRUD proof.

If tests fail, stop the migration edit sequence and investigate the first real
component failure and complete stack trace. Do not change table/entity mappings
or weaken assertions to obtain green. Required data/schema conversion activates
the design's stop condition.

- [ ] **Step 5: Check the scoped diff and commit the coordinated conversion**

Search the three modules' production sources for any remaining
`javax.persistence`; there must be none. Verify the eight JDBC names and all
unchanged descriptor values. Inspect the entire diff, not just counts, to ensure
no unrelated replacements slipped in.

```bash
git commit -m 'feat: migrate card persistence to Jakarta EclipseLink' \
  -m 'Co-Authored-By: Claude Code <noreply@anthropic.com>'
```

### Task 4: Verify the Actual Card Library Artifact

**Files:**
- Verify: `.../src/test/java/com/reflexit/magiccards/core/storage/PackagedCardPersistenceSmoke.java`, created and RED-tested in Task 2 before application migration.
- Inspect, not modify: the built Card Game Interface DataBase Implementation JAR and its resolved runtime dependencies.
- Inspect, not modify: `Simple-Server/target/*.one-jar.jar`.
- Modify only if verification exposes a harness defect requiring a test-only correction, with a retained failing run.

**Interfaces:**
- Consumes: Task 2's `PackagedCardPersistenceSmoke.main(String[] args)` with the built card JAR path and Maven runtime classpath, plus its captured missing-Jakarta RED.
- Uses: the already-tested isolated `URLClassLoader`, public Jakarta reflection, real Test PU data, and guaranteed classloader/resource cleanup from Task 2.
- Produces: artifact-level provider/persistence/query evidence and explicit unchanged Simple OneJar boundaries; no production package/dependency/entry-point changes and no test command that touches user data.

- [ ] **Step 1: Build the migrated artifacts and produce an accurate runtime classpath**

```bash
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl "Card Game Interface DataBase Implementation" -am \
  clean package -DskipTests \
  '-Dmdep.outputFile=${project.build.directory}/migration-test.classpath' \
  -Dmdep.includeScope=runtime \
  org.apache.maven.plugins:maven-dependency-plugin:3.10.0:build-classpath
```

Use the card module's actual `target/migration-test.classpath`, not a manually
guessed version list or a stale standalone-module resolution. `-DskipTests` does
not remove test classes needed by the explicit smoke. Record the exact commands
and path if the plugin's supported target-classpath resolution differs.

- [ ] **Step 2: Run GREEN against the real built JAR**

Use these concrete arguments from the repository root:

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$JAVA_HOME/bin:$PATH"
CARD="Simple Marauroa Parent/Card Game Interface DataBase Implementation"
CP="$(< "$CARD/target/migration-test.classpath")"
"$JAVA_HOME/bin/java" -cp "$CARD/target/test-classes" \
  com.reflexit.magiccards.core.storage.PackagedCardPersistenceSmoke \
  "$CARD/target/Card-Game-Interface-DataBase-Implementation-0.03.00-SNAPSHOT.jar" "$CP"
```

Quote paths with spaces; the harness uses `Path.toUri().toURL()` rather than
concatenating `file:` URLs. Its main class path contains only the test helper;
everything persistence-related comes from the actual JAR plus resolved CP.
Expected: real provider discovery, descriptor and entity metadata loaded from
the JAR, successful entity persistence/query, clean resource closure, and exit
code 0. A `target/classes` resource or inherited parent application classpath
must not satisfy the test.

If packaged resource lookup fails, diagnose descriptor, service, and classloader
boundaries before proposing a fix. A narrow resource fix needs a focused failing
test and separate review; a packaging rewrite is a stop condition.

- [ ] **Step 3: Verify Simple's unchanged packaging boundary**

Build the actual Simple package; card packaging alone does not build this JAR:

```bash
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" \
  -pl ':Marauroa-Simple-Server' -am package -DskipTests
```

Inspect the resulting OneJar entries and assert
it contains the new Jakarta API transitively, no old
`org.eclipse.persistence:javax.persistence`, and no newly introduced
`Card-Game-Interface-DataBase-Implementation` JAR. Do not claim its package ran
a card PU or an external SimplePU: neither is supplied by this reactor graph.
The ordinary non-PU JDBC startup remains a full-reactor regression requirement,
not permission to introduce a new default PU.

- [ ] **Step 4: Preserve the artifact-test commit boundary**

If the harness passed unchanged, record the green run and make no empty commit.
If it needs a test-only correction, retain the failing run, make that correction,
rerun the artifact smoke, and stage only the correction. Keep generated CP
paths, H2 files, and JARs out of Git. Do not hide any production/resource fix in
an artifact-test commit; diagnose that separately against the stop conditions.

```bash
git commit -m 'test: verify packaged Jakarta card persistence' \
  -m 'Co-Authored-By: Claude Code <noreply@anthropic.com>'
```

### Task 5: Complete Clean Verification, Review, and Release Notes

**Files:**
- Inspect: the complete planned source/test/resource/POM/XML diff and fresh reports.
- Modify only if review identifies a genuinely necessary correction, with a focused test and full re-verification.
- Produce: factual compatibility notes/results for the eventual PR; no production-data migration or release operation.

**Interfaces:**
- Consumes: all preceding tasks and actual packaged/provider results.
- Produces: final counts, scoped diff evidence, API migration warning, explicit untested boundaries, and no misleading claim about Simple OneJar card-JPA compatibility.

- [ ] **Step 1: Run the complete clean serial Java 21 reactor**

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$JAVA_HOME/bin:$PATH"
mvn --batch-mode --file "Simple Marauroa Parent/pom.xml" clean verify
```

Expected: all Maven projects succeed. This includes `../marauroa`; do not start
another concurrent fork or parent suite. Preserve the complete log. No signing
or release profile is enabled.

- [ ] **Step 2: Derive fresh test/report totals and package evidence**

Parse the freshly generated `target/surefire-reports/TEST-*.xml` files under the
current parent and nested Marauroa directories with `python3 -I`; count each
suite's top-level tests/failures/errors/skipped without double-counting nested
XML. Confirm zero failures/errors and report the actual increased count. Inspect
the Maven output for the actual five unchanged passing JavaScript tests, and
record the separate `PackagedCardPersistenceSmoke` result rather than pretending
it was a Surefire test. Do not use an isolated worktree's stale reports or an
assumed final total.

- [ ] **Step 3: Confirm API bytecode and dependency/resource resolution**

Use `javap -public` on the built `IDataBaseCardStorage` and `AbstractDatabase`
to confirm `jakarta.persistence.EntityManagerFactory` signatures. Check card
module and resolved provider JAR resources, effective runtime dependencies,
and `Persistence` references: EclipseLink 5.0.2, API 3.2.0, no old Javax JPA
dependency. Recheck the exact Jakarta XML root and eight JDBC keys without
changing raw H2 paths/DDL. `DefaultSessionLog`, H2 platform, and
`org.eclipse.persistence.jpa.PersistenceProvider` remain valid names.

- [ ] **Step 4: Validate preservation and repository boundaries**

Review every changed file and query/mapping diff; assert the intended 27
production imports plus only test-support namespace changes, and no mappings,
contracts, entry points, or version declarations were silently rewritten.
Check the root/nested Git status and exact untouched Gitlink. No `server.ini`,
production H2 file, external data source, secret/config file, or production
`server.ini` copy may have been created/modified. Remove only this plan's owned
temporary H2/test outputs after processes/factories are closed.

- [ ] **Step 5: Independently review and document successful/remaining boundaries**

Obtain a fresh code review against the approved design. Require concrete review
of all 27 files, the fixture's genuine provenance/schema, every new integration
assertion, generator semantics, JAR/TCCL cleanup, and API consumer effects.
Red/green evidence must accompany any correction; rerun affected focused tests
and the clean full reactor after changes.

Report clearly:
- EclipseLink 5.0.2/Jakarta 3.2 and public JPA API/binary migration impact;
- controlled old-provider legacy compatibility, all mapping/query/generator
  results, actual JAR smoke, and real full-suite totals;
- no production data/configuration change and no bundled Marauroa H2/JAXB work;
- Simple OneJar packaging preserved but no card-JPA PU present; no arbitrary
  external SimplePU/provider configuration or full browser gameplay acceptance
  was claimed.

Do not call this done if expected schema/data conversion remains. Publishing
and release-version choices use a separate explicit finishing approval.
