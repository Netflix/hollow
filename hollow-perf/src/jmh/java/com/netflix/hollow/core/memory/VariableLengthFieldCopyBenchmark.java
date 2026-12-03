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
package com.netflix.hollow.core.memory;

import com.netflix.hollow.core.memory.pool.WastefulRecycler;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class VariableLengthFieldCopyBenchmark {
    private static final int SOURCE_OFFSET =
            (1 << WastefulRecycler.DEFAULT_INSTANCE.getLog2OfByteSegmentSize()) - 17;

    @Param({"8", "32", "256", "2048", "16384"})
    public int length;

    private SegmentedByteArray source;
    private ByteData genericSource;
    private ByteDataArray destination;

    @Setup
    public void setUp() {
        source = new SegmentedByteArray(WastefulRecycler.DEFAULT_INSTANCE);
        for (int i = 0; i < length; i++) {
            source.set(SOURCE_OFFSET + i, (byte) i);
        }
        genericSource = source;
        destination = new ByteDataArray();
        destination.copyFrom(source, SOURCE_OFFSET, length);
    }

    @Benchmark
    public ByteDataArray bytewiseCopy() {
        destination.reset();
        destination.copyFrom(genericSource, SOURCE_OFFSET, length);
        return destination;
    }

    @Benchmark
    public ByteDataArray segmentedCopy() {
        destination.reset();
        destination.copyFrom(source, SOURCE_OFFSET, length);
        return destination;
    }
}
