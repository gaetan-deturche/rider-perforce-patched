// Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package org.jetbrains.idea.perforce.application;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.FileIndexFacade;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileVisitor;
import com.intellij.openapi.vfs.newvfs.ManagingFS;
import com.intellij.openapi.vfs.newvfs.NewVirtualFile;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Walks the files under a Perforce root that the VFS already holds, instead of loading the whole tree.
 * A full-tree walk loads every directory under the client root into memory (millions of build outputs
 * in large workspaces). Directories excluded from the project are skipped too.
 * {@code -Dperforce.scan.loaded.only=false} restores the stock full walk.
 */
final class PerforceLoadedTreeWalker {
  private PerforceLoadedTreeWalker() {
  }

  static boolean isEnabled() {
    return Boolean.parseBoolean(System.getProperty("perforce.scan.loaded.only", "true"));
  }

  static void iterate(@NotNull Project project, @NotNull VirtualFile start, @NotNull Processor<? super VirtualFile> processor) {
    ProjectLevelVcsManager vcsManager = ProjectLevelVcsManager.getInstance(project);
    FileIndexFacade fileIndex = FileIndexFacade.getInstance(project);
    FileTypeManager fileTypeManager = FileTypeManager.getInstance();
    VirtualFile vcsRoot = vcsManager.getVcsRootFor(start);

    VfsUtilCore.visitChildrenRecursively(start, new VirtualFileVisitor<Void>(VirtualFileVisitor.NO_FOLLOW_SYMLINKS) {
      @Override
      public @NotNull Result visitFileEx(@NotNull VirtualFile file) {
        if (project.isDisposed()) return skipTo(start);
        if (!file.equals(start)) {
          if (fileTypeManager.isFileIgnored(file)) return SKIP_CHILDREN;
          if (file.isDirectory() && isSkippedDirectory(file)) return SKIP_CHILDREN;
        }
        if (!processor.process(file)) return skipTo(start);
        return CONTINUE;
      }

      private boolean isSkippedDirectory(VirtualFile dir) {
        return ReadAction.compute(() -> {
          if (fileIndex.isExcludedFile(dir)) return true;
          // nested root of another VCS, or another Perforce root that is walked on its own
          return vcsRoot != null && !vcsRoot.equals(vcsManager.getVcsRootFor(dir));
        });
      }

      @Override
      public @Nullable Iterable<VirtualFile> getChildrenIterable(@NotNull VirtualFile file) {
        return ((NewVirtualFile)file).getCachedChildren();
      }
    });
  }

  /**
   * True when the VFS has listed this file's parent directory, so a file it does not hold is really absent
   * on disk. False means the walk never looked there and the file's state is unknown.
   */
  static boolean isParentListed(@NotNull String systemIndependentPath) {
    int slash = systemIndependentPath.lastIndexOf('/');
    if (slash <= 0) return false;
    VirtualFile parent = LocalFileSystem.getInstance().findFileByPathIfCached(systemIndependentPath.substring(0, slash));
    return parent instanceof NewVirtualFile && parent.isDirectory() && ManagingFS.getInstance().areChildrenLoaded(parent);
  }
}
