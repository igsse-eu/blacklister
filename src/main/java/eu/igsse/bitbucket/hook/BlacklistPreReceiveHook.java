package eu.igsse.bitbucket.hook;

import com.atlassian.bitbucket.commit.Commit;
import com.atlassian.bitbucket.commit.CommitService;
import com.atlassian.bitbucket.content.Change;
import com.atlassian.bitbucket.content.ChangeCallback;
import com.atlassian.bitbucket.content.ChangeType;
import com.atlassian.bitbucket.content.ChangesRequest;
import com.atlassian.bitbucket.content.ContentTreeNode;
import com.atlassian.bitbucket.hook.repository.CommitAddedDetails;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHook;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookCommitCallback;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookContext;
import com.atlassian.bitbucket.hook.repository.RepositoryHookCommitFilter;
import com.atlassian.bitbucket.hook.repository.RepositoryHookRequest;
import com.atlassian.bitbucket.hook.repository.RepositoryHookResult;
import com.atlassian.bitbucket.repository.RefChange;
import com.atlassian.bitbucket.repository.Repository;
import com.atlassian.plugin.spring.scanner.annotation.imports.ComponentImport;
import eu.igsse.bitbucket.api.Blacklist;

import javax.annotation.Nonnull;
import javax.inject.Inject;
import javax.inject.Named;

/**
 * Repository pre-receive hook that rejects any push introducing a blacklisted commit or a file
 * whose content (git blob) is blacklisted.
 *
 * <p>Registered as a {@code <repository-hook>} module, so it is configured and enabled per
 * repository (disabled by default) through the repository's Settings &rarr; Hooks page. The lists of
 * blacklisted commit SHAs and blacklisted blob SHAs are read from the per-repository hook
 * {@link com.atlassian.bitbucket.setting.Settings Settings} — there is no instance-wide configuration.
 *
 * <p>Blob matching is content-addressed: a blob SHA identifies exact file content regardless of path
 * or name, so this blocks specific file contents (e.g. a known-bad artifact) from entering the repo.
 */
@Named
public class BlacklistPreReceiveHook implements PreRepositoryHook<RepositoryHookRequest> {

    /** Settings key backing the commit-blacklist text area. */
    static final String SETTING_BLACKLIST = "blacklist";

    /** Settings key backing the blob (file content) blacklist text area. */
    static final String SETTING_BLOB_BLACKLIST = "blobBlacklist";

    private static final String COMMIT_REJECT_SUMMARY = "Push rejected by commit blacklist";
    private static final String BLOB_REJECT_SUMMARY = "Push rejected by file (blob) blacklist";

    private final CommitService commitService;

    @Inject
    public BlacklistPreReceiveHook(@ComponentImport CommitService commitService) {
        this.commitService = commitService;
    }

    @Nonnull
    @Override
    public RepositoryHookResult preUpdate(@Nonnull PreRepositoryHookContext context,
                                          @Nonnull RepositoryHookRequest request) {
        Blacklist commitBlacklist = Blacklist.parse(context.getSettings().getString(SETTING_BLACKLIST));
        Blacklist blobBlacklist = Blacklist.parse(context.getSettings().getString(SETTING_BLOB_BLACKLIST));
        if (commitBlacklist.isEmpty() && blobBlacklist.isEmpty()) {
            return RepositoryHookResult.accepted();
        }

        // Fast path: reject immediately if a pushed ref points directly at a blacklisted commit.
        if (!commitBlacklist.isEmpty()) {
            for (RefChange refChange : request.getRefChanges()) {
                if (commitBlacklist.matches(refChange.getToHash())) {
                    return rejectedCommit(refChange.getToHash());
                }
            }
        }

        // Deep path: stream every commit newly added by this push and reject on the first match,
        // inspecting both the commit id and (if configured) the blob content it introduces.
        context.registerCommitCallback(
                new BlacklistCommitCallback(commitBlacklist, blobBlacklist, commitService,
                        request.getRepository()),
                RepositoryHookCommitFilter.ADDED_TO_ANY_REF);
        return RepositoryHookResult.accepted();
    }

    private static RepositoryHookResult rejectedCommit(String sha) {
        return RepositoryHookResult.rejected(
                COMMIT_REJECT_SUMMARY,
                "Commit " + sha + " is blacklisted and cannot be pushed.");
    }

    private static RepositoryHookResult rejectedBlob(String blobId, String commitId) {
        return RepositoryHookResult.rejected(
                BLOB_REJECT_SUMMARY,
                "Commit " + commitId + " adds a file with blacklisted content (blob " + blobId + ").");
    }

    /**
     * Inspects each added commit; the first blacklisted commit — or the first commit adding a
     * blacklisted blob — produces a rejected result and stops further streaming.
     */
    static final class BlacklistCommitCallback implements PreRepositoryHookCommitCallback {

        private final Blacklist commitBlacklist;
        private final Blacklist blobBlacklist;
        private final CommitService commitService;
        private final Repository repository;
        private RepositoryHookResult result = RepositoryHookResult.accepted();

        BlacklistCommitCallback(Blacklist commitBlacklist, Blacklist blobBlacklist,
                                CommitService commitService, Repository repository) {
            this.commitBlacklist = commitBlacklist;
            this.blobBlacklist = blobBlacklist;
            this.commitService = commitService;
            this.repository = repository;
        }

        @Override
        public boolean onCommitAdded(@Nonnull CommitAddedDetails commitDetails) {
            Commit commit = commitDetails.getCommit();
            if (commitBlacklist.matches(commit.getId())) {
                result = rejectedCommit(commit.getId());
                return false; // stop receiving further commits
            }
            if (!blobBlacklist.isEmpty()) {
                String blacklistedBlob = findBlacklistedBlob(commit);
                if (blacklistedBlob != null) {
                    result = rejectedBlob(blacklistedBlob, commit.getId());
                    return false;
                }
            }
            return true;
        }

        /**
         * Streams the changes introduced by {@code commit} (diffed against its first parent) and
         * returns the first blacklisted blob id it adds/modifies, or {@code null} if none.
         */
        private String findBlacklistedBlob(Commit commit) {
            BlobScanningCallback callback = new BlobScanningCallback(blobBlacklist);
            commitService.streamChanges(
                    new ChangesRequest.Builder(repository, commit.getId()).build(), callback);
            return callback.getMatch();
        }

        @Nonnull
        @Override
        public RepositoryHookResult getResult() {
            return result;
        }
    }

    /**
     * Collects the first blacklisted blob id encountered while streaming a commit's changes.
     * Deletions and non-file nodes are ignored — only content being added or modified is checked.
     */
    static final class BlobScanningCallback implements ChangeCallback {

        private final Blacklist blobBlacklist;
        private String match;

        BlobScanningCallback(Blacklist blobBlacklist) {
            this.blobBlacklist = blobBlacklist;
        }

        @Override
        public boolean onChange(@Nonnull Change change) {
            if (change.getType() != ChangeType.DELETE
                    && change.getNodeType() == ContentTreeNode.Type.FILE
                    && blobBlacklist.matches(change.getContentId())) {
                match = change.getContentId();
                return false; // stop streaming changes
            }
            return true;
        }

        String getMatch() {
            return match;
        }
    }
}
