/**
 * SPDX-FileCopyrightText: Copyright (c) 2026 Taylor Smock
 * SPDX-FileType: SOURCE
 * SPDX-License-Identifier: AGPL-3.0-or-later WITH agpl-ai-training
 */
package org.openstreetmap.josm.plugins.panoramax;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import jakarta.json.Json;
import jakarta.json.JsonReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openstreetmap.josm.TestUtils;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.testutils.annotations.BasicPreferences;
import org.openstreetmap.josm.testutils.annotations.HTTP;

/**
 * Non-regression test: there was an exception when looking for the image before the first image
 */
@BasicPreferences
@HTTP
class FirstImageTest {
    private HttpServer server;
    private PanoramaxJosmImage image;

    @BeforeEach
    void setUp() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        final String url = "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":"
                + this.server.getAddress().getPort();
        final byte[] collection = Files.readString(Path.of(TestUtils.getTestDataRoot(), "api", "collections",
                "14ea2dff-2d5f-4134-9a9c-0b7ff34d87aa", "items", "9d79046c-b031-4a4b-a73b-6419153d2454.json"))
                .replaceAll("https?://[^/\"]+", url).getBytes(StandardCharsets.UTF_8);
        this.server.createContext("/", exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/items")) {
                exchange.sendResponseHeaders(200, collection.length);
                exchange.getResponseBody().write(collection);
            } else {
                // This is the live check or an image. The images are not needed.
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
        });
        this.server.start();
        // The server only has this image, so it is the first image of the sequence
        try (JsonReader reader = Json.createReader(new ByteArrayInputStream(collection))) {
            this.image = new PanoramaxJosmImage(PanoramaxDeserializer.parseCollection(reader.readObject()).getFirst());
        }
    }

    @AfterEach
    void tearDown() {
        this.server.stop(0);
    }

    private static Thread getWorkerThread() throws Exception {
        // This also waits for the previous tasks
        return MainApplication.worker.submit(Thread::currentThread).get(10, TimeUnit.SECONDS);
    }

    @Test
    void testPreviousOfFirstImage() throws Exception {
        final Thread worker = getWorkerThread();
        assertNull(this.image.getPreviousImage());
        assertSame(worker, getWorkerThread(), "An exception ended the worker thread");
        assertNull(this.image.getPreviousImage());
    }
}
