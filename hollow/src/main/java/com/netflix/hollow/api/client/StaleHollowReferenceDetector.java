/*
 *  Copyright 2016-2019 Netflix, Inc.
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

import static com.netflix.hollow.core.util.Threads.daemonThread;

import com.netflix.hollow.api.consumer.HollowConsumer;
import com.netflix.hollow.api.custom.HollowAPI;
import com.netflix.hollow.api.sampling.EnabledSamplingDirector;
import com.netflix.hollow.core.read.dataaccess.HollowDataAccess;
import com.netflix.hollow.core.read.dataaccess.proxy.HollowProxyDataAccess;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.tools.history.HollowHistoricalStateDataAccess;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detect stale Hollow references and USAGE of stale hollow references.
 *
 * When obtaining a reference to a hollow object, this reference is not intended to be held on to indefinitely.  This
 * class detects whether references are held and/or used beyond some expected lifetime.
 *
 * If objects are detected as held beyond some grace period but not used beyond that period, then they will be detached,
 * so they do not hang on to the entire historical data store beyond some length of time.
 *
 * This class is also responsible for notifying the HollowUpdateListener if stale references or usage is detected.
 */
public class StaleHollowReferenceDetector {

    private static final Logger LOG = Logger.getLogger(StaleHollowReferenceDetector.class.getName());

    /// Every HOUSEKEEPING_INTERVAL, in milliseconds, check to see whether
    /// a) We should transition from the GRACE_PERIOD to the DISABLE_TEST_PERIOD
    /// b) any object in the DISABLE_TEST_PERIOD has been accessed
    /// c) any hollow objects are referenced which we expect to be unreferenced
    /// and do the appropriate disabling / send the appropriate signals to the update listener.
    private static final long HOUSEKEEPING_INTERVAL = 30000L;
    private static final EnabledSamplingDirector ENABLED_SAMPLING_DIRECTOR = new EnabledSamplingDirector();

    private final List<HollowWeakReferenceHandle> handles;

    private final HollowConsumer.ObjectLongevityConfig config;

    private final HollowConsumer.ObjectLongevityDetector detector;

    private final StackTraceRecorder stackTraceRecorder;

    private ScheduledFuture<?> monitor;

    public StaleHollowReferenceDetector(HollowConsumer.ObjectLongevityConfig config, HollowConsumer.ObjectLongevityDetector detector) {
        this.handles = new ArrayList<HollowWeakReferenceHandle>();
        this.config = config;
        this.detector = detector;
        this.stackTraceRecorder = new StackTraceRecorder(25);
    }

    synchronized boolean isKnownAPIHandle(HollowAPI api) {
        for(HollowWeakReferenceHandle handle : handles)
            if(handle.isAPIHandled(api))
                return true;
        return false;
    }

    synchronized void newAPIHandle(HollowAPI api) {
        for(HollowWeakReferenceHandle handle : handles)
            handle.newAPIAvailable(api);
        handles.add(new HollowWeakReferenceHandle(api));
    }

    private synchronized int countStaleReferenceExistenceSignals() {
        int signals = 0;

        for(HollowWeakReferenceHandle handle : handles) {
            if(handle.isExistingStaleReferenceHint())
                signals++;
        }

        return signals;
    }

    private synchronized int countStaleReferenceUsageSignals() {
        int signals = 0;

        for(HollowWeakReferenceHandle handle : handles) {
            if(handle.hasBeenUsedSinceReset())
                signals++;
        }

        return signals;
    }

    private synchronized void housekeeping() {
        Iterator<HollowWeakReferenceHandle> iter = handles.iterator();
        while(iter.hasNext()) {
            HollowWeakReferenceHandle handle = iter.next();
            handle.housekeeping();
            if(handle.isFinished())
                iter.remove();
        }
    }

