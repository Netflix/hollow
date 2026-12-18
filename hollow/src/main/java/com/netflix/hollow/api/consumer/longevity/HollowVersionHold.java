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
package com.netflix.hollow.api.consumer.longevity;

import com.netflix.hollow.api.consumer.HollowConsumer;
import com.netflix.hollow.api.custom.HollowAPI;
import com.netflix.hollow.core.read.dataaccess.HollowDataAccess;
import java.util.BitSet;
import java.util.Map;

/**
 * A version of a held-mode consumer's data that stays readable, exactly, while the consumer's state engine moves on.
 * <p>
 * A hold is not tracked by the stale-reference detector and does not depend on garbage collection: it keeps its version
 * until {@link #close()}. Obtain one with {@link HollowConsumer#holdVersion(long)}.
 * <p>
 * A hold reads the state engine it was taken on. A double snapshot loads the data into a new state engine, and holds
 * taken before it keep reading the old one, which applies no more deltas and stays in memory while any of them is
 * referenced.
 */
public interface HollowVersionHold extends AutoCloseable {

    /**
     * @return the held version
     */
    long getVersion();

    /**
     * @return this version's own header tags, read-only
     */
    Map<String, String> getHeaderTags();

    /**
     * Returns an API of the given class that reads exactly this version, including its {@code getAll…} methods, which
     * return this version's records whichever version of Hollow generated the API. They read
     * {@link #getPopulatedOrdinals(String)}, and fail as it does on a closed hold. The API is created once per class
     * and never uses cached types, whose caches follow the state engine.
     *
     * @param apiClass {@code HollowAPI} or a generated API class
     * @param <T> the type of the API
     * @return the API
     */
    <T extends HollowAPI> T getAPI(Class<T> apiClass);

    /**
     * Returns a data access that reads exactly this version, by ordinal. Its types report this version's populated
     * ordinals and max ordinal, from {@link #getPopulatedOrdinals(String)}. Their type state answers those too and
     * nothing else: whatever else a type state has follows the state engine, and throws
     * {@code UnsupportedOperationException}. A {@code HollowUniqueKeyIndex} or {@code HollowHashIndex} built over it
     * sees this version and never follows refreshes; {@code HollowPrimaryKeyIndex} needs a state engine.
     *
     * @return the data access
     */
    HollowDataAccess getDataAccess();

    /**
     * Returns the ordinals of a type populated in this version: the state engine's, with each later delta undone,
     * without transitions. The first call for a type waits for a delta being applied; later calls return the same set.
     *
     * @param type the type name
     * @return the populated ordinals, read-only, or null if this version has no such type
     * @throws IllegalStateException if the hold is closed, or if called while a delta is applied, as from a refresh
     * listener's blobLoaded or a type state listener
     */
    BitSet getPopulatedOrdinals(String type);

    /**
     * Returns the changes from an older hold's version to this one, combined from the deltas the consumer applied
     * between them, without transitions. Diff before closing either hold: removed records are read through the older one.
     *
     * @param older the hold to diff from
     * @return the diff, not incremental if the two holds read different state engines: across a snapshot, or of
     * different consumers
     * @throws IllegalStateException if either hold is closed
     */
    HollowVersionDiff diffFrom(HollowVersionHold older);

    /**
     * @return the deltas, forward and reverse, that the state engine this hold reads has applied past its version. A
     * state engine that a double snapshot replaced applies no more, so its holds' counts stay where they are.
     */
    int getDeltasBehindEngine();

    /**
     * @return the transitions that {@link HollowConsumer#holdVersion(long)} applied to reach this version: 0 if it held
     * the version without a refresh, and a snapshot and the deltas after it if it took one
     */
    int getTransitionsApplied();

    /**
     * Releases the version. The release takes effect at the next delta, without tracking readers: everything read
     * through the hold, including objects created after the close, stays correct until the second delta after the
     * close. Later reads go to the state engine, are logged as errors and are counted in
     * {@link LongevityStats#getReadsAfterRelease()}. A state engine that a double snapshot
     * replaced applies no more deltas, so reads through its holds stay correct. Closing more than once has no further
     * effect.
     */
    @Override
    void close();
}
