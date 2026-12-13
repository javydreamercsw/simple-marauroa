# EclipseLink 5 / Jakarta Persistence migration design

**Date:** 2026-12-13
**Status:** Approved by the owner on 2026-12-13; implementation planning follows
**Base:** `release/0.3.0` at `dcf0f6d006ca593d66825153e14b304b087d3034`
**Work branch:** `feat/eclipselink-jakarta`

## Intent

Upgrade the Simple card-game persistence stack from EclipseLink **2.7.7** and
`javax.persistence` to EclipseLink **5.0.2** and Jakarta Persistence on Java 21.
This is a coordinated namespace and dependency migration. It must preserve the
current card database mappings, records, ID generation, relationships, queries,
and application configuration behavior—not just compile or create a new empty
database.

The owner selected **preserve existing database behavior**. Production files,
real user data, and `server.ini` must not be touched during this work.

## Evidence and problem statement

The prior EclipseLink 5.0.2 dependency-only trial failed on clean Java 21 with
`No Persistence provider for EntityManager named Card_Game_Interface_TestPU`.
EclipseLink 5.0.2 registers
`META-INF/services/jakarta.persistence.spi.PersistenceProvider`, while the
current source imports `javax.persistence.Persistence`. JDBC property renaming
alone cannot bridge that API/service-provider boundary.

The application has **27 production Java files** using `javax.persistence`,
**three module POMs**, and **one checked-in persistence descriptor**:

- Card Game Interface: `IDataBaseCardStorage.java`, whose public API returns
  `EntityManagerFactory`.
- Card Game Interface DataBase Implementation: `DataBaseCardStorage.java`,
  nine entities, five embedded/composite-key classes, and nine JPA controllers.
- Simple-Server: `IDatabase.java` and `AbstractDatabase.java`. `SimpleDatabase`
  delegates JPA work to those abstractions only when a PU is configured.
- POMs for those same three modules: two declare EclipseLink 2.7.7, and all
  three declare `org.eclipse.persistence:javax.persistence:2.2.1`.
- Card Game Interface DataBase Implementation:
  `src/main/resources/META-INF/persistence.xml`.

Planning inspection of the POMs established that `Marauroa-Simple-Server` does
not depend on the card database implementation, and Card Game Extension depends
on the server rather than the reverse. The Simple OneJar therefore has no
checked-in card persistence unit to bootstrap. The actual packaged card-JPA
consumer is the separate card database library artifact; no new dependency will
be added to Simple-Server merely to create a packaging test target.

No direct JPA/EclipseLink use was found in Simple-Client, the other extensions,
or nested Marauroa. The existing complete baseline is **222 Java tests, zero
failures, zero errors, one skipped**, plus **five passing JavaScript tests**.

`DefaultCardGameTest` currently proves bootstrap, not substantive CRUD. Its
inner `DefaultCardGameImpl.initialized()` contains substantial CRUD assertions,
but that implementation is not registered as the discovered `ICardGame`
service. The only registered test method calls `initialize()`, whose
initialized guard makes the call largely idempotent. That green test must not
be treated as existing CRUD or old-data coverage.

## Approaches

### 1. Coordinated direct migration (selected)

Update dependencies, Java API imports, persistence XML, and standard JPA JDBC
property names together. Preserve entity mappings and application logic. Add
real old-schema and CRUD integration coverage in isolated test databases.

This is one coherent migration, avoids compatibility shims, and matches the
EclipseLink 5 provider registration. Its cost is a coordinated JVM-wide API
change, including public APIs that downstream consumers must rebuild against.

### 2. Staged EclipseLink 3 migration

Move through an older Jakarta-capable EclipseLink release before 5.0.2. This
could divide API issues from new-provider behavior, but adds another migration
and leaves the requested upgrade unfinished. The direct path already has a
clear namespace diagnosis and a manageable 27-file source surface.

### 3. Bytecode/dependency dual-namespace compatibility

Transform annotations or retain both JPA APIs with wrappers/transformers. This
would complicate packaging, debugging, and public API semantics without
removing the underlying persistence risk. It is rejected.

The owner selected direct migration with preservation staged before removal,
rather than switching versions first and hoping existing tests expose problems.

## Goals and non-goals

### Goals

- Run the card persistence implementation with EclipseLink 5.0.2 on Java 21.
- Use a consistent Jakarta Persistence 3.2 API/provider/descriptor stack.
- Preserve table and column names, relationships, embedded/composite IDs,
  required byte-array LOB values, and JPQL/native query behavior.
- Preserve the shared `card_id` generator table, its `tablename` and `last_id`
  columns, and allocation size 1.
- Read and extend controlled legacy schema/data fixtures without changing
  their meaning or losing existing records.
- Preserve existing persistence-unit names, JDBC paths, configuration keys'
  purposes, and Simple's default JDBC path when no PU is configured.
- Verify the actual provider, entities, and generated artifacts rather than
  replacing persistence behavior with mocks.

### Non-goals and exclusions

