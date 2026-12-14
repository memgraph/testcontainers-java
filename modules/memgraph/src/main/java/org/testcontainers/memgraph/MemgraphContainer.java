package org.testcontainers.memgraph;

import com.github.dockerjava.api.command.InspectContainerResponse;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.ContainerLaunchException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.AbstractWaitStrategy;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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

    // The image's mgconsole reads Cypher from stdin; credentials and the file path are passed as argv, not parsed.
    private static final String MGCONSOLE_FROM_FILE = "mgconsole --username=\"$1\" --password=\"$2\" < \"$3\"";

    private static final String MGCONSOLE_PING = "echo 'RETURN 1;' | mgconsole --username=\"$1\" --password=\"$2\"";

    private final List<InitScript> initScripts = new ArrayList<>();

    private String username;

    private String password;

    public MemgraphContainer(String dockerImageName) {
        this(DockerImageName.parse(dockerImageName));
    }

    public MemgraphContainer(DockerImageName dockerImageName) {
        super(dockerImageName);
        dockerImageName.assertCompatibleWith(DEFAULT_IMAGE_NAME, MAGE_IMAGE_NAME);

        addExposedPort(BOLT_PORT);
        waitingFor(new BoltQueryWaitStrategy().withStartupTimeout(Duration.ofMinutes(2)));
    }

    @Override
    protected void configure() {
        // Copied at creation, so the scripts are part of the reuse hash; 0644 because the image user is not root.
        for (int i = 0; i < initScripts.size(); i++) {
            withCopyToContainer(Transferable.of(initScripts.get(i).content, 0644), initScriptPath(i));
        }
    }

    @Override
    protected void containerIsStarted(InspectContainerResponse containerInfo, boolean reused) {
        if (reused) {
            // A reused container already holds the scripts' data.
            return;
        }
        for (int i = 0; i < initScripts.size(); i++) {
            Container.ExecResult result = mgconsole(MGCONSOLE_FROM_FILE, initScriptPath(i));
            if (result.getExitCode() != 0) {
                throw new ContainerLaunchException(
                    String.format(
                        "Init script %s failed with exit code %d: %s %s",
                        initScripts.get(i).name,
                        result.getExitCode(),
                        result.getStderr().trim(),
                        result.getStdout().trim()
                    )
                );
            }
        }
    }

    private Container.ExecResult mgconsole(String command, String file) {
        try {
            return execInContainer(
                "sh",
                "-c",
                command,
                "sh",
                username == null ? "" : username,
                password == null ? "" : password,
                file
            );
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ContainerLaunchException("Interrupted while running mgconsole", e);
        }
    }

    private static String initScriptPath(int index) {
        return INIT_SCRIPT_DIRECTORY + index + ".cypherl";
    }

    /**
     * Creates a user at startup; every Bolt connection must then authenticate as this user.
     * Without this call, Memgraph accepts any credentials. Memgraph refuses user names with spaces or quotes and
     * exits, so {@link #start()} fails.
     *
     * @param username the user name
     * @param password the password
     * @return this container
     */
    public MemgraphContainer withAuth(String username, String password) {
        requireNonEmpty(username, "username");
        requireNonEmpty(password, "password");
        this.username = username;
        this.password = password;
        withEnv("MEMGRAPH_USER", username);
        withEnv("MEMGRAPH_PASSWORD", password);
        return this;
    }

    /**
     * Passes a Memgraph Enterprise license to the container. Memgraph validates the key against the organization name.
     *
     * @param licenseKey the license key
     * @param organizationName the organization the license is issued to
     * @return this container
     */
    public MemgraphContainer withEnterpriseLicense(String licenseKey, String organizationName) {
        requireNonEmpty(licenseKey, "licenseKey");
        requireNonEmpty(organizationName, "organizationName");
        withEnv("MEMGRAPH_ENTERPRISE_LICENSE", licenseKey);
        withEnv("MEMGRAPH_ORGANIZATION_NAME", organizationName);
        return this;
    }

    /**
     * Appends the Memgraph flag {@code --name=value} to the container command. When a flag is set twice, Memgraph uses
     * the last value. The module connects on port 7687, so {@code bolt-port} cannot be changed.
     *
     * @param name the flag name without leading dashes, for example {@code storage-properties-on-edges}
     * @param value the flag value
     * @return this container
     */
    public MemgraphContainer withConfig(String name, String value) {
        requireNonEmpty(name, "name");
        if (name.startsWith("-")) {
            throw new IllegalArgumentException("Flag name must not start with '-': " + name);
        }
        if (name.replace('_', '-').equals("bolt-port")) {
            throw new IllegalArgumentException("bolt-port cannot be changed: the module connects on port 7687");
        }
        if (value == null) {
            throw new IllegalArgumentException("Value of flag " + name + " must not be null");
        }
        List<String> command = new ArrayList<>(Arrays.asList(getCommandParts()));
        command.add("--" + name + "=" + value);
        setCommand(command.toArray(new String[0]));
        return this;
    }

    /**
     * Runs a Cypher script after the container starts and before {@link #start()} returns. Replaces scripts set
     * earlier. See {@link #withInitScripts(MountableFile...)}.
     *
     * @param script the script, for example {@code MountableFile.forClasspathResource("init.cypherl")}
     * @return this container
     */
    public MemgraphContainer withInitScript(MountableFile script) {
        return withInitScripts(script);
    }

    /**
     * Runs Cypher scripts in the given order after the container starts and before {@link #start()} returns. Replaces
     * scripts set earlier. Each query ends with a semicolon. The first failing query fails the start; queries before
     * it stay committed. A reused container does not run the scripts again.
     *
     * @param scripts the scripts
     * @return this container
     */
    public MemgraphContainer withInitScripts(MountableFile... scripts) {
        List<InitScript> loaded = new ArrayList<>();
        for (MountableFile script : scripts) {
            loaded.add(InitScript.load(script));
        }
        initScripts.clear();
        initScripts.addAll(loaded);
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

    private static String requireNonEmpty(String value, String name) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be null or empty");
        }
        return value;
    }

    private static final class InitScript {

        private final String name;

        private final byte[] content;

        private InitScript(String name, byte[] content) {
            this.name = name;
            this.content = content;
        }

        static InitScript load(MountableFile script) {
            String path = script.getResolvedPath();
            byte[] content;
            try {
                content = Files.readAllBytes(Paths.get(path));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read init script " + path, e);
            }
            // mgconsole silently skips a final query that has no semicolon.
            String text = new String(content, StandardCharsets.UTF_8).trim();
            if (!text.isEmpty() && !text.endsWith(";")) {
                throw new IllegalArgumentException("The last query of init script " + path + " must end with ';'");
            }
            return new InitScript(path, content);
        }
    }

    /**
     * Waits until Memgraph answers {@code RETURN 1} inside the container with the configured credentials. Fails at
     * once when the container stops, for example on an unknown flag or a refused user name.
     */
    private final class BoltQueryWaitStrategy extends AbstractWaitStrategy {

        @Override
        protected void waitUntilReady() {
            long deadline = System.nanoTime() + startupTimeout.toNanos();
            while (System.nanoTime() < deadline) {
                if (!waitStrategyTarget.isRunning()) {
                    throw new ContainerLaunchException(
                        "Memgraph exited during startup; see the container log for the reason"
                    );
                }
                if (mgconsole(MGCONSOLE_PING, "").getExitCode() == 0) {
                    return;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ContainerLaunchException("Interrupted while waiting for Memgraph", e);
                }
            }
            throw new ContainerLaunchException(
                String.format("Memgraph did not answer a query within %d seconds", startupTimeout.getSeconds())
            );
        }
    }
}
