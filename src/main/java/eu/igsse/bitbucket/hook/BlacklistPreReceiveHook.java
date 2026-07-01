package eu.igsse.bitbucket.hook;

import com.atlassian.bitbucket.hook.repository.CommitAddedDetails;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHook;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookCommitCallback;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookContext;
import com.atlassian.bitbucket.hook.repository.RepositoryHookCommitFilter;
import com.atlassian.bitbucket.hook.repository.RepositoryHookRequest;
import com.atlassian.bitbucket.hook.repository.RepositoryHookResult;
import com.atlassian.bitbucket.repository.RefChange;
import eu.igsse.bitbucket.api.Blacklist;

import javax.annotation.Nonnull;

/**
 * Repository pre-receive hook that rejects any push introducing a blacklisted commit.
 *
 * <p>Registered as a {@code <repository-hook>} module, so it is configured and enabled per
 * repository (disabled by default) through the repository's Settings &rarr; Hooks page. The list of
 * blacklisted SHAs is read from the per-repository hook {@link com.atlassian.bitbucket.setting.Settings
 * Settings} — there is no instance-wide configuration.
 */
public class BlacklistPreReceiveHook implements PreRepositoryHook<RepositoryHookRequest> {

    /** Settings key backing the configuration form's text area. */
    static final String SETTING_BLACKLIST = "blacklist";

    private static final String REJECT_SUMMARY = "Push rejected by commit blacklist";

    @Nonnull
    @Override
    public RepositoryHookResult preUpdate(@Nonnull PreRepositoryHookContext context,
                                          @Nonnull RepositoryHookRequest request) {
        Blacklist blacklist = Blacklist.parse(context.getSettings().getString(SETTING_BLACKLIST));
        if (blacklist.isEmpty()) {
            return RepositoryHookResult.accepted();
        }

        // Fast path: reject immediately if a pushed ref points directly at a blacklisted commit.
        for (RefChange refChange : request.getRefChanges()) {
            if (blacklist.matches(refChange.getToHash())) {
                return rejected(refChange.getToHash());
            }
        }

        // Deep path: stream every commit newly added by this push and reject on the first match.
        context.registerCommitCallback(
                new BlacklistCommitCallback(blacklist),
                RepositoryHookCommitFilter.ADDED_TO_ANY_REF);
        return RepositoryHookResult.accepted();
    }

    private static RepositoryHookResult rejected(String sha) {
        return RepositoryHookResult.rejected(
                REJECT_SUMMARY,
                "Commit " + sha + " is blacklisted and cannot be pushed.");
    }

    /**
     * Inspects each added commit; the first blacklisted commit produces a rejected result and
     * stops further streaming.
     */
    static final class BlacklistCommitCallback implements PreRepositoryHookCommitCallback {

        private final Blacklist blacklist;
        private RepositoryHookResult result = RepositoryHookResult.accepted();

        BlacklistCommitCallback(Blacklist blacklist) {
            this.blacklist = blacklist;
        }

        @Override
        public boolean onCommitAdded(@Nonnull CommitAddedDetails commitDetails) {
            String sha = commitDetails.getCommit().getId();
            if (blacklist.matches(sha)) {
                result = rejected(sha);
                return false; // stop receiving further commits
            }
            return true;
        }

        @Nonnull
        @Override
        public RepositoryHookResult getResult() {
            return result;
        }
    }
}
