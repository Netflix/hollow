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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import com.netflix.hollow.tools.history.HollowHistory;
import com.netflix.hollow.ui.HttpHandlerWithServletSupport;
import com.sun.net.httpserver.HttpServer;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.util.Scanner;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HistoryVersionRequestTest {
    private HttpServer server;
    private HollowHistory history;
    private HollowObjectMapper mapper;
    private String cookie;

    @Before
    public void start() throws Exception {
        HollowWriteStateEngine writer = new HollowWriteStateEngine();
        mapper = new HollowObjectMapper(writer);
        mapper.add(101);
        HollowReadStateEngine engine = StateEngineRoundTripper.roundTripSnapshot(writer);
        history = new HollowHistory(engine, 101, 5);
        history.getKeyIndex().addTypeIndex("Integer", "value");
        history.getKeyIndex().indexTypeField("Integer", "value");
        mapper.add(201);
        StateEngineRoundTripper.roundTripDelta(writer, engine);
        history.deltaOccurred(201);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new HttpHandlerWithServletSupport(new HollowHistoryUI("", history)));
        server.start();
    }

    @After
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void rejectsInvalidAndUnavailableVersionsBeforeReadingOtherParameters() throws Exception {
        for (String route : new String[]{"state?", "statetype?", "historicalObject?", "state?format=json&",
                "statetype?format=json&", "statetypeexpand?", "diffrowdata?", "collapsediffrow?"}) {
            boolean json = route.contains("json") || route.contains("expand") || route.contains("diffrow");
            for (String query : new String[]{"", "version=", "version=%20", "version=%3Csecret%3E",
                    "version=9223372036854775808", "version=-9223372036854775809"}) {
                checkError(route + query, 400, json);
            }
            checkError(route + "version=987654", 404, json);
        }
    }

    @Test
    public void evictionInvalidatesBothSessionViews() throws Exception {
        String params = "?version=201&type=Integer";
        String state = get("state" + params + "&format=json", 200, null);
        JsonObject summary = JsonParser.parseString(state).getAsJsonObject();
        assertTrue(summary.has("params"));
        assertTrue(summary.has("objectTypes"));
        String changes = get("statetype" + params + "&format=json", 200, null);
        JsonObject groups = JsonParser.parseString(changes).getAsJsonObject();
        assertEquals(4, groups.size());
        String key = groups.getAsJsonArray("additions").get(0).getAsJsonArray().get(1).getAsString();
        params += "&keyOrdinal=" + key + "&row=0";
        get("historicalObject" + params, 200, "text/html");
        assertEquals("ok", get("collapsediffrow" + params, 200, null));
        get("diffrowdata" + params, 200, null);
        assertTrue(cookie.startsWith("hollowUISessionId="));

        history.removeHistoricalStates(1);
        for (String route : new String[]{"state", "statetype", "historicalObject"}) {
            checkError(route + params, 404, false);
        }
        for (String route : new String[]{"statetypeexpand", "diffrowdata", "collapsediffrow"}) {
            checkError(route + params, 404, true);
        }
        checkError("statetype" + params + "&format=json", 404, true);
    }

    @Test
    public void groupExpansionRejectsEvictedVersionButStillServesRetainedVersion() throws Exception {
        mapper.add(301);
        StateEngineRoundTripper.roundTripDelta(mapper.getStateEngine(), history.getLatestState());
        history.deltaOccurred(301);

        String expand = "statetypeexpand?type=Integer&expandGroupId=.Added&version=";
        assertTrue(get(expand + "201", 200, "text/html").contains("historicalObject?version=201&"));
        history.removeHistoricalStates(1);
        checkError(expand + "201", 404, true);
        assertTrue(get(expand + "301", 200, "text/html").contains("historicalObject?version=301&"));
    }

    private void checkError(String path, int status, boolean json) throws Exception {
        String body = get(path, status, json ? "application/json" : "text/html");
        assertFalse(body.contains("secret"));
        assertFalse(body.contains("987654"));
        assertFalse(body.contains("922337203685477580"));
        assertFalse(body.contains("Exception"));
        assertFalse(body.contains("com.netflix"));
        if (json) {
            JsonObject error = JsonParser.parseString(body).getAsJsonObject();
            assertEquals(status, error.get("status").getAsInt());
            assertTrue(error.has("error"));
            assertTrue(error.has("message"));
        } else {
            assertTrue(body.contains("overview"));
            assertTrue(body.contains(status == 400 ? "Invalid version" : "Version unavailable"));
        }
    }

    private String get(String path, int status, String contentType) throws Exception {
        URL url = new URL("http://127.0.0.1:" + server.getAddress().getPort() + "/" + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        if (cookie != null) {
            connection.setRequestProperty("Cookie", cookie);
        }
        int actual = connection.getResponseCode();
        if (cookie == null) {
            cookie = connection.getHeaderField("Set-Cookie");
        }
        try (InputStream stream = actual >= 400 ? connection.getErrorStream() : connection.getInputStream();
             Scanner scanner = new Scanner(stream, "UTF-8").useDelimiter("\\A")) {
            String body = scanner.hasNext() ? scanner.next() : "";
            assertEquals(path + " " + body, status, actual);
            if (contentType != null) {
                assertEquals(path, contentType, connection.getContentType());
            }
            return body;
        }
    }
}
