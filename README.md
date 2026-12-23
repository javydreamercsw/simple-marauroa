[![Codacy Badge](https://api.codacy.com/project/badge/Grade/cf8735baa170454a9007936c60a5d1d4)](https://www.codacy.com/app/javydreamercsw/simple-marauroa?utm_source=github.com&amp;utm_medium=referral&amp;utm_content=javydreamercsw/simple-marauroa&amp;utm_campaign=Badge_Grade)

## ⚠️ Breaking Change — groupId Migration

Starting with version `0.03.00-SNAPSHOT`, the Maven groupId has changed:

| | Before | After |
|---|---|---|
| **groupId** | `net.sourceforge.javydreamercsw` | `io.github.javydreamercsw` |

Update your dependencies accordingly:

```xml
<!-- Before -->
<dependency>
    <groupId>net.sourceforge.javydreamercsw</groupId>
    <artifactId>Marauroa-Simple-Client</artifactId>
    <version>0.03.00-SNAPSHOT</version>
</dependency>

<!-- After -->
<dependency>
    <groupId>io.github.javydreamercsw</groupId>
    <artifactId>Marauroa-Simple-Client</artifactId>
    <version>0.03.00-SNAPSHOT</version>
</dependency>
```

Artifacts under the old groupId will no longer be published.

# README #

Simple Marauroa is a configurable server based on Marauroa. It provides a basic functionality for chat and exposes methods and interfaces in order to expand it as needed.

### What is this repository for? ###

* Simple Marauroa
* 0.03.00

### How do I get set up? ###

* Any IDE that supports Maven projects should be able to work with this project.

### Contribution guidelines ###

* Any help is more than welcomed!
