package com.netflix.hollow.diffview;

import com.netflix.hollow.core.index.key.PrimaryKey;
import com.netflix.hollow.core.read.HollowBlobInput;
import com.netflix.hollow.core.read.engine.HollowBlobReader;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.write.HollowBlobWriter;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import com.netflix.hollow.core.write.objectmapper.HollowPrimaryKey;
import com.netflix.hollow.diffview.effigy.HollowEffigy;
import com.netflix.hollow.diffview.effigy.HollowEffigyFactory;
import com.netflix.hollow.diffview.effigy.HollowRecordDiffUI;
import com.netflix.hollow.diffview.effigy.pairer.HollowEffigyFieldPairer;
import com.netflix.hollow.diffview.effigy.pairer.HollowEffigyFieldPairer.EffigyFieldPair;
import com.netflix.hollow.diffview.effigy.pairer.exact.HistoryExactRecordMatcher;
import com.netflix.hollow.history.ui.HollowHistoryUI;
import com.netflix.hollow.tools.diff.HollowDiff;
import com.netflix.hollow.tools.history.HollowHistory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Assert;
import org.junit.Test;

public class HollowEffigyFieldPairerTest {

    @HollowPrimaryKey(fields = "id")
    static class ContainerRecord {
        int id;
        Set<String> set;
        Map<String, String> map;
        List<String> list;

        ContainerRecord(int id, Set<String> set, Map<String, String> map, List<String> list) {
            this.id = id;
            this.set = set;
            this.map = map;
            this.list = list;
        }
    }

    @Test
    public void testTheSameObjects() throws IOException {
        HollowDiff diff = new FakeHollowDiffGenerator().createFakeDiff();

        HollowRecordDiffUI diffUI = new HollowHistoryUI("", (HollowHistory) null);
        HollowObjectDiffViewGenerator diffGenerator = new HollowObjectDiffViewGenerator(diff.getFromStateEngine(), diff.getToStateEngine(), diffUI, "TypeA", 0, 0);

        HollowDiffViewRow diffViewRows = diffGenerator.getHollowDiffViewRows();
        Assert.assertFalse(diffViewRows.getFieldPair().isDiff());
    }

    @Test
    public void testFromEmpty() throws IOException {
        HollowDiff diff = new FakeHollowDiffGenerator().createFakeDiff();

        HollowRecordDiffUI diffUI = new HollowHistoryUI("", (HollowHistory) null);
        HollowObjectDiffViewGenerator diffGenerator = new HollowObjectDiffViewGenerator(diff.getFromStateEngine(), diff.getToStateEngine(), diffUI, "TypeA", -1, 0);

        HollowDiffViewRow diffViewRows = diffGenerator.getHollowDiffViewRows();
        Assert.assertTrue(diffViewRows.getFieldPair().isDiff());
    }

    @Test
    public void testToEmpty() throws IOException {
        HollowDiff diff = new FakeHollowDiffGenerator().createFakeDiff();

        HollowRecordDiffUI diffUI = new HollowHistoryUI("", (HollowHistory) null);
        HollowObjectDiffViewGenerator diffGenerator = new HollowObjectDiffViewGenerator(diff.getFromStateEngine(), diff.getToStateEngine(), diffUI, "TypeA", 0, -1);

        HollowDiffViewRow diffViewRows = diffGenerator.getHollowDiffViewRows();
        Assert.assertTrue(diffViewRows.getFieldPair().isDiff());
    }

    @Test
    public void testBothEmpty() throws IOException {
        HollowDiff diff = new FakeHollowDiffGenerator().createFakeDiff();

        HollowRecordDiffUI diffUI = new HollowHistoryUI("", (HollowHistory) null);
        HollowObjectDiffViewGenerator diffGenerator = new HollowObjectDiffViewGenerator(diff.getFromStateEngine(), diff.getToStateEngine(), diffUI, "TypeA", -1, -1);

        HollowDiffViewRow diffViewRows = diffGenerator.getHollowDiffViewRows();
        Assert.assertFalse(diffViewRows.getFieldPair().isDiff());
    }

