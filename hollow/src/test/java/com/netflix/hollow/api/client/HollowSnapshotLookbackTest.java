/*
 *  Copyright 2016 the original author or authors.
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
package com.netflix.hollow.api.client;

import com.netflix.hollow.api.consumer.HollowConsumer;
import java.util.Optional;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.*;

public class HollowSnapshotLookbackTest {
    @Test
    public void stopsRetrievingSnapshotsAfterLastAllowedAttempt() throws Exception {
        HollowConsumer.BlobRetriever retriever = mock(HollowConsumer.BlobRetriever.class);
        HollowConsumer.UpdatePlanBlobVerifier verifier = mock(HollowConsumer.UpdatePlanBlobVerifier.class);
        HollowConsumer.AnnouncementWatcher watcher = mock(HollowConsumer.AnnouncementWatcher.class);
        when(verifier.announcementVerificationEnabled()).thenReturn(true);
        when(verifier.announcementVerificationMaxLookback()).thenReturn(2);
        when(verifier.announcementWatcher()).thenReturn(watcher);
        when(retriever.retrieveSnapshotBlob(10L)).thenReturn(snapshot(8L));
        when(retriever.retrieveSnapshotBlob(7L)).thenReturn(snapshot(5L));
        when(watcher.getVersionAnnouncementStatus(anyLong())).thenReturn(HollowConsumer.AnnouncementStatus.NOT_ANNOUNCED);

        HollowUpdatePlanner planner = new HollowUpdatePlanner(retriever,
                HollowConsumer.DoubleSnapshotConfig.DEFAULT_CONFIG, verifier);
        HollowConsumer.VersionInfo desired = new HollowConsumer.VersionInfo(10L,
                Optional.empty(), Optional.empty(), Optional.of(true));

        assertEquals(0, planner.planInitializingUpdate(desired).numTransitions());
        verify(retriever).retrieveSnapshotBlob(10L);
        verify(retriever).retrieveSnapshotBlob(7L);
        verify(retriever, never()).retrieveSnapshotBlob(4L);
    }

    private HollowConsumer.Blob snapshot(long version) {
        return new HollowConsumer.Blob(version) {
            @Override
            public java.io.InputStream getInputStream() {
                throw new UnsupportedOperationException();
            }
        };
    }
}
