# Memgraph Module

This module helps to run [Memgraph](https://memgraph.com/), a graph database that speaks the Bolt protocol and Cypher,
using Testcontainers.

It supports the official images `memgraph/memgraph` and `memgraph/memgraph-mage` (Memgraph with the MAGE graph
algorithm library), version 3.15 or newer.

## Usage example

You can start a Memgraph container instance from any Java application by using:

<!--codeinclude-->
[Memgraph container](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:container
<!--/codeinclude-->

Connect with any Bolt driver, for example the Neo4j Java driver, to `memgraph.getBoltUrl()`. The container is ready
when `start()` returns: Memgraph opens the Bolt port only after it has loaded its data and query modules.

## Additional features

### Authentication

Without authentication, Memgraph accepts any credentials. To create a user that every connection must use:

<!--codeinclude-->
[Authentication](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withAuth
<!--/codeinclude-->

### Configuration flags

Memgraph flags are set with `withConfig(name, value)` and passed as `--name=value`:

<!--codeinclude-->
[Configuration flags](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withConfig
<!--/codeinclude-->

### Init scripts

Cypher scripts (one query per line, each ending with a semicolon) run after the container starts and before
`start()` returns, in the order they were added. A failing query fails the start:

<!--codeinclude-->
[Init scripts](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withInitScript
<!--/codeinclude-->

### Enterprise license

Enterprise features need a license key and the organization name it was issued to:

<!--codeinclude-->
[Enterprise license](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withEnterpriseLicense
<!--/codeinclude-->

## Adding this module to your project dependencies

Add the following dependency to your `pom.xml`/`build.gradle` file:

=== "Gradle"
    ```groovy
    testImplementation "org.testcontainers:testcontainers-memgraph:{{latest_version}}"
    ```

=== "Maven"
    ```xml
    <dependency>
        <groupId>org.testcontainers</groupId>
        <artifactId>testcontainers-memgraph</artifactId>
        <version>{{latest_version}}</version>
        <scope>test</scope>
    </dependency>
    ```

!!! hint
    Add the [Neo4j Java driver](https://github.com/neo4j/neo4j-java-driver) or another Bolt driver to connect to
    Memgraph.
