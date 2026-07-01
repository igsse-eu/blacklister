package eu.igsse.bitbucket.api;

/**
 * Reads and writes the instance-wide commit blacklist configuration.
 */
public interface BlacklistConfigurationService {

    /**
     * @return the raw configuration text as entered by the administrator (never {@code null};
     *         empty string when nothing has been configured yet).
     */
    String getRawConfig();

    /**
     * Persists new raw configuration text and refreshes the parsed {@link Blacklist}.
     *
     * @param rawConfig the raw text; {@code null} is treated as empty.
     */
    void setRawConfig(String rawConfig);

    /**
     * @return the parsed, cached blacklist for the current configuration (never {@code null}).
     */
    Blacklist getBlacklist();
}
