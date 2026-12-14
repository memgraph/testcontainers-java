package org.testcontainers.memgraph;

import com.github.dockerjava.api.command.InspectContainerResponse;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.ContainerLaunchException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Testcontainers implementation for Memgraph.
 * <p>
 * Supported images: {@code memgraph/memgraph}, {@code memgraph/memgraph-mage}
 * <p>
 * Exposed ports:
 * <ul>
 *     <li>Bolt: 7687</li>
 * </ul>
 */
public class MemgraphContainer extends GenericContainer<MemgraphContainer> {

    private static final DockerImageName DEFAULT_IMAGE_NAME = DockerImageName.parse("memgraph/memgraph");

    private static final DockerImageName MAGE_IMAGE_NAME = DockerImageName.parse("memgraph/memgraph-mage");

    private static final int BOLT_PORT = 7687;

    private static final String INIT_SCRIPT_DIRECTORY = "/tmp/testcontainers-init/";

    private final Map<String, String> config = new LinkedHashMap<>();

    private final List<MountableFile> initScripts = new ArrayList<>();

    private String username;

    private String password;

    public MemgraphContainer(String dockerImageName) {
        this(DockerImageName.parse(dockerImageName));
    }

    public MemgraphContainer(DockerImageName dockerImageName) {
        super(dockerImageName);
        dockerImageName.assertCompatibleWith(DEFAULT_IMAGE_NAME, MAGE_IMAGE_NAME);

        addExposedPort(BOLT_PORT);
        // Memgraph binds Bolt only after recovery and query module loading, so a listening port means ready.
        waitingFor(Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(60)));
    }

    @Override
    protected void configure() {
        if (!config.isEmpty()) {
            List<String> command = new ArrayList<>();
            config.forEach((flag, value) -> command.add("--" + flag + "=" + value));
            setCommand(command.toArray(new String[0]));
        }
    }

    @Override
    protected void containerIsStarted(InspectContainerResponse containerInfo) {
        for (int i = 0; i < initScripts.size(); i++) {
            runInitScript(initScripts.get(i), INIT_SCRIPT_DIRECTORY + i + ".cypherl");
        }
    }

    private void runInitScript(MountableFile script, String containerPath) {
        copyFileToContainer(script, containerPath);
        try {
            Container.ExecResult result = execInContainer(
                "sh",
                "-c",
                "mgconsole --username=\"$1\" --password=\"$2\" < \"$3\"",
                "sh",
                username == null ? "" : username,
                password == null ? "" : password,
                containerPath
            );
            if (result.getExitCode() != 0) {
                throw new ContainerLaunchException(
                    String.format(
                        "Init script %s failed with exit code %d: %s",
                        script.getFilesystemPath(),
                        result.getExitCode(),
                        result.getStderr().trim()
                    )
                );
            }
        } catch (IOException e) {
            throw new ContainerLaunchException("Could not run init script " + script.getFilesystemPath(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ContainerLaunchException(
                "Interrupted while running init script " + script.getFilesystemPath(),
                e
            );
        }
    }

    /**
     * Creates a user at startup; every Bolt connection must then authenticate as this user.
     * Without this call, Memgraph accepts any credentials.
     *
     * @param username the user name
     * @param password the password
     * @return this container
     */
    public MemgraphContainer withAuth(String username, String password) {
        this.username = username;
        this.password = password;
        withEnv("MEMGRAPH_USER", username);
        withEnv("MEMGRAPH_PASSWORD", password);
        return this;
    }

    /**
     * Passes a Memgraph Enterprise license to the container.
     *
     * @param licenseKey the license key
     * @param organizationName the organization the license is issued to
     * @return this container
     */
    public MemgraphContainer withEnterpriseLicense(String licenseKey, String organizationName) {
        withEnv("MEMGRAPH_ENTERPRISE_LICENSE", licenseKey);
        withEnv("MEMGRAPH_ORGANIZATION_NAME", organizationName);
        return this;
    }

    /**
     * Sets a Memgraph configuration flag, passed as {@code --name=value}. A later call for the same flag replaces the
     * value. Setting any flag replaces a command set with {@link #withCommand(String...)}.
     *
     * @param name the flag name without leading dashes, for example {@code storage-properties-on-edges}
     * @param value the flag value
     * @return this container
     */
    public MemgraphContainer withConfig(String name, String value) {
        config.put(name, value);
        return this;
    }

    /**
     * Runs a Cypher script after the container starts and before {@link #start()} returns. The file holds one query
     * per line, each ending with a semicolon. Scripts run in the order of the calls; the first failing query fails
     * the start.
     *
     * @param script the script, for example {@code MountableFile.forClasspathResource("init.cypherl")}
     * @return this container
     */
    public MemgraphContainer withInitScript(MountableFile script) {
        initScripts.add(script);
        return this;
    }

    /**
     * @return the Bolt URL, for example {@code bolt://localhost:32768}
     */
    public String getBoltUrl() {
        return String.format("bolt://%s:%d", getHost(), getMappedPort(BOLT_PORT));
    }

    /**
     * @return the user name set with {@link #withAuth(String, String)}, or {@code null} without authentication
     */
    public String getUsername() {
        return username;
    }

    /**
     * @return the password set with {@link #withAuth(String, String)}, or {@code null} without authentication
     */
    public String getPassword() {
        return password;
    }
}
