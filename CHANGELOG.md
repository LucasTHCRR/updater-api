# Changelog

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
