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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import com.netflix.hollow.history.ui.HollowHistoryUI;
import com.netflix.hollow.tools.history.HollowHistory;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.Before;
import org.junit.Test;

public class HistoryHeaderOrderingTest {
    private HistoryStatePage page;
    private HttpServletRequest request;

    @Before
    public void setUp() throws Exception {
        HollowWriteStateEngine writer = new HollowWriteStateEngine();
        HollowObjectMapper mapper = new HollowObjectMapper(writer);
        mapper.add(101);
        writer.addHeaderTag("Zulu", "removed");
        writer.addHeaderTag("VIP", "stable");
        writer.addHeaderTag("dataVersion", "v1");
        HollowReadStateEngine engine = StateEngineRoundTripper.roundTripSnapshot(writer);
        HollowHistory history = new HollowHistory(engine, 101, 5);

        mapper.add(201);
        writer.getHeaderTags().remove("Zulu");
        writer.addHeaderTag("VIP", "stable");
        writer.addHeaderTag("dataVersion", "v2");
        writer.addHeaderTag("Alpha", "added");
        StateEngineRoundTripper.roundTripDelta(writer, engine);
        history.deltaOccurred(201);

        page = new HistoryStatePage(new HollowHistoryUI("", history));
        request = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> "getParameter".equals(method.getName()) ? "201" : null);
    }

    @Test
    public void rendersHeadersInNaturalOrderWithSequentialIndices() {
        StringWriter html = new StringWriter();
        page.render(request, null, html);
        String output = html.toString();
        int start = output.indexOf("id=\"headers\"");
        assertTrue(start >= 0);
        String table = output.substring(start, output.indexOf("</table>", start));
        Matcher rows = Pattern.compile("<tr bgcolor=\"([^\"]*)\">\\s*<td align=\"right\">(\\d+)</td>"
                + "\\s*<td>([^<]*)</td>\\s*<td>([^<]*)</td>\\s*<td>([^<]*)</td>").matcher(table);
        assertRow(rows, 0, "Alpha", "null", "added", "#FFCC99");
        assertRow(rows, 1, "VIP", "stable", "stable", "");
        assertRow(rows, 2, "Zulu", "removed", "null", "#FFCC99");
        assertRow(rows, 3, "dataVersion", "v1", "v2", "#FFCC99");
        assertFalse(rows.find());
    }

    private void assertRow(Matcher rows, int index, String name, String from, String to, String color) {
        assertTrue("Missing row for " + name, rows.find());
        assertEquals(name, rows.group(3));
        assertEquals(index, Integer.parseInt(rows.group(2)));
        assertEquals(from, rows.group(4));
        assertEquals(to, rows.group(5));
        assertEquals(color, rows.group(1));
    }

    @Test
    public void stateJsonKeepsOnlyVipAndVersionParameters() {
        StringWriter json = new StringWriter();
        PrintWriter writer = new PrintWriter(json);
        HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (proxy, method, args) -> "getWriter".equals(method.getName()) ? writer : null);
        page.sendJson(request, response);

        String expected = "{\"params\":{\"fromVip\":\"stable\",\"toVip\":\"stable\","
                + "\"fromVersion\":\"v1\",\"toVersion\":\"v2\"},\"objectTypes\":[]}";
        assertEquals(JsonParser.parseString(expected), JsonParser.parseString(json.toString()));
    }
}