    @Test
    public void testReorderedSetAndMapIgnoredAsOrderingDiff() throws IOException {
        HollowReadStateEngine fromState = writeState(
                new ContainerRecord(1,
                        new LinkedHashSet<>(Arrays.asList("a", "b", "c", "d", "e")),
                        mapOf("k1", "v1", "k2", "v2", "k3", "v3", "k4", "v4", "k5", "v5"),
                        Arrays.asList("first", "second")),
                null
        );
        // Add a padding record first so element/key ordinals shift and hash-table iteration order changes
        HollowReadStateEngine toState = writeState(
                new ContainerRecord(1,
                        new LinkedHashSet<>(Arrays.asList("e", "d", "c", "b", "a")),
                        mapOf("k5", "v5", "k4", "v4", "k3", "v3", "k2", "v2", "k1", "v1"),
                        Arrays.asList("first", "second")),
                new ContainerRecord(2,
                        new LinkedHashSet<>(Arrays.asList("pad0", "pad1")),
                        mapOf("pk0", "pv0", "pk1", "pv1"),
                        Collections.singletonList("pad"))
        );

        HollowEffigyFactory factory = new HollowEffigyFactory();
        HollowEffigy fromRoot = factory.effigy(fromState, "ContainerRecord", 0);
        HollowEffigy toRoot = factory.effigy(toState, "ContainerRecord", 1);

        HollowEffigy fromSet = (HollowEffigy) fromRoot.getFields().get(1).getValue();
        HollowEffigy toSet = (HollowEffigy) toRoot.getFields().get(1).getValue();
        List<EffigyFieldPair> setPairs = HollowEffigyFieldPairer.pair(fromSet, toSet, Collections.emptyMap());
        Assert.assertTrue("Expected shifted set indices to exercise reordering",
                setPairs.stream().anyMatch(p -> p.getFromIdx() != p.getToIdx()));
        for (EffigyFieldPair pair : setPairs) {
            Assert.assertFalse("Set element reordering should not be an ordering diff", pair.isOrderingDiff());
        }

        HollowEffigy fromMap = (HollowEffigy) fromRoot.getFields().get(2).getValue();
        HollowEffigy toMap = (HollowEffigy) toRoot.getFields().get(2).getValue();
        List<EffigyFieldPair> mapPairs = HollowEffigyFieldPairer.pair(fromMap, toMap, Collections.emptyMap());
        Assert.assertTrue("Expected shifted map indices to exercise reordering",
                mapPairs.stream().anyMatch(p -> p.getFromIdx() != p.getToIdx()));
        for (EffigyFieldPair pair : mapPairs) {
            Assert.assertFalse("Map entry reordering should not be an ordering diff", pair.isOrderingDiff());
        }

        // Also verify match-hint pairing path ignores Set/Map reordering
        Map<String, PrimaryKey> hints = Collections.singletonMap("String", new PrimaryKey("String", "value"));
        for (EffigyFieldPair pair : HollowEffigyFieldPairer.pair(fromSet, toSet, hints)) {
            Assert.assertFalse("Set element reordering with matchHint should not be an ordering diff", pair.isOrderingDiff());
        }
        for (EffigyFieldPair pair : HollowEffigyFieldPairer.pair(fromMap, toMap, hints)) {
            Assert.assertFalse("Map entry reordering with matchHint should not be an ordering diff", pair.isOrderingDiff());
        }

        HollowRecordDiffUI diffUI = new HollowHistoryUI("", (HollowHistory) null);
        HollowObjectDiffViewGenerator generator = new HollowObjectDiffViewGenerator(
                fromState, toState, diffUI, "ContainerRecord", 0, 1);
        HollowDiffView view = new HollowDiffView("ContainerRecord", 0, 1,
                generator.getHollowDiffViewRows(), HistoryExactRecordMatcher.INSTANCE);
        view.resetView();

        HollowDiffViewRow setRow = view.getRootRow().getChildren().get(1);
        for (HollowDiffViewRow child : setRow.getChildren()) {
            Assert.assertFalse("Reordered set child should stay collapsed", child.isVisible());
        }
        HollowDiffViewRow mapRow = view.getRootRow().getChildren().get(2);
        for (HollowDiffViewRow child : mapRow.getChildren()) {
            Assert.assertFalse("Reordered map child should stay collapsed", child.isVisible());
        }
    }

    @Test
    public void testReorderedListStillReportsOrderingDiff() throws IOException {
        HollowReadStateEngine fromState = writeState(
                new ContainerRecord(1,
                        Collections.singleton("only"),
                        Collections.singletonMap("k", "v"),
                        Arrays.asList("first", "second")),
                null
        );
        HollowReadStateEngine toState = writeState(
                new ContainerRecord(1,
                        Collections.singleton("only"),
                        Collections.singletonMap("k", "v"),
                        Arrays.asList("second", "first")),
                null
        );

        HollowRecordDiffUI diffUI = new HollowHistoryUI("", (HollowHistory) null);
        HollowObjectDiffViewGenerator generator = new HollowObjectDiffViewGenerator(
                fromState, toState, diffUI, "ContainerRecord", 0, 0);
        HollowDiffView view = new HollowDiffView("ContainerRecord", 0, 0,
                generator.getHollowDiffViewRows(), HistoryExactRecordMatcher.INSTANCE);
        view.resetView();

        HollowDiffViewRow listRow = view.getRootRow().getChildren().get(3);
        Assert.assertTrue("Reordered list should report ordering diff",
                listRow.getChildren().stream().anyMatch(c -> c.getFieldPair().isOrderingDiff()));
        Assert.assertTrue("Reordered list children should be visible after resetView",
                listRow.getChildren().stream().anyMatch(HollowDiffViewRow::isVisible));
    }

    private static Map<String, String> mapOf(String... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return map;
    }

    private static HollowReadStateEngine writeState(ContainerRecord target, ContainerRecord padding) throws IOException {
        HollowWriteStateEngine writeEngine = new HollowWriteStateEngine();
        HollowObjectMapper mapper = new HollowObjectMapper(writeEngine);
        mapper.doNotUseDefaultHashKeys();
        if (padding != null) {
            mapper.add(padding);
        }
        mapper.add(target);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        new HollowBlobWriter(writeEngine).writeSnapshot(baos);
        HollowReadStateEngine readEngine = new HollowReadStateEngine();
        new HollowBlobReader(readEngine).readSnapshot(HollowBlobInput.serial(baos.toByteArray()));
        return readEngine;
    }

}