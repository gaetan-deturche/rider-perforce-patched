# Perforce plugin for Rider, patched (fork of JetBrains/intellij-plugins)

Rider's bundled Perforce plugin (`PerforceDirectPlugin`) walks the **whole** VCS root through the IDE's
virtual file system on every full refresh, so that it can track writable and local-only files. On a large Unreal
Engine workspace that loads millions of files into the VFS (16M files, ~1.6 GB of heap in one case), and
Rider runs out of memory.

This fork walks only the folders the VFS has already loaded, and skips project-excluded and ignored folders.

| Curiosity (UE5) workspace, Rider 2026.3.1 | Stock | Patched |
|---|---|---|
| Files cached in the VFS | 1,410,897 | 132,375 |
| Full Perforce refresh | 25-49 s | 0-4 s |

One behaviour changes: a hijacked or unversioned file under a folder Rider has never loaded is not listed
until that folder is loaded. Files you open or edit in the IDE are always loaded.

## Install

Download the zip for your Rider build from [Releases](../../releases) and install it with
Settings | Plugins | gear | Install Plugin from Disk, then restart. Later builds arrive through the update feed
the plugin registers on its own (`updatePlugins.xml` on this branch).

Each release is pinned to one exact Rider build, and its version is that build plus a patch revision
(`263.8311.205.1`). After a Rider update, Rider loads its newer bundled copy until the matching patched build is
installed from the feed. A daily workflow builds the patch for every new Rider release.

## How it is built

`perforce-patched/` recompiles only the files listed in `patched-files.txt` against the target Rider's own
bundled `vcs-perforce.jar`, then swaps those classes into a copy of that jar. Every other class is byte-identical
to what JetBrains ships. For a Rider build other than `BASE_BRANCH`, `merge-sources.sh` 3-way merges the patch
onto that build's upstream branch first. The workflow fails on any conflict.

```bash
cd perforce-patched
./gradlew build -PriderHome="<Rider install dir>"     # JAVA_HOME = <Rider>/jbr
```

The patch itself is the commits on this branch under `PerforceIntegration/src`. Apache 2.0, as upstream.