    /**
     * Starts running housekeeping for this detector every {@code HOUSEKEEPING_INTERVAL}. Calling it again has no
     * effect.
     * <p>
     * All detectors share one daemon thread, so the number of threads doesn't grow with the number of consumers, and a
     * discarded consumer doesn't leave a thread behind until it's garbage collected. The scheduled task holds this
     * detector weakly, so monitoring doesn't keep a discarded consumer alive, and it cancels itself once the detector
     * has been collected.
     */
    public void startMonitoring() {
        startMonitoring(HOUSEKEEPING_INTERVAL);
    }

    // Visible for testing
    synchronized void startMonitoring(long intervalMillis) {
        if (monitor == null) {
            Monitor task = new Monitor(this);
            task.future = SharedMonitor.EXECUTOR.scheduleWithFixedDelay(
                    task, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
            monitor = task.future;
        }
    }

    // Visible for testing
    synchronized ScheduledFuture<?> getMonitorFuture() {
        return monitor;
    }

    public StackTraceRecorder getStaleReferenceStackTraceRecorder() {
        return stackTraceRecorder;
    }

    /**
     * Holds the single daemon thread that runs housekeeping for every detector. It's created on first use.
     */
    private static final class SharedMonitor {
        static final ScheduledExecutorService EXECUTOR = create();

        private static ScheduledExecutorService create() {
            ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                    r -> daemonThread(r, StaleHollowReferenceDetector.class, "monitor"));
            // Drop a cancelled task from the queue straight away instead of when its next run would have been due.
            executor.setRemoveOnCancelPolicy(true);
            return executor;
        }
    }

    /**
     * One detector's periodic housekeeping. It holds the detector weakly and cancels itself once the detector has been
     * garbage collected.
     */
    private static final class Monitor implements Runnable {

        private final WeakReference<StaleHollowReferenceDetector> ref;

        private volatile ScheduledFuture<?> future;

        Monitor(StaleHollowReferenceDetector parent) {
            this.ref = new WeakReference<>(parent);
        }

        @Override
        public void run() {
            StaleHollowReferenceDetector parent = ref.get();
            if (parent == null) {
                ScheduledFuture<?> f = future;
                if (f != null) {
                    f.cancel(false);
                }
                return;
            }

            try {
                parent.housekeeping();

                parent.detector.staleReferenceExistenceDetected(parent.countStaleReferenceExistenceSignals());
                parent.detector.staleReferenceUsageDetected(parent.countStaleReferenceUsageSignals());
            } catch (RuntimeException e) {
                // If this escaped, the executor would silently stop running this detector's housekeeping. Log it and
                // try again next interval instead. Other detectors are unaffected either way.
                LOG.log(Level.WARNING, "Stale Hollow reference housekeeping failed", e);
            }
        }
    }

    private class HollowWeakReferenceHandle {
        private final WeakReference<HollowAPI> apiHandle;
        private final WeakReference<Object> siblingHandle;
        private long gracePeriodBeginTimestamp = Long.MAX_VALUE;

        private Object sibling;

        private boolean usageDetected;
        private boolean detached;

        private HollowWeakReferenceHandle(HollowAPI stateEngine) {
            this.apiHandle = new WeakReference<HollowAPI>(stateEngine);
            this.sibling = new Object();
            this.siblingHandle = new WeakReference<Object>(sibling);
        }

        private boolean isFinished() {
            return !stateEngineIsReachable();
        }

        private boolean isExistingStaleReferenceHint() {
            return stateEngineIsReachable() && !siblingIsReachable();
        }

        private boolean hasBeenUsedSinceReset() {
            if(sibling == null) {
                HollowAPI myAPI = apiHandle.get();
                if(myAPI != null)
                    return myAPI.getDataAccess().hasSampleResults();
            }
            return false;
        }

        private void housekeeping() {
            if(gracePeriodBeginTimestamp != Long.MAX_VALUE) {
                if(shouldBeginUsageDetectionPeriod())
                    beginUsageDetectionPeriod();
                if(shouldDetach())
                    detach();
                setUpStackTraceRecording();
            }
        }

