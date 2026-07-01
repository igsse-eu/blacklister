# Commit Blacklist Pre-Receive Hook — Design

Date: 2026-07-01
Target: Atlassian Bitbucket Server / Data Center 8.19.6 (AMPS 9.9.1, Spring Scanner 3, Java 8)

## Goal

Block every push whose revision list introduces a blacklisted commit. The set of
blacklisted commit SHAs is configured instance-wide through a single admin page
(one SHA per line, `#`-prefixed comment lines allowed). Each pushed commit is
checked against the active configuration in O(1).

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

### `api.BlacklistConfigurationService` + `impl.DefaultBlacklistConfigurationService`
- `String getRawConfig()` / `void setRawConfig(String)` / `Blacklist getBlacklist()`.
- Backed by SAL `PluginSettingsFactory` (global settings). Stores the raw text under
  a namespaced key. Caches the parsed `Blacklist` in a `volatile` field; `setRawConfig`
  rebuilds the cache. Read path never re-parses on the hot push path.

### `hook.BlacklistPreReceiveHook implements PreRepositoryHook<RepositoryHookRequest>`
- Registered as an **exported OSGi component** (`@ExportAsService(PreRepositoryHook.class)`),
  NOT as a `<repository-hook>` module — component hooks are invoked for every push on
  every repository, always on, and cannot be disabled per-repo. That matches
  "block ALL attempts to push" with a single instance-wide config.
- `preUpdate`:
  1. `Blacklist bl = config.getBlacklist();` if `bl.isEmpty()` → `RepositoryHookResult.accepted()` (zero overhead when unconfigured).
  2. Fast path: for each `RefChange`, if `bl.matches(getToHash())` → `rejected(...)`.
  3. Deep path: `context.registerCommitCallback(new BlacklistCommitCallback(bl), RepositoryHookCommitFilter.ADDED_TO_ANY_REF)` and return `accepted()`; the callback provides the final result.
- `BlacklistCommitCallback implements PreRepositoryHookCommitCallback`:
  `onCommitAdded` checks `details.getCommit().getId()`; on match, stores a `rejected`
  result and returns `false` to stop streaming; `getResult()` returns the accumulated result.

### `servlet.BlacklistAdminServlet`
- URL `/plugins/servlet/blacklister/admin`. GET renders an AUI-styled HTML form with a
  single `<textarea>` pre-filled from `getRawConfig()`; POST saves via `setRawConfig`
  and re-renders with a success banner.
- Admin-gated with SAL `UserManager.isSystemAdmin(userKey)`; anonymous/non-admin users
  are redirected to login via `LoginUriProvider`. HTML is escaped to avoid XSS.
- Rendered inline (no template-renderer dependency) to keep the dependency set minimal.

### Wiring (`atlassian-plugin.xml`)
- `<servlet>` for the admin page + `<web-item section="atl.admin/..." >` link into the
  Bitbucket admin navigation. Component wiring is annotation-driven (Spring Scanner),
  so host services are pulled in via `@ComponentImport` constructor params.

## Testing
- `BlacklistTest` (pure JUnit): comments, blanks, whitespace, casing, dedup, exact
  match / non-match, `isEmpty`/`size`, null-safety, O(1) contract (large list still matches).
- `DefaultBlacklistConfigurationServiceTest` (Mockito): get/set round-trip through
  PluginSettings, cache rebuild on save, `getBlacklist` reflects stored text.
- `BlacklistPreReceiveHookTest` (Mockito): empty blacklist → accepted + no callback;
  ref-tip match → rejected; clean tips → callback registered; callback rejects on
  blacklisted added commit and accepts on clean commit; callback returns `false` to stop.

## Removed
The sample `MyPluginComponent`/`MyPluginComponentImpl` and their unit/wired tests are
deleted and replaced by the classes above.
