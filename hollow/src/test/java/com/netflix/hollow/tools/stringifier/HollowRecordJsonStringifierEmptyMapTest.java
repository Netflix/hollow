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
package com.netflix.hollow.tools.stringifier;

import static org.junit.Assert.assertTrue;

import com.netflix.hollow.core.write.objectmapper.TypeE;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

@RunWith(Parameterized.class)
public class HollowRecordJsonStringifierEmptyMapTest extends AbstractHollowRecordStringifierTest {
    private final boolean prettyPrint;
    private final boolean collapseAllSingleFieldObjects;

    @Parameterized.Parameters(name = "pretty={0},collapse={1}")
    public static Collection<Object[]> modes() {
        return Arrays.asList(new Object[][] {
                {false, false},
                {false, true},
                {true, false},
                {true, true}
        });
    }

    public HollowRecordJsonStringifierEmptyMapTest(boolean prettyPrint,
                                                  boolean collapseAllSingleFieldObjects) {
        this.prettyPrint = prettyPrint;
        this.collapseAllSingleFieldObjects = collapseAllSingleFieldObjects;
    }

    @Test
    public void emptyMapsWithObjectKeysUseArrays() throws IOException {
        String json = stringifyEmptyMaps();
        assertTrue("Complex object keys should retain the array representation: " + json,
                json.contains("\"map\": []"));
    }

    @Test
    public void emptyMapsWithListKeysUseArrays() throws IOException {
        String json = stringifyEmptyMaps();
        assertTrue("List keys should retain the array representation: " + json,
                json.contains("\"mapWithList\": []"));
    }

    @Test
    public void emptyMapsWithStringKeysRemainObjects() throws IOException {
        String json = stringifyEmptyMaps();
        assertTrue("String keys should retain the object representation: " + json,
                json.contains("\"mapWithString\": { }"));
    }

    private String stringifyEmptyMaps() throws IOException {
        HollowRecordJsonStringifier stringifier =
                new HollowRecordJsonStringifier(prettyPrint, collapseAllSingleFieldObjects);
        TypeE value = new TypeE(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());
        return stringifyType(TypeE.class, stringifier, value);
    }
}
