/*
 *  Copyright 2026 the original author or authors.
 *
 *     Licensed under the Apache License, Version 2.0 (the "License");
 *     you may not use this file except in compliance with the License.
 *     You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 *     Unless required by applicable law or agreed to in writing, software
 *     distributed under the License is distributed on an "AS IS" BASIS,
 *     WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *     See the License for the specific language governing permissions and
 *     limitations under the License.
 *
 */
package com.netflix.hollow.api.producer.fs;

import com.netflix.hollow.api.consumer.fs.HollowFilesystemBlobRetriever;
import com.netflix.hollow.api.producer.HollowProducer;
import com.netflix.hollow.api.producer.ProducerOptionalBlobPartConfig;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class HollowFilesystemPublisherTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void failedSnapshotIsNotDiscoverable() throws IOException {
        Path store = folder.getRoot().toPath();
        HollowProducer.Blob blob = snapshot();
        when(blob.newInputStream()).thenReturn(interruptedCopy());

        assertPublishFails(new HollowFilesystemPublisher(store), blob);

        assertNull(new HollowFilesystemBlobRetriever(store).retrieveSnapshotBlob(7));
        assertEquals(0, folder.getRoot().list().length);
    }

    @Test
    public void failedRetryPreservesSnapshotAndOptionalPart() throws IOException {
        Path store = folder.getRoot().toPath();
        Path main = Files.write(store.resolve("snapshot-7"), new byte[]{1});
        Path part = Files.write(store.resolve("snapshot_index-7"), new byte[]{2});
        HollowProducer.Blob blob = snapshot();
        ProducerOptionalBlobPartConfig parts = new ProducerOptionalBlobPartConfig();
        parts.addTypesToPart("index", "Movie");
        when(blob.getOptionalPartConfig()).thenReturn(parts);
        when(blob.newOptionalPartInputStream("index")).thenReturn(
                new ByteArrayInputStream(new byte[]{3}), interruptedCopy());
        when(blob.newInputStream()).thenReturn(interruptedCopy(), new ByteArrayInputStream(new byte[]{4}));

        HollowFilesystemPublisher publisher = new HollowFilesystemPublisher(store);
        assertPublishFails(publisher, blob);
        assertPublishFails(publisher, blob);

        assertArrayEquals(new byte[]{1}, Files.readAllBytes(main));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(part));
        assertEquals(2, folder.getRoot().list().length);
    }

    @Test
    public void headerIsReplacedOnlyAfterClosingTheInput() throws IOException {
        Path store = folder.getRoot().toPath();
        Path header = Files.write(store.resolve("header-7"), new byte[]{1});
        HollowProducer.HeaderBlob blob = mock(HollowProducer.HeaderBlob.class);
        when(blob.getVersion()).thenReturn(7L);
        when(blob.newInputStream()).thenReturn(new ByteArrayInputStream(new byte[]{2}) {
            @Override
            public void close() throws IOException {
                assertArrayEquals(new byte[]{1}, Files.readAllBytes(header));
                super.close();
            }
        });

        new HollowFilesystemPublisher(store).publish(blob);
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(header));
        assertEquals(1, folder.getRoot().list().length);
    }

    private static HollowProducer.Blob snapshot() {
        HollowProducer.Blob blob = mock(HollowProducer.Blob.class);
        when(blob.getType()).thenReturn(HollowProducer.Blob.Type.SNAPSHOT);
        when(blob.getToVersion()).thenReturn(7L);
        return blob;
    }

    private static InputStream interruptedCopy() {
        return new InputStream() {
            private boolean started;

            @Override
            public int read() throws IOException {
                if (started) {
                    throw new IOException("copy interrupted");
                }
                started = true;
                return 42;
            }
        };
    }

    private static void assertPublishFails(HollowFilesystemPublisher publisher, HollowProducer.Blob blob) {
        try {
            publisher.publish(blob);
            fail("Expected a copy failure");
        } catch (RuntimeException e) {
            assertEquals("copy interrupted", e.getCause().getMessage());
        }
    }
}
