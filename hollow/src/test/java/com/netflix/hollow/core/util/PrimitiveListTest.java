/**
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
package com.netflix.hollow.core.util;

import static org.junit.Assert.assertEquals;

import java.util.Collections;
import org.junit.Test;

public class PrimitiveListTest {

    @Test
    public void canAppendToListsFromSmallSets() {
        IntList empty = IntList.createIntListFromSet(Collections.emptySet());
        empty.add(11);
        assertEquals(1, empty.size());
        assertEquals(11, empty.get(0));

        IntList singleton = IntList.createIntListFromSet(Collections.singleton(22));
        singleton.add(33);
        assertEquals(2, singleton.size());
        assertEquals(22, singleton.get(0));
        assertEquals(33, singleton.get(1));
    }

    @Test
    public void longListGrowsFromSmallInitialCapacities() {
        for (int capacity = 0; capacity <= 1; capacity++) {
            LongList list = new LongList(capacity);
            list.add(Long.MAX_VALUE);
            list.add(Long.MIN_VALUE);
            assertEquals(2, list.size());
            assertEquals(Long.MAX_VALUE, list.get(0));
            assertEquals(Long.MIN_VALUE, list.get(1));
        }
    }
}
