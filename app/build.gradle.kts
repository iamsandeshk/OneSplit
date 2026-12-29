import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "com.onesplit.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.onesplit.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // SESL9 is compiled to Java 24 bytecode and exposes inline functions, so callers must target
    // at least the same level. D8 lowers it for the device.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_24
        targetCompatibility = JavaVersion.VERSION_24
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                it.maxParallelForks = 3
                // Set -Ponesplit.screenshots=<dir> to have ScreenshotTest write PNGs there.
                project.findProperty("onesplit.screenshots")?.let { dir -> it.systemProperty("onesplit.screenshots", dir) }
            }
        }
    }

    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin") }

    lint {
        warningsAsErrors = false
        abortOnError = true
        // SESL's own private resources and restricted helpers are the point of this app.
        // AppCompatResource looks for the stock AppCompat artifact and does not recognise SESL's.
        disable += setOf("PrivateResource", "AppCompatResource")
    }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_24 } }

room { schemaDirectory("$projectDir/schemas") }

// Every one of these has a SESL9 replacement on the classpath under the same package names, so
// letting the stock artifact in through a transitive dependency would produce duplicate classes.
val replacedBySesl = listOf(
    "androidx.core" to "core",
    "androidx.core" to "core-ktx",
    "androidx.customview" to "customview",
    "androidx.coordinatorlayout" to "coordinatorlayout",
    "androidx.drawerlayout" to "drawerlayout",
    "androidx.viewpager" to "viewpager",
    "androidx.viewpager2" to "viewpager2",
    "androidx.appcompat" to "appcompat",
    "androidx.fragment" to "fragment",
    "androidx.fragment" to "fragment-ktx",
    "androidx.preference" to "preference",
    "androidx.preference" to "preference-ktx",
    "androidx.recyclerview" to "recyclerview",
    "androidx.slidingpanelayout" to "slidingpanelayout",
    "androidx.swiperefreshlayout" to "swiperefreshlayout",
    "com.google.android.material" to "material",
)
configurations.configureEach {
    replacedBySesl.forEach { (group, module) -> exclude(group = group, module = module) }
}

dependencies {
    implementation(libs.bundles.sesl)

    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.process)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.biometric)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.mlkit.text)
    implementation(libs.zxing)
    implementation(libs.exifinterface)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.work.testing)
}
