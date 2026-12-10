pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        maven { url = uri("https://jitpack.io"); content { includeGroup("com.github.tdlibx") } } // prebuilt TDLib
        // YouTube stream lookup library and its JavaScript engine, published there only.
        maven("https://jitpack.io") { content { includeGroupByRegex("com\\.github\\.MetrolistGroup.*") } }
    }
}
rootProject.name = "TgMusicPlayer"
include(":app")
