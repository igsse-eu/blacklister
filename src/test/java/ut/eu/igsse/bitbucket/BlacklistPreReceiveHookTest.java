package ut.eu.igsse.bitbucket;

import com.atlassian.bitbucket.commit.Commit;
import com.atlassian.bitbucket.commit.CommitService;
import com.atlassian.bitbucket.content.Change;
import com.atlassian.bitbucket.content.ChangeCallback;
import com.atlassian.bitbucket.content.ChangeType;
import com.atlassian.bitbucket.content.ChangesRequest;
import com.atlassian.bitbucket.content.ContentTreeNode;
import com.atlassian.bitbucket.hook.repository.CommitAddedDetails;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookCommitCallback;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookContext;
import com.atlassian.bitbucket.hook.repository.RepositoryHookCommitFilter;
import com.atlassian.bitbucket.hook.repository.RepositoryHookRequest;
import com.atlassian.bitbucket.hook.repository.RepositoryHookResult;
import com.atlassian.bitbucket.repository.RefChange;
import com.atlassian.bitbucket.repository.Repository;
import com.atlassian.bitbucket.setting.Settings;
import eu.igsse.bitbucket.hook.BlacklistPreReceiveHook;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BlacklistPreReceiveHookTest {

    private static final String KEY = "blacklist";
    private static final String BAD_SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String GOOD_SHA = "fedcba9876543210fedcba9876543210fedcba98";
    private static final String BAD_BLOB = "1111111111111111111111111111111111111111";
    private static final String GOOD_BLOB = "2222222222222222222222222222222222222222";

    private static final String BLOB_KEY = "blobBlacklist";

    private Settings settings;
    private PreRepositoryHookContext context;
    private RepositoryHookRequest request;
    private CommitService commitService;
    private BlacklistPreReceiveHook hook;

    @Before
    public void setUp() {
        settings = mock(Settings.class);
        context = mock(PreRepositoryHookContext.class);
        request = mock(RepositoryHookRequest.class);
        commitService = mock(CommitService.class);
        when(context.getSettings()).thenReturn(settings);
        when(request.getRepository()).thenReturn(mock(Repository.class));
        hook = new BlacklistPreReceiveHook(commitService);
    }

    private void configuredBlacklist(String raw) {
        when(settings.getString(KEY)).thenReturn(raw);
    }

    private void configuredBlobBlacklist(String raw) {
        when(settings.getString(BLOB_KEY)).thenReturn(raw);
    }

    @Test
    public void acceptsAndSkipsCallbackWhenBlacklistNotConfigured() {
        configuredBlacklist(null); // hook enabled but no SHAs entered

        RepositoryHookResult result = hook.preUpdate(context, request);

        assertTrue(result.isAccepted());
        verify(request, never()).getRefChanges();
        verify(context, never()).registerCommitCallback(any(), any());
    }

    @Test
    public void acceptsWhenBlacklistIsOnlyCommentsAndBlankLines() {
        configuredBlacklist("# nothing to see here\n\n   \n");

        RepositoryHookResult result = hook.preUpdate(context, request);

        assertTrue(result.isAccepted());
        verify(context, never()).registerCommitCallback(any(), any());
    }

    @Test
    public void rejectsWhenRefTipPointsAtBlacklistedCommit() {
        configuredBlacklist(BAD_SHA);
        List<RefChange> changes = Arrays.asList(refChange(GOOD_SHA), refChange(BAD_SHA));
        when(request.getRefChanges()).thenReturn(changes);

        RepositoryHookResult result = hook.preUpdate(context, request);

        assertTrue(result.isRejected());
        // Rejected on the tip fast-path; no need to stream commits.
        verify(context, never()).registerCommitCallback(any(), any());
    }

    @Test
    public void registersCommitCallbackWhenTipsAreClean() {
        configuredBlacklist(BAD_SHA);
        List<RefChange> changes = Arrays.asList(refChange(GOOD_SHA));
        when(request.getRefChanges()).thenReturn(changes);

        RepositoryHookResult result = hook.preUpdate(context, request);

        assertTrue(result.isAccepted()); // final verdict comes from the callback
        verify(context).registerCommitCallback(
                any(PreRepositoryHookCommitCallback.class),
                eq(RepositoryHookCommitFilter.ADDED_TO_ANY_REF));
    }

    @Test
    public void callbackRejectsOnBlacklistedAddedCommitAndStops() {
        PreRepositoryHookCommitCallback callback = captureRegisteredCallback();

        boolean keepGoing = callback.onCommitAdded(commitAdded(BAD_SHA));

        assertFalse("callback should stop streaming after a match", keepGoing);
        assertTrue(callback.getResult().isRejected());
    }

    @Test
    public void callbackAcceptsWhenAllAddedCommitsAreClean() {
        PreRepositoryHookCommitCallback callback = captureRegisteredCallback();

        assertTrue(callback.onCommitAdded(commitAdded(GOOD_SHA)));
        assertTrue(callback.onCommitAdded(commitAdded("aaaa000000000000000000000000000000000000")));

        assertTrue(callback.getResult().isAccepted());
    }

    // --- blob (file content) blacklist ---

    @Test
    public void registersCallbackWhenOnlyBlobBlacklistConfigured() {
        configuredBlobBlacklist(BAD_BLOB); // commit blacklist left empty
        when(request.getRefChanges()).thenReturn(Collections.<RefChange>emptyList());

        RepositoryHookResult result = hook.preUpdate(context, request);

        assertTrue(result.isAccepted()); // verdict comes from the callback
        // No commit blacklist, so ref tips are never inspected.
        verify(request, never()).getRefChanges();
        verify(context).registerCommitCallback(
                any(PreRepositoryHookCommitCallback.class),
                eq(RepositoryHookCommitFilter.ADDED_TO_ANY_REF));
    }

    @Test
    public void rejectsCommitAddingBlacklistedBlob() {
        configuredBlobBlacklist(BAD_BLOB);
        PreRepositoryHookCommitCallback callback = registerAndCaptureCallback();
        streamsChanges(fileChange(ChangeType.ADD, BAD_BLOB));

        boolean keepGoing = callback.onCommitAdded(commitAdded(GOOD_SHA));

        assertFalse("callback should stop after a blacklisted blob", keepGoing);
        assertTrue(callback.getResult().isRejected());
    }

    @Test
    public void acceptsWhenAddedBlobsAreNotBlacklisted() {
        configuredBlobBlacklist(BAD_BLOB);
        PreRepositoryHookCommitCallback callback = registerAndCaptureCallback();
        streamsChanges(fileChange(ChangeType.ADD, GOOD_BLOB),
                fileChange(ChangeType.MODIFY, GOOD_BLOB));

        assertTrue(callback.onCommitAdded(commitAdded(GOOD_SHA)));
        assertTrue(callback.getResult().isAccepted());
    }

    @Test
    public void doesNotScanBlobsWhenBlobBlacklistNotConfigured() {
        configuredBlacklist(BAD_SHA); // only commit blacklist configured
        PreRepositoryHookCommitCallback callback = captureRegisteredCallback();

        assertTrue(callback.onCommitAdded(commitAdded(GOOD_SHA)));

        // No blob blacklist -> no diffing at all.
        verify(commitService, never()).streamChanges(any(ChangesRequest.class), any(ChangeCallback.class));
    }

    @Test
    public void ignoresDeletedFileWithBlacklistedContent() {
        configuredBlobBlacklist(BAD_BLOB);
        PreRepositoryHookCommitCallback callback = registerAndCaptureCallback();
        streamsChanges(fileChange(ChangeType.DELETE, BAD_BLOB));

        assertTrue(callback.onCommitAdded(commitAdded(GOOD_SHA)));
        assertTrue(callback.getResult().isAccepted());
    }

    @Test
    public void ignoresDirectoryNodesWhenScanningBlobs() {
        configuredBlobBlacklist(BAD_BLOB);
        PreRepositoryHookCommitCallback callback = registerAndCaptureCallback();
        streamsChanges(change(ChangeType.ADD, ContentTreeNode.Type.DIRECTORY, BAD_BLOB));

        assertTrue(callback.onCommitAdded(commitAdded(GOOD_SHA)));
        assertTrue(callback.getResult().isAccepted());
    }

    @Test
    public void commitBlacklistTakesPrecedenceOverBlobScan() {
        configuredBlacklist(BAD_SHA);
        configuredBlobBlacklist(BAD_BLOB);
        PreRepositoryHookCommitCallback callback = registerAndCaptureCallback();

        boolean keepGoing = callback.onCommitAdded(commitAdded(BAD_SHA));

        assertFalse(keepGoing);
        assertTrue(callback.getResult().isRejected());
        // Rejected on the commit id; blobs are never streamed.
        verify(commitService, never()).streamChanges(any(ChangesRequest.class), any(ChangeCallback.class));
    }

    /** Runs preUpdate with no ref changes and returns the registered commit callback. */
    private PreRepositoryHookCommitCallback registerAndCaptureCallback() {
        when(request.getRefChanges()).thenReturn(Collections.<RefChange>emptyList());
        hook.preUpdate(context, request);
        ArgumentCaptor<PreRepositoryHookCommitCallback> captor =
                ArgumentCaptor.forClass(PreRepositoryHookCommitCallback.class);
        verify(context).registerCommitCallback(captor.capture(),
                eq(RepositoryHookCommitFilter.ADDED_TO_ANY_REF));
        return captor.getValue();
    }

    /** Faithfully drives a registered ChangeCallback with the given changes, stopping on false. */
    private void streamsChanges(Change... changes) {
        doAnswer(invocation -> {
            ChangeCallback cb = invocation.getArgument(1);
            for (Change change : changes) {
                if (!cb.onChange(change)) {
                    break;
                }
            }
            return null;
        }).when(commitService).streamChanges(any(ChangesRequest.class), any(ChangeCallback.class));
    }

    private static Change fileChange(ChangeType type, String contentId) {
        return change(type, ContentTreeNode.Type.FILE, contentId);
    }

    private static Change change(ChangeType type, ContentTreeNode.Type nodeType, String contentId) {
        Change change = mock(Change.class);
        when(change.getType()).thenReturn(type);
        when(change.getNodeType()).thenReturn(nodeType);
        when(change.getContentId()).thenReturn(contentId);
        return change;
    }

    private PreRepositoryHookCommitCallback captureRegisteredCallback() {
        configuredBlacklist(BAD_SHA);
        List<RefChange> changes = Arrays.asList(refChange(GOOD_SHA));
        when(request.getRefChanges()).thenReturn(changes);

        hook.preUpdate(context, request);

        ArgumentCaptor<PreRepositoryHookCommitCallback> captor =
                ArgumentCaptor.forClass(PreRepositoryHookCommitCallback.class);
        verify(context).registerCommitCallback(captor.capture(),
                eq(RepositoryHookCommitFilter.ADDED_TO_ANY_REF));
        return captor.getValue();
    }

    private static RefChange refChange(String toHash) {
        RefChange refChange = mock(RefChange.class);
        when(refChange.getToHash()).thenReturn(toHash);
        return refChange;
    }

    private static CommitAddedDetails commitAdded(String sha) {
        Commit commit = mock(Commit.class);
        when(commit.getId()).thenReturn(sha);
        CommitAddedDetails details = mock(CommitAddedDetails.class);
        when(details.getCommit()).thenReturn(commit);
        return details;
    }
}
