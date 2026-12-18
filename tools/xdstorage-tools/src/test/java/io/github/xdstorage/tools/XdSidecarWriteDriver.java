/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.tools;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 43 SIDEWALL (docs/tasks/2.3.0/43-sidecar-write-throughput.md): the /write wall
 * driver. The honest HTTP client — java.net.http with keep-alive, NOT curl per
 * request (the process spawn = its own 2–5 ms and it lies). One Java process per
 * run, the wall until the window elapses; the RESULT line carries ops, the ops/s,
 * the latency percentiles and the error count.
 *
 * <p>Usage: XdSidecarWriteDriver &lt;url&gt; &lt;mode&gt; &lt;seconds&gt; &lt;clients&gt;
 * &lt;shape&gt; [idfile]
 * — the mode = save | update | delete | fill | batch; the shape = small (a ~200-byte
 * note) | wide (a ~2 KB note); the fill mode = the saves collecting the ids into
 * idfile (the pre-fill for the update/delete phases). SIDEBATCH 45: the batch
 * mode = the "records" array payload (BATCH_SIZE records per request, ONE server
 * transaction); the RESULT-BATCH line carries the records and the records/s.</p>
 */
public final class XdSidecarWriteDriver {

    private XdSidecarWriteDriver() {
    }

    /** SIDEBATCH 45: the records per batch request (the batch-mode shape). */
    private static final int BATCH_SIZE = 50;

