# EclipseLink 2.7.7 legacy card database fixture

`eclipselink-2.7.7.sql` is the unedited UTF-8 output of JDBC `Statement.executeQuery("SCRIPT")` against an isolated H2 2.2.220 file database. The schema and data were produced by EclipseLink **2.7.7** (`2.7.7.v20200504-69f2c2b80d`) and the actual generated JPA controllers in this repository.

## Provenance

- Source-base revision: `53788bfa2447eec07e5a6eb1ed7b12f81847f763` (`feat/eclipselink-jakarta`)
- Persistence unit: `Card_Game_InterfacePU`, with only its JDBC URL and `drop-and-create-tables` DDL mode overridden
- Provider/model: the nine existing `javax.persistence` entities, with no production Java, XML, or POM edits
- Runtime: Eclipse Adoptium Java **21.0.13.1**
- Database: H2 **2.2.220**
- Generated: **2026-12-13T22:48:34Z**
- SHA-256: `891c6c062c82a000918c2738141224e75b967a2f0dd30dbcabe386ffcc39f46c`
- Size: 7,251 bytes

The old provider's bundled ASM metadata reader rejects Java 21 and Java 17 classfiles (`Unsupported class file major version 65` and `61`). After preserving those failures, generation used identical source and dependencies compiled temporarily with `-Dmaven.compiler.release=11`, still running on Java 21 and with `eclipselink.weaving=false` on the exporter JVM command line. No generated SQL, mappings, or provider artifacts were edited. Java 11-bytecode classes were used for generation only; the retained verification build restores the normal Java 21 compilation.

The isolated JDBC URL also uses H2's `NON_KEYWORDS=VALUE` setting because H2 2.2.220 otherwise rejects EclipseLink's unquoted SELECT of the existing `card_has_card_attribute.value` mapping with error 42001. The same setting is used by the fixture importer. This does not change the exported mapping, column type, or relationship shape.

The one-time exporter was run with a fresh database below this module's `target/legacy-fixture-generation-*` directory and was deleted after capture. The source base remains Java 21; recompiling with release 11 is only a documented workaround for old EclipseLink's bytecode reader, not an application change.

## Explicit synthetic record

- `Game.name`: `Legacy Game`
- `CardType.name`: `legacy-type`
- `CardSet`: `Legacy Set`, abbreviation `LEGACY`, released `java.util.Date(0L)` (1969-12-31 18:00:00 in the America/Chicago generation timezone)
- `Card`: `Legacy Card`, external ID `LEGACY-EXT-1`, text bytes `{0, 1, 2, 127, -128, -1, 0}` (SQL hex `0001027f80ff00`)
- `CardAttribute.name`: `legacy-attribute`
- `CardHasCardAttribute.value`: `legacy-value`
- `CardCollectionType.name`: `legacy-collection-type`
- `CardCollection.name`: `Legacy Collection`
- `CardCollectionHasCard.amount`: `3`
- All generated identifiers were assigned by the actual `card_id` table generators; the card's two generated key parts are both `1` in this isolated database. `CardSet.cardList` is the owning side used to create `card_set_has_card`.

The importer uses the isolated `root` / `card_manager` credentials from the selected main persistence-unit configuration. Password hashes in this file belong only to the synthetic database exported above.

**No real user database, production `card_manager` file, Deck-Manager data, local `server.ini`, or other real user file was read.** All H2 input/output was confined to newly created module-target or JUnit `TemporaryFolder` scratch directories.
