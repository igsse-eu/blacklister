package ut.eu.igsse.bitbucket;

import eu.igsse.bitbucket.api.Blacklist;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BlacklistTest {

    private static final String SHA_A = "0123456789abcdef0123456789abcdef01234567";
    private static final String SHA_B = "fedcba9876543210fedcba9876543210fedcba98";

    @Test
    public void nullAndEmptyTextProduceEmptyBlacklist() {
        assertTrue(Blacklist.parse(null).isEmpty());
        assertTrue(Blacklist.parse("").isEmpty());
        assertTrue(Blacklist.parse("   \n\t\n").isEmpty());
        assertEquals(0, Blacklist.parse(null).size());
    }

    @Test
    public void parsesShasIgnoringCommentsAndBlankLines() {
        String text = "# these commits are banned\n"
                + SHA_A + "\n"
                + "\n"
                + "   # indented comment\n"
                + SHA_B + "\n";
        Blacklist blacklist = Blacklist.parse(text);

        assertEquals(2, blacklist.size());
        assertTrue(blacklist.matches(SHA_A));
        assertTrue(blacklist.matches(SHA_B));
    }

    @Test
    public void matchingIsCaseInsensitiveAndWhitespaceTolerant() {
        Blacklist blacklist = Blacklist.parse("   " + SHA_A.toUpperCase() + "   \n");

        assertTrue(blacklist.matches(SHA_A));
        assertTrue(blacklist.matches(SHA_A.toUpperCase()));
    }

    @Test
    public void doesNotMatchUnlistedShaOrNull() {
        Blacklist blacklist = Blacklist.parse(SHA_A);

        assertFalse(blacklist.matches(SHA_B));
        assertFalse(blacklist.matches(null));
        assertFalse(blacklist.matches("0123456789abcdef")); // prefix must not match (exact only)
    }

    @Test
    public void duplicateEntriesCollapse() {
        Blacklist blacklist = Blacklist.parse(SHA_A + "\n" + SHA_A + "\n" + SHA_A.toUpperCase());

        assertEquals(1, blacklist.size());
        assertTrue(blacklist.matches(SHA_A));
    }

    @Test
    public void handlesLargeBlacklistAndCrlfLineEndings() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10_000; i++) {
            sb.append(String.format("%040x", i)).append("\r\n");
        }
        sb.append(SHA_A);
        Blacklist blacklist = Blacklist.parse(sb.toString());

        assertEquals(10_001, blacklist.size());
        assertTrue(blacklist.matches(String.format("%040x", 5000)));
        assertTrue(blacklist.matches(SHA_A));
        assertFalse(blacklist.matches(SHA_B));
    }
}
