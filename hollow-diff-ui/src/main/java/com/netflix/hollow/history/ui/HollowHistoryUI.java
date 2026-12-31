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
package com.netflix.hollow.history.ui;

import static com.netflix.hollow.ui.HollowUISession.getSession;

import com.google.gson.JsonObject;
import com.netflix.hollow.api.consumer.HollowConsumer;
import com.netflix.hollow.core.index.key.PrimaryKey;
import com.netflix.hollow.diffview.DiffViewOutputGenerator;
import com.netflix.hollow.diffview.HollowHistoryViewProvider;
import com.netflix.hollow.diffview.HollowObjectViewProvider;
import com.netflix.hollow.diffview.effigy.CustomHollowEffigyFactory;
import com.netflix.hollow.diffview.effigy.HollowRecordDiffUI;
import com.netflix.hollow.diffview.effigy.pairer.exact.ExactRecordMatcher;
import com.netflix.hollow.diffview.effigy.pairer.exact.HistoryExactRecordMatcher;
import com.netflix.hollow.history.ui.naming.HollowHistoryRecordNamer;
import com.netflix.hollow.history.ui.pages.HistoricalObjectDiffPage;
import com.netflix.hollow.history.ui.pages.HistoryOverviewPage;
import com.netflix.hollow.history.ui.pages.HistoryQueryPage;
import com.netflix.hollow.history.ui.pages.HistoryStatePage;
import com.netflix.hollow.history.ui.pages.HistoryStateTypeExpandGroupPage;
import com.netflix.hollow.history.ui.pages.HistoryStateTypePage;
import com.netflix.hollow.tools.history.HollowHistoricalState;
import com.netflix.hollow.tools.history.HollowHistory;
import com.netflix.hollow.ui.HollowUIRouter;
import com.netflix.hollow.ui.ValuePositionPair;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import javax.servlet.http.HttpServletResponse;

public class HollowHistoryUI extends HollowUIRouter implements HollowRecordDiffUI {

    private final HollowHistory history;

    private final HistoryOverviewPage overviewPage;
    private final HistoryStatePage statePage;
    private final HistoryStateTypePage stateTypePage;
    private final HistoryStateTypeExpandGroupPage stateTypeExpandPage;
    private final HistoryQueryPage queryPage;
    private final HistoricalObjectDiffPage objectDiffPage;

    private final HollowObjectViewProvider viewProvider;
    private final DiffViewOutputGenerator diffViewOutputGenerator;

    private final Map<String, CustomHollowEffigyFactory> customHollowEffigyFactories;
    private final Map<String, HollowHistoryRecordNamer> customHollowRecordNamers;
    private final Map<String, PrimaryKey> matchHints;
    private final TimeZone timeZone;

    /** General purpose map to store common header table data cell to be displayed on all pages rendered by HollowExplorerPage.
     * ValuePosition.value stores the string value of the html table data cell.
     * ValuePosition.position stores the relative position of the table data cell.
     * They are placed in ascending order of position.
     * Use ConcurrentMap, as rendering and header table data cell updates can happen asynchronously.
     **/
    public final ConcurrentMap<String, ValuePositionPair> commonHeaderEntries = new ConcurrentHashMap<>();

    private String[] overviewDisplayHeaders;

    /**
     * HollowHistoryUI constructor that builds history for a consumer that transitions forwards i.e. in increasing
     * version order (v1, v2, v3...). This constructor defaults max states to 1024 and time zone to PST.
     *
     * @param baseUrlPath url path for history UI endpoint
     * @param consumer HollowConsumer (already initialized with data) that will be traversing forward deltas or double snapshots
     */
    public HollowHistoryUI(String baseUrlPath, HollowConsumer consumer) {
        this(baseUrlPath, consumer, 1024, VersionTimestampConverter.PACIFIC_TIMEZONE);
    }

    public HollowHistoryUI(String baseUrlPath, HollowConsumer consumer, TimeZone timeZone) {
        this(baseUrlPath, consumer, 1024, timeZone);
    }

    public HollowHistoryUI(String baseUrlPath, HollowConsumer consumer, int numStatesToTrack, TimeZone timeZone) {
        this(baseUrlPath, createHistory(consumer, numStatesToTrack), timeZone);
    }

    /**
     * HollowHistoryUI that supports building history in both directions simultaneously.
     * Fwd and rev consumers should be initialized to the same version before calling this constructor.
     * This constructor defaults max states to 1024 and time zone to PST.
     *
     * @param baseUrlPath url path for history UI endpoint
     * @param consumerFwd HollowConsumer (already initialized with data) that will be traversing forward deltas or double snapshots
     * @param consumerRev HollowConsumer (also initialized to the same version as consumerFwd) that will be traversing reverse deltas
     */
    public HollowHistoryUI(String baseUrlPath, HollowConsumer consumerFwd, HollowConsumer consumerRev) {
        this(baseUrlPath, consumerFwd, consumerRev, 1024, VersionTimestampConverter.PACIFIC_TIMEZONE);
    }

