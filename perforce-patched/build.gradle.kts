import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Recompiles only the patched classes of Rider's bundled Perforce plugin against that Rider build, then swaps
// them into a copy of its bundled jar: every other class stays byte-identical to what JetBrains ships.
plugins {
    java
    kotlin("jvm")
}

val riderHome = file(providers.gradleProperty("riderHome").get())
val bundledJar = riderHome.resolve("plugins/vcs-perforce/lib/vcs-perforce.jar")
val sourceRoot = file(providers.gradleProperty("sourceRoot").orElse("../PerforceIntegration/src").get())
val patchedSources = file("patched-files.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }
val replacedClassPrefixes = patchedSources.map { it.substringBeforeLast('.') }
val patchRevision = file("PATCH_REVISION").readText().trim()

val riderBuild: String = Regex("\"buildNumber\"\\s*:\\s*\"([^\"]+)\"")
    .find(riderHome.resolve("product-info.json").readText())!!.groupValues[1]

sourceSets.main {
    java.setSrcDirs(listOf(sourceRoot)); java.setIncludes(patchedSources.filter { it.endsWith(".java") })
    kotlin.setSrcDirs(listOf(sourceRoot)); kotlin.setIncludes(patchedSources)
}

dependencies {
    compileOnly(files(bundledJar))
    compileOnly(fileTree(riderHome.resolve("lib")) { include("**/*.jar") })
    // VCS platform classes ship as a core plugin, outside lib/
    compileOnly(fileTree(riderHome.resolve("plugins/platform-vcs-plugin/lib")) { include("**/*.jar") })
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        moduleName.set("intellij.vcs.perforce")
        freeCompilerArgs.addAll("-Xjvm-default=all", "-Xfriend-paths=${bundledJar.absolutePath}")
    }
}

val bundledPluginXml: String = zipTree(bundledJar).matching { include("META-INF/plugin.xml") }.singleFile.readText()
val bundledVersion = Regex("<version>([^<]+)</version>").find(bundledPluginXml)!!.groupValues[1]
val patchedVersion = "$bundledVersion.$patchRevision"

val updateSourceListener =
    """    <listener class="org.jetbrains.idea.perforce.application.PerforcePatchedUpdateSource" topic="com.intellij.ide.AppLifecycleListener"/>"""

// Version above the bundled copy (the loader keeps the higher one), compatibility pinned to this exact Rider
// build, and the listener that registers the update feed.
fun patchPluginXml(xml: String): String {
    fun replaceOnce(text: String, regex: Regex, replacement: String): String {
        check(regex.findAll(text).count() == 1) { "expected exactly one match of $regex in the bundled plugin.xml" }
        return regex.replace(text) { replacement }
    }
    var out = replaceOnce(xml, Regex("<version>[^<]+</version>"), "<version>$patchedVersion</version>")
    out = replaceOnce(out, Regex("<idea-version[^>]*/>"), """<idea-version since-build="$riderBuild" until-build="$riderBuild" />""")
    out = if ("</applicationListeners>" in out)
        replaceOnce(out, Regex("</applicationListeners>"), "$updateSourceListener\n  </applicationListeners>")
    else
        replaceOnce(out, Regex("</idea-plugin>"), "  <applicationListeners>\n$updateSourceListener\n  </applicationListeners>\n</idea-plugin>")
    return out
}

val patchedXml by tasks.registering {
    val out = layout.buildDirectory.file("patched-xml/META-INF/plugin.xml")
    outputs.file(out)
    inputs.file(bundledJar)
    inputs.file("PATCH_REVISION")
    doLast { out.get().asFile.apply { parentFile.mkdirs(); writeText(patchPluginXml(bundledPluginXml)) } }
}

val patchedJar by tasks.registering(Jar::class) {
    archiveFileName.set("vcs-perforce.jar")
    destinationDirectory.set(layout.buildDirectory.dir("patched"))
    duplicatesStrategy = DuplicatesStrategy.FAIL
    from(zipTree(bundledJar)) {
        exclude { e -> replacedClassPrefixes.any { e.path.startsWith(it) && e.path.endsWith(".class") } }
        exclude("META-INF/MANIFEST.MF", "META-INF/plugin.xml")
    }
    dependsOn(patchedXml)
    from(layout.buildDirectory.dir("patched-xml"))
    from(sourceSets.main.get().output) { include("**/*.class") }
}

val pluginZip by tasks.registering(Zip::class) {
    archiveFileName.set("vcs-perforce-patched-$patchedVersion.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(patchedJar) { into("vcs-perforce/lib") }
}

tasks.named("build") { dependsOn(pluginZip) }

tasks.register("printVersions") {
    doLast { println("riderBuild=$riderBuild\nbundledVersion=$bundledVersion\npatchedVersion=$patchedVersion") }
}
