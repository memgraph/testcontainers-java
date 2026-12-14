# Memgraph Module

This module helps to run [Memgraph](https://memgraph.com/), a graph database that speaks the Bolt protocol and Cypher,
using Testcontainers.

It supports the official images `memgraph/memgraph` and `memgraph/memgraph-mage` (Memgraph with the MAGE graph
algorithm library). The module is tested with Memgraph 3.15.

## Usage example

You can start a Memgraph container instance from any Java application by using:

<!--codeinclude-->
[Memgraph container](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:container
<!--/codeinclude-->

Connect with any Bolt driver to `memgraph.getBoltUrl()`. The container is ready when `start()` returns: the module
waits until Memgraph answers a query with the configured credentials. If Memgraph exits during startup, for example
on an unknown flag, `start()` fails; the container log shows the reason.

## Additional features

### Authentication

Without authentication, Memgraph accepts any credentials. To create a user that every connection must use
(Memgraph refuses user names with spaces or quotes):

<!--codeinclude-->
[Authentication](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withAuth
<!--/codeinclude-->

### Configuration flags

`withConfig(name, value)` appends `--name=value` to the container command. When a flag is set twice, Memgraph uses
the last value. `bolt-port` cannot be changed:

<!--codeinclude-->
[Configuration flags](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withConfig
<!--/codeinclude-->

### Init scripts

Cypher scripts run after the container starts and before `start()` returns, in the given order. Each query ends with
a semicolon. The first failing query fails the start; queries before it stay committed. `withInitScript` and
`withInitScripts` replace scripts set earlier. A reused container does not run the scripts again:

<!--codeinclude-->
[Init scripts](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withInitScripts
<!--/codeinclude-->

### Enterprise license

Enterprise features need a license key and the organization name it was issued to:

<!--codeinclude-->
[Enterprise license](../../../modules/memgraph/src/test/java/org/testcontainers/memgraph/MemgraphContainerTest.java) inside_block:withEnterpriseLicense
<!--/codeinclude-->

## Adding this module to your project dependencies

Memgraph publishes this module as `org.memgraph:testcontainers-memgraph`. It does not bring Testcontainers with it:
add it next to the `org.testcontainers:testcontainers` version you already use (tested with 2.0.x).

=== "Gradle"
    ```groovy
    testImplementation "org.testcontainers:testcontainers:{{latest_version}}"
    testImplementation "org.memgraph:testcontainers-memgraph:0.1.0"
    ```

=== "Maven"
    ```xml
    <dependency>
        <groupId>org.testcontainers</groupId>
        <artifactId>testcontainers</artifactId>
        <version>{{latest_version}}</version>
        <scope>test</scope>
    </dependency>
    <dependency>
        <groupId>org.memgraph</groupId>
        <artifactId>testcontainers-memgraph</artifactId>
        <version>0.1.0</version>
        <scope>test</scope>
    </dependency>
    ```

!!! hint
    Add the [Neo4j Java driver](https://github.com/neo4j/neo4j-java-driver) or another Bolt driver to connect to
    Memgraph.
