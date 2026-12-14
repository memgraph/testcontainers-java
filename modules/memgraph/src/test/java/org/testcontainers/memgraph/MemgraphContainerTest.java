package org.testcontainers.memgraph;

import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthToken;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.testcontainers.containers.ContainerLaunchException;
import org.testcontainers.utility.MountableFile;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

class MemgraphContainerTest {

    private static final String MEMGRAPH_IMAGE = System.getProperty("memgraph.image", "memgraph/memgraph:3.15.0");

    private static final String MAGE_IMAGE = System.getProperty("memgraph.mage.image", "memgraph/memgraph-mage:3.15.0");

    @Test
    void runsAQuery() {
        try (
            // container {
            MemgraphContainer memgraph = new MemgraphContainer("memgraph/memgraph:3.15.0")
            // }
        ) {
            memgraph.start();

            assertThat(query(memgraph.getBoltUrl(), AuthTokens.none(), "RETURN 1 AS x").get(0).get("x").asLong())
                .isEqualTo(1);
        }
    }

    @Test
    void acceptsAnyCredentialsWithoutAuth() {
        try (MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)) {
            memgraph.start();

            assertThat(memgraph.getUsername()).isNull();
            assertThat(query(memgraph.getBoltUrl(), AuthTokens.basic("anyone", "anything"), "RETURN 1")).hasSize(1);
        }
    }

    @Test
    void requiresTheConfiguredUser() {
        try (
            // withAuth {
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE).withAuth("memgraph", "s3cret")
            // }
        ) {
            memgraph.start();

            AuthToken auth = AuthTokens.basic(memgraph.getUsername(), memgraph.getPassword());
            assertThat(query(memgraph.getBoltUrl(), auth, "RETURN 1")).hasSize(1);
            assertThatThrownBy(() -> query(memgraph.getBoltUrl(), AuthTokens.basic("memgraph", "wrong"), "RETURN 1"))
                .hasMessageContaining("Authentication failure");
            assertThatThrownBy(() -> query(memgraph.getBoltUrl(), AuthTokens.none(), "RETURN 1"))
                .hasMessageContaining("Authentication failure");
        }
    }

    @Test
    void passesConfigFlags() {
        try (
            // withConfig {
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withConfig("query-execution-timeout-sec", "42")
            // }
        ) {
            memgraph.start();

            assertThat(configValue(memgraph, "query_execution_timeout_sec")).isEqualTo("42");
        }
    }

    @Test
    void runsInitScriptsInOrderBeforeStartReturns() {
        try (
            // withInitScript {
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withAuth("memgraph", "s3cret")
                .withInitScript(MountableFile.forClasspathResource("init/01-create.cypherl"))
                .withInitScript(MountableFile.forClasspathResource("init/02-update.cypherl"))
            // }
        ) {
            memgraph.start();

            List<Record> rows = query(
                memgraph.getBoltUrl(),
                AuthTokens.basic("memgraph", "s3cret"),
                "MATCH (p:Person) RETURN p.name AS name, p.visits AS visits"
            );
            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).get("name").asString()).isEqualTo("Ada");
            assertThat(rows.get(0).get("visits").asLong()).isEqualTo(2);
        }
    }

    @Test
    void failsToStartOnABrokenInitScript() {
        try (
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withInitScript(MountableFile.forClasspathResource("init/broken.cypherl"))
        ) {
            assertThatThrownBy(memgraph::start)
                .isInstanceOf(ContainerLaunchException.class)
                .rootCause()
                .hasMessageContaining("broken.cypherl")
                .hasMessageContaining("THIS IS NOT CYPHER");
        }
    }

    @Test
    void startsTheMageImage() {
        try (MemgraphContainer memgraph = new MemgraphContainer(MAGE_IMAGE)) {
            memgraph.start();

            List<String> procedures = query(
                memgraph.getBoltUrl(),
                AuthTokens.none(),
                "CALL mg.procedures() YIELD name RETURN name"
            )
                .stream()
                .map(r -> r.get("name").asString())
                .collect(Collectors.toList());
            assertThat(procedures).contains("pagerank.get");
        }
    }

    @Test
    void appliesTheEnterpriseLicense() {
        String license = System.getenv("MEMGRAPH_ENTERPRISE_LICENSE");
        String organization = System.getenv("MEMGRAPH_ORGANIZATION_NAME");
        assumeThat(license).as("MEMGRAPH_ENTERPRISE_LICENSE is set").isNotBlank();
        try (
            // withEnterpriseLicense {
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withEnterpriseLicense(license, organization)
            // }
        ) {
            memgraph.start();

            List<Record> rows = query(memgraph.getBoltUrl(), AuthTokens.none(), "SHOW LICENSE INFO");
            String isValid = rows
                .stream()
                .filter(r -> r.get(0).asString().equals("is_valid"))
                .map(r -> String.valueOf(r.get(1).asObject()))
                .findFirst()
                .orElse("missing");
            assertThat(isValid).isEqualTo("true");
        }
    }

    @Test
    void rejectsAnIncompatibleImage() {
        assertThatThrownBy(() -> new MemgraphContainer("neo4j:5")).isInstanceOf(IllegalStateException.class);
    }

    private static String configValue(MemgraphContainer memgraph, String name) {
        return query(memgraph.getBoltUrl(), AuthTokens.none(), "SHOW CONFIG")
            .stream()
            .filter(r -> r.get("name").asString().equals(name))
            .map(r -> r.get("current_value").asString())
            .findFirst()
            .orElse(null);
    }

    private static List<Record> query(String boltUrl, AuthToken auth, String cypher) {
        try (Driver driver = GraphDatabase.driver(boltUrl, auth); Session session = driver.session()) {
            return session.run(cypher).list();
        }
    }
}
