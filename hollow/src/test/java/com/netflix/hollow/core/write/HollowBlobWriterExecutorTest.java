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
package com.netflix.hollow.core.write;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.netflix.hollow.core.schema.HollowObjectSchema;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class HollowBlobWriterExecutorTest {
    private HollowWriteStateEngine engine() {
        HollowWriteStateEngine engine = new HollowWriteStateEngine();
        HollowObjectSchema schema = new HollowObjectSchema("Item", 1);
        schema.addField("id", HollowObjectSchema.FieldType.INT);
        engine.addTypeState(new HollowObjectTypeWriteState(schema));
        HollowObjectWriteRecord record = new HollowObjectWriteRecord(schema);
        record.setInt("id", 1);
        engine.add("Item", record);
        return engine;
    }

    @Test
    public void reusesExecutorAcrossAllWrites() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            AtomicInteger completed = new AtomicInteger();
            HollowWriteStateEngine engine = engine();
            HollowBlobWriter writer = new HollowBlobWriter(engine, task -> pool.execute(() -> {
                completed.incrementAndGet();
                task.run();
            }));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writer.writeSnapshot(out);
            assertEquals(1, completed.get());
            engine.prepareForNextCycle();
            writer.writeDelta(out);
            assertEquals(2, completed.get());
            writer.writeReverseDelta(out);
            assertEquals(3, completed.get());
            assertTrue(out.size() > 0);
            assertFalse(pool.isShutdown());
            assertEquals("available", pool.submit(() -> "available").get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test(expected = RejectedExecutionException.class)
    public void reportsRejectedSerialization() throws Exception {
        HollowBlobWriter writer = new HollowBlobWriter(engine(), task -> {
            throw new RejectedExecutionException();
        });
        writer.writeSnapshot(new ByteArrayOutputStream());
    }
}
