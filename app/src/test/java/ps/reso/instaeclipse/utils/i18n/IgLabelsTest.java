package ps.reso.instaeclipse.utils.i18n;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * Instagram's own button words, matched in the phone's language with English always accepted:
 * Instagram's string names are stripped, so the words come from our string files.
 */
public class IgLabelsTest {

    @Test public void englishAlwaysMatches() {
        assertTrue(IgLabels.matches("Follow", "Folgen|Ebenfalls folgen", "Follow", "Follow back"));
        assertTrue(IgLabels.matches(" follow back ", "Folgen", "Follow", "Follow back"));
        assertTrue(IgLabels.matches("Follow", null, "Follow"));
    }

    @Test public void anyTranslatedVariantMatches() {
        assertTrue(IgLabels.matches("Folgen", "Folgen|Ebenfalls folgen", "Follow"));
        assertTrue(IgLabels.matches("ebenfalls folgen", "Folgen|Ebenfalls folgen", "Follow"));
        assertTrue(IgLabels.matches("Подписаться в ответ", "Подписаться|Подписаться в ответ", "Follow"));
    }

    @Test public void otherStatesDoNotMatch() {
        assertFalse(IgLabels.matches("Following", "Folgen|Ebenfalls folgen", "Follow", "Follow back"));
        assertFalse(IgLabels.matches("Gefolgt", "Folgen|Ebenfalls folgen", "Follow", "Follow back"));
        assertFalse(IgLabels.matches("Requested", "", "Follow"));
        assertFalse(IgLabels.matches("", "Folgen|", "Follow"));
        assertFalse(IgLabels.matches(null, "Folgen", "Follow"));
        // An empty variant (e.g. "a||b") never matches blank text.
        assertFalse(IgLabels.matches("  ", "a||b", "Follow"));
    }

    @Test public void firstVariantIsShownWithEnglishFallback() {
        assertEquals("Сообщение", IgLabels.first("Сообщение|Отправить сообщение", "Message"));
        assertEquals("Message", IgLabels.first("", "Message"));
        assertEquals("Message", IgLabels.first(null, "Message"));
        assertEquals("Message", IgLabels.first(" | ", "Message"));
    }

    private static final String[] IG_WORDS = {"qa_ig_follow_words", "qa_ig_message", "qa_ig_edit_profile",
            "qa_ig_share_profile", "qa_ig_options_words"};

    /** Every language ships every Instagram word, none blank; the English file keeps the English words. */
    @Test public void everyLanguageHasTheInstagramWords() throws Exception {
        File res = new File("src/main/res");
        if (!res.exists()) res = new File("app/src/main/res");
        File[] dirs = res.listFiles((d, n) -> n.startsWith("values"));
        int checked = 0;
        for (File dir : dirs) {
            File f = new File(dir, "strings_qa_texts.xml");
            if (!f.exists()) continue;
            String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            for (String key : IG_WORDS) {
                Matcher m = Pattern.compile("<string name=\"" + key + "\">([^<]*)</string>").matcher(xml);
                assertTrue(key + " missing in " + dir.getName(), m.find());
                assertFalse(key + " blank in " + dir.getName(), IgLabels.first(m.group(1), "").isEmpty());
            }
            checked++;
        }
        assertEquals("values + 18 languages", 19, checked);
        String en = new String(Files.readAllBytes(new File(res, "values/strings_qa_texts.xml").toPath()), StandardCharsets.UTF_8);
        assertTrue(en.contains("<string name=\"qa_ig_follow_words\">Follow|Follow back</string>"));
    }
}
