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
import com.netflix.hollow.core.read.dataaccess.HollowListTypeDataAccess;
import com.netflix.hollow.core.read.dataaccess.HollowMapTypeDataAccess;
import com.netflix.hollow.core.read.dataaccess.HollowObjectTypeDataAccess;
import com.netflix.hollow.core.read.dataaccess.HollowSetTypeDataAccess;
import com.netflix.hollow.core.read.dataaccess.HollowTypeDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowListProxyDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowMapProxyDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowObjectProxyDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowProxyDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowSetProxyDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowTypeProxyDataAccess;
import com.netflix.hollow.core.read.engine.HollowTypeReadState;

/**
 * A hold's data access. Each of its types has a {@link HeldTypeState}, and so answers its populated ordinals and max
 * ordinal for the hold's version: indexes and {@code getAll…} built over it see that version, and nothing reaches the
 * state engine's type state.
 */
final class HeldDataAccess extends HollowProxyDataAccess {
    private final HollowVersionHold hold;

    HeldDataAccess(HollowVersionHold hold) {
        this.hold = hold;
    }

    @Override
    protected HollowTypeProxyDataAccess newTypeProxy(HollowTypeDataAccess typeDataAccess) {
        HollowTypeReadState typeState = new HeldTypeState(hold, this, typeDataAccess.getSchema());
        if (typeDataAccess instanceof HollowObjectTypeDataAccess) {
            return new HollowObjectProxyDataAccess(this) {
                @Override public HollowTypeReadState getTypeState() { return typeState; }
            };
        } else if (typeDataAccess instanceof HollowListTypeDataAccess) {
            return new HollowListProxyDataAccess(this) {
                @Override public HollowTypeReadState getTypeState() { return typeState; }
            };
        } else if (typeDataAccess instanceof HollowSetTypeDataAccess) {
            return new HollowSetProxyDataAccess(this) {
                @Override public HollowTypeReadState getTypeState() { return typeState; }
            };
        } else if (typeDataAccess instanceof HollowMapTypeDataAccess) {
            return new HollowMapProxyDataAccess(this) {
                @Override public HollowTypeReadState getTypeState() { return typeState; }
            };
        }
        return super.newTypeProxy(typeDataAccess);
    }
}