    public static void main(final String[] args) throws Exception {
        final String url = args[0];
        final String mode = args[1];
        final long seconds = Long.parseLong(args[2]);
        final int clients = Integer.parseInt(args[3]);
        final String shape = args[4];
        final String idFile = args.length > 5 ? args[5] : null;
        // SIDEBATCH 45: the batch mode's records-per-request knob (args[6]; the
        // idfile slot stays unused in batch mode) — the per-request fixed cost
        // (HTTP + tx + the commit fsync) amortizes over the batch, so the wall
        // grows with the batch size until the payload dominates
        final int batchSize = "batch".equals(mode) && args.length > 6
                ? Integer.parseInt(args[6]) : BATCH_SIZE;

        final String bodySmall = System.getProperty("sw.ascii") != null
                ? "the sidewall measurement note - the small shape, the agent-note realism:"
                + " 200 bytes of body text for the write wall."
                : "the sidewall measurement note \u2014 the small shape, "
                + "the agent-note realism: 200 bytes of body text for the write wall.";
        final String bodyWide = ("the sidewall measurement note — the wide shape. " + "x").repeat(64);
        final String fields;
        final String prefix = "sw-" + mode + "-" + System.nanoTime() + "-";
        if ("small".equals(shape)) {
            fields = "{\"slug\":\"" + prefix + "IDX\", \"description\":\"the sidewall note\","
                    + " \"body\":\"" + bodySmall + "\", \"author\":\"sidewall\", \"tags\":\"bench\"}";
        } else {
            fields = "{\"slug\":\"" + prefix + "IDX\", \"description\":\"the wide sidewall note\","
                    + " \"body\":\"" + bodyWide + "\", \"author\":\"sidewall\", \"tags\":\"bench\"}";
        }
        final String savePayload = "{\"op\":\"save\",\"class\":\"MemoryEntry\",\"fields\":"
                + fields.replace("IDX", "%IDX%") + "}";
        // SIDEBATCH 45: the batch payload — BATCH_SIZE field maps in the "records"
        // array, each with its own %IDX<r>% slug placeholder (the unique-slug shape)
        final String batchPayload;
        if ("batch".equals(mode)) {
            final StringBuilder recs = new StringBuilder();
            for (int r = 0; r < batchSize; r++) {
                if (r > 0) {
                    recs.append(',');
                }
                recs.append(fields.replace("IDX", "%IDX" + r + "%"));
            }
            batchPayload = "{\"op\":\"save\",\"class\":\"MemoryEntry\",\"records\":["
                    + recs + "]}";
        } else {
            batchPayload = null;
        }

        final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();
        final long deadline = System.nanoTime() + seconds * 1_000_000_000L;
        final LongAdder ops = new LongAdder();
        final LongAdder errors = new LongAdder();
        final List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
        final List<String> ids = Collections.synchronizedList(new ArrayList<>());
        final AtomicLong idCounter = new AtomicLong();
        // 43 SIDEWALL: the idFile is read ONLY by the update/delete phases (the
        // save/fill runs may carry a free-text note as args[5] — the run-helper's
        // label; reading it here crashed every save wall before the RESULT line).
        final List<String> prefillIds =
                (idFile != null && ("update".equals(mode) || "delete".equals(mode)))
                ? java.nio.file.Files.readAllLines(java.nio.file.Path.of(idFile))
                : null;
        final CountDownLatch start = new CountDownLatch(1);
        final Thread[] threads = new Thread[clients];

        for (int t = 0; t < clients; t++) {
            threads[t] = new Thread(() -> {
                try {
                    start.await();
                } catch (final InterruptedException e) {
                    return;
                }
                while (System.nanoTime() < deadline) {
                    final long t0 = System.nanoTime();
                    String payload;
                    if ("save".equals(mode) || "fill".equals(mode)) {
                        payload = savePayload.replace("%IDX%", prefix + idCounter.incrementAndGet());
                    } else if ("batch".equals(mode)) {
                        // SIDEBATCH 45: one request = batchSize records, ONE tx
                        payload = batchPayload;
                        for (int r = 0; r < batchSize; r++) {
                            payload = payload.replace("%IDX" + r + "%",
                                    prefix + idCounter.incrementAndGet());
                        }
                    } else if ("update".equals(mode)) {
                        final String id = prefillIds.get((int) (idCounter.incrementAndGet()
                                % prefillIds.size()));
                        payload = "{\"op\":\"update\",\"class\":\"MemoryEntry\",\"id\":\"" + id
                                + "\",\"fields\":{\"body\":\"" + bodySmall + " u" + idCounter.get() + "\"}}";
                    } else {
                        final String id = prefillIds.get((int) (idCounter.incrementAndGet()
                                % prefillIds.size()));
                        payload = "{\"op\":\"delete\",\"class\":\"MemoryEntry\",\"id\":\"" + id + "\"}";
                    }
                    try {
                        if (errors.sum() == 0 && ops.sum() == 0
                                && System.getProperty("sw.debug") != null) {
                            System.out.println("[DRV] PAYLOAD len=" + payload.length()
                                    + " head=" + payload.substring(0, Math.min(260, payload.length()))
                                    + " tail=" + payload.substring(Math.max(0, payload.length() - 80)));
                        }
                        final HttpRequest req = HttpRequest.newBuilder()
                                .uri(URI.create(url + "/write"))
                                .header("Content-Type", "application/json; charset=utf-8")
                                .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
                        final HttpResponse<String> resp =
                                client.send(req, HttpResponse.BodyHandlers.ofString());
                        final int code = resp.statusCode();
                        final String bodyText = resp.body();
                        if (code == 200 && bodyText.contains("\"ok\":true")) {
                            ops.increment();
                            latencies.add((System.nanoTime() - t0) / 1_000_000L);
                            if ("save".equals(mode) || "fill".equals(mode)) {
                                final int i = bodyText.indexOf("\"id\":");
                                if (i >= 0) {
                                    ids.add(bodyText.substring(i + 5)
                                            .replaceAll("[^0-9A-Za-z\\-_].*$", ""));
                                }
                            }
                        } else {
                            if (errors.sum() == 0) {
                                System.out.println("[DRV] FIRST-ERROR code=" + code
                                        + " body=" + bodyText.substring(0,
                                                Math.min(300, bodyText.length())));
                            }
                            errors.increment();
                        }
                    } catch (final Exception e) {
                        if (errors.sum() == 0) {
                            System.out.println("[DRV] FIRST-EXCEPTION " + e);
                        }
                        errors.increment();
                    }
                }
            });
            threads[t].start();
        }
        start.countDown();
        for (final Thread thread : threads) {
            thread.join();
        }
        Collections.sort(latencies);
        final long total = ops.sum();
        System.out.println("[DRV] RESULT mode=" + mode + " clients=" + clients + " shape=" + shape
                + " ops=" + total + " opsPerSec=" + total / Math.max(1, seconds)
                + " errors=" + errors.sum()
                + " p50=" + pct(latencies, 50) + " p90=" + pct(latencies, 90)
                + " p99=" + pct(latencies, 99) + " max="
                + (latencies.isEmpty() ? -1 : latencies.get(latencies.size() - 1)) + "ms");
        if ("batch".equals(mode)) {
            // SIDEBATCH 45: the records wall — the ops are the BATCHES, the records
            // are the payload (the import scripts live in records, not requests)
            final long records = total * batchSize;
            System.out.println("[DRV] RESULT-BATCH mode=batch records=" + records
                    + " recordsPerSec=" + records / Math.max(1, seconds)
                    + " batchSize=" + batchSize + " errors=" + errors.sum());
        }
        if (idFile != null && ("save".equals(mode) || "fill".equals(mode))) {
            java.nio.file.Files.write(java.nio.file.Path.of(idFile),
                    String.join("\n", ids).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /** The percentile (1..100) of a SORTED list. */
    private static long pct(final List<Long> sorted, final int q) {
        if (sorted.isEmpty()) {
            return -1;
        }
        return sorted.get(Math.min(sorted.size() - 1, (int) Math.round(q / 100.0 * (sorted.size() - 1))));
    }
}
