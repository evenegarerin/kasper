pluginManagement {
    includeBuild("build-logic")
}
dependencyResolutionManagement {
    versionCatalogs {
        create("tools") {
            from(files("gradle/tools.versions.toml"))
        }
    }
}
include(":app")
