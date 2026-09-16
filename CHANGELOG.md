# Changelog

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
