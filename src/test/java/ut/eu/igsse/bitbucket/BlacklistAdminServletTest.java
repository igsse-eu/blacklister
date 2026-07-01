package ut.eu.igsse.bitbucket;

import com.atlassian.sal.api.auth.LoginUriProvider;
import com.atlassian.sal.api.user.UserKey;
import com.atlassian.sal.api.user.UserManager;
import eu.igsse.bitbucket.api.BlacklistConfigurationService;
import eu.igsse.bitbucket.servlet.BlacklistAdminServlet;
import org.junit.Before;
import org.junit.Test;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BlacklistAdminServletTest {

    private static final String FIELD = "blacklist";
    private static final URI PAGE = URI.create("http://host/plugins/servlet/blacklister/admin");
    private static final URI LOGIN = URI.create("http://host/login");

    private BlacklistConfigurationService configurationService;
    private UserManager userManager;
    private LoginUriProvider loginUriProvider;
    private BlacklistAdminServlet servlet;

    private HttpServletRequest request;
    private HttpServletResponse response;
    private StringWriter body;

    @Before
    public void setUp() throws Exception {
        configurationService = mock(BlacklistConfigurationService.class);
        userManager = mock(UserManager.class);
        loginUriProvider = mock(LoginUriProvider.class);
        servlet = new BlacklistAdminServlet(configurationService, userManager, loginUriProvider);

        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        when(request.getRequestURL()).thenReturn(new StringBuffer(PAGE.toString()));
        when(request.getQueryString()).thenReturn(null);
        when(loginUriProvider.getLoginUri(any(URI.class))).thenReturn(LOGIN);

        body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));
    }

    private void asAnonymous() {
        when(userManager.getRemoteUserKey()).thenReturn(null);
    }

    private void asNonAdmin() {
        UserKey key = new UserKey("bob");
        when(userManager.getRemoteUserKey()).thenReturn(key);
        when(userManager.isSystemAdmin(key)).thenReturn(false);
    }

    private void asAdmin() {
        UserKey key = new UserKey("admin");
        when(userManager.getRemoteUserKey()).thenReturn(key);
        when(userManager.isSystemAdmin(key)).thenReturn(true);
    }

    @Test
    public void anonymousGetIsRedirectedToLogin() throws Exception {
        asAnonymous();
        when(request.getMethod()).thenReturn("GET");

        servlet.service(request, response);

        verify(response).sendRedirect(LOGIN.toASCIIString());
        verify(configurationService, never()).getRawConfig();
    }

    @Test
    public void nonAdminGetIsRedirectedToLogin() throws Exception {
        asNonAdmin();
        when(request.getMethod()).thenReturn("GET");

        servlet.service(request, response);

        verify(response).sendRedirect(LOGIN.toASCIIString());
        verify(configurationService, never()).getRawConfig();
    }

    @Test
    public void nonAdminPostDoesNotSave() throws Exception {
        asNonAdmin();
        when(request.getMethod()).thenReturn("POST");
        when(request.getParameter(FIELD)).thenReturn("deadbeef");

        servlet.service(request, response);

        verify(response).sendRedirect(LOGIN.toASCIIString());
        verify(configurationService, never()).setRawConfig(anyString());
    }

    @Test
    public void adminGetRendersCurrentConfigHtmlEscaped() throws Exception {
        asAdmin();
        when(request.getMethod()).thenReturn("GET");
        when(configurationService.getRawConfig()).thenReturn("abc <bad>&\"'");

        servlet.service(request, response);

        String html = body.toString();
        assertTrue(html.contains("<textarea"));
        assertTrue(html.contains("name=\"" + FIELD + "\""));
        assertTrue("config must be HTML-escaped",
                html.contains("abc &lt;bad&gt;&amp;&quot;&#39;"));
        verify(response, never()).sendRedirect(anyString());
    }

    @Test
    public void adminPostSavesAndShowsSuccessBanner() throws Exception {
        asAdmin();
        when(request.getMethod()).thenReturn("POST");
        when(request.getParameter(FIELD)).thenReturn("cafebabe");
        when(configurationService.getRawConfig()).thenReturn("cafebabe");

        servlet.service(request, response);

        verify(configurationService).setRawConfig("cafebabe");
        String html = body.toString();
        assertTrue(html.contains("Blacklist saved."));
        assertTrue(html.contains("cafebabe"));
    }

    @Test
    public void adminPostWithNullParameterSavesEmptyString() throws Exception {
        asAdmin();
        when(request.getMethod()).thenReturn("POST");
        when(request.getParameter(FIELD)).thenReturn(null);
        when(configurationService.getRawConfig()).thenReturn("");

        servlet.service(request, response);

        verify(configurationService).setRawConfig("");
    }

    @Test
    public void loginRedirectPreservesQueryString() throws Exception {
        asAnonymous();
        when(request.getMethod()).thenReturn("GET");
        when(request.getQueryString()).thenReturn("foo=bar");

        servlet.service(request, response);

        // The URI handed to the login provider should include the original query string.
        verify(loginUriProvider).getLoginUri(URI.create(PAGE.toString() + "?foo=bar"));
    }
}
