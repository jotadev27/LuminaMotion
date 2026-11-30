// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
// macOS + external (exFAT/FAT) disk: the OS writes "._*" AppleDouble files next to
// everything it creates there, and the Android resource merger chokes on them
// ("._drawable is not a directory"). When the project lives under /Volumes, put
// build outputs on the internal disk instead. Nothing changes on other setups.
if (System.getProperty("os.name").startsWith("Mac") && rootDir.absolutePath.startsWith("/Volumes/")) {
    val outRoot = File(System.getProperty("user.home"), ".gradle-builds/${rootProject.name}")
    allprojects {
        layout.buildDirectory.set(File(outRoot, project.name))
    }
}
