/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.netflix.hollow.core.write;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.netflix.hollow.core.read.HollowBlobInput;
import com.netflix.hollow.core.read.engine.HollowBlobReader;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.read.engine.object.HollowObjectTypeReadState;
import com.netflix.hollow.core.schema.HollowObjectSchema;
import com.netflix.hollow.core.schema.HollowObjectSchema.FieldType;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.BitSet;
import java.util.Random;
import org.junit.Test;

public class HollowObjectTypeWriteStateVariableLengthTest {
    private static final String TYPE = "Payload";

    @Test
    public void roundTripsVariableLengthFieldsThroughSnapshotAndDeltas() throws IOException {
        for (int shards : new int[]{1, 8}) {
            for (boolean partitioned : new boolean[]{false, true}) {
                roundTrip(shards, partitioned);
            }
        }
    }

    private void roundTrip(int shards, boolean partitioned) throws IOException {
        HollowObjectSchema schema = new HollowObjectSchema(TYPE, 3);
        schema.addField("id", FieldType.INT);
        schema.addField("bytes", FieldType.BYTES);
        schema.addField("text", FieldType.STRING);
        HollowWriteStateEngine writeEngine = new HollowWriteStateEngine();
        writeEngine.addTypeState(new HollowObjectTypeWriteState(schema, shards, partitioned, null));
        HollowBlobWriter writer = new HollowBlobWriter(writeEngine);
        HollowReadStateEngine readEngine = new HollowReadStateEngine();
        HollowBlobReader reader = new HollowBlobReader(readEngine);

        ByteArrayOutputStream snapshot = new ByteArrayOutputStream();
        addRecords(writeEngine, schema, 0);
        writer.writeSnapshot(snapshot);
        reader.readSnapshot(HollowBlobInput.serial(snapshot.toByteArray()));
        assertRecords(readEngine, shards, 0);

        writeEngine.prepareForNextCycle();
        addRecords(writeEngine, schema, 16);
        ByteArrayOutputStream forward = new ByteArrayOutputStream();
        writer.writeDelta(forward);
        reader.applyDelta(HollowBlobInput.serial(forward.toByteArray()));
        assertRecords(readEngine, shards, 16);

        ByteArrayOutputStream reverse = new ByteArrayOutputStream();
        writer.writeReverseDelta(reverse);
        reader.applyDelta(HollowBlobInput.serial(reverse.toByteArray()));
        assertRecords(readEngine, shards, 0);
    }

    private void addRecords(HollowWriteStateEngine engine, HollowObjectSchema schema, int start) {
        for (int id = start; id < start + 32; id++) {
            HollowObjectWriteRecord record = new HollowObjectWriteRecord(schema);
            record.setInt("id", id);
            byte[] bytes = bytes(id);
            if (bytes != null) {
                record.setBytes("bytes", bytes);
            }
            String text = text(id);
            if (text != null) {
                record.setString("text", text);
            }
            engine.add(TYPE, record);
        }
    }

    private void assertRecords(HollowReadStateEngine engine, int shards, int start) {
        HollowObjectTypeReadState state = (HollowObjectTypeReadState) engine.getTypeState(TYPE);
        assertEquals(shards, state.numShards());
        BitSet populated = state.getPopulatedOrdinals();
        BitSet ids = new BitSet();
        for (int ordinal = populated.nextSetBit(0); ordinal >= 0; ordinal = populated.nextSetBit(ordinal + 1)) {
            int id = state.readInt(ordinal, 0);
            ids.set(id);
            assertArrayEquals("bytes for id " + id, bytes(id), state.readBytes(ordinal, 1));
            assertEquals("text for id " + id, text(id), state.readString(ordinal, 2));
        }
        BitSet expectedIds = new BitSet();
        expectedIds.set(start, start + 32);
        assertEquals(32, populated.cardinality());
        assertEquals(expectedIds, ids);
    }

    private byte[] bytes(int id) {
        switch (id % 4) {
        case 0:
            return null;
        case 1:
            return new byte[0];
        default:
            byte[] bytes = new byte[id % 4 == 2 ? 257 : 10003 + id];
            new Random(id).nextBytes(bytes);
            return bytes;
        }
    }

    private String text(int id) {
        switch (id % 4) {
        case 0:
            return "";
        case 1:
            return null;
        case 2:
            return "\u00e9\u20ac\ud83d\ude00" + id;
        default:
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 2048; i++) {
                text.append("\u00e9\u20ac\ud83d\ude00").append(id);
            }
            return text.toString();
        }
    }
}
