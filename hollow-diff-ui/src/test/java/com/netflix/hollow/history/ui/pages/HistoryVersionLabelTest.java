/**
 * Copyright 2016 the original author or authors.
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
package com.netflix.hollow.history.ui.pages;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import com.netflix.hollow.history.ui.HollowHistoryUI;
import com.netflix.hollow.tools.history.HollowHistoricalState;
import com.netflix.hollow.tools.history.HollowHistory;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.TimeZone;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.velocity.Template;
import org.apache.velocity.VelocityContext;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HistoryVersionLabelTest {
    @Test
    public void overviewAndStateUseTheSamePairAndLinkToDestination() throws Exception {
        HollowHistoryUI ui = createUi(201);
        String overview = render(new HistoryOverviewPage(ui));
        assertTrue(overview.contains("state?version=201\"> 101 &rarr; 201</a>"));
        assertTrue(render(new HistoryStatePage(ui)).contains("101 &rarr; 201"));
        assertTrue(renderEnhancedState(ui).contains("101 &rarr; <span id=\"current-version\">201</span>"));
    }

    @Test
    public void overviewLinksToDestinationWithoutUnknownSource() throws Exception {
        String overview = render(new HistoryOverviewPage(createLegacyUi(201)));
        assertTrue(overview.contains("state?version=201\"> 201</a>"));
    }

    @Test
    public void bothStateTemplatesOmitUnknownSource() throws Exception {
        HollowHistoryUI ui = createLegacyUi(201);
        assertTrue(render(new HistoryStatePage(ui)).contains("<b>State: 201</b>"));
        assertTrue(renderEnhancedState(ui).contains("><span id=\"current-version\">201</span>"));
    }

    @Test
    public void overviewKeepsFormattedTimestampWithoutSource() throws Exception {
        HistoryOverviewPage page = new HistoryOverviewPage(createLegacyUi(20241223143000000L));
        assertTrue(render(page).contains("state?version=20241223143000000\">[12/23 14:30 UTC]  20241223143000000</a>"));
    }

    @Test
    public void overviewKeepsFormattedTimestampBeforeVersionPair() throws Exception {
        HistoryOverviewPage page = new HistoryOverviewPage(createUi(20241223143000000L));
        assertTrue(render(page).contains("state?version=20241223143000000\">[12/23 14:30 UTC]  101 &rarr; 20241223143000000</a>"));
    }

    @Test
    public void overviewJsonKeepsNumericVersionFallback() throws Exception {
        assertOverviewJson(201, "201");
    }

    @Test
    public void overviewJsonKeepsFormattedTimestamp() throws Exception {
        assertOverviewJson(20241223143000000L, "[12/23 14:30 UTC] ");
    }

    private void assertOverviewJson(long version, String expectedDate) throws Exception {
        HistoryOverviewPage page = new HistoryOverviewPage(createUi(version));
        StringWriter json = new StringWriter();
        PrintWriter writer = new PrintWriter(json);
        HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (proxy, method, args) -> "getWriter".equals(method.getName()) ? writer : null);
        page.sendJson(null, response);

        JsonObject row = JsonParser.parseString(json.toString()).getAsJsonArray().get(0).getAsJsonObject();
        assertEquals(expectedDate, row.get("dateDisplayString").getAsString());
        assertEquals(version, row.get("version").getAsLong());
        assertFalse(row.has("fromVersion"));
        assertFalse(row.has("hasFromVersion"));
    }

    private HollowHistoryUI createLegacyUi(long version) throws Exception {
        HollowHistory history = createUi(version).getHistory();
        HollowHistoricalState state = history.getHistoricalState(version);
        HollowHistoricalState legacy = new HollowHistoricalState(version, state.getKeyOrdinalMapping(),
                state.getDataAccess(), state.getHeaderEntries());
        HollowHistory legacyHistory = new HollowHistory(history.getLatestState(), version, 5) {
            @Override
            public HollowHistoricalState[] getHistoricalStates() {
                return new HollowHistoricalState[] { legacy };
            }

            @Override
            public HollowHistoricalState getHistoricalState(long requestedVersion) {
                return requestedVersion == version ? legacy : null;
            }
        };
        return new HollowHistoryUI("", legacyHistory, TimeZone.getTimeZone("UTC"));
    }

    private HollowHistoryUI createUi(long version) throws Exception {
        HollowWriteStateEngine writer = new HollowWriteStateEngine();
        HollowObjectMapper mapper = new HollowObjectMapper(writer);
        mapper.add(101);
        HollowReadStateEngine engine = StateEngineRoundTripper.roundTripSnapshot(writer);
        HollowHistory history = new HollowHistory(engine, 101, 5);
        mapper.add(201);
        StateEngineRoundTripper.roundTripDelta(writer, engine);
        history.deltaOccurred(version);

        return new HollowHistoryUI("", history, TimeZone.getTimeZone("UTC"));
    }

    private String renderEnhancedState(HollowHistoryUI ui) {
        return render(new HistoryStatePage(ui), ui.getVelocityEngine().getTemplate("history-state-enhanced-ui.vm"));
    }

    private String render(HistoryPage page) {
        return render(page, page.template);
    }

    private String render(HistoryPage page, Template template) {
        HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> "getParameter".equals(method.getName()) ? "201" : null);
        VelocityContext context = new VelocityContext();
        page.setUpContext(request, null, context);
        StringWriter html = new StringWriter();
        template.merge(context, html);
        return html.toString();
    }
}
