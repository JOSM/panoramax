/**
 * SPDX-FileCopyrightText: Copyright (c) 2026 Taylor Smock
 * SPDX-FileType: SOURCE
 * SPDX-License-Identifier: AGPL-3.0-or-later WITH agpl-ai-training
 */
package org.openstreetmap.josm.plugins.panoramax;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

import com.sun.net.httpserver.HttpServer;
import jakarta.json.Json;
import jakarta.json.JsonReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openstreetmap.josm.TestUtils;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;
import org.openstreetmap.josm.gui.layer.geoimage.ImageViewerDialog;
import org.openstreetmap.josm.testutils.annotations.BasicPreferences;
import org.openstreetmap.josm.testutils.annotations.HTTP;
import org.openstreetmap.josm.testutils.annotations.Main;
import org.openstreetmap.josm.testutils.annotations.Projection;

/**
 * Non-regression test: a closed image viewer was opened again when the rest of the sequence was loaded
 */
@BasicPreferences
@HTTP
@Main
@Projection
class ClosedImageViewerTest {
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
        // The server only has this image
        try (JsonReader reader = Json.createReader(new ByteArrayInputStream(collection))) {
            this.image = new PanoramaxJosmImage(PanoramaxDeserializer.parseCollection(reader.readObject()).getFirst());
        }
        // The image viewer needs a map
        MainApplication.getLayerManager().addLayer(new OsmDataLayer(new DataSet(), "ClosedImageViewerTest", null));
    }

    @AfterEach
    void tearDown() {
        this.server.stop(0);
    }

    private static void waitForWorker() throws Exception {
        MainApplication.worker.submit(() -> {
            // Only used to wait for the previous tasks
        }).get(10, TimeUnit.SECONDS);
    }

    @Test
    void testViewerStaysClosed() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final ImageViewerDialog viewer = ImageViewerDialog.getInstance();
            viewer.displayImage(this.image);
            assertTrue(viewer.isDialogShowing());
            viewer.hideDialog();
            assertFalse(viewer.isDialogShowing());
        });
        waitForWorker();
        SwingUtilities.invokeAndWait(() -> assertFalse(ImageViewerDialog.getInstance().isDialogShowing()));
    }
}
