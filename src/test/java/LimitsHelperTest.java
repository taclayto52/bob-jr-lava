import com.bob.jr.utils.LimitsHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class LimitsHelperTest {

    @Test
    public void shortListIsUnchanged() {
        assertEquals("a,b", LimitsHelper.truncateList("a,b", 3));
    }

    @Test
    public void longListIsCutBetweenEntries() {
        assertEquals("aaa,...", LimitsHelper.truncateList("aaa,bbb,ccc", 10));
    }

    @Test
    public void singleLongEntryStillFits() {
        assertEquals("aaaaaa,...", LimitsHelper.truncateList("aaaaaaaaaaaaaaa", 10));
    }
}