    public HollowHistoryUI(String baseUrlPath, HollowConsumer consumerFwd, HollowConsumer consumerRev, int numStatesToTrack, TimeZone timeZone) {
        this(baseUrlPath, createHistory(consumerFwd, consumerRev, numStatesToTrack), timeZone);
    }

    public HollowHistoryUI(String baseUrlPath, HollowHistory history) {
        this(baseUrlPath, history, VersionTimestampConverter.PACIFIC_TIMEZONE);
    }

    public HollowHistoryUI(String baseUrlPath, HollowHistory history, TimeZone timeZone) {
        super(baseUrlPath);
        this.history = history;

        this.overviewPage = new HistoryOverviewPage(this);
        this.statePage = new HistoryStatePage(this);
        this.queryPage = new HistoryQueryPage(this);
        this.objectDiffPage = new HistoricalObjectDiffPage(this);
        this.stateTypePage = new HistoryStateTypePage(this);
        this.stateTypeExpandPage = new HistoryStateTypeExpandGroupPage(this);

        this.viewProvider = new HollowHistoryViewProvider(this);
        this.diffViewOutputGenerator = new DiffViewOutputGenerator(viewProvider);

        this.customHollowEffigyFactories = new HashMap<>();
        this.customHollowRecordNamers = new HashMap<>();
        this.matchHints = new HashMap<>();
        this.overviewDisplayHeaders = new String[0];
        this.timeZone = timeZone;
    }

    private static HollowHistory createHistory(HollowConsumer consumer, int numStatesToTrack) {
        return createHistory(consumer, null, numStatesToTrack);
    }

    private static HollowHistory createHistory(HollowConsumer consumerFwd, HollowConsumer consumerRev, int numStatesToTrack) {
        if (consumerRev == null) {
            consumerFwd.getRefreshLock().lock();
            try {
                HollowHistory history = new HollowHistory(consumerFwd.getStateEngine(), consumerFwd.getCurrentVersionId(), numStatesToTrack);
                consumerFwd.addRefreshListener(new HollowHistoryRefreshListener(history));
                return history;
            } finally {
                consumerFwd.getRefreshLock().unlock();
            }
        } else {
            consumerFwd.getRefreshLock().lock();
            consumerRev.getRefreshLock().lock();
            try {
                HollowHistory history = new HollowHistory(consumerFwd.getStateEngine(), consumerRev.getStateEngine(),
                        consumerFwd.getCurrentVersionId(), consumerRev.getCurrentVersionId(), numStatesToTrack);
                HollowHistoryRefreshListener listener = new HollowHistoryRefreshListener(history);
                consumerFwd.addRefreshListener(listener);
                consumerRev.addRefreshListener(listener);
                return history;
            } finally {
                consumerFwd.getRefreshLock().unlock();
                consumerRev.getRefreshLock().unlock();
            }

        }
    }

    public HollowHistory getHistory() {
        return history;
    }

    // Share the resolved state only within this dispatch, never across requests or sessions.
    private static final class VersionRequest extends HttpServletRequestWrapper {
        final HollowHistoricalState state;

        VersionRequest(HttpServletRequest request, HollowHistoricalState state) {
            super(request);
            this.state = state;
        }
    }

    public HollowHistoricalState resolveHistoricalState(HttpServletRequest request) {
        if (request instanceof VersionRequest) {
            return ((VersionRequest) request).state;
        }
        long version;
        try {
            version = Long.parseLong(request.getParameter("version"));
        } catch (NumberFormatException e) {
            throw new VersionError(HttpServletResponse.SC_BAD_REQUEST, "Invalid version",
                    "Please provide a version as a whole number within the signed 64-bit range.");
        }

        // getHistoricalState indexes the first entry for the latest version, even on empty histories.
        try {
            HollowHistoricalState state = history.getHistoricalState(version);
            if (state != null) {
                return state;
            }
        } catch (IndexOutOfBoundsException e) {
            if (history.getNumberOfHistoricalStates() != 0 || version != history.getLatestVersion()) {
                throw e;
            }
        }
        throw new VersionError(HttpServletResponse.SC_NOT_FOUND, "Version unavailable",
                "This version is not in the retained history. Choose an available version from the overview.");
    }

    private static final class VersionError extends RuntimeException {
        final int status;
        final String title;

        VersionError(int status, String title, String message) {
            super(message);
            this.status = status;
            this.title = title;
        }
    }

