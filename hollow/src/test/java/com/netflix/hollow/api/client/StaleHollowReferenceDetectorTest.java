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
package com.netflix.hollow.api.client;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.netflix.hollow.api.consumer.HollowConsumer;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class StaleHollowReferenceDetectorTest {

    private static final String MONITOR_THREAD_NAME = "hollow | StaleHollowReferenceDetector | monitor";

    @Test
    public void detectorsShareOneMonitorThread() {
        List<StaleHollowReferenceDetector> detectors = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            StaleHollowReferenceDetector detector = newDetector(new CountingLongevityDetector(1));
            detector.startMonitoring();
            detectors.add(detector);
        }

        assertEquals("All detectors should share one monitor thread", 1, countMonitorThreads());
        assertEquals(50, detectors.size());
    }

    @Test
    public void startMonitoringIsIdempotent() {
        StaleHollowReferenceDetector detector = newDetector(new CountingLongevityDetector(1));
        detector.startMonitoring();
        ScheduledFuture<?> first = detector.getMonitorFuture();

        detector.startMonitoring();

        assertSame(first, detector.getMonitorFuture());
    }

    @Test
    public void housekeepingReportsToTheLongevityDetector() throws InterruptedException {
        CountingLongevityDetector longevityDetector = new CountingLongevityDetector(3);
        StaleHollowReferenceDetector detector = newDetector(longevityDetector);

        detector.startMonitoring(10);

        try {
            assertTrue("Housekeeping should report to the longevity detector every interval",
                    longevityDetector.existenceCalls.await(10, SECONDS));
            assertTrue(longevityDetector.usageCalls.get() >= 2);
        } finally {
            detector.getMonitorFuture().cancel(false);
        }
    }

    @Test
    public void housekeepingContinuesAfterTheLongevityDetectorThrows() throws InterruptedException {
        CountingLongevityDetector longevityDetector = new CountingLongevityDetector(3) {
            @Override
            public void staleReferenceExistenceDetected(int count) {
                super.staleReferenceExistenceDetected(count);
                throw new IllegalStateException("thrown by the test");
            }
        };
        StaleHollowReferenceDetector detector = newDetector(longevityDetector);

        detector.startMonitoring(10);

        try {
            assertTrue("Housekeeping should keep running after a callback throws",
                    longevityDetector.existenceCalls.await(10, SECONDS));
        } finally {
            detector.getMonitorFuture().cancel(false);
        }
    }

    @Test
    public void monitoringDoesNotKeepDiscardedDetectorAliveAndStopsOnceItIsCollected() throws InterruptedException {
        List<ScheduledFuture<?>> futures = new ArrayList<>();
        WeakReference<StaleHollowReferenceDetector> ref = startAndDiscardDetector(futures);
        ScheduledFuture<?> future = futures.get(0);

        for (int i = 0; i < 50 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(100);
        }
        assertNull("Monitoring shouldn't keep a discarded detector alive", ref.get());

        for (int i = 0; i < 100 && !future.isCancelled(); i++) {
            Thread.sleep(50);
        }
        assertTrue("The monitor task should cancel itself once its detector is collected", future.isCancelled());
    }

    private static WeakReference<StaleHollowReferenceDetector> startAndDiscardDetector(
            List<ScheduledFuture<?>> futures) {
        StaleHollowReferenceDetector detector = newDetector(new CountingLongevityDetector(1));
        detector.startMonitoring(10);
        futures.add(detector.getMonitorFuture());
        return new WeakReference<>(detector);
    }

    private static StaleHollowReferenceDetector newDetector(HollowConsumer.ObjectLongevityDetector longevityDetector) {
        return new StaleHollowReferenceDetector(HollowConsumer.ObjectLongevityConfig.DEFAULT_CONFIG, longevityDetector);
    }

    private static long countMonitorThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> MONITOR_THREAD_NAME.equals(t.getName()))
                .count();
    }

    private static class CountingLongevityDetector implements HollowConsumer.ObjectLongevityDetector {
        final CountDownLatch existenceCalls;
        final AtomicInteger usageCalls = new AtomicInteger();

        CountingLongevityDetector(int expectedExistenceCalls) {
            this.existenceCalls = new CountDownLatch(expectedExistenceCalls);
        }

        @Override
        public void staleReferenceExistenceDetected(int count) {
            existenceCalls.countDown();
        }

        @Override
        public void staleReferenceUsageDetected(int count) {
            usageCalls.incrementAndGet();
        }
    }
}