- No Marauroa fork H2 migration or change to the fork's tested H2 behavior.
- No unrelated H2 version change in the parent reactor.
- No arbitrary database schema/data migration. If EclipseLink 5.0.2 requires
  one to preserve existing records, **stop and request separate approval**.
- No conversion of `javax.xml.bind` merely because JPA is changing. JAXB API
  compatibility is a separate concern; do not mix in a broad XML migration.
- No second persistence framework, macro-generated persistence wrapper layer,
  repository-wide Jakarta sweep, or broad server/domain-model rewrite.
- No new default `SimplePU` descriptor or new default JPA selection. The
  checked-in card descriptor does not establish compatibility for arbitrary
  externally supplied Simple PU configurations.
- No new Card Game Interface DataBase Implementation dependency in
  Simple-Server or new bundled card-JPA deployment solely for verification.
  Preserve the existing Simple OneJar dependency composition and entry point.
- No changes to production database files, local `server.ini`, the nested
  Marauroa Gitlink, security work, or unrelated dependencies.
- No automatic Maven dependency-update goal execution.

## Proposed implementation

### 1. Coherent dependency graph

In the three affected module POMs:

- Replace EclipseLink 2.7.7 with `org.eclipse.persistence:eclipselink:5.0.2`.
- Replace `org.eclipse.persistence:javax.persistence:2.2.1` with
  `jakarta.persistence:jakarta.persistence-api:3.2.0`.
- Inspect the resolved graph in all three modules; confirm no old Javax JPA API
  remains through the changed persistence stack.
- Retain the existing H2 driver and other unrelated dependencies.

Do not rename the provider implementation class:
`org.eclipse.persistence.jpa.PersistenceProvider` remains correct in 5.0.2.
The vendor's minimum Java requirement is 17, so Java 21 is supported.

### 2. Java namespace migration

Change only the scoped `javax.persistence` API/annotation imports and type
references to `jakarta.persistence` in the 27 affected production files. This
includes `Entity`, ID/embeddable annotations, relationship annotations,
`TableGenerator`, `EntityManagerFactory`, `EntityManager`, `EntityTransaction`,
`Persistence`, and `Query` where used.

Keep entity/table/column names, named queries, native SQL, transaction
boundaries, controller operations, PU-selection logic, and factory lifecycle
semantics unchanged. In particular, `AbstractDatabase`'s optional PU bootstrap
and `DataBaseCardStorage`'s property-override bootstrap should keep their
current control flow. Existing `eclipselink.*` implementation properties are
not mechanically renamed.

**Compatibility consequence:** changing public `EntityManagerFactory` and
`EntityManager` types from `javax` to `jakarta` is a source and binary API
change. Downstream clients/extensions that expose or import those types must
be rebuilt against Jakarta. Application-supplied `persistence.xml`/`orm.xml`
and JPA JDBC override maps must also be migrated by their owners. No transparent
old-Javax compatibility is promised. Ordinary binaries, entry-point names, the
default non-JPA Simple JDBC route, and local game/version behavior remain intact.

### 3. Persistence descriptor migration

Use the published Jakarta Persistence 3.2 root declaration:

```xml
xmlns="https://jakarta.ee/xml/ns/persistence"
xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
xsi:schemaLocation="https://jakarta.ee/xml/ns/persistence https://jakarta.ee/xml/ns/persistence/persistence_3_2.xsd"
version="3.2"
```

Convert **all eight** standard JDBC property names in the descriptor—URL,
driver, user, and password in each of its two PUs—from
`javax.persistence.jdbc.*` to `jakarta.persistence.jdbc.*`. Preserve their
values, transaction types, provider class, H2 platform, logging classes/settings,
and DDL modes. Preserve both PU names exactly:

- `Card_Game_InterfacePU`
- `Card_Game_Interface_TestPU`

The production descriptor's existing relative H2 paths must not be rewritten
for test convenience. Tests explicitly override their JDBC URL or working
directory to obtain isolation.

Reference:
https://jakarta.ee/xml/ns/persistence/persistence_3_2.xsd

## Compatibility and test strategy

Use Java 21, Maven, and the existing JUnit 4 setup. Do not add a new test
framework, fake persistence provider, mocked entity manager, or in-memory fake
that bypasses real provider discovery.

### A. Create a genuine legacy fixture before switching the implementation

On a clean production base, use the existing working **EclipseLink 2.7.7**
model/provider and card H2 **2.2.220** to create a fresh H2 database in a
build/test temporary directory. Seed deterministic synthetic data through the
real entities/controllers. Include representative card and set records, an
attribute/collection relationship, a composite-key join record, required LOB
bytes, and a nonzero shared-generator row.

Export the resulting schema/data as a controlled test fixture and record its
provenance: generated by the old provider/model, not copied from a real user
database and not an invented expected schema. Keep it small and free of user
or production data. Validate that the baseline exporter/reimport itself works
before using it to judge the upgrade.

### B. Add meaningful integration coverage first

