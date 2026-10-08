package com.jianzhang.journal;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import static org.junit.jupiter.api.Assertions.*;

class ProductionBundleTest {
    @Test void jarResourcesContainRealFrontendRatherThanSyntheticDemo()throws Exception{
        ClassPathResource entry=new ClassPathResource("static/app/index.html");
        assertTrue(entry.exists(),"Build frontend first: cd frontend && npm ci && npm run build");
        String html=entry.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(html.contains("name=\"archive-mode\" content=\"production\""),"Package the production frontend, not the demo");
        assertTrue(html.contains("src=\"/app/assets/"),"Use same-origin /app/ assets");
        assertTrue(html.contains("<noscript>"),"Explain the JavaScript requirement and legacy fallback");
        assertFalse(html.contains("示例预览"));
        var script=java.util.regex.Pattern.compile("src=\"(/app/assets/[^\"]+\\.js)\"").matcher(html);
        assertTrue(script.find());
        String javascript=new ClassPathResource("static"+script.group(1)).getContentAsString(StandardCharsets.UTF_8);
        assertFalse(javascript.contains("demo-entry-"));
        assertFalse(javascript.contains("示例记录："));
        assertFalse(javascript.contains("start_demo_entry"));
        for(var resource:new org.springframework.core.io.support.PathMatchingResourcePatternResolver().getResources("classpath*:static/app/assets/*.js")){
            String asset=resource.getContentAsString(StandardCharsets.UTF_8);
            assertFalse(asset.contains("demo-entry-")||asset.contains("示例记录：")||asset.contains("start_demo_entry"),
                "Stale demo asset found; use mvn clean verify after rebuilding production frontend");
        }
    }
}
