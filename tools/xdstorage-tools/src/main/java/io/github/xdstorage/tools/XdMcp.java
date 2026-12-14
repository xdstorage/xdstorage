package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.agent.XdAgentJson;
import io.github.xdstorage.agent.XdAgentStore;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCPGATE (docs/tasks/2.3.0/26): the Model Context Protocol server over stdio — a NEW VERB
 * of the existing tools jar ({@code xdstorage mcp <folder> [--write]}), zero new artifacts,
 * zero dependencies (the JSON-RPC 2.0 envelope hand-rolled over XdAgentStore's JSON).
 *
 * <p>The agent runtime spawns this process and speaks one JSON-RPC message per line:
 * initialize → tools/list → tools/call. The tools = the storage surfaces
 * (describe/inspect/query/export/health) with {@code storage_write} present ONLY when the
 * server was spawned with {@code --write} (AGENTWRITE 27, the gated CRUD on the declared
 * classes). The trust gate inherited from XdAgentAccess: a class resolves against the
 * DECLARED classes of the base only. A notification (no id) answers nothing; a garbage
 * line = the -32700 parse error; an unknown tool/method = -32601; the tool-level failures
 * = the result with {@code isError:true} and the message in the content. The read-only
 * default. The exit: the stdin EOF = 0.</p>
 */
public final class XdMcp {

    private XdMcp() {
    }

    /** The process entry: {@code xdstorage mcp <folder> [--write]}. */
    public static int run(final String[] args) {
        String folder = null;
        boolean write = false;
        for (final String arg : args) {
            if ("--write".equals(arg)) {
                write = true;
            } else if (arg.startsWith("-")) {
                System.err.println("unknown option: " + arg);
                return 2;
            } else if (folder == null) {
                folder = arg;
            } else {
                System.err.println("usage: xdstorage mcp <folder> [--write]");
                return 2;
            }
        }
        if (folder == null) {
            System.err.println("usage: xdstorage mcp <folder> [--write]");
            return 2;
        }
        final Session session = new Session(folder, write);
        try (final BufferedReader stdin = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            while (true) {
                final String line = stdin.readLine();
                if (line == null) {
                    break;
                }
                final String reply = session.process(line);
                if (reply != null) {
                    System.out.println(reply);
                }
            }
        } catch (final java.io.IOException ioFailure) {
            System.err.println("the session failed: " + ioFailure.getMessage());
            return 1;
        } finally {
            session.close();
        }
        return 0;
    }

    /** The testable session core: one JSON-RPC line in, one reply line out (null = silent). */
    static final class Session {

        private static final String PROTOCOL_VERSION = "2024-11-05";

        private final IXdFileStorage storage;
        private final String folder;
        private final boolean writeUnlocked;

        Session(final String folder, final boolean write) {
            this.folder = folder;
            this.writeUnlocked = write;
            // MULTIREAD: the default = the read-only mount (no seat); --write = the seat holder
            final XdStorageConfig config = write
                    ? XdStorageConfig.builder().daemonWorkerThreads(true).build()
                    : XdStorageConfig.builder().daemonWorkerThreads(true).readOnlyMount(true).build();
            this.storage = XdStorageProvider.newOrGetFileStorage(
                    "xdmcp-" + (write ? "rw-" : "ro-") + Integer.toHexString(folder.hashCode()),
                    folder, config);
        }

        void close() {
            storage.shutdown();
        }

        /** One JSON-RPC line in, the reply line out; null when the message is a notification. */
        String process(final String line) {
            Object parsed;
            try {
                parsed = XdAgentJson.parse(line);
            } catch (final Exception badJson) {
                return error(null, -32700, "the parse error: the line is not valid JSON");
            }
            if (!(parsed instanceof Map)) {
                return error(null, -32700, "the parse error: the message is not an object");
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> message = (Map<String, Object>) parsed;
            final Object id = message.get("id");
            if (id == null) {
                return null; // the notification: answer nothing
            }
            final String method = String.valueOf(message.get("method"));
            try {
                switch (method) {
                    case "initialize":
                        return ok(id, initializeResult());
                    case "tools/list":
                        return ok(id, toolsList());
                    case "tools/call":
                        try {
                            return ok(id, toolsCall(message.get("params")));
                        } catch (final ToolNotFound absent) {
                            return error(id, -32601, absent.getMessage());
                        } catch (final Exception toolFailure) {
                            // the tool RAN and refused — the tool-level error per the MCP convention
                            final Map<String, Object> contentItem = new HashMap<>();
                            contentItem.put("type", "text");
                            contentItem.put("text", String.valueOf(toolFailure.getMessage()));
                            final Map<String, Object> result = new HashMap<>();
                            result.put("content", java.util.Collections.singletonList(contentItem));
                            result.put("isError", Boolean.TRUE);
                            return ok(id, result);
                        }
                    default:
                        return error(id, -32601, "the method not found: " + method);
                }
            } catch (final Exception protocolFailure) {
                return error(id, -32602, String.valueOf(protocolFailure.getMessage()));
            }
        }

        private Map<String, Object> initializeResult() {
            final Map<String, Object> capabilities = new HashMap<>();
            capabilities.put("tools", new HashMap<String, Object>());
            final Map<String, Object> serverInfo = new HashMap<>();
            serverInfo.put("name", "xdstorage-mcp");
            serverInfo.put("version", storage.getVersion());
            final Map<String, Object> result = new LinkedHashMap<>();
            result.put("protocolVersion", PROTOCOL_VERSION);
            result.put("capabilities", capabilities);
            result.put("serverInfo", serverInfo);
            return result;
        }

        private Map<String, Object> toolsList() {
            final List<Map<String, Object>> tools = new ArrayList<>();
            tools.add(tool("storage_describe", "the model inventory of the base: the classes,"
                    + " the fields, the types, the indexes", null));
            tools.add(tool("storage_inspect", "the survey: the per-class counts and the index entries", null));
            tools.add(tool("storage_query", "the indexed search (EQUALS, or IN over the comma-separated values)",
                    new String[] {"class", "index", "op", "value"}));
            tools.add(tool("storage_export", "every record of the class, the shallow JSON form",
                    new String[] {"class"}));
            tools.add(tool("storage_health", "the open state: the folder, the version, the write mode", null));
            if (writeUnlocked) {
                tools.add(tool("storage_write", "the GATED write (the server spawned with --write):"
                        + " op = save|update|delete; the scalar fields only, through the engine",
                        new String[] {"op", "class", "id", "fields"}));
            }
            final Map<String, Object> result = new HashMap<>();
            result.put("tools", tools);
            return result;
        }

        private Map<String, Object> tool(final String name, final String description,
                                         final String[] argumentNames) {
            final Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", name);
            tool.put("description", description);
            // THE NEW PROTOCOL: inputSchema is REQUIRED on every tool — the strict
            // relays (the pydantic MCP validation) reject the schema-less tools
            // with the validation error and the clients inject NOTHING. The
            // parameter-less tools carry the empty object schema.
            final Map<String, Object> properties = new LinkedHashMap<>();
            if (argumentNames != null) {
                for (final String argument : argumentNames) {
                    final Map<String, Object> schema = new HashMap<>();
                    schema.put("type", "string");
                    properties.put(argument, schema);
                }
            }
            final Map<String, Object> inputSchema = new HashMap<>();
            inputSchema.put("type", "object");
            inputSchema.put("properties", properties);
            tool.put("inputSchema", inputSchema);
            return tool;
        }

        private Map<String, Object> toolsCall(final Object rawParams) {
            if (!(rawParams instanceof Map)) {
                throw new IllegalArgumentException("tools/call needs params {name, arguments}");
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> params = (Map<String, Object>) rawParams;
            final String name = String.valueOf(params.get("name"));
            @SuppressWarnings("unchecked")
            final Map<String, Object> arguments = params.get("arguments") instanceof Map
                    ? (Map<String, Object>) params.get("arguments") : new HashMap<String, Object>();
            Map<String, Object> answer;
            switch (name) {
                case "storage_describe":
                    answer = XdAgentStore.describe(java.nio.file.Paths.get(folder));
                    if (answer == null) {
                        throw new IllegalArgumentException("no MODEL.yaml in " + folder);
                    }
                    break;
                case "storage_inspect":
                    answer = XdAgentStore.inspect(java.nio.file.Paths.get(folder));
                    break;
                case "storage_health":
                    answer = new HashMap<>();
                    answer.put("ok", Boolean.TRUE);
                    answer.put("folder", folder);
                    answer.put("version", storage.getVersion());
                    answer.put("write", writeUnlocked ? "UNLOCKED (--write)" : "read-only");
                    break;
                case "storage_export":
                    answer = XdAgentAccess.exportClass(storage, folder,
                            require(arguments, "class"));
                    break;
                case "storage_query":
                    answer = XdAgentAccess.query(storage, folder, require(arguments, "class"),
                            require(arguments, "index"), String.valueOf(arguments.getOrDefault("op", "EQUALS")),
                            require(arguments, "value"));
                    break;
                case "storage_write":
                    if (!writeUnlocked) {
                        final Map<String, Object> refusal = new HashMap<>();
                        refusal.put("content", java.util.Collections.singletonList(java.util.Collections
                                .singletonMap("text", "storage_write is locked — the server must be"
                                        + " spawned with --write")));
                        refusal.put("isError", Boolean.TRUE);
                        return refusal;
                    }
                    answer = XdAgentAccess.write(storage, folder, require(arguments, "op"),
                            require(arguments, "class"), arguments.get("id"),
                            arguments.get("fields") instanceof Map
                                    ? (Map<String, Object>) arguments.get("fields")
                                    : new HashMap<String, Object>());
                    break;
                default:
                    throw new ToolNotFound(name);
            }
            final Map<String, Object> contentItem = new HashMap<>();
            contentItem.put("type", "text");
            contentItem.put("text", XdAgentStore.toJson(answer));
            final Map<String, Object> result = new HashMap<>();
            result.put("content", java.util.Collections.singletonList(contentItem));
            return result;
        }

        private static String require(final Map<String, Object> arguments, final String name) {
            final Object value = arguments.get(name);
            if (value == null) {
                throw new IllegalArgumentException("the argument '" + name + "' is required");
            }
            return String.valueOf(value);
        }

        /** The marker: the tools/call named a tool this server does not expose. */
        private static final class ToolNotFound extends RuntimeException {
            private static final long serialVersionUID = 1L;

            ToolNotFound(final String name) {
                super("the tool not found: " + name);
            }
        }

        private static String ok(final Object id, final Object result) {
            final Map<String, Object> reply = new LinkedHashMap<>();
            reply.put("jsonrpc", "2.0");
            reply.put("id", id);
            reply.put("result", result);
            return XdAgentStore.toJson(reply);
        }

        private static String error(final Object id, final int code, final String message) {
            final Map<String, Object> error = new HashMap<>();
            error.put("code", Long.valueOf(code));
            error.put("message", message);
            final Map<String, Object> reply = new LinkedHashMap<>();
            reply.put("jsonrpc", "2.0");
            reply.put("id", id == null ? "null" : id);
            reply.put("error", error);
            return XdAgentStore.toJson(reply);
        }
    }
}
