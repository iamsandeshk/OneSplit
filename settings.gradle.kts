pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

/**
 * SESL9 comes from GitHub Packages, which needs a token with `read:packages` even for public
 * packages. The token is read from ~/.gradle/gradle.properties or the environment, never from
 * this repository. Without one, run scripts/build-sesl9.sh to build the same artifacts locally.
 */
val githubUser: String? = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GPR_USER")).orNull
val githubToken: String? = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GPR_KEY")).orNull
val localSesl = File(
    providers.gradleProperty("sesl.localRepo").orNull ?: "${System.getProperty("user.home")}/.m2/sesl9"
)

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google { content { excludeGroupByRegex("sesl\\..*") } }
        mavenCentral { content { excludeGroupByRegex("sesl\\..*") } }
        if (localSesl.isDirectory) {
            maven(localSesl) {
                name = "LocalSesl9"
                content { includeGroupByRegex("sesl\\..*") }
            }
        }
        if (githubUser != null && githubToken != null) {
            listOf("sesl-androidx", "sesl-material-components-android").forEach { repo ->
                maven("https://maven.pkg.github.com/tribalfs/$repo") {
                    name = repo
                    credentials {
                        username = githubUser
                        password = githubToken
                    }
                    content { includeGroupByRegex("sesl\\..*") }
                }
            }
        }
    }
}

if (!localSesl.isDirectory && githubToken == null) {
    logger.warn(
        "SESL9 is not available: set gpr.user and gpr.key in ~/.gradle/gradle.properties, " +
            "or run scripts/build-sesl9.sh. See README.md."
    )
}

rootProject.name = "OneSplit"
include(":app")
