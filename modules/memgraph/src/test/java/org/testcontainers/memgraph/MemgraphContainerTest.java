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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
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
    void passesShellMetacharactersInThePasswordToInitScripts() {
        String password = "p a$s\"w\\o'rd`id` $HOME";
        try (
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withAuth("memgraph", password)
                .withInitScript(MountableFile.forClasspathResource("init/01-create.cypherl"))
        ) {
            memgraph.start();

            assertThat(
                query(memgraph.getBoltUrl(), AuthTokens.basic("memgraph", password), "MATCH (p:Person) RETURN p")
            )
                .hasSize(1);
        }
    }

    @Test
    void rejectsEmptyCredentialsAndLicenseValues() {
        MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE);

        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withAuth("memgraph", null));
        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withAuth("", "s3cret"));
        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withEnterpriseLicense("key", null));
        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withEnterpriseLicense("", "org"));
        assertThat(memgraph.getEnvMap()).doesNotContainKeys("MEMGRAPH_USER", "MEMGRAPH_ENTERPRISE_LICENSE");
    }

    @Test
    void failsToStartWhenMemgraphExits() {
        try (MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE).withAuth("us er", "s3cret")) {
            assertThatThrownBy(memgraph::start)
                .isInstanceOf(ContainerLaunchException.class)
                .rootCause()
                .hasMessageContaining("Memgraph exited during startup");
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
    void keepsTheCommandAndUsesTheLastValueOfAFlag() {
        try (
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withCommand("--log-level=INFO")
                .withConfig("query-execution-timeout-sec", "7")
                .withConfig("query-execution-timeout-sec", "42")
        ) {
            memgraph.start();

            assertThat(configValue(memgraph, "log_level")).isEqualTo("INFO");
            assertThat(configValue(memgraph, "query_execution_timeout_sec")).isEqualTo("42");
        }
    }

    @Test
    void rejectsFlagsTheModuleCannotUse() {
        MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE);

        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withConfig("--log-level", "TRACE"));
        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withConfig("bolt-port", "7688"));
        assertThatIllegalArgumentException().isThrownBy(() -> memgraph.withConfig("log-level", null));
        assertThat(memgraph.getCommandParts()).isEmpty();
    }

    @Test
    void runsInitScriptsInOrderBeforeStartReturns() {
        try (
            // withInitScripts {
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withAuth("memgraph", "s3cret")
                .withInitScripts(
                    MountableFile.forClasspathResource("init/01-create.cypherl"),
                    MountableFile.forClasspathResource("init/02-update.cypherl")
                )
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
    void withInitScriptReplacesEarlierScripts() {
        try (
            MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
                .withInitScript(MountableFile.forClasspathResource("init/broken.cypherl"))
                .withInitScript(MountableFile.forClasspathResource("init/01-create.cypherl"))
        ) {
            memgraph.start();

            assertThat(query(memgraph.getBoltUrl(), AuthTokens.none(), "MATCH (p:Person) RETURN p")).hasSize(1);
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
    void rejectsAScriptWhoseLastQueryLacksASemicolon() {
        MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE);

        MountableFile script = MountableFile.forClasspathResource("init/missing-semicolon.cypherl");

        assertThatIllegalArgumentException()
            .isThrownBy(() -> {
                memgraph.withInitScript(script);
            })
            .withMessageContaining("must end with ';'");
    }

    @Test
    void skipsInitScriptsOnAReusedContainer() {
        MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE)
            .withInitScript(MountableFile.forClasspathResource("init/01-create.cypherl"));

        // The container is not running: running the scripts would fail, skipping them does not.
        assertThatCode(() -> memgraph.containerIsStarted(null, true)).doesNotThrowAnyException();
        assertThatThrownBy(() -> memgraph.containerIsStarted(null, false)).isNotNull();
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
    void setsTheLicenseEnvironment() {
        MemgraphContainer memgraph = new MemgraphContainer(MEMGRAPH_IMAGE).withEnterpriseLicense("key", "org");

        assertThat(memgraph.getEnvMap())
            .containsEntry("MEMGRAPH_ENTERPRISE_LICENSE", "key")
            .containsEntry("MEMGRAPH_ORGANIZATION_NAME", "org");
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
