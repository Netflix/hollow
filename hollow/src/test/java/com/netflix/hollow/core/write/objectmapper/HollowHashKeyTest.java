/*
 * Copyright 2016 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.netflix.hollow.core.write.objectmapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.netflix.hollow.core.write.HollowWriteStateEngine;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

public class HollowHashKeyTest {
    private final HollowObjectMapper mapper = new HollowObjectMapper(new HollowWriteStateEngine());
    private final Logger logger = Logger.getLogger(HollowObjectTypeMapper.class.getName());
    private final Handler handler = mock(Handler.class);
    private final Level originalLevel = logger.getLevel();

    @Before
    public void captureWarnings() {
        logger.setLevel(Level.WARNING);
        logger.addHandler(handler);
    }

    @After
    public void restoreLogger() {
        logger.removeHandler(handler);
        logger.setLevel(originalLevel);
    }

    @Test
    public void warnsOnListDuringInitialisationAndStillWritesRecords() {
        mapper.initializeTypeState(WithList.class);
        assertWarningFor("WithList.names");

        mapper.add(new WithList());
        mapper.add(new WithList());
        verifyNoMoreInteractions(handler);
    }

    @Test
    public void warnsOnPrimitiveField() {
        mapper.initializeTypeState(WithPrimitive.class);

        assertWarningFor("WithPrimitive.id");
    }

    @Test
    public void checksTheDeclaredFieldTypeWhenTwoFieldsShareAHollowTypeName() {
        mapper.initializeTypeState(SharedTypeName.class);

        assertWarningFor("SharedTypeName.list");
    }

    @Test
    public void acceptsSetsAndMapsAndIgnoresUnannotatedFields() {
        mapper.initializeTypeState(ValidFields.class);

        verifyNoInteractions(handler);
    }

    private void assertWarningFor(String field) {
        ArgumentCaptor<LogRecord> warning = ArgumentCaptor.forClass(LogRecord.class);
        verify(handler).publish(warning.capture());
        assertThat(warning.getValue().getLevel()).isEqualTo(Level.WARNING);
        assertThat(warning.getValue().getMessage()).contains("@HollowHashKey", field, "Set", "Map");
    }

    static class WithList {
        @HollowHashKey(fields = "value")
        List<String> names = Collections.singletonList("Alice");
    }

    static class WithPrimitive {
        @HollowHashKey(fields = "value")
        int id;
    }

    static class SharedTypeName {
        @HollowTypeName(name = "Shared")
        @HollowHashKey(fields = "value")
        Set<String> set;

        @HollowTypeName(name = "Shared")
        @HollowHashKey(fields = "value")
        List<String> list;
    }

    static class ValidFields {
        @HollowHashKey(fields = "value")
        Set<String> names;

        @HollowHashKey(fields = "value")
        HashMap<String, Integer> counts;

        List<String> aliases;
    }
}
