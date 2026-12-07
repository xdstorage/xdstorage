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

import org.slf4j.ILoggerFactory;
import org.slf4j.IMarkerFactory;
import org.slf4j.helpers.BasicMarkerFactory;
import org.slf4j.helpers.NOPLoggerFactory;
import org.slf4j.helpers.NOPMDCAdapter;
import org.slf4j.spi.MDCAdapter;
import org.slf4j.spi.SLF4JServiceProvider;

/**
 * DATACLI 83 (docs/tasks/2.2.0/83): the tools CLI's own SLF4J provider — the NOP one.
 * The shaded tools jar is an APPLICATION (an SLF4J consumer), and an application picks
 * its backend; this one picks silence. The engine's L-3 rule stays honored: the
 * PUBLISHED xdstorage jar still ships the SLF4J API only and no backend artifact
 * enters any compile/runtime scope — the provider is the tools module's own class,
 * not the banned {@code org.slf4j:slf4j-nop} artifact. The rationale is the E6 noise
 * discipline: three warning lines per invocation teach an agent to ignore stderr.
 *
 * <p>Wired through {@code META-INF/services/org.slf4j.spi.SLF4JServiceProvider} (the
 * shade's ServicesResourceTransformer keeps it in the shaded jar). The engine's INFO
 * logs (the opens, the checkpoints) are dropped by this provider — the tools CLI's
 * output contract is the command's own lines only.</p>
 */
public class ToolsNopServiceProvider implements SLF4JServiceProvider {

    /** The API version this provider targets (the 2.0.x line, per the SLF4J convention). */
    public static final String REQUESTED_API_VERSION = "2.0.99";

    private final ILoggerFactory loggerFactory = new NOPLoggerFactory();
    private final IMarkerFactory markerFactory = new BasicMarkerFactory();
    private final MDCAdapter mdcAdapter = new NOPMDCAdapter();

    @Override
    public ILoggerFactory getLoggerFactory() {
        return loggerFactory;
    }

    @Override
    public IMarkerFactory getMarkerFactory() {
        return markerFactory;
    }

    @Override
    public MDCAdapter getMDCAdapter() {
        return mdcAdapter;
    }

    @Override
    public String getRequestedApiVersion() {
        return REQUESTED_API_VERSION;
    }

    /** SLF4J 2.x: the post-construction initialization hook — nothing to initialize. */
    @Override
    public void initialize() {
        // the NOP provider holds no state to prepare
    }
}
