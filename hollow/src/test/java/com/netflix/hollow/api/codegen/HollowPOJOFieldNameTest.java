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
package com.netflix.hollow.api.codegen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.netflix.hollow.core.schema.HollowObjectSchema;
import com.netflix.hollow.core.schema.HollowObjectSchema.FieldType;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import javax.tools.ToolProvider;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class HollowPOJOFieldNameTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void equalsReadsFieldsNamedLikeItsParametersAndLocals() throws Exception {
        for (String name : new String[] {"other", "o"}) {
            Class<?> type = generate(name, FieldType.STRING);
            Object first = type.getDeclaredConstructor().newInstance();
            Object second = type.getDeclaredConstructor().newInstance();
            type.getField(name).set(first, "value");
            assertFalse(first.equals(second));
            type.getField(name).set(second, "value");
            assertEquals(first, second);
        }
    }

    @Test
    public void hashCodeReadsFieldNamedHashCode() throws Exception {
        Class<?> type = generate("hashCode", FieldType.INT);
        Object instance = type.getDeclaredConstructor().newInstance();
        type.getField("hashCode").setInt(instance, 42);
        assertEquals(31 + 42, instance.hashCode());
    }

    @Test
    public void toStringReadsFieldNamedBuilder() throws Exception {
        Class<?> type = generate("builder", FieldType.STRING);
        Object instance = type.getDeclaredConstructor().newInstance();
        type.getField("builder").set(instance, "hello");
        assertEquals("RecordPojo{builder=hello}", instance.toString());
    }

    private Class<?> generate(String name, FieldType fieldType) throws Exception {
        HollowObjectSchema schema = new HollowObjectSchema("RecordPojo", 1);
        schema.addField(name, fieldType);
        String source = new HollowPOJOClassGenerator(
                new HollowWriteStateEngine(), schema, "generated", null).generate();
        File classes = folder.newFolder();
        File file = new File(classes, "RecordPojo.java");
        Files.write(file.toPath(), source.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-d", classes.getPath(), file.getPath()));

        URL[] urls = {classes.toURI().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, getClass().getClassLoader())) {
            return loader.loadClass("generated.RecordPojo");
        }
    }
}
