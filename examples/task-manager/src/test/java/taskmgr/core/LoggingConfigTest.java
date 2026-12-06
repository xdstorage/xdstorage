package taskmgr.core;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The logging setup the application ships ({@code logback.xml}), loaded the way the application
 * loads it: the standard output belongs to the commands, so warnings go to the error stream and
 * everything to a file under the application's home — with one engine notice kept off the
 * terminal.
 */
class LoggingConfigTest {

    /** The engine logger that warns on every start about a field of its own. */
    private static final String SCANNER = "io.github.xdstorage.utils.XdStorageReflectionFieldScanner";

    /** What the engine 2.2.0 writes on every start — verbatim. */
    private static final String NOTICE = "Field 'prewarmChinkGate' of class io.github.xdstorage.btree.XdStorageBTree"
            + " has a getter 'getPrewarmChinkGate' but no matching setter 'setPrewarmChinkGate'"
            + " — the field is DROPPED from persistence (data loss on reload)!";

    @TempDir
    Path temp;

    @Test
    void theTerminalGetsTheWarningsAndTheFileEverything() throws IOException, JoranException {
        final LoggerContext context = configured();
        final Logger logger = context.getLogger(LoggingConfigTest.class);
        final PrintStream console = System.err;
        final ByteArrayOutputStream terminal = new ByteArrayOutputStream();
        final List<String> appenders = new ArrayList<>();
        try {
            assertTrue(complaints(context).isEmpty(), "logback complains about its configuration: "
                    + complaints(context));
            System.setErr(new PrintStream(terminal, true, StandardCharsets.UTF_8));

            logger.info("an engine checkpoint");
            logger.warn("the storage could not be opened");
            context.getLogger(SCANNER).warn(NOTICE);

            final Iterator<Appender<ILoggingEvent>> attached =
                    context.getLogger(Logger.ROOT_LOGGER_NAME).iteratorForAppenders();
            while (attached.hasNext()) {
                final Appender<ILoggingEvent> appender = attached.next();
                appenders.add(appender.getName() + " started=" + appender.isStarted());
            }
        } finally {
            System.setErr(console);
            context.stop();
        }

        final String seen = "seen: on the terminal <" + terminal.toString(StandardCharsets.UTF_8) + ">, in the file <"
                + Files.readString(temp.resolve("logs/task-manager.log")) + ">; the root appenders " + appenders
                + ", the logger at " + logger.getEffectiveLevel() + ", logback's complaints " + complaints(context);

        final String shown = terminal.toString(StandardCharsets.UTF_8);
        assertTrue(complaints(context).isEmpty(), () -> "logback complains while it logs: " + complaints(context));
        assertFalse(shown.contains("an engine checkpoint"), () -> "INFO stays off the terminal; " + seen);
        assertTrue(shown.contains("the storage could not be opened"), () -> seen);
        assertFalse(shown.contains("prewarmChinkGate"),
                () -> "the engine's own start-up notice is not a warning to the user; " + seen);

        final String logged = Files.readString(temp.resolve("logs/task-manager.log"));
        assertTrue(logged.contains("an engine checkpoint"), () -> seen);
        assertTrue(logged.contains("the storage could not be opened"), () -> seen);
        assertTrue(logged.contains(NOTICE), () -> "the notice stays in the file; " + seen);
    }

    /** What logback reported above INFO. */
    private static List<Status> complaints(final LoggerContext context) {
        final List<Status> complaints = new ArrayList<>();
        for (final Status status : context.getStatusManager().getCopyOfStatusList()) {
            if (status.getLevel() > Status.INFO) {
                complaints.add(status);
            }
        }
        return complaints;
    }

    /** {@code logback.xml} over a context of its own, its home folder pointed at the test's. */
    private LoggerContext configured() throws IOException, JoranException {
        final LoggerContext context = new LoggerContext();
        // what the automatic configuration does for the context it builds: a context made by hand
        // has no MDC adapter, and every appender would fail on it
        context.setMDCAdapter(MDC.getMDCAdapter());
        context.putProperty(TaskManager.HOME_ENV, temp.toString());
        final JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        try (InputStream xml = LoggingConfigTest.class.getResourceAsStream("/logback.xml")) {
            assertNotNull(xml, "logback.xml is on the classpath");
            configurator.doConfigure(xml);
        }
        return context;
    }
}
