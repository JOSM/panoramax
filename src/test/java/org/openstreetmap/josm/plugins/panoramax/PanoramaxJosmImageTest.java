/**
 * SPDX-FileCopyrightText: Copyright (c) 2026 Taylor Smock
 * SPDX-FileType: SOURCE
 * SPDX-License-Identifier: AGPL-3.0-or-later WITH agpl-ai-training
 */
package org.openstreetmap.josm.plugins.panoramax;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import jakarta.json.Json;
import jakarta.json.JsonReader;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openstreetmap.josm.TestUtils;
import org.openstreetmap.josm.plugins.panoramax.data.PanoramaxExif;
import org.openstreetmap.josm.plugins.panoramax.data.PanoramaxImage;
import org.openstreetmap.josm.plugins.panoramax.data.PanoramaxProperties;

class PanoramaxJosmImageTest {

    static Stream<Arguments> testParseExifGpsInstant() {
        return Stream.of(Arguments.of(Instant.parse("2024-02-29T12:34:56.5Z"), "2024:02:29", "12/1 34/1 113/2"),
                Arguments.of(Instant.parse("2023-02-28T12:34:56Z"), "2023:02:29", "12/1 34/1 56/1"),
                Arguments.of(Instant.parse("2024-02-29T12:34:00Z"), "2024:02:29", "12/1 34/1"),
                Arguments.of(null, null, "12/1 34/1 56/1"), Arguments.of(null, "2024-02-29", "12/1, 34/1, 56/1"),
                Arguments.of(null, "2024:02:29", "12/1 60/1 56/1"), Arguments.of(null, "2024:02:29", "12/1 34/1 56/0"));
    }

    @ParameterizedTest
    @MethodSource
    void testParseExifGpsInstant(Instant expected, String dateString, String timeString)
            throws ReflectiveOperationException {
        final PanoramaxImage image = getModifiedImage(dateString, timeString);
        assertEquals(dateString, image.properties().exif().ExifGPSInfoGPSDateStamp());
        assertEquals(timeString, image.properties().exif().ExifGPSInfoGPSTimeStamp());
        assertEquals(expected, new PanoramaxJosmImage(image).getExifGpsInstant());
    }

    private PanoramaxImage getModifiedImage(String dateString, String timeString) throws ReflectiveOperationException {
        try (InputStream fis = Files.newInputStream(Path.of(TestUtils.getTestDataRoot(), "api", "collections",
                "14ea2dff-2d5f-4134-9a9c-0b7ff34d87aa", "items", "9d79046c-b031-4a4b-a73b-6419153d2454.json"));
                JsonReader reader = Json.createReader(fis)) {
            final PanoramaxImage original = PanoramaxDeserializer.parseCollection(reader.readObject()).getFirst();
            final Map<String, Object> properties = new HashMap<>(2);
            properties.put("ExifGPSInfoGPSDateStamp", dateString);
            properties.put("ExifGPSInfoGPSTimeStamp", timeString);
            final PanoramaxExif newExif = replaceRecordField(original.properties().exif(), properties);
            final PanoramaxProperties newProperties = replaceRecordField(original.properties(),
                    Map.of("exif", newExif));
            return replaceRecordField(original, Map.of("properties", newProperties));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private <R extends Record> R replaceRecordField(R record, Map<String, Object> replacements)
            throws ReflectiveOperationException {
        @SuppressWarnings("unchecked")
        final Class<R> clazz = (Class<R>) record.getClass();
        final RecordComponent[] components = clazz.getRecordComponents();
        final Object[] values = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            final RecordComponent component = components[i];
            values[i] = replacements.getOrDefault(component.getName(), component.getAccessor().invoke(record));
        }
        final Class<?>[] constructorClasses = Arrays.stream(components).map(RecordComponent::getType)
                .toArray(Class<?>[]::new);
        return clazz.getDeclaredConstructor(constructorClasses).newInstance(values);
    }
}