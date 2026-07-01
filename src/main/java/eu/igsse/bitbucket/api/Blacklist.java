package eu.igsse.bitbucket.api;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable set of blacklisted commit SHAs, parsed from the raw configuration text.
 *
 * <p>Matching is an exact, case-insensitive comparison of the full commit id. The SHAs are
 * held in a {@link HashSet}, so {@link #matches(String)} is O(1) and independent of the number
 * of blacklisted entries.
 */
public final class Blacklist {

    private static final Blacklist EMPTY = new Blacklist(Collections.<String>emptySet());

    private final Set<String> shas;

    private Blacklist(Set<String> shas) {
        this.shas = shas;
    }

    /**
     * Parses raw configuration text into a {@link Blacklist}.
     *
     * <p>Lines whose trimmed content starts with {@code #} are treated as comments and ignored,
     * as are blank lines. Every other line is trimmed and lower-cased before being added.
     *
     * @param text the raw configuration, may be {@code null}
     * @return a never-{@code null} blacklist
     */
    public static Blacklist parse(String text) {
        if (text == null || text.isEmpty()) {
            return EMPTY;
        }
        Set<String> shas = new HashSet<>();
        for (String rawLine : text.split("\\R", -1)) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            shas.add(line.toLowerCase(Locale.ROOT));
        }
        if (shas.isEmpty()) {
            return EMPTY;
        }
        return new Blacklist(Collections.unmodifiableSet(shas));
    }

    /**
     * @param sha a full commit id, may be {@code null}
     * @return {@code true} if the (case-insensitive) sha is blacklisted
     */
    public boolean matches(String sha) {
        if (sha == null) {
            return false;
        }
        return shas.contains(sha.toLowerCase(Locale.ROOT));
    }

    public boolean isEmpty() {
        return shas.isEmpty();
    }

    public int size() {
        return shas.size();
    }
}
