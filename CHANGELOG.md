# Changelog

All notable changes to this project will be documented in this file.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.0.0/).

## [Unreleased]

### Breaking Changes

- **groupId renamed** from `net.sourceforge.javydreamercsw` to `io.github.javydreamercsw`.
  Any project depending on simple-marauroa artifacts must update its `<groupId>` and `<dependency>` references.
  This change takes effect starting with version `0.03.00-SNAPSHOT`.

### Changed

- Migrated artifact publishing from deprecated Sonatype OSSRH (`oss.sonatype.org`) to the new
  Sonatype Central Portal (`central.sonatype.com`).
- Added automated SNAPSHOT publishing via GitHub Actions on push to `release/*` branches.
- Upgraded `central-publishing-maven-plugin` to 0.12.0 (replaces `nexus-staging-maven-plugin` 1.6.8).
