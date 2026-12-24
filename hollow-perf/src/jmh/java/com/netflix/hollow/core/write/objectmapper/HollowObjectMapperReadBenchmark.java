package com.netflix.hollow.core.write.objectmapper;

import com.netflix.hollow.api.objects.generic.GenericHollowObject;
import com.netflix.hollow.core.index.HollowHashIndex;
import com.netflix.hollow.core.index.HollowHashIndexResult;
import com.netflix.hollow.core.index.HollowPrimaryKeyIndex;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.read.iterator.HollowOrdinalIterator;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import java.io.IOException;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.LogManager;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * Reads records back into POJOs with {@link HollowObjectMapper#readHollowRecord}, the way a service does
 * when it resolves an index query to objects: every record of a group through a hash index, or a single
 * record through the primary key index. The POJO mixes primitive, inlined and referenced fields.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class HollowObjectMapperReadBenchmark {
    private static final int NUM_GROUPS = 500;
    private static final String TYPE = Segment.class.getSimpleName();

    @Param( {"20", "100"})
    public int recordsPerGroup;

    private HollowReadStateEngine readStateEngine;
    private HollowReadStateEngine otherReadStateEngine;
    private HollowObjectMapper readMapper;
    private HollowHashIndex hashIndex;
    private HollowPrimaryKeyIndex primaryKeyIndex;

    @Setup
    public void setup() throws IOException {
        LogManager.getLogManager().reset();
        readStateEngine = newReadStateEngine();
        otherReadStateEngine = newReadStateEngine();

        readMapper = new HollowObjectMapper(new HollowWriteStateEngine());
        readMapper.initializeTypeState(Segment.class);
        hashIndex = new HollowHashIndex(readStateEngine, TYPE, "", "groupId", "region.value");
        primaryKeyIndex = new HollowPrimaryKeyIndex(readStateEngine, TYPE, "groupId", "segmentId", "region.value");
    }

    private HollowReadStateEngine newReadStateEngine() throws IOException {
        HollowWriteStateEngine writeStateEngine = new HollowWriteStateEngine();
        HollowObjectMapper writeMapper = new HollowObjectMapper(writeStateEngine);
        for (int group = 0; group < NUM_GROUPS; group++) {
            for (int i = 0; i < recordsPerGroup; i++) {
                writeMapper.add(new Segment(group, i));
            }
        }
        return StateEngineRoundTripper.roundTripSnapshot(writeStateEngine);
    }

    @Benchmark
    public Set<Segment> readGroupByHashIndex() {
        long group = ThreadLocalRandom.current().nextInt(NUM_GROUPS);
        HollowHashIndexResult matches = hashIndex.findMatches(group, Region.of(group).value);

        Set<Segment> segments = new HashSet<>();
        HollowOrdinalIterator iter = matches.iterator();
        int ordinal = iter.next();
        while (ordinal != HollowOrdinalIterator.NO_MORE_ORDINALS) {
            segments.add(readMapper.readHollowRecord(new GenericHollowObject(readStateEngine, TYPE, ordinal)));
            ordinal = iter.next();
        }
        return segments;
    }

    @Benchmark
    public Segment readOneByPrimaryKey() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long group = random.nextInt(NUM_GROUPS);
        long segmentId = Segment.segmentId(group, random.nextInt(recordsPerGroup));
        int ordinal = primaryKeyIndex.getMatchingOrdinal(group, segmentId, Region.of(group).value);
        return readMapper.readHollowRecord(new GenericHollowObject(readStateEngine, TYPE, ordinal));
    }

    /** Baseline for {@link #readTwoFromAlternatingStateEngines}. */
    @Benchmark
    public void readTwoFromOneStateEngine(Blackhole blackhole) {
        readTwo(readStateEngine, readStateEngine, blackhole);
    }

    /** One mapper reading the same type from two state engines in turn, as around a double snapshot. */
    @Benchmark
    public void readTwoFromAlternatingStateEngines(Blackhole blackhole) {
        readTwo(readStateEngine, otherReadStateEngine, blackhole);
    }

    private void readTwo(HollowReadStateEngine first, HollowReadStateEngine second, Blackhole blackhole) {
        int ordinal = ThreadLocalRandom.current().nextInt(NUM_GROUPS * recordsPerGroup);
        blackhole.consume(readMapper.readHollowRecord(new GenericHollowObject(first, TYPE, ordinal)));
        blackhole.consume(readMapper.readHollowRecord(new GenericHollowObject(second, TYPE, ordinal)));
    }

    enum Region {
        EAST("east"), WEST("west");

        @HollowInline
        private final String value;

        Region(String value) {
            this.value = value;
        }

        static Region of(long group) {
            return values()[(int) (group % values().length)];
        }
    }

    enum Format {
        STANDARD("standard"), HIGH("high"), ULTRA("ultra");

        @HollowInline
        private final String value;

        Format(String value) {
            this.value = value;
        }
    }

    @HollowPrimaryKey(fields = {"groupId", "segmentId", "region.value"})
    static class Segment {
        private final long segmentId;
        private final Region region;
        @HollowInline
        private final Long groupId;
        @HollowInline
        private final Integer trackId;
        private final Format format;
        @HollowInline
        private final Integer availabilityOffsetMs;
        @HollowTypeName(name = "FileName")
        private final String initFile;
        @HollowTypeName(name = "FileName")
        private final String mediaFile;
        @HollowInline
        private final Long timeOffset;
        @HollowInline
        private final Integer duration;
        @HollowTypeName(name = "TimeScale")
        private final Integer timeScale;
        @HollowInline
        private final Long startNumber;
        @HollowInline
        private final Long totalDurationSeconds;

        Segment(long group, int i) {
            this.segmentId = segmentId(group, i);
            this.region = Region.of(group);
            this.groupId = group;
            this.trackId = i % 4;
            this.format = Format.values()[i % Format.values().length];
            this.availabilityOffsetMs = 2000 * (i % 3);
            this.initFile = "segments/" + group + "/" + segmentId + "/init.mp4";
            this.mediaFile = "segments/" + group + "/" + segmentId + "/media-$Number$.m4s";
            this.timeOffset = 1_000_000L * i;
            this.duration = 2000 + i % 5;
            this.timeScale = i % 2 == 0 ? 90000 : 48000;
            this.startNumber = 1L + i;
            this.totalDurationSeconds = 3600L * (1 + i % 3);
        }

        static long segmentId(long group, int i) {
            return group * 1_000_000 + i;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Segment)) return false;
            Segment that = (Segment) o;
            return segmentId == that.segmentId && region == that.region && Objects.equals(groupId, that.groupId)
                    && Objects.equals(trackId, that.trackId) && format == that.format
                    && Objects.equals(availabilityOffsetMs, that.availabilityOffsetMs)
                    && Objects.equals(initFile, that.initFile) && Objects.equals(mediaFile, that.mediaFile)
                    && Objects.equals(timeOffset, that.timeOffset) && Objects.equals(duration, that.duration)
                    && Objects.equals(timeScale, that.timeScale) && Objects.equals(startNumber, that.startNumber)
                    && Objects.equals(totalDurationSeconds, that.totalDurationSeconds);
        }

        @Override
        public int hashCode() {
            return Objects.hash(segmentId, region, groupId, trackId, format, availabilityOffsetMs, initFile, mediaFile,
                    timeOffset, duration, timeScale, startNumber, totalDurationSeconds);
        }
    }
}
