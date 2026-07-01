# Commit Blacklist Pre-Receive Hook — Design

Date: 2026-07-01
Target: Atlassian Bitbucket Server / Data Center 8.19.6 (AMPS 9.9.1, Spring Scanner 3, Java 8)

## Goal

Block every push whose revision list introduces a blacklisted commit. The set of
blacklisted commit SHAs is configured **per repository** (one SHA per line,
`#`-prefixed comment lines allowed). Each pushed commit is checked against the
active configuration in O(1).

## Configuration scope (revised)

Configuration is **repository-specific**, delivered as a standard Bitbucket
`<repository-hook>` module rather than an instance-wide setting:

- The hook is **disabled by default** and enabled per repository from
  *Repository Settings → Hooks* (the enable/disable toggle is provided by the
  Bitbucket hooks framework).
- The blacklist text is stored in the per-repository hook `Settings`, so each
  repository has its own list. There is no global/deployment-wide configuration.
- The configuration form is an inline **Soy** `<config-form>` rendered by
  Bitbucket inside the repository settings admin chrome (left nav + header
  preserved) — not a standalone servlet page.

This replaces the earlier global design (a SAL `PluginSettings`-backed service, a
`BlacklistAdminServlet` admin page, and an exported always-on `PreRepositoryHook`
component), which have been removed.

## Matching semantics (decided)

**Exact match** on the full commit id (per user direction, simplifying an earlier
prefix-matching idea). The blacklist is a single `HashSet<String>` of normalised
(trimmed, lower-cased) SHAs, so `contains(sha)` is O(1) and independent of the
number of blacklisted entries.

## Components

### `api.Blacklist` (immutable value object)
- Built from raw config text via `Blacklist.parse(String)`.
- Parsing rules: split on lines; a line whose trimmed content starts with `#` is a
  comment; blank lines are ignored; every other line is trimmed and lower-cased and
  added to the set. Duplicates collapse naturally.
- `boolean matches(String sha)` → `set.contains(sha.toLowerCase(Locale.ROOT))`
  (null-safe → false). `boolean isEmpty()`, `int size()`.

### `hook.BlacklistPreReceiveHook implements PreRepositoryHook<RepositoryHookRequest>`
- Registered as a **`<repository-hook>` module** (per-repository, disabled by default),
  not an exported component. A plain POJO with a no-arg constructor; the plugin framework
  instantiates it.
- `preUpdate`:
  1. `Blacklist bl = Blacklist.parse(context.getSettings().getString("blacklist"));`
     if `bl.isEmpty()` → `RepositoryHookResult.accepted()` (nothing configured for this repo).
  2. Fast path: for each `RefChange`, if `bl.matches(getToHash())` → `rejected(...)`.
  3. Deep path: `context.registerCommitCallback(new BlacklistCommitCallback(bl), RepositoryHookCommitFilter.ADDED_TO_ANY_REF)` and return `accepted()`; the callback provides the final result.
- `BlacklistCommitCallback implements PreRepositoryHookCommitCallback`:
  `onCommitAdded` checks `details.getCommit().getId()`; on match, stores a `rejected`
  result and returns `false` to stop streaming; `getResult()` returns the accumulated result.

### Configuration form (`static/blacklist-config.soy`)
- A Soy `<config-form>` template (`eu.igsse.bitbucket.blacklist.config`) rendering a single
  `<textarea name="blacklist">` seeded from the current `$config['blacklist']` setting
  (Soy auto-escapes → no XSS). The field name matches the settings key read by the hook.
  Enable/disable and Save/Cancel are supplied by the Bitbucket hooks framework.
- **Server-side registration (critical):** a repository-hook `<config-form>` view is rendered
  on the server, so the template is registered via a `<client-resource>` that depends on
  `com.atlassian.bitbucket.server.bitbucket-web:server-soy-templates`. A client-side-only soy
  transformation (`<transformation extension="soy">` → `.soy.js`) is NOT sufficient — it leaves
  the config form blank / the hook without a working configuration screen.
- Label/description text is inlined in the template (not `getText`) to avoid depending on
  server-side i18n resolution during form rendering.

### Wiring (`atlassian-plugin.xml`)
- `<repository-hook>` module referencing the hook class, `<scopes><scope>repository</scope></scopes>`,
  and a `<config-form>` pointing at the Soy view; plus the server-side `<client-resource>` soy
  registration described above. i18n keys for the hook name/description live in
  `blacklister.properties`.

## Testing
- `BlacklistTest` (pure JUnit): comments, blanks, whitespace, casing, dedup, exact
  match / non-match, `isEmpty`/`size`, null-safety, O(1) contract (large list still matches).
- `BlacklistPreReceiveHookTest` (Mockito): reads the blacklist from `Settings`; not-configured
  and comments-only → accepted + no callback; ref-tip match → rejected; clean tips → callback
  registered; callback rejects on blacklisted added commit and accepts on clean commits;
  callback returns `false` to stop.

## Removed
- The sample `MyPluginComponent`/`MyPluginComponentImpl` and their tests.
- The earlier global design: `BlacklistConfigurationService`,
  `DefaultBlacklistConfigurationService`, `BlacklistAdminServlet`, and their tests.
