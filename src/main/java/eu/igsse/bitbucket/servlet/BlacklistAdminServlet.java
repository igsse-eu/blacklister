package eu.igsse.bitbucket.servlet;

import com.atlassian.plugin.spring.scanner.annotation.imports.ComponentImport;
import com.atlassian.sal.api.auth.LoginUriProvider;
import com.atlassian.sal.api.user.UserKey;
import com.atlassian.sal.api.user.UserManager;
import eu.igsse.bitbucket.api.BlacklistConfigurationService;

import javax.inject.Inject;
import javax.inject.Named;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;

/**
 * System-admin-only page for editing the instance-wide commit blacklist.
 *
 * <p>Mounted at {@code /plugins/servlet/blacklister/admin}. Renders a single text area (one SHA per
 * line, {@code #} comments allowed) and persists it through {@link BlacklistConfigurationService}.
 */
@Named
public class BlacklistAdminServlet extends HttpServlet {

    static final String FIELD_NAME = "blacklist";

    private final BlacklistConfigurationService configurationService;
    private final UserManager userManager;
    private final LoginUriProvider loginUriProvider;

    @Inject
    public BlacklistAdminServlet(
            BlacklistConfigurationService configurationService,
            @ComponentImport UserManager userManager,
            @ComponentImport LoginUriProvider loginUriProvider) {
        this.configurationService = configurationService;
        this.userManager = userManager;
        this.loginUriProvider = loginUriProvider;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (redirectIfNotAdmin(request, response)) {
            return;
        }
        render(response, configurationService.getRawConfig(), false);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (redirectIfNotAdmin(request, response)) {
            return;
        }
        String value = request.getParameter(FIELD_NAME);
        configurationService.setRawConfig(value == null ? "" : value);
        render(response, configurationService.getRawConfig(), true);
    }

    /**
     * @return {@code true} if the request was redirected because the caller is not a system admin.
     */
    private boolean redirectIfNotAdmin(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        UserKey userKey = userManager.getRemoteUserKey();
        if (userKey == null || !userManager.isSystemAdmin(userKey)) {
            response.sendRedirect(loginUriProvider.getLoginUri(getUri(request)).toASCIIString());
            return true;
        }
        return false;
    }

    private static URI getUri(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        if (request.getQueryString() != null) {
            url.append('?').append(request.getQueryString());
        }
        return URI.create(url.toString());
    }

    private void render(HttpServletResponse response, String rawConfig, boolean saved)
            throws IOException {
        response.setContentType("text/html;charset=UTF-8");
        String banner = saved
                ? "<div class=\"aui-message aui-message-success\">Blacklist saved.</div>"
                : "";
        PrintWriter writer = response.getWriter();
        writer.print("<!DOCTYPE html>\n"
                + "<html>\n<head>\n"
                + "<meta charset=\"UTF-8\"/>\n"
                + "<title>Commit Blacklist</title>\n"
                + "</head>\n<body>\n"
                + "<div class=\"aui-page-panel\"><div class=\"aui-page-panel-inner\">\n"
                + "<h2>Commit Blacklist</h2>\n"
                + banner
                + "<p>Enter one commit SHA per line. Lines starting with <code>#</code> are comments."
                + " Any push introducing a listed commit is rejected.</p>\n"
                + "<form method=\"post\" class=\"aui\">\n"
                + "<div class=\"field-group\">\n"
                + "<label for=\"" + FIELD_NAME + "\">Blacklisted commits</label>\n"
                + "<textarea id=\"" + FIELD_NAME + "\" name=\"" + FIELD_NAME + "\" class=\"textarea\""
                + " rows=\"20\" cols=\"80\">"
                + escapeHtml(rawConfig)
                + "</textarea>\n"
                + "</div>\n"
                + "<div class=\"buttons-container\"><div class=\"buttons\">\n"
                + "<input type=\"submit\" class=\"aui-button aui-button-primary\" value=\"Save\"/>\n"
                + "</div></div>\n"
                + "</form>\n"
                + "</div></div>\n"
                + "</body>\n</html>\n");
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
}
