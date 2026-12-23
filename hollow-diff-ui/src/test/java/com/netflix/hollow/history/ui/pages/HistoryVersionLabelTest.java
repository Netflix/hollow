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

import com.netflix.hollow.core.read.engine.HollowReadStateEngine;
import com.netflix.hollow.core.util.StateEngineRoundTripper;
import com.netflix.hollow.core.write.HollowWriteStateEngine;
import com.netflix.hollow.core.write.objectmapper.HollowObjectMapper;
import com.netflix.hollow.history.ui.HollowHistoryUI;
import com.netflix.hollow.tools.history.HollowHistory;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import javax.servlet.http.HttpServletRequest;
import org.apache.velocity.VelocityContext;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class HistoryVersionLabelTest {
    @Test
    public void overviewAndStateUseTheSamePairAndLinkToDestination() throws Exception {
        HollowWriteStateEngine writer = new HollowWriteStateEngine();
        HollowObjectMapper mapper = new HollowObjectMapper(writer);
        mapper.add(101);
        HollowReadStateEngine engine = StateEngineRoundTripper.roundTripSnapshot(writer);
        HollowHistory history = new HollowHistory(engine, 101, 5);
        mapper.add(201);
        StateEngineRoundTripper.roundTripDelta(writer, engine);
        history.deltaOccurred(201);

        HollowHistoryUI ui = new HollowHistoryUI("", history);
        String overview = render(new HistoryOverviewPage(ui));
        assertTrue(overview.contains("state?version=201\"> 101 &rarr; 201</a>"));
        assertTrue(render(new HistoryStatePage(ui)).contains("101 &rarr; 201"));
    }

    private String render(HistoryPage page) {
        HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> "getParameter".equals(method.getName()) ? "201" : null);
        VelocityContext context = new VelocityContext();
        page.setUpContext(request, null, context);
        StringWriter html = new StringWriter();
        page.template.merge(context, html);
        return html.toString();
    }
}
