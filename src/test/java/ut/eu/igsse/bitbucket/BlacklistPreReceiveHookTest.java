package ut.eu.igsse.bitbucket;

import com.atlassian.bitbucket.commit.Commit;
import com.atlassian.bitbucket.hook.repository.CommitAddedDetails;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookCommitCallback;
import com.atlassian.bitbucket.hook.repository.PreRepositoryHookContext;
import com.atlassian.bitbucket.hook.repository.RepositoryHookCommitFilter;
import com.atlassian.bitbucket.hook.repository.RepositoryHookRequest;
import com.atlassian.bitbucket.hook.repository.RepositoryHookResult;
import com.atlassian.bitbucket.repository.RefChange;
import com.atlassian.bitbucket.setting.Settings;
import eu.igsse.bitbucket.hook.BlacklistPreReceiveHook;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BlacklistPreReceiveHookTest {

    private static final String KEY = "blacklist";
    private static final String BAD_SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String GOOD_SHA = "fedcba9876543210fedcba9876543210fedcba98";

    private Settings settings;
    private PreRepositoryHookContext context;
    private RepositoryHookRequest request;
    private BlacklistPreReceiveHook hook;

    @Before
    public void setUp() {
        settings = mock(Settings.class);
        context = mock(PreRepositoryHookContext.class);
        request = mock(RepositoryHookRequest.class);
        when(context.getSettings()).thenReturn(settings);
        hook = new BlacklistPreReceiveHook();
    }

    private void configuredBlacklist(String raw) {
        when(settings.getString(KEY)).thenReturn(raw);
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
