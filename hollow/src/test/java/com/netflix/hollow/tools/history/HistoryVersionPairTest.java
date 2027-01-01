/**
 * Copyright 2016 the original author or authors.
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
package com.netflix.hollow.tools.history;

import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import org.junit.Test;

import static com.netflix.hollow.core.HollowConstants.VERSION_NONE;
import static org.junit.Assert.assertEquals;

public class HistoryVersionPairTest {
    private final HollowWriteStateEngine writer = new HollowWriteStateEngine();
    private final HollowObjectMapper mapper = new HollowObjectMapper(writer);

    private HollowReadStateEngine snapshot(int value) throws Exception {
        mapper.add(value);
        return StateEngineRoundTripper.roundTripSnapshot(writer);
    }

    private void delta(HollowReadStateEngine engine, int value) throws Exception {
        mapper.add(value);
        StateEngineRoundTripper.roundTripDelta(writer, engine);
    }

    private void assertPair(HollowHistoricalState state, long from, long to) {
        assertEquals(from, state.getFromVersion());
        assertEquals(to, state.getVersion());
    }

    @Test
    public void legacyConstructorDoesNotInferSourceFromReverseDelta() throws Exception {
        HollowHistoricalState reverse = historyWithReverseDelta(snapshot(201)).getHistoricalStates()[0];
        assertEquals(201, reverse.getDataAccess().getVersion());
        HollowHistoricalState legacy = new HollowHistoricalState(reverse.getVersion(), reverse.getKeyOrdinalMapping(),
                reverse.getDataAccess(), reverse.getHeaderEntries());
        assertPair(legacy, VERSION_NONE, 201);
    }

    @Test
    public void legacyConstructorWithoutDataAccessHasUnknownSource() {
        assertPair(new HollowHistoricalState(201, null, null, null), VERSION_NONE, 201);
    }

    @Test
    public void forwardDeltaWithNoOlderRow() throws Exception {
        HollowReadStateEngine engine = snapshot(101);
        HollowHistory restarted = new HollowHistory(engine, 101, 5);
        delta(engine, 201);
        restarted.deltaOccurred(201);
        assertPair(restarted.getHistoricalStates()[0], 101, 201);
    }

    @Test
    public void reverseDeltaDisplaysChronologicalOrder() throws Exception {
        HollowReadStateEngine forward = snapshot(201);
        HollowReadStateEngine reverse = snapshot(201);
        HollowHistory history = new HollowHistory(forward, reverse, 201, 201, 5);
        delta(reverse, 101);
        history.reverseDeltaOccurred(101);
        assertPair(history.getHistoricalStates()[0], 101, 201);
    }

    @Test
    public void doubleSnapshotPreservesEarlierPairsAndUsesLivePredecessor() throws Exception {
        HollowReadStateEngine engine = snapshot(101);
        HollowHistory live = new HollowHistory(engine, 101, 5);
        delta(engine, 103);
        live.deltaOccurred(103);
        live.doubleSnapshotOccurred(snapshot(201), 201);
        assertPair(live.getHistoricalStates()[0], 103, 201);
        assertPair(live.getHistoricalStates()[1], 101, 103);
    }

    private HollowHistory historyWithReverseDelta(HollowReadStateEngine forward) throws Exception {
        // Keep the forward writer at 201 so its next delta starts from the same version.
        HollowWriteStateEngine reverseWriter = new HollowWriteStateEngine();
        HollowObjectMapper reverseMapper = new HollowObjectMapper(reverseWriter);
        reverseMapper.add(201);
        HollowReadStateEngine reverse = StateEngineRoundTripper.roundTripSnapshot(reverseWriter);
        HollowHistory history = new HollowHistory(forward, reverse, 201, 201, 5);
        reverseMapper.add(101);
        StateEngineRoundTripper.roundTripDelta(reverseWriter, reverse);
        history.reverseDeltaOccurred(101);
        return history;
    }

    @Test
    public void doubleSnapshotPreservesReverseDeltaPair() throws Exception {
        HollowHistory history = historyWithReverseDelta(snapshot(201));
        history.doubleSnapshotOccurred(snapshot(301), 301);

        HollowHistoricalState[] states = history.getHistoricalStates();
        assertEquals(2, states.length);
        assertPair(states[0], 201, 301);
        assertPair(states[1], 101, 201);
    }

    @Test
    public void doubleSnapshotPreservesForwardAndReverseDeltaPairs() throws Exception {
        HollowReadStateEngine forward = snapshot(201);
        HollowHistory history = historyWithReverseDelta(forward);
        delta(forward, 301);
        history.deltaOccurred(301);
        history.doubleSnapshotOccurred(snapshot(401), 401);

        HollowHistoricalState[] states = history.getHistoricalStates();
        assertEquals(3, states.length);
        assertPair(states[0], 301, 401);
        assertPair(states[1], 201, 301);
        assertPair(states[2], 101, 201);
    }
}
