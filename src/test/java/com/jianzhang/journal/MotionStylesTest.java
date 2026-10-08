package com.jianzhang.journal;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/** Asset contracts complement browser checks; they do not replace computed-style QA. */
class MotionStylesTest {
    private String stylesheet() throws Exception {
        try (var input = getClass().getResourceAsStream("/static/journal.css")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test void navigationAnimationIsProgressiveAndExplicitlyMotionOptIn() throws Exception {
        String css = stylesheet();
        assertThat(css).contains("@media(prefers-reduced-motion:no-preference)");
        assertThat(css).contains("@view-transition");
        assertThat(css).contains("navigation:auto");
        assertThat(css).contains("::view-transition-old(root)", "::view-transition-new(root)");
        assertThat(css).doesNotContain("transition:all", "animation-iteration-count:infinite");
    }

    @Test void reducedMotionDisablesNavigationSnapshotsAndPressTransforms() throws Exception {
        String css = stylesheet();
        assertThat(css).contains("navigation:none", "view-transition-name:none!important");
        assertThat(css).contains(".button:active", "transform:none!important");
        assertThat(css).contains("scroll-behavior:auto", "animation:none!important");
    }

    @Test void bodyTextAndTapTargetsHaveSharedReadableMinimums() throws Exception {
        String css = stylesheet();
        assertThat(css).contains("--text-body:16px", "--tap-target:44px");
        assertThat(css).contains("min-height:var(--tap-target)", "font-size:var(--text-body)");
        assertThat(css).contains("@media(hover:hover) and (pointer:fine)");
    }

    @Test void decorativeMotionCannotKeepTheArchiveHiddenWithoutJavascript() throws Exception {
        String css = stylesheet();
        assertThat(css).contains("@keyframes archive-arrive");
        assertThat(css).doesNotContain("opacity:0;", "visibility:hidden", ".js-ready", ".reveal-pending");
        assertThat(css).contains("@media(prefers-reduced-transparency:reduce)");
    }
    @Test void photoBookCaptionsStayReadableOnThePaleBlueCanvas() throws Exception {
        String css;
        try(var input=getClass().getResourceAsStream("/static/home.css")) { css=new String(input.readAllBytes(),StandardCharsets.UTF_8); }
        var background=java.util.regex.Pattern.compile("--paper:(#[a-f0-9]{6})").matcher(css);assertThat(background.find()).isTrue();
        for(String selector:new String[]{".book-heading",".cover-years",".chapter-time",".chapter-footnote",".archive-home-footer",".sky-print figcaption"}) {
            var color=java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(".home-prototype "+selector)+" \\{[^}]*?(?<!-)color:(#[a-f0-9]{6})").matcher(css);
            assertThat(color.find()).as(selector+" has explicit readable color").isTrue();
            double foreground=luminance(color.group(1)),surface=luminance(selector.contains("figcaption")?"#ffffff":background.group(1));
            assertThat((Math.max(foreground,surface)+.05)/(Math.min(foreground,surface)+.05)).as(selector+" contrast").isGreaterThanOrEqualTo(4.5);
        }
    }
    private double luminance(String hex) {
        double result=0;double[] weights={.2126,.7152,.0722};
        for(int i=0;i<3;i++){double value=Integer.parseInt(hex.substring(1+i*2,3+i*2),16)/255.0;result+=(value<=.04045?value/12.92:Math.pow((value+.055)/1.055,2.4))*weights[i];}
        return result;
    }
    @Test void largePhotoBookTitleUsesNaturalStrictCjkWrappingInsteadOfBalancedFragments() throws Exception {
        String css;
        try(var input=getClass().getResourceAsStream("/static/home.css")) { css=new String(input.readAllBytes(),StandardCharsets.UTF_8); }
        var title=java.util.regex.Pattern.compile("\\.home-prototype \\.cover-copy h1 \\{([^}]+)").matcher(css);
        assertThat(title.find()).isTrue();
        assertThat(title.group(1)).contains("text-wrap:wrap", "line-break:strict", "word-break:normal").doesNotContain("text-wrap:balance");
    }
}
