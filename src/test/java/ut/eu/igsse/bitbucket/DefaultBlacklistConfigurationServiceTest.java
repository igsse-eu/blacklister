package ut.eu.igsse.bitbucket;

import com.atlassian.sal.api.pluginsettings.PluginSettings;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import eu.igsse.bitbucket.impl.DefaultBlacklistConfigurationService;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class DefaultBlacklistConfigurationServiceTest {

    private static final String KEY = "eu.igsse.bitbucket.blacklister:blacklist";
    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private PluginSettings pluginSettings;
    private PluginSettingsFactory pluginSettingsFactory;
    private DefaultBlacklistConfigurationService service;

    @Before
    public void setUp() {
        // Back the mocked PluginSettings with a real map so get/put behave like real storage.
        final Map<String, Object> store = new HashMap<>();
        pluginSettings = mock(PluginSettings.class);
        when(pluginSettings.get(KEY)).thenAnswer(inv -> store.get(KEY));
        when(pluginSettings.put(org.mockito.ArgumentMatchers.eq(KEY), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> store.put(KEY, inv.getArgument(1)));

        pluginSettingsFactory = mock(PluginSettingsFactory.class);
        when(pluginSettingsFactory.createGlobalSettings()).thenReturn(pluginSettings);

        service = new DefaultBlacklistConfigurationService(pluginSettingsFactory);
    }

    @Test
    public void returnsEmptyStringWhenNothingConfigured() {
        assertEquals("", service.getRawConfig());
        assertTrue(service.getBlacklist().isEmpty());
    }

    @Test
    public void savesRawConfigAndExposesParsedBlacklist() {
        service.setRawConfig("# banned\n" + SHA + "\n");

        assertEquals("# banned\n" + SHA + "\n", service.getRawConfig());
        assertTrue(service.getBlacklist().matches(SHA));
        assertEquals(1, service.getBlacklist().size());

        ArgumentCaptor<Object> saved = ArgumentCaptor.forClass(Object.class);
        verify(pluginSettings).put(org.mockito.ArgumentMatchers.eq(KEY), saved.capture());
        assertEquals("# banned\n" + SHA + "\n", saved.getValue());
    }

    @Test
    public void nullConfigIsStoredAsEmptyString() {
        service.setRawConfig(null);
        assertEquals("", service.getRawConfig());
        assertTrue(service.getBlacklist().isEmpty());
    }

    @Test
    public void setRebuildsCacheWithoutRereadingSettings() {
        service.setRawConfig(SHA);

        // Multiple reads of the cached blacklist should not re-hit plugin settings.
        assertTrue(service.getBlacklist().matches(SHA));
        assertTrue(service.getBlacklist().matches(SHA));
        assertFalse(service.getBlacklist().matches("deadbeef"));

        // createGlobalSettings is only used for the write; the cache serves reads.
        verify(pluginSettingsFactory, atMost(1)).createGlobalSettings();
    }
}
