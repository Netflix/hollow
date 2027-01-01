package com.netflix.hollow.api.codegen.perfapi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.netflix.hollow.api.codegen.AbstractHollowAPIGeneratorTest;
import com.netflix.hollow.api.perfapi.HollowObjectTypePerfAPI;
import com.netflix.hollow.core.read.dataaccess.HollowDataAccess;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.read.missing.DefaultMissingDataHandler;
import com.netflix.hollow.core.schema.HollowObjectSchema;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowObjectTypeWriteState;
import com.netflix.hollow.core.write.HollowObjectWriteRecord;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Paths;
import org.junit.Test;

public class HollowPerformanceAPIGeneratorTest extends AbstractHollowAPIGeneratorTest {

  @Test
  public void testGeneratePerformanceApi() throws Exception {
    runPerformanceGenerator("API", "com.netflix.hollow.example.api.performance.generated", MyClass.class);
  }

  @Test
  public void testMissingNumericFieldUsesConfiguredDefault() throws Exception {
    runPerformanceGenerator("API", "codegen.api", MyClass.class);
    HollowObjectSchema schema = new HollowObjectSchema("MyClass", 1);
    schema.addField("oldId", HollowObjectSchema.FieldType.INT);
    HollowWriteStateEngine write = new HollowWriteStateEngine();
    write.addTypeState(new HollowObjectTypeWriteState(schema));
    HollowObjectWriteRecord record = new HollowObjectWriteRecord(schema);
    record.setInt("oldId", 17);
    int ordinal = write.add("MyClass", record);
    HollowReadStateEngine read = StateEngineRoundTripper.roundTripSnapshot(write);

    try (URLClassLoader loader = new URLClassLoader(new URL[]{Paths.get(clazzFolder).toUri().toURL()})) {
      Class<?> apiClass = loader.loadClass("codegen.api.API");
      Object api = apiClass.getConstructor(HollowDataAccess.class).newInstance(read);
      HollowObjectTypePerfAPI type = (HollowObjectTypePerfAPI) apiClass.getField("MyClass").get(api);
      long ref = type.refForOrdinal(ordinal);
      assertEquals(Integer.MIN_VALUE, type.getClass().getMethod("getId", long.class).invoke(type, ref));
      assertNull(type.getClass().getMethod("getIdBoxed", long.class).invoke(type, ref));

      read.setMissingDataHandler(new DefaultMissingDataHandler() {
        @Override
        public int handleInt(String type, int recordOrdinal, String field) {
          assertEquals("MyClass", type);
          assertEquals(ordinal, recordOrdinal);
          assertEquals("id", field);
          return 42;
        }

        @Override
        public long handleLong(String type, int ordinal, String field) {
          return 43L;
        }

        @Override
        public float handleFloat(String type, int ordinal, String field) {
          return 1.5f;
        }

        @Override
        public double handleDouble(String type, int ordinal, String field) {
          return 2.5;
        }
      });
      for (String suffix : new String[]{"", "Boxed"}) {
        assertEquals(17, type.getClass().getMethod("getOldId" + suffix, long.class).invoke(type, ref));
        assertEquals(42, type.getClass().getMethod("getId" + suffix, long.class).invoke(type, ref));
        assertEquals(43L, type.getClass().getMethod("getCount" + suffix, long.class).invoke(type, ref));
        assertEquals(1.5f, type.getClass().getMethod("getScore" + suffix, long.class).invoke(type, ref));
        assertEquals(2.5, type.getClass().getMethod("getPrice" + suffix, long.class).invoke(type, ref));
      }
    }
  }

  @Test
  public void testGeneratedFilesArePlacedInPackageDirectory() throws Exception {
    runPerformanceGenerator("API", "codegen.api", MyClass.class);
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/api/MyClassPerfAPI.java"));
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/api/StringPerfAPI.java"));
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/api/API.java"));
  }

  @Test
  public void testGeneratedFilesDontIncludeUndefinedTypes() throws Exception {
    String schemaResourcePath = "/hollow_code_gen_test.schema";

    // Generate code from schema file
    runPerformanceGeneratorFromSchemaFile("TestSchemaAPI", "codegen.perfapi", schemaResourcePath);

    // Verify valid types exist (types that have complete definitions)
    // Performance API generates PerfAPI classes only for OBJECT types
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/perfapi/TopLevelObjectPerfAPI.java"));
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/perfapi/Object1PerfAPI.java"));
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/perfapi/StringPerfAPI.java"));
    assertNonEmptyFileExists(Paths.get(sourceFolder, "codegen/perfapi/TestSchemaAPI.java"));

    // Verify invalid types do NOT exist (Object2 is undefined, so these should not be generated)
    // Note: Collection types (List, Set, Map) don't generate individual PerfAPI files anyway,
    // but we verify that Object2 itself is not generated
    assertFileDoesNotExist("codegen/perfapi/Object2PerfAPI.java");
    assertFileDoesNotExist("codegen/perfapi/ListOfObject2PerfAPI.java");
    assertFileDoesNotExist("codegen/perfapi/SetOfObject2PerfAPI.java");
    assertFileDoesNotExist("codegen/perfapi/MapOfStringToObject2PerfAPI.java");
    assertFileDoesNotExist("codegen/perfapi/MapOfObject2ToStringPerfAPI.java");
  }

  @SuppressWarnings("unused")
  private static class MyClass {
    int oldId;
    int id;
    long count;
    float score;
    double price;
    String foo;

    public MyClass(int id, String foo) {
      this.id = id;
      this.foo = foo;
    }
  }
}
