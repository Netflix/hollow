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
package com.netflix.hollow.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.netflix.hollow.api.codegen.HollowAPIGenerator;
import com.netflix.hollow.core.write.HollowBlobWriter;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowHashKey;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import com.netflix.hollow.core.write.objectmapper.HollowPrimaryKey;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * A generated API is often compiled, or run, with an older Hollow than the one that generated it: a client library is
 * generated and compiled at its own build, and each of its consumers resolves its own Hollow. So what the generator
 * writes has to compile against the baseline release, and once compiled against this Hollow it has to run on the
 * baseline too.
 * <p>
 * The baseline jar comes from this module's build, since from inside the hollow module Gradle resolves an older hollow
 * to the module itself.
 */
public class GeneratedApiBaselineTest {
    private static final int MOVIES = 3;

    /** Reads a snapshot through the generated API, without and with cached types. */
    private static final String CONSUMER = "package baseline;\n"
            + "\n"
            + "import com.netflix.hollow.core.read.engine.HollowBlobReader;\n"
            + "import com.netflix.hollow.core.read.engine.HollowReadStateEngine;\n"
            + "import java.io.FileInputStream;\n"
            + "import java.io.InputStream;\n"
            + "import java.util.Collections;\n"
            + "\n"
            + "public class Consumer {\n"
            + "    public static int readAllMovies(String snapshot) throws Exception {\n"
            + "        HollowReadStateEngine engine = new HollowReadStateEngine();\n"
            + "        try (InputStream in = new FileInputStream(snapshot)) {\n"
            + "            new HollowBlobReader(engine).readSnapshot(in);\n"
            + "        }\n"
            + "        int read = 0;\n"
            + "        for (Object movie : new MovieAPI(engine).getAllMovie())\n"
            + "            read += movie.toString().isEmpty() ? 0 : 1;\n"
            + "        for (Object movie : new MovieAPI(engine, Collections.singleton(\"Movie\")).getAllMovie())\n"
            + "            read += movie.toString().isEmpty() ? 0 : 1;\n"
            + "        return read;\n"
            + "    }\n"
            + "}\n";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void anApiGeneratedWithDefaultOptionsCompilesAndRunsWithTheBaseline() throws Exception {
        assertCompilesAndRunsWithTheBaseline(new HollowAPIGenerator.Builder());
    }

    @Test
    public void anApiWithParameterizedClassNamesCompilesAndRunsWithTheBaseline() throws Exception {
        assertCompilesAndRunsWithTheBaseline(new HollowAPIGenerator.Builder().withParameterizeAllClassNames(true));
    }

    @Test
    public void anApiWithTheNextMajorVersionsDefaultsCompilesAndRunsWithTheBaseline() throws Exception {
        HollowAPIGenerator.Builder builder = new HollowAPIGenerator.Builder() {
            {
                config.initWithNextMajorVersionDefaults_V3();
            }
        };
        assertCompilesAndRunsWithTheBaseline(builder.withErgonomicShortcuts().withGeneratedAnnotation());
    }

    private void assertCompilesAndRunsWithTheBaseline(HollowAPIGenerator.Builder builder) throws Exception {
        String baseline = System.getProperty("hollow.generatedApiBaseline");
        assertNotNull("the build sets hollow.generatedApiBaseline to the baseline Hollow jar", baseline);
        String thisHollow = new File(HollowAPIGenerator.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .getPath();

        File source = folder.newFolder();
        builder.withDataModel(Movie.class)
                .withAPIClassname("MovieAPI")
                .withPackageName("baseline")
                .withDestination(source.getPath())
                .build()
                .generateSourceFiles();
        assertEquals("compiled against the baseline", "", compile(source, folder.newFolder(), baseline));

        // as a client library built with this Hollow, whose consumer resolved the baseline
        File api = folder.newFolder();
        assertEquals("", compile(source, api, thisHollow));
        File consumerSource = folder.newFolder();
        Files.write(consumerSource.toPath().resolve("Consumer.java"), CONSUMER.getBytes(StandardCharsets.UTF_8));
        File consumer = folder.newFolder();
        assertEquals("", compile(consumerSource, consumer, baseline + File.pathSeparator + api));

        URL[] classpath = {new File(baseline).toURI().toURL(), api.toURI().toURL(), consumer.toURI().toURL()};
        try (URLClassLoader loader = new URLClassLoader(classpath, ClassLoader.getSystemClassLoader().getParent())) {
            Object read = loader.loadClass("baseline.Consumer").getMethod("readAllMovies", String.class)
                    .invoke(null, snapshot().getPath());
            assertEquals(2 * MOVIES, read);
        }
    }

    /** @return the compiler's errors, empty if the sources compile against the classpath alone */
    private static String compile(File source, File classes, String classpath) throws IOException {
        List<String> args = new ArrayList<>(Arrays.asList("-classpath", classpath, "-proc:none", "-nowarn", "-d",
                classes.getPath()));
        try (Stream<Path> files = Files.walk(source.toPath())) {
            args.addAll(files.map(Path::toString).filter(file -> file.endsWith(".java")).collect(Collectors.toList()));
        }
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int result = ToolProvider.getSystemJavaCompiler().run(null, errors, errors, args.toArray(new String[0]));
        return result == 0 ? "" : errors.toString();
    }

    private File snapshot() throws IOException {
        HollowWriteStateEngine engine = new HollowWriteStateEngine();
        HollowObjectMapper mapper = new HollowObjectMapper(engine);
        for (int id = 1; id <= MOVIES; id++)
            mapper.add(new Movie(id, new Actor(id, "actor " + id)));
        File snapshot = folder.newFile();
        try (OutputStream out = new FileOutputStream(snapshot)) {
            new HollowBlobWriter(engine).writeSnapshot(out);
        }
        return snapshot;
    }

    @HollowPrimaryKey(fields = "id")
    static class Movie {
        long id;
        String title;
        boolean released;
        List<Actor> cast;
        @HollowHashKey(fields = "value")
        Set<String> tags;
        Map<String, Actor> roles;

        Movie(long id, Actor actor) {
            this.id = id;
            this.title = "movie " + id;
            this.released = id % 2 == 0;
            this.cast = Collections.singletonList(actor);
            this.tags = Collections.singleton("tag " + id);
            this.roles = Collections.singletonMap("lead", actor);
        }
    }

    static class Actor {
        long id;
        String name;

        Actor(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }
}
