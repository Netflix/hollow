/*
 *  Copyright 2016-2019 Netflix, Inc.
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
package com.netflix.hollow.tools.history;

import com.netflix.hollow.core.AbstractStateEngineTest;
import com.netflix.hollow.core.index.key.PrimaryKey;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.schema.HollowObjectSchema;
import com.netflix.hollow.core.schema.HollowObjectSchema.FieldType;
import com.netflix.hollow.core.util.IntList;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowObjectTypeWriteState;
import com.netflix.hollow.core.write.HollowObjectWriteRecord;
import com.netflix.hollow.tools.history.keyindex.HollowHistoryKeyIndex;
import java.io.IOException;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public class HollowHistoryBytesKeyTest extends AbstractStateEngineTest {

    private HollowObjectSchema schema;

    @Before
    public void setUp() {
        schema = new HollowObjectSchema("Blob", 2, new PrimaryKey("Blob", "id"));
        schema.addField("id", FieldType.BYTES);
        schema.addField("value", FieldType.INT);
        super.setUp();
    }

    @Test
    public void indexesBytesPrimaryKeysByContentAcrossSnapshotAndDeltas() throws IOException {
        HollowReadStateEngine readEngine = newReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeStateEngine, readEngine);
        HollowHistory history = new HollowHistory(readEngine, 1L, 1);
        HollowHistoryKeyIndex keyIdx = new HollowHistoryKeyIndex(history);
        keyIdx.addTypeIndex("Blob", "id");
        keyIdx.indexTypeField("Blob", "id");

        addRecord(new byte[] {1, 2, 3}, 1);
        addRecord(new byte[] {(byte) 0xAB, (byte) 0xCD}, 2);
        roundTripSnapshot();
        keyIdx.update(readStateEngine, false);

        // the same keys, as new byte[] instances, must map to the already indexed keys
        addRecord(new byte[] {1, 2, 3}, 10);
        addRecord(new byte[] {(byte) 0xAB, (byte) 0xCD}, 20);
        addRecord(new byte[] {9}, 30);
        roundTripDelta();
        keyIdx.update(readStateEngine, true);

        Assert.assertEquals("010203", keyIdx.getKeyDisplayString("Blob", 0));
        Assert.assertEquals("abcd", keyIdx.getKeyDisplayString("Blob", 1));
        Assert.assertEquals("09", keyIdx.getKeyDisplayString("Blob", 2));

        assertResults(keyIdx, "010203", 0);
        assertResults(keyIdx, "ABCD", 1);
        assertResults(keyIdx, "09", 2);
        assertResults(keyIdx, "0102");
        assertResults(keyIdx, "ff");
    }

    @Test
    public void indexesBytesPrimaryKeysFromADoubleSnapshot() throws IOException {
        HollowReadStateEngine readEngine = newReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeStateEngine, readEngine);
        HollowHistory history = new HollowHistory(readEngine, 1L, 1);
        HollowHistoryKeyIndex keyIdx = new HollowHistoryKeyIndex(history);
        keyIdx.addTypeIndex("Blob", "id");
        keyIdx.indexTypeField("Blob", "id");

        addRecord(new byte[] {1, 2, 3}, 1);
        roundTripSnapshot();
        keyIdx.update(readStateEngine, false);

        // a second snapshot (as in a double snapshot refresh) carrying the same key as a new byte[]
        addRecord(new byte[] {1, 2, 3}, 2);
        roundTripSnapshot();
        keyIdx.update(readStateEngine, false);

        assertResults(keyIdx, "010203", 0);
        Assert.assertEquals("010203", keyIdx.getKeyDisplayString("Blob", 0));
    }

    @Test
    public void nonHexBytesQueryMatchesNothing() throws IOException {
        HollowReadStateEngine readEngine = newReadStateEngine();
        StateEngineRoundTripper.roundTripSnapshot(writeStateEngine, readEngine);
        HollowHistory history = new HollowHistory(readEngine, 1L, 1);
        HollowHistoryKeyIndex keyIdx = new HollowHistoryKeyIndex(history);
        keyIdx.addTypeIndex("Blob", "id");
        keyIdx.indexTypeField("Blob", "id");
        addRecord(new byte[] {1}, 1);
        roundTripSnapshot();
        keyIdx.update(readStateEngine, false);

        assertResults(keyIdx, "zz");
        assertResults(keyIdx, "012");
    }

    private void assertResults(HollowHistoryKeyIndex keyIdx, String query, int... expected) {
        IntList actual = keyIdx.getTypeKeyIndexes().get("Blob").queryIndexedFields(query);
        Assert.assertEquals(expected.length, actual.size());
        actual.sort();
        for (int i = 0; i < expected.length; i++) {
            Assert.assertEquals(expected[i], actual.get(i));
        }
    }

    private void addRecord(byte[] id, int value) {
        HollowObjectWriteRecord rec = new HollowObjectWriteRecord(schema);
        rec.setBytes("id", id);
        rec.setInt("value", value);
        writeStateEngine.add("Blob", rec);
    }

    @Override
    protected void initializeTypeStates() {
        writeStateEngine.addTypeState(new HollowObjectTypeWriteState(schema));
    }
}