    private void writeVersionError(HttpServletResponse resp, VersionError error, boolean json) throws IOException {
        resp.setStatus(error.status);
        if (json) {
            resp.setContentType("application/json");
            JsonObject body = new JsonObject();
            body.addProperty("status", error.status);
            body.addProperty("error", error.title);
            body.addProperty("message", error.getMessage());
            resp.getWriter().write(body.toString());
        } else {
            resp.setContentType("text/html");
            resp.getWriter().write("<!doctype html><title>" + error.title + "</title>"
                    + "<main style='font:18px sans-serif;max-width:36em;margin:10vh auto'>"
                    + "<h1>" + error.title + "</h1><p>" + error.getMessage() + "</p>"
                    + "<a href='overview'>Back to history overview</a></main>");
        }
    }

    @Override
    public boolean handle(String target, HttpServletRequest req, HttpServletResponse resp)
            throws IOException {
        String pageName = getTargetRootPath(target);
        boolean ajax = "diffrowdata".equals(pageName) || "collapsediffrow".equals(pageName)
                || "statetypeexpand".equals(pageName);
        if (ajax || "state".equals(pageName) || "statetype".equals(pageName) || "historicalObject".equals(pageName)) {
            try {
                req = new VersionRequest(req, resolveHistoricalState(req));
            } catch (VersionError error) {
                writeVersionError(resp, error, ajax || "json".equals(req.getParameter("format")));
                return true;
            }
        }

        if("diffrowdata".equals(pageName)) {
            diffViewOutputGenerator.uncollapseRow(req, resp);
            return true;
        } else if("collapsediffrow".equals(pageName)) {
            diffViewOutputGenerator.collapseRow(req, resp);
            return true;
        }

        resp.setContentType("text/html");

        if("resource".equals(pageName)) {
            if(serveResource(req, resp, getResourceName(target)))
                return true;
        } else if("".equals(pageName) || "overview".equals(pageName)) {
            if(req.getParameter("format") != null && req.getParameter("format").equals("json")) {
                overviewPage.sendJson(req, resp);
                return true;
            }
            overviewPage.render(req, getSession(req, resp), resp.getWriter());
        } else if("state".equals(pageName)) {
            if(req.getParameter("format") != null && req.getParameter("format").equals("json")) {
                statePage.sendJson(req, resp);
                return true;
            }
            statePage.render(req, getSession(req, resp), resp.getWriter());
            return true;
        } else if("statetype".equals(pageName)) {
            if(req.getParameter("format") != null && req.getParameter("format").equals("json")) {
                stateTypePage.sendJson(req, getSession(req, resp),  resp);
                return true;
            }
            stateTypePage.render(req, getSession(req, resp), resp.getWriter());
            return true;
        } else if("statetypeexpand".equals(pageName)) {
            stateTypeExpandPage.render(req, getSession(req, resp), resp.getWriter());
            return true;
        } else if("query".equals(pageName)) {
            queryPage.render(req, getSession(req, resp), resp.getWriter());
            return true;
        } else if("historicalObject".equals(pageName)) {
            objectDiffPage.render(req, getSession(req, resp), resp.getWriter());
            return true;
        }
        return false;
    }

    public void addCustomHollowRecordNamer(String typeName, HollowHistoryRecordNamer recordNamer) {
        customHollowRecordNamers.put(typeName, recordNamer);
    }

    public void addCustomHollowEffigyFactory(String typeName, CustomHollowEffigyFactory factory) {
        customHollowEffigyFactories.put(typeName, factory);
    }
    
    @Override
    public CustomHollowEffigyFactory getCustomHollowEffigyFactory(String typeName) {
        return customHollowEffigyFactories.get(typeName);
    }
    
    public void addMatchHint(PrimaryKey matchHint) {
        this.matchHints.put(matchHint.getType(), matchHint);
    }

    @Override
    public Map<String, PrimaryKey> getMatchHints() {
        return matchHints;
    }
    
    public ExactRecordMatcher getExactRecordMatcher() {
        return HistoryExactRecordMatcher.INSTANCE;
    }

    public void setOverviewDisplayHeaders(String... displayHeaders) {
        this.overviewDisplayHeaders = displayHeaders;
    }
    
    public HollowHistoryRecordNamer getHistoryRecordNamer(String typeName) {
         HollowHistoryRecordNamer recordNamer = customHollowRecordNamers.get(typeName);
         if(recordNamer == null)
             return HollowHistoryRecordNamer.DEFAULT_RECORD_NAMER;
         return recordNamer;
    }
    
    public String[] getOverviewDisplayHeaders() {
        return overviewDisplayHeaders;
    }

    public HollowObjectViewProvider getViewProvider() {
        return viewProvider;
    }

    public TimeZone getTimeZone() {
        return timeZone;
    }

    public void addNewCommonHeaderEntry(String key, String value, int position) {
        commonHeaderEntries.put(key, new ValuePositionPair(value, position));
    }

    public void removeCommonHeaderEntry(String key) {
        commonHeaderEntries.remove(key);
    }
}