        private boolean shouldDetach() {
            if(!detached && System.currentTimeMillis() > (gracePeriodBeginTimestamp + config.gracePeriodMillis() + config.usageDetectionPeriodMillis())) {
                if(config.forceDropData()) {
                    return true;
                } else if(config.dropDataAutomatically()) {
                    if(usageDetected)
                        return false;

                    HollowAPI api = apiHandle.get();

                    if(api != null) {
                        HollowDataAccess dataAccess = api.getDataAccess();

                        if(dataAccess.hasSampleResults()) {
                            usageDetected = true;
                            return false;
                        }

                        return true;
                    }
                }
            }

            return false;
        }

        private void detach() {
            HollowAPI api = apiHandle.get();
            if(api != null) {
                HollowDataAccess dataAccess = api.getDataAccess();

                if (dataAccess instanceof HollowProxyDataAccess)
                    ((HollowProxyDataAccess) dataAccess).disableDataAccess();
                else if (dataAccess instanceof HollowReadStateEngine)
                    ((HollowReadStateEngine) dataAccess).invalidate();

                api.detachCaches();
            }
            detached = true;
        }

        private boolean shouldBeginUsageDetectionPeriod() {
            return sibling != null && System.currentTimeMillis() > (gracePeriodBeginTimestamp + config.gracePeriodMillis());
        }

        private void beginUsageDetectionPeriod() {
            sibling = null;
            HollowAPI hollowAPI = apiHandle.get();
            if(hollowAPI != null) {
                hollowAPI.getDataAccess().resetSampling();
                hollowAPI.setSamplingDirector(ENABLED_SAMPLING_DIRECTOR);
            }
        }

        private void setUpStackTraceRecording() {
            HollowAPI api = apiHandle.get();
            if(api != null) {
                HollowDataAccess dataAccess = api.getDataAccess();
                if(dataAccess instanceof HollowProxyDataAccess) {
                    HollowDataAccess proxiedDataAccess = ((HollowProxyDataAccess) dataAccess).getProxiedDataAccess();
                    if(proxiedDataAccess instanceof HollowHistoricalStateDataAccess)
                        ((HollowHistoricalStateDataAccess)proxiedDataAccess).setStackTraceRecorder(config.enableExpiredUsageStackTraces() ? stackTraceRecorder : null);
                }
            }
        }

        private boolean stateEngineIsReachable() {
            return apiHandle.get() != null;
        }

        private boolean siblingIsReachable() {
            return siblingHandle.get() != null;
        }

        private boolean isAPIHandled(HollowAPI api) {
            return apiHandle.get() == api;
        }

        private void newAPIAvailable(HollowAPI api) {
            if(shouldBeginGracePeriod(api)) {
                gracePeriodBeginTimestamp = System.currentTimeMillis();
            }
        }

        private boolean shouldBeginGracePeriod(HollowAPI newAPI) {
            if(gracePeriodBeginTimestamp != Long.MAX_VALUE)
                return false;
            HollowAPI myAPI = apiHandle.get();
            if(myAPI == null)
                return false;
            if(myAPI == newAPI)
                return false;
            if(myAPI.getDataAccess() == newAPI.getDataAccess())
                return false;
            if(newAPI.getDataAccess() instanceof HollowProxyDataAccess && ((HollowProxyDataAccess)newAPI.getDataAccess()).getProxiedDataAccess() == myAPI.getDataAccess())
                return false;
            if(myAPI.getDataAccess() instanceof HollowProxyDataAccess && ((HollowProxyDataAccess)myAPI.getDataAccess()).getProxiedDataAccess() == newAPI.getDataAccess())
                return false;
            if(myAPI.getDataAccess() instanceof HollowProxyDataAccess
              && newAPI.getDataAccess() instanceof HollowProxyDataAccess
              && ((HollowProxyDataAccess)myAPI.getDataAccess()).getProxiedDataAccess() == ((HollowProxyDataAccess)newAPI.getDataAccess()).getProxiedDataAccess())
                return false;

            return true;
        }
    }

}
