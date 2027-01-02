/*
 *  Copyright 2026 Netflix, Inc.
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
package com.netflix.hollow.api.client.longevity;

import com.netflix.hollow.api.consumer.longevity.HollowVersionHold;
import com.netflix.hollow.api.sampling.HollowSampler;
import com.netflix.hollow.api.sampling.HollowSamplingDirector;
import com.netflix.hollow.core.memory.MemoryMode;
import com.netflix.hollow.core.memory.pool.ArraySegmentRecycler;
import com.netflix.hollow.core.read.HollowBlobInput;
import com.netflix.hollow.core.read.dataaccess.HollowDataAccess;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.read.engine.HollowTypeDataElements;
import com.netflix.hollow.core.read.engine.HollowTypeReadState;
import com.netflix.hollow.core.read.engine.HollowTypeReadStateShard;
import com.netflix.hollow.core.read.engine.HollowTypeStateListener;
import com.netflix.hollow.core.read.engine.ShardsHolder;
import com.netflix.hollow.core.read.filter.HollowFilterConfig;
import com.netflix.hollow.core.schema.HollowSchema;
import com.netflix.hollow.tools.checksum.HollowChecksum;
import java.util.BitSet;

/**
 * What a hold's type returns as its type state. It answers the populated ordinals and max ordinal of the hold's
 * version, which is all that the {@code getAll…} methods of a generated API read from a type state, so those return
 * the hold's records. Everything else a type state has follows the state engine, and is unsupported here.
 */
final class HeldTypeState extends HollowTypeReadState {
    private final HollowVersionHold hold;
    private final HeldDataAccess dataAccess;

    HeldTypeState(HollowVersionHold hold, HeldDataAccess dataAccess, HollowSchema schema) {
        super(null, MemoryMode.ON_HEAP, schema);
        this.hold = hold;
        this.dataAccess = dataAccess;
    }

    @Override
    public BitSet getPopulatedOrdinals() {
        return hold.getPopulatedOrdinals(schema.getName());
    }

    @Override
    public int maxOrdinal() {
        return getPopulatedOrdinals().length() - 1;
    }

    @Override
    public HollowDataAccess getDataAccess() {
        return dataAccess;
    }

    @Override public BitSet getPreviousOrdinals() { throw followsTheEngine(); }
    @Override public HollowReadStateEngine getStateEngine() { throw followsTheEngine(); }
    @Override public void addListener(HollowTypeStateListener listener) { throw followsTheEngine(); }
    @Override public void removeListener(HollowTypeStateListener listener) { throw followsTheEngine(); }
    @Override public HollowTypeStateListener[] getListeners() { throw followsTheEngine(); }
    @Override public <T extends HollowTypeStateListener> T getListener(Class<T> listenerClazz) { throw followsTheEngine(); }
    @Override public void readSnapshot(HollowBlobInput in, ArraySegmentRecycler recycler, int numShards) { throw followsTheEngine(); }
    @Override public void applyDelta(HollowBlobInput in, HollowSchema deltaSchema, ArraySegmentRecycler recycler, int numShards) { throw followsTheEngine(); }
    @Override protected void invalidate() { throw followsTheEngine(); }
    @Override protected void applyToChecksum(HollowChecksum checksum, HollowSchema withSchema) { throw followsTheEngine(); }
    @Override public long getApproximateHeapFootprintInBytes() { throw followsTheEngine(); }
    @Override public long getApproximateHoleCostInBytes() { throw followsTheEngine(); }
    @Override public int numShards() { throw followsTheEngine(); }
    @Override public ShardsHolder getShardsVolatile() { throw followsTheEngine(); }
    @Override public void updateShardsVolatile(HollowTypeReadStateShard[] shards) { throw followsTheEngine(); }
    @Override public HollowTypeDataElements[] createTypeDataElements(int len) { throw followsTheEngine(); }
    @Override public HollowTypeReadStateShard createTypeReadStateShard(HollowSchema schema, HollowTypeDataElements dataElements, int shardOrdinalShift) { throw followsTheEngine(); }
    @Override public HollowSampler getSampler() { throw followsTheEngine(); }
    @Override public void setSamplingDirector(HollowSamplingDirector director) { throw followsTheEngine(); }
    @Override public void setFieldSpecificSamplingDirector(HollowFilterConfig fieldSpec, HollowSamplingDirector director) { throw followsTheEngine(); }
    @Override public void ignoreUpdateThreadForSampling(Thread t) { throw followsTheEngine(); }

    private UnsupportedOperationException followsTheEngine() {
        return new UnsupportedOperationException("The type state of " + schema.getName() + " in a hold of version "
                + hold.getVersion() + " has only that version's populated ordinals and max ordinal: the rest of a type "
                + "state follows the state engine");
    }
}
