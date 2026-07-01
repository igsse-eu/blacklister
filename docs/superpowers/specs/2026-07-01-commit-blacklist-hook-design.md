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

## Blob (file content) blacklist

A second, independent list blocks pushes that introduce a file whose **git blob SHA**
is listed. Because a blob SHA is content-addressed, this blocks exact file *content*
regardless of path or name (e.g. a known-bad artifact or leaked file), not a filename.

- Reuses the same `Blacklist` value object (a blob id is just a hex SHA) with the same
  exact, O(1) matching.
- Enforced inside the existing commit callback: for each added commit whose id is not
  itself blacklisted, and only when the blob list is non-empty, the hook streams the
  commit's changes (`CommitService.streamChanges`, diffed against the first parent) and
  checks each added/modified **file** node's `Change.getContentId()`. Deletions and
  non-file nodes are ignored. The first match rejects the push and stops streaming.
- Cost: one diff per added commit, but only when the blob list is configured (empty →
  no diffing, no overhead). The commit-id check remains free.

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
  not an exported component. A `@Named` bean with a `@ComponentImport CommitService`
  constructor dependency (used to stream commit changes for blob scanning); the plugin
  framework autowires it from the plugin's Spring context.
- `preUpdate`:
  1. Parse both lists from settings (`blacklist`, `blobBlacklist`); if both empty →
     `RepositoryHookResult.accepted()` (nothing configured for this repo).
  2. Fast path (commit list only): for each `RefChange`, if the commit list matches
     `getToHash()` → `rejected(...)`.
  3. Deep path: `registerCommitCallback(new BlacklistCommitCallback(...), ADDED_TO_ANY_REF)`
     and return `accepted()`; the callback provides the final result.
- `BlacklistCommitCallback implements PreRepositoryHookCommitCallback`:
  `onCommitAdded` first checks `commit.getId()` against the commit list; then, if the blob
  list is non-empty, streams the commit's changes and checks each added/modified file's
  blob id. On any match it stores a `rejected` result and returns `false` to stop streaming.
- `BlobScanningCallback implements ChangeCallback`: records the first blacklisted blob id
  among a commit's changes, skipping deletions and non-file nodes.

### Configuration form (`static/blacklist-config.soy`)
- A Soy `<config-form>` template (`eu.igsse.bitbucket.blacklist.config`) rendering two
  text areas — `<textarea name="blacklist">` and `<textarea name="blobBlacklist">` —
  seeded from the current `$config` settings (Soy auto-escapes → no XSS). The field names
  match the settings keys read by the hook. Enable/disable and Save/Cancel are supplied by
  the Bitbucket hooks framework.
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
- `BlacklistPreReceiveHookTest` (Mockito): reads both lists from `Settings`. Commit list —
  not-configured and comments-only → accepted + no callback; ref-tip match → rejected; clean
  tips → callback registered; callback rejects on a blacklisted added commit and accepts on
  clean commits; callback returns `false` to stop. Blob list — only-blob-configured registers
  a callback without inspecting ref tips; rejects a commit adding a blacklisted blob; accepts
  non-blacklisted blobs; ignores deletions and directory nodes; skips diffing entirely when the
  blob list is empty; commit-id match takes precedence over (and skips) blob streaming.
- Coverage: 100% instructions/branches/lines on the hook and `Blacklist` (enforced by the
  JaCoCo gate).

## Removed
- The sample `MyPluginComponent`/`MyPluginComponentImpl` and their tests.
- The earlier global design: `BlacklistConfigurationService`,
  `DefaultBlacklistConfigurationService`, `BlacklistAdminServlet`, and their tests.
