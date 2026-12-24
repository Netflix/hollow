/*
 *  Copyright 2016-2021 Netflix, Inc.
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

import com.netflix.hollow.api.producer.HollowProducer;
import com.netflix.hollow.api.producer.ProducerOptionalBlobPartConfig;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class HollowFilesystemPublisher implements HollowProducer.Publisher {
    
    private final Path blobStorePath;

    /**
     * @param blobStorePath the path to store blobs
     * @since 2.12.0
     */
    public HollowFilesystemPublisher(Path blobStorePath) {
        this.blobStorePath = blobStorePath;
        try {
            if (!Files.exists(this.blobStorePath)){
                Files.createDirectories(this.blobStorePath);
            }
        } catch (IOException e) {
            throw new RuntimeException("Could not create folder for publisher; path=" + this.blobStorePath, e);
        }
    }

    @Override
    // For backwards compatability.
    public void publish(HollowProducer.Blob blob) {
        publishBlob(blob);
    }

    @Override
    public void publish(HollowProducer.PublishArtifact publishArtifact) {
        if (publishArtifact instanceof HollowProducer.HeaderBlob) {
            publishHeader((HollowProducer.HeaderBlob) publishArtifact);
        } else {
            publishBlob((HollowProducer.Blob) publishArtifact);
        }
    }

    private void publishHeader(HollowProducer.HeaderBlob headerBlob) {
        publishContent(headerBlob, "header", "-" + headerBlob.getVersion());
    }

    private void publishBlob(HollowProducer.Blob blob) {
        String suffix = blob.getType() == HollowProducer.Blob.Type.SNAPSHOT
                ? "-" + blob.getToVersion()
                : "-" + blob.getFromVersion() + "-" + blob.getToVersion();
        publishContent(blob, blob.getType().prefix, suffix);
    }

    private void publishContent(HollowProducer.PublishArtifact artifact, String prefix, String suffix) {
        try {
            stageAndPublish(artifact, prefix, suffix);
        } catch (IOException e) {
            throw new RuntimeException("Unable to publish file!", e);
        }
    }

    private void stageAndPublish(HollowProducer.PublishArtifact artifact, String prefix, String suffix) throws IOException {
        Map<Path, Path> staged = new LinkedHashMap<>();
        try {
            // Stage every part before replacing any file. Publish the main blob last so a
            // consumer discovering a new version can already open its optional parts.
            if (artifact instanceof HollowProducer.Blob) {
                HollowProducer.Blob blob = (HollowProducer.Blob) artifact;
                ProducerOptionalBlobPartConfig parts = blob.getOptionalPartConfig();
                if (parts != null) {
                    for (String part : parts.getParts()) {
                        stage(staged, prefix + "_" + part + suffix, blob.newOptionalPartInputStream(part));
                    }
                }
            }
            stage(staged, prefix + suffix, artifact.newInputStream());
            for (Map.Entry<Path, Path> file : staged.entrySet()) {
                try {
                    Files.move(file.getKey(), file.getValue(),
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(file.getKey(), file.getValue(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException | RuntimeException | Error failure) {
            for (Path temp : staged.keySet()) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    private void stage(Map<Path, Path> staged, String filename, InputStream source) throws IOException {
        // Keep temporary names outside the prefixes scanned by the retriever and storage cleaner.
        try (InputStream in = source) {
            Path temp = Files.createFile(blobStorePath.resolve(".hollow-" + UUID.randomUUID()));
            staged.put(temp, blobStorePath.resolve(filename));
            try (OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }
        }
    }
}