Write focused tests against the real storage/bootstrap methods and real
controllers. Run every new test first in its relevant un-migrated/red state
and record the failure with its actual stack trace/report. Do not count an
existing idempotent initialization test as CRUD proof, and do not merely
activate the dormant inner CRUD service globally without diagnosing its
baseline behavior.

Coverage must demonstrate:

1. A fresh, isolated Test PU is discovered and initialized by the actual
   EclipseLink provider, including at least one real persisted entity.
2. Card and set CRUD round trips retain identity and field values after
   rereading through a new entity manager.
3. Generated IDs remain stable and nonzero, and subsequent allocations use the
   existing shared `card_id` table/columns and allocation-size-1 behavior.
4. Composite-key relationships and `card_set_has_card` membership survive
   persistence and retrieval; related dynamic/named queries return the expected
   records. A representative native query path is also exercised.
5. Required LOB bytes round-trip exactly.
6. Update and removal behavior of newly created test records remains correct.
7. The controlled legacy fixture can be read and extended with the migrated
   mappings, while its original values, relationships, IDs, and generator state
   remain intact.

For legacy verification, use a fresh disposable database imported from the
fixture and an explicit test URL/override. First read it without destructive
DDL. Then verify the preserved application's documented `create-or-extend-tables`
mode only on an isolated copy, checking the mapped schema and original records
for incompatibilities. Do not execute destructive/drop modes on any real user
file. A successful test proves the supplied controlled fixture, not every
possible unseen external schema.

Every test closes entity managers/factories and cleans up its own temporary
files. No test uses the main card-manager database path as its working data
store. Fixtures and cleanup must be safe on repeated local runs and CI.

### C. Migrate coherently, then verify provider behavior

Apply the namespace, dependency, and XML changes in one logical migration
rather than leaving a mixed old/new provider bootstrap. Run focused clean
tests and inspect failures at their actual component/provider boundary before
proposing any further fix.

Repository searches must confirm no unconverted `javax.persistence` usage in
the affected production stack. Inspect the built card module's persistence
descriptor and the resolved EclipseLink provider JAR's service entry;
dependency reports must show the intended API and provider versions.

### D. Package and full-suite verification

Build the actual Card Game Interface DataBase Implementation JAR and exercise
its packaged `persistence.xml` and entity metadata with the resolved real
EclipseLink 5 provider in an isolated working directory with the card Test PU.
Use existing public `jakarta.persistence.Persistence` bootstrap APIs and
JDK/test-only classloader scaffolding; do not add production CLI/configuration
options merely to make testing convenient. If resource handling requires a
production compatibility fix, diagnose it separately and keep it narrowly
scoped and test-proven; do not replace the packaging/classloading architecture
as part of the namespace sweep.

Build the unchanged Simple OneJar and verify its dependency composition has
not gained the card database implementation. Its no-PU JDBC behavior is covered
by the existing server/system regression suite. Do **not** claim that this
package runs the card Test PU or proves arbitrary external Simple PU/provider
configurations: neither is present in the current dependency graph. The parent
reactor includes `../marauroa`, so one clean serial parent invocation includes
the nested Java and JavaScript suites; no second competing reactor is needed.

Run the complete parent reactor **serially**, cleanly, on the documented
Java 21/Maven environment after all focused checks pass. Do not run concurrent
reactor suites because existing client tests bind fixed ports. Include the
unchanged JavaScript suite. Report the fresh suite/test totals from report files;
222 Java tests is the baseline, not an assumed final total.

Do not claim full browser gameplay or arbitrary external PU acceptance from
these tests. Leave the fork's default H2/JDBC behavior and previously documented
package limitations clearly separated from this card-JPA verification. Any
remaining scope or runtime boundary must be stated explicitly in the final
verification/PR description.

## Stop conditions and review

Stop and return with evidence rather than silently proceeding if:

- Existing rows or relationships require conversion or lossy behavior changes.
- The provider requires new schema/columns or a destructive DDL operation to
  service the legacy fixture.
- A public-data-provider configuration change would be forced onto Simple's
  default JDBC users.
- Packaged-resource incompatibility requires an architectural rewrite.

Unresolved implementation failures must retain their failing test/report. A
provider version bump, successful compilation, or an empty-database bootstrap
is not migration acceptance.

After the approved design, write an implementation plan. Apply changes with
red/green evidence, run focused and complete verification, and independently
review the resulting diff. Publishing, PR creation, merging, and any release
version decision remain separate owner choices; no force-push, history rewrite,
or upstream `arianne/marauroa` operation is authorized by this design.

## Builder latitude

The builder may choose exact helper/test class names, fixture export mechanics,
and the least-invasive way to exercise the packaged artifact through existing
public APIs. The builder may adjust dependency declarations if the resolved
EclipseLink 5.0.2 graph demonstrates a concrete reason, documenting that reason
rather than introducing a second API/provider line. Mapping names, fixture
provenance, legacy-read tests, isolated data files, and the stop conditions are
not discretionary.
