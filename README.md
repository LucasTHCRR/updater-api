# updater-api

A small, plugin-agnostic Java library for Bukkit/Paper plugins that unifies
auto-update checks and downloads across platforms: **Modrinth, Hangar,
CurseForge (optional), GitHub Releases, Codeberg/Gitea Releases, Maven
repositories, and SpigotMC (notification only)**. It also upgrades config files
without losing comments or the admin's own edits.

[![Maven Central](https://img.shields.io/maven-central/v/dev.paperstream/updater-api?color=blue)](https://central.sonatype.com/artifact/dev.paperstream/updater-api)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-17%2B-orange.svg)](pom.xml)

## Why

Every plugin used to rewrite the same update logic: compare versions, download
the file, verify a hash, stage it safely into Bukkit's update folder. This
library takes that over - configure providers, call `checkForUpdates()` and
`stage()`/`checkAndStage()`, done.

## Architecture

```
UpdateProvider (interface)
 ├─ ModrinthProvider          SHA-512 verified
 ├─ HangarProvider            SHA-256 verified
 ├─ CurseForgeProvider        SHA-1 verified; isEnabled() == false without an API key
 ├─ GitHubReleasesProvider    size-checked only
 ├─ CodebergProvider          size-checked only (Gitea API, works for self-hosted instances too)
 ├─ MavenProvider             size-checked only (reads maven-metadata.xml)
 └─ SpigotProvider            notification only, no file (SpigotMC allows no automatic downloads)

UpdaterAPI
 └─ queries every registered, enabled provider and picks the highest version

AutoUpdater
 └─ downloads an UpdateVersion, verifies its hash (when present) and stages it
    safely into Bukkit's update folder - never the running jar itself

UpdateNotifier
 └─ checks on an interval and reports a newer version once, not every round
```

`UpdateProvider`, `UpdaterAPI` and `AutoUpdater` are plain Java with no Bukkit
dependency; `AutoUpdater.stage(...)` merely takes a `File` for your own jar and
one for the update folder (typically `Bukkit.getUpdateFolderFile()`), so the
core is testable outside a server too.

## Getting it

Published to Maven Central as `dev.paperstream:updater-api`, no extra repository needed. Versions up to 1.8.0 live on Codeberg's registry (`https://codeberg.org/api/packages/LucasTHCR/maven`) and on GitHub Packages as `de.empireblocks:updater-api`, the code and its packages (`de.empireblocks.updaterapi`) are the same.

**Maven**

```xml
<dependency>
    <groupId>dev.paperstream</groupId>
    <artifactId>updater-api</artifactId>
    <version>1.9.0</version>
</dependency>
```

**Gradle (Kotlin DSL)**

```kotlin
dependencies {
    implementation("dev.paperstream:updater-api:1.9.0")
}
```

The jar is ~44 KB and has no runtime dependencies of its own: it uses Gson,
which Bukkit/Paper already provide on the server classpath, so Gson is declared
`provided` here. Shade the library into your plugin (relocating it is a good
idea if other plugins might bundle it too), or copy the sources - the Apache-2.0
licence permits both.

## Usage

```java
String userAgent = "MyAuthor/" + getDescription().getVersion() + " (contact@example.com)";

UpdaterAPI updater = UpdaterAPI.builder(getDescription().getVersion(), userAgent)
        // the fixed Modrinth project ID (e.g. "AANobbMI"), not the slug/name -
        // names are neither unique nor stable
        .addProvider(new ModrinthProvider("AANobbMI", userAgent))
        .addProvider(new HangarProvider("Author", "Slug", userAgent))
        .addProvider(new CurseForgeProvider(123456L, curseForgeApiKeyOrNull, userAgent))
        .addProvider(new CodebergProvider("user", "repo", userAgent))
        .minecraftVersion("1.21.4")
        .build();

AutoUpdater autoUpdater = new AutoUpdater(updater, userAgent);

// asynchronously, e.g. in onEnable():
Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
    AutoUpdater.Result result = autoUpdater.checkAndStage(getFile(), Bukkit.getUpdateFolderFile());
    autoUpdater.logResult(result, getLogger(), getDescription().getName());
});
```

Every network call blocks. Never run a check on the server main thread.

Full example: [`examples/ExamplePluginIntegration.java`](examples/ExamplePluginIntegration.java)
(not part of the library, reference only).

### Results

`AutoUpdater.Result` carries a `Status`:

| Status | Meaning |
| --- | --- |
| `STAGED` | downloaded and placed in the update folder; applied on next restart |
| `ALREADY_STAGED` | that exact version is already waiting there |
| `UP_TO_DATE` | the running version is the newest one found |
| `FAILED` | nothing was staged; `detail()` says why |
| `DISABLED` | reserved for callers that gate updating behind a config option |

### Notifying instead of updating

Not every server wants its jars replaced. `UpdateNotifier` runs the same check
on an interval and hands a newer version to a consumer once, rather than every
round:

```java
UpdateNotifier notifier = UpdateNotifier.builder(updater)
        .executor(runnable -> Bukkit.getScheduler().runTaskAsynchronously(this, runnable))
        .interval(Duration.ofHours(6))
        .initialDelay(Duration.ofMinutes(2))
        .onUpdate(version -> getLogger().info(
                "Version " + version.version() + " is out (" + version.sourceName() + ")"))
        .build();

Bukkit.getScheduler().runTaskTimer(this, notifier::tick, 20L, 20L * 60);
```

It starts no thread itself: `tick()` only checks whether a check is due, so it
is cheap to call from a timer the server already runs. The same version is
announced once and not again until a newer one appears or `reset()` is called.

## Upgrading config files

Shipping a new option is only half the job: every existing install still has the old
`config.yml`, and an option that is not in the file runs on its code default where nobody
can find it. `ConfigUpgrader` closes that gap.

```java
Path file = new File(getDataFolder(), "config.yml").toPath();
saveDefaultConfig();

ConfigUpgrader.Result result =
        ConfigUpgrader.upgrade(file, getResource("config.yml"), 3);

if (!result.added().isEmpty()) getLogger().info("config.yml: added " + result.added());
if (result.failure() != null)  getLogger().warning("config.yml not upgraded: " + result.failure());

reloadConfig();
```

The third argument is the version your build ships. The upgrader raises the `version:`
marker in the user's file to it and uses the comparison to decide whether there is
anything to do at all.

What it does:

- appends top-level sections the file does not have, with the comments that explain them
- splices options added inside a section the file already has, at that file's indentation
- takes a `config.yml.bak` before writing anything
- reports what it added, so you can log it

It works on the file as text rather than through a YAML parser. Parsing and rewriting
hands back a valid file with every comment gone, and an admin who opens it afterwards
finds their own notes missing.

The sections it considers come from your shipped file, not from a list you maintain
alongside it. That matters more than it sounds: a list somebody forgets to update fails
silently and in the worst direction, because the section never reaches existing installs
while the version marker is raised anyway, and from then on the upgrade sees nothing left
to do. If a release deliberately drops a key, exclude it instead:

```java
ConfigUpgrader.upgrade(file, getResource("config.yml"), 3, Set.of("retired-option"));
```

An upgrade that cannot be completed never stops the plugin. The reason lands in
`result.failure()` and the server keeps running on the config it already had.

### Files that hold content, not just settings

`ConfigUpgrader` treats everything missing from the user's file as new. That is right for
settings, but wrong for files where admins delete entries on purpose: a jobs plugin whose
admin removed a default job would get it back on every start.

`VersionedUpgrader` only adds what a release really brought. Ship the default file of every
earlier version next to the current one, and it compares them step by step:

```java
Map<Integer, String> shipped = Map.of(
        1, resourceAsString("config-history/config-v1.yml"),
        2, resourceAsString("config.yml"));

VersionedUpgrader.Result result = VersionedUpgrader.upgrade(file, shipped);
if (!result.added().isEmpty()) getLogger().info("config.yml: added " + result.added());
```

- an entry that is in version 2 but not in version 1 is added, at any depth, after the
  sibling it follows in the shipped file
- it is only added when its parent still exists, so nothing grows back under a section the
  admin removed
- entries that exist in both versions are never touched, even when the admin deleted them
- every step runs once: the file's `version:` marker is raised afterwards, and a file without
  a marker counts as the oldest version in the map
- a file that jumps several versions goes through each step in order

Pass `true` as a third argument to also refresh values the admin never changed: when a
release rewrites a default (a reworded message, say) and the user's file still holds the old
default, the new one replaces it. Values the admin edited stay as they are. This is meant for
message files.

A whole config in one call, with the shipped file of every release in your resources:

```java
VersionedUpgrader.Result result = VersionedUpgrader.upgradeFromResources(file, this::getResource,
        Map.of(1, "config-history/1.yml", 2, "config-history/2.yml", 3, "config.yml"),
        "config-version");              // the marker key older releases used, or null
VersionedUpgrader.log(result, getLogger(), "config.yml");
```

Every upgrade keeps `config.yml.bak` (the latest state) and one `config.yml.bak-<version>`
per version the file started from, the latter is never overwritten. Lists written with the
dash at the key's indentation, the way Bukkit saves them, are read correctly.

### Merging into config files you do not own

`ConfigMerge` adds the keys a newer default config has and the older one did not. It reads and writes no version marker, so it also works on files of other plugins.

```java
MergeResult result = ConfigMerge.merge(
        configFile,      // the server's config.yml
        oldDefault,      // default config of the version it was last compared with
        newDefault,      // default config of the installed version
        MergeOptions.defaults()
                .withBackupDir(backupFolder)
                .withExcludeKeys(Set.of("retired-option")));
```

`MergeOptions.preview()` computes the result and writes nothing. `MergeResult` has `added()`, `skipped()` (with a reason), `backup()` and `failure()`. Errors are results, not exceptions. Before anything is written, the merged text is checked: every existing key and value has to be unchanged.

## Auto update in one call

```java
PluginUpdates.autoUpdate(
        PluginUpdates.of("MyPlugin", "Author", getDescription().getVersion(),
                        getFile(), Bukkit.getUpdateFolderFile(), getLogger())
                .contactUrl("https://example.org").modrinth("AANobbMI").hangar("Author", "MyPlugin"),
        task -> Bukkit.getScheduler().runTaskAsynchronously(this, task));
```

The user agent carries a website, never a mail address. The Minecraft version is read from the
server (Paper and Spigot). A release build follows releases only, a beta build both. Codeberg and
GitHub releases are verified when a `<jar>.sha256` or `<jar>.sha512` asset sits next to the jar.

## Using only part of it

The jar has no dependencies of its own. If you only need the config upgrader, shade just that
package and relocate it:

```xml
<filters>
    <filter>
        <artifact>dev.paperstream:updater-api</artifact>
        <includes><include>de/empireblocks/updaterapi/config/**</include></includes>
    </filter>
</filters>
```

## Adding providers without special-case code

A provider missing required configuration reports `isEnabled() == false`
instead of throwing. `CurseForgeProvider`, for instance, can always be
registered; with no API key set it is skipped automatically by
`UpdaterAPI.checkForUpdates()` - the calling code does not have to check.

Writing your own provider means implementing one method:

```java
public final class MyProvider implements UpdateProvider {
    public String name() { return "MyHost"; }

    public UpdateVersion fetchLatest(String minecraftVersion, Set<String> acceptedTypes) throws Exception {
        return new UpdateVersion("1.2.3", "MyPlugin-1.2.3.jar",
                "https://example.com/MyPlugin-1.2.3.jar", 123456L, name());
    }
}
```

Throwing is fine - `UpdaterAPI` logs it and carries on with the other providers.

## Security

- Only HTTPS download URLs are accepted, for the API calls as well as the file.
- Downloads are capped at 100 MB, checked against the declared `Content-Length`
  and again while streaming.
- Where a hash is available (Modrinth SHA-512, Hangar SHA-256, CurseForge SHA-1)
  it is verified; the algorithm lives in `UpdateVersion.hashAlgorithm()`, so
  `Downloader` is not hard-wired to one.
- Without a hash (GitHub, Codeberg, Maven) at least the expected file size is
  compared.
- `MavenProvider` parses `maven-metadata.xml` with doctype declarations and
  external entities disabled, so a hostile repository cannot turn the parser
  into an XXE vector.
- The running jar is never replaced. Everything is staged through Bukkit's
  update-folder mechanism and applied on the next start.
- If `settings.update-folder` in `bukkit.yml` resolves to the plugins folder
  itself, `AutoUpdater` refuses to stage rather than overwrite the running jar.
- Only ever one file is written, and it carries the name of your own plugin
  jar - it cannot replace or damage another plugin's file, whatever the source
  serves.
- `GitHubReleasesProvider` and `CodebergProvider` skip `-sources.jar`,
  `-javadoc.jar` and `-tests.jar` assets, so a release that ships those next to
  the plugin cannot get the wrong file staged. Pass an `assetNamePattern` to
  both if a release carries several plugin jars.
- Concurrent `stage()` calls are serialised; the second one returns `FAILED`
  with "a download is already in progress" instead of two threads writing the
  same partial file.

## Requirements

- Java 17 or newer
- Gson on the runtime classpath (Bukkit/Paper provide it)

## Building

```bash
mvn clean verify
```

Produces `target/updater-api-1.9.0.jar` plus sources and javadoc jars, and runs
the unit tests.

## Licence

Apache License 2.0 - see [LICENSE](LICENSE) and [NOTICE](NOTICE). Use it, change
it, ship it in a closed-source plugin; keep the licence and notice with it.
