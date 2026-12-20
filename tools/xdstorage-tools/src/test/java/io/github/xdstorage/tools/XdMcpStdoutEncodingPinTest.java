package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * MCPPROTO (docs/tasks/2.3.0/75), the stdio edge met in the field: the replies went out through
 * System.out, which follows the platform default charset. On a localized Windows under JDK 17
 * (before the UTF-8 default of JEP 400) that is cp1251, so every answer carrying a non-ASCII
 * character was not UTF-8 - the initialize answer with its em dashes and the tools/list texts
 * among them - and a client that decodes strictly could not pass the handshake. The requests
 * were read as UTF-8 all along. Pinned on the real process: a child server started with a
 * non-UTF-8 default charset must answer in UTF-8, byte for byte the session's own answer.
 */
@DisplayName("MCPPROTO: the replies on stdout are UTF-8 whatever the JVM's default charset is")
public class XdMcpStdoutEncodingPinTest {

    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
            + "\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},"
            + "\"clientInfo\":{\"name\":\"encoding-pin\",\"version\":\"1\"}}}";
    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}";

    @TempDir
    Path folder;

    @Test
    @DisplayName("a child server started with -Dfile.encoding=windows-1251 answers initialize and tools/list in UTF-8")
    public void repliesAreUtf8UnderANonUtf8DefaultCharset() throws Exception {
        final Path db = folder.resolve("db");
        seed(db);
        // what the session answers, computed here: the child must put the same characters on the wire
        final XdMcp.Session reference = new XdMcp.Session(db.toString(), false);
        final String expectedInitialize = reference.process(INITIALIZE);
        final String expectedTools = reference.process(TOOLS_LIST);
        reference.close();
        assertTrue(expectedInitialize.indexOf('\u2014') >= 0,
                "the initialize answer carries a non-ASCII character, or the pin proves nothing");

        final String javaBin = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        final String classpath = System.getProperty("surefire.test.class.path",
                System.getProperty("java.class.path"));
        final Process server = new ProcessBuilder(javaBin, "-Dfile.encoding=windows-1251", "-cp", classpath,
                "io.github.xdstorage.tools.XdToolsCli", "mcp", db.toString()).start();
        final ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        final Thread drain = new Thread(() -> copy(server.getErrorStream(), stderr));
        drain.setDaemon(true);
        drain.start();
        try {
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
            final OutputStream stdin = server.getOutputStream();
            final InputStream stdout = new java.io.BufferedInputStream(server.getInputStream());

            stdin.write((INITIALIZE + "\n").getBytes(StandardCharsets.UTF_8));
            stdin.flush();
            final byte[] initialize = readLine(stdout, deadline);
            stdin.write((TOOLS_LIST + "\n").getBytes(StandardCharsets.UTF_8));
            stdin.flush();
            final byte[] tools = readLine(stdout, deadline);
            stdin.close();

            assertTrue(server.waitFor(60, TimeUnit.SECONDS), "the server ends on the stdin EOF; stderr: " + stderr);
            assertEquals(0, server.exitValue(), "the clean exit; stderr: " + stderr.toString("UTF-8"));
            assertSameReply(expectedInitialize, initialize, "initialize");
            assertSameReply(expectedTools, tools, "tools/list");
        } finally {
            if (server.isAlive()) {
                server.destroyForcibly();
            }
        }
    }

    /** One line of the wire without its terminator; fails instead of hanging when none comes. */
    private static byte[] readLine(final InputStream in, final long deadlineNanos) throws IOException, InterruptedException {
        final ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (System.nanoTime() < deadlineNanos) {
            while (in.available() > 0) {
                final int b = in.read();
                if (b < 0 || b == '\n') {
                    return line.toByteArray();
                }
                line.write(b);
            }
            Thread.sleep(20L);
        }
        throw new IOException("no reply line within the deadline, " + line.size() + " bytes so far");
    }

    private static void assertSameReply(final String expected, final byte[] line, final String name) {
        // readLine drops the "\n"; the platform line separator may have left its "\r"
        int end = line.length;
        if (end > 0 && line[end - 1] == '\r') {
            end--;
        }
        final byte[] body = Arrays.copyOf(line, end);
        final byte[] wanted = expected.getBytes(StandardCharsets.UTF_8);
        if (!Arrays.equals(wanted, body)) {
            int at = 0;
            while (at < wanted.length && at < body.length && wanted[at] == body[at]) {
                at++;
            }
            fail(name + ": the reply is not the UTF-8 form of the session's answer - " + body.length
                    + " bytes against " + wanted.length + ", first apart at " + at + ", got "
                    + around(body, at) + " wanted " + around(wanted, at));
        }
    }

    private static String around(final byte[] bytes, final int at) {
        final StringBuilder out = new StringBuilder();
        for (int i = Math.max(0, at - 4); i < Math.min(bytes.length, at + 12); i++) {
            out.append(String.format("%02x ", bytes[i] & 0xff));
        }
        return out.toString().trim();
    }

    private static void copy(final InputStream in, final OutputStream out) {
        final byte[] buffer = new byte[4096];
        try {
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                out.write(buffer, 0, read);
            }
        } catch (final IOException closedWithTheProcess) {
            // the stream went with the child
        }
    }

    private static void seed(final Path db) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mcp-encoding-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT, tx);
            final io.github.xdstorage.model.DocumentEntry probe = new io.github.xdstorage.model.DocumentEntry();
            probe.setProject(io.github.xdstorage.model.ProjectEntry.COMMON_PROJECT);
            probe.setSlug("seed-probe");
            probe.setDescription("declares DocumentEntry for the test");
            probe.setTitle("seed-probe");
            probe.setAuthor("test");
            probe.setLabels(new ArrayList<>(Arrays.asList("seed-tag")));
            storage.save(probe, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }
}
