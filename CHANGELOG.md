# Changelog

## 1.10.0

- New `ConfigMerge.merge(file, oldDefault, newDefault, MergeOptions)`: adds the keys that the new default config has and the old one did not, without reading or writing a version marker.
- `MergeOptions` has a dry run, a list of excluded keys and a backup directory of your choice.
- `MergeResult` lists the added keys, the skipped keys with a reason, the backup file and a failure. Errors are results, not exceptions.
- The merged text is checked before it is written: every existing key and value has to be unchanged.
- The existing entry points behave as before.

## 1.9.0

- Published to Maven Central. The coordinates are now `dev.paperstream:updater-api`
  (before: `de.empireblocks:updater-api`). Nothing in the code changed, the packages are still
  `de.empireblocks.updaterapi`. Earlier versions stay where they are.
- `mvn -Pcentral deploy` signs the artifacts and uploads them to the Central Portal.

## 1.8.0

- `SpigotProvider(resourceId, userAgent)` tells the user that a newer version of a SpigotMC
  resource exists. It asks the old `api.spigotmc.org/legacy/update.php` first and Spiget second.
  Notification only: SpigotMC has no automatic downloads, so there is no file and no checksum.
- `UpdateVersion.isDownloadable()` is false for such a version. `AutoUpdater` answers it with the
  new status `NOTIFY_ONLY` and the resource URL instead of trying to download.
- When two providers report the same version, the one with a file wins the tie.
- `PluginUpdates.Options.spigot(resourceId)`.

## 1.7.0

- Fixed: `VersionedUpgrader` lost every key behind a list written with the dash at the key's
  own indentation, which is how Bukkit saves lists. Such a file got keys added a second time.
- `VersionedUpgrader.upgradeFromResources(...)` upgrades a config in one call from the shipped
  files in the plugin's resources and can rename an older marker key to `version`.
  `VersionedUpgrader.log(...)` writes the outcome.
- Every upgrade keeps `config.yml.bak` and, additionally, a `config.yml.bak-<version>` for the
  version the file started from, which is never overwritten.
- `PluginUpdates`: auto update in one call. User agent without a mail address, release or beta
  channel taken from the running version, Minecraft version read from the server.
- `UpdaterAPI.Builder.detectMinecraftVersion()` reads the version on Paper and Spigot, where
  `Bukkit.getMinecraftVersion()` does not exist on Spigot.
- Codeberg and GitHub releases are verified when a `<jar>.sha256` or `<jar>.sha512` asset sits
  next to the jar. Without one it stays at the size check.
- README: current version, the new calls and how to shade only the config package.

## 1.6.0

- New `VersionedUpgrader` for files that hold content rather than settings, such as jobs,
  kits or messages. It compares the default file of every shipped version with the next one
  and only adds what a release really brought, at any depth and only where the parent still
  exists. Entries an admin deleted stay deleted. Each step runs once per file, guarded by the
  `version:` marker, and a file that skipped versions goes through every step in order.
- Optionally refreshes values the admin never changed, so a reworded default message reaches
  existing installs while edited ones are kept.

## 1.5.0

- `ConfigUpgrader` now merges options at any depth. Until now only the direct children of a
  top-level key were looked at, so a new option such as `settings.darkness-trigger.hysteresis`
  never reached a config that already had `settings.darkness-trigger`. Missing options are
  spliced into the block they belong to at the file's own indentation, with their shipped
  comments, and are reported by their full path. Values and comments the admin wrote are left
  alone, and lists are never merged. Line endings (LF or CRLF) are kept.

## 1.4.1

- Fixed: `ConfigUpgrader` could write a `config.yml` with two `version:` keys. Since
  1.2.0 the candidates for "missing top-level block" came from every key the shipped
  file has, and `version` was never excluded - so a file that predated the marker got
  it both from `setVersion()` and appended again as its own "missing" block, with
  whatever comment sat above it in the shipped file (often a file header) coming
  along as if it explained the re-added marker. `version` is now managed only by
  `setVersion()`, as it always should have been.

## 1.4.0

Everything needed to replace a hand-written Modrinth auto-updater.

- `ModrinthProvider` gained a builder. The two old constructors still work.
- **Versions without a file hash are now skipped** (`requireHash`, on by default).
  The staged file replaces the plugin itself on the next restart; without a hash a
  truncated download cannot be told from a complete one. Previously such a version
  was accepted and downloaded unverified.
- **The accepted loaders are configurable** (`loaders`, default `SERVER_LOADERS`).
  They were hard-wired to the Bukkit family, so a plugin published against
  BungeeCord or Velocity never found its own releases. `PROXY_LOADERS` covers that
  case.
- Selection is testable without a network: `pickBest` is separated from the request
  and covered by seven tests. It decides what lands in a plugins folder and had no
  tests at all.

## 1.3.0

- Fixed: `Versions.compare()` read the numbers alone, so a release and the
  pre-release carrying the same numbers compared equal. Anyone running
  `2.11.0-ALPHA` was never told `2.11.0-RELEASE` existed, and a project could not
  publish a stable under the number its own pre-release already used. Ties now
  break the way semantic versioning breaks them: alpha, beta, rc, release.
  Anything unrecognised counts as a release, which can only withhold an update,
  never invent one. Build metadata (`+build7`) carries no precedence.
- New `Versions.channelRank(String)`, public because the rule is worth reusing
  and worth asserting on.

## 1.2.0

- New `ConfigUpgrader`: brings a user's `config.yml` up to what the current build
  ships, keeping their settings and the comments around them. It appends
  top-level sections the file lacks, splices options added inside sections it
  already has at that file's own indentation, raises the version marker and takes
  a `.bak` first. Text-based on purpose: a parse-and-rewrite hands back a valid
  file with every explanation stripped out.
- The candidates come from the shipped file itself rather than a list maintained
  beside it. A hand-kept list is one somebody forgets, and the failure is silent
  in the worst way: the section never reaches existing installs while the version
  marker is raised regardless, so the upgrade has nothing left to say about it and
  the option runs on its code default, unfindable in the file. Keys a release
  deliberately dropped can be excluded with the `skip` overload.
- Pulls in no server API, so it works outside Bukkit like the rest of the library.

## 1.1.0

- New `UpdateNotifier`: wraps `UpdaterAPI` into a standing check that runs on an
  interval and reports a newer version to a consumer exactly once, again only
  when a newer one appears or after `reset()`. It starts no thread of its own;
  the caller hands it an `Executor` and drives it from the platform's existing
  tick or timer via `tick()`. No server API is pulled in, so it stays usable
  outside Bukkit.

## 1.0.1

- `GitHubReleasesProvider` and `CodebergProvider` no longer take the first
  `.jar` asset of a release. A release that ships `-sources.jar` or
  `-javadoc.jar` next to the plugin jar could hand back the wrong file, which
  would then be staged into the update folder as the plugin. Side artifacts are
  now skipped and the shortest remaining name wins; an optional
  `assetNamePattern` constructor argument overrides the rule for releases that
  carry several plugin jars.

## 1.0.0

First release.
