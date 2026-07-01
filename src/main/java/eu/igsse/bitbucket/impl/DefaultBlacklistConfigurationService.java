package eu.igsse.bitbucket.impl;

import com.atlassian.plugin.spring.scanner.annotation.export.ExportAsService;
import com.atlassian.plugin.spring.scanner.annotation.imports.ComponentImport;
import com.atlassian.sal.api.pluginsettings.PluginSettings;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import eu.igsse.bitbucket.api.Blacklist;
import eu.igsse.bitbucket.api.BlacklistConfigurationService;

import javax.inject.Inject;
import javax.inject.Named;

/**
 * {@link BlacklistConfigurationService} backed by SAL global {@link PluginSettings}.
 *
 * <p>The raw text is persisted under a namespaced key. The parsed {@link Blacklist} is cached in a
 * {@code volatile} field so the push hot-path never re-parses; the cache is rebuilt whenever the
 * configuration is saved (and lazily on first read).
 */
@Named
@ExportAsService({BlacklistConfigurationService.class})
public class DefaultBlacklistConfigurationService implements BlacklistConfigurationService {

    static final String CONFIG_KEY = "eu.igsse.bitbucket.blacklister:blacklist";

    private final PluginSettingsFactory pluginSettingsFactory;

    private volatile Blacklist cachedBlacklist;

    @Inject
    public DefaultBlacklistConfigurationService(
            @ComponentImport PluginSettingsFactory pluginSettingsFactory) {
        this.pluginSettingsFactory = pluginSettingsFactory;
    }

    @Override
    public String getRawConfig() {
        Object value = pluginSettingsFactory.createGlobalSettings().get(CONFIG_KEY);
        return value instanceof String ? (String) value : "";
    }

    @Override
    public void setRawConfig(String rawConfig) {
        String value = rawConfig == null ? "" : rawConfig;
        pluginSettingsFactory.createGlobalSettings().put(CONFIG_KEY, value);
        cachedBlacklist = Blacklist.parse(value);
    }

    @Override
    public Blacklist getBlacklist() {
        Blacklist local = cachedBlacklist;
        if (local == null) {
            synchronized (this) {
                local = cachedBlacklist;
                if (local == null) {
                    local = Blacklist.parse(getRawConfig());
                    cachedBlacklist = local;
                }
            }
        }
        return local;
    }
}
