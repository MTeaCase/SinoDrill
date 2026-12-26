import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
}

val sharedPublicDir = rootProject.projectDir.resolve("../public").canonicalFile
val generatedSharedAssetsDir = layout.buildDirectory.dir("generated/sharedAssets")
val generatedDevTextbookAssetsDir = layout.buildDirectory.dir("generated/devTextbookAssets")
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

val syncSharedAssets by tasks.registering(Sync::class) {
    into(generatedSharedAssetsDir)
    from(sharedPublicDir.resolve("design/tokens.json")) { into("design") }
    from(sharedPublicDir.resolve("schema/fsrs_config.json")) { into("schema") }
    from(sharedPublicDir.resolve("schema/badges_config.json")) { into("schema") }
    from(sharedPublicDir.resolve("legal/privacy_policy.json")) { into("legal") }
    from(sharedPublicDir.resolve("packs/registry.json")) { into("packs") }
    from(sharedPublicDir.resolve("packs/core-exam-v1")) { into("packs/core-exam-v1") }
    val extraExamDir = sharedPublicDir.resolve("packs/extra-exam-v1")
    if (extraExamDir.exists()) {
        from(extraExamDir) { into("packs/extra-exam-v1") }
    }
}

val syncDevTextbookAssets by tasks.registering(Sync::class) {
    into(generatedDevTextbookAssetsDir)
    from(sharedPublicDir.resolve("packs")) {
        include("textbook-*/**")
        into("packs")
    }
}

android {
    namespace = "com.sinodrill.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mteacase.sinodrill"
        minSdk = 26
        targetSdk = 35
        versionCode = 10304
        versionName = "1.3.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField(
            "String",
            "PACK_CDN_BASE_URL",
            "\"https://sinodrill-cdn.mteacase.dpdns.org/packs\""
        )
        buildConfigField(
            "String",
            "PACK_BASE_URL",
            "\"https://sinodrill-edge.mteacase.dpdns.org/packs\""
        )
        buildConfigField(
            "String",
            "SYNC_API_BASE_URL",
            "\"https://sinodrill-edge.mteacase.dpdns.org\""
        )
        buildConfigField(
            "String",
            "APP_VERSION_URL",
            "\"https://gitee.com/MTeaCase/SinoDrill/raw/main/app-version.json\""
        )
        buildConfigField(
            "String",
            "APP_VERSION_FALLBACK_URL",
            "\"https://sinodrill-cdn.mteacase.dpdns.org/releases/android/app-version.json\""
        )
    }

    val releaseStoreFile = keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() }
        ?: System.getenv("ANDROID_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
    val releaseStorePassword = keystoreProperties.getProperty("storePassword")
        ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
    val releaseKeyAlias = keystoreProperties.getProperty("keyAlias")
        ?: System.getenv("ANDROID_KEYSTORE_ALIAS")
    val releaseKeyPassword = keystoreProperties.getProperty("keyPassword")
        ?: System.getenv("ANDROID_KEY_PASSWORD")
        ?: releaseStorePassword
    val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank() &&
        rootProject.file(releaseStoreFile).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("main").assets.srcDir(generatedSharedAssetsDir)
        getByName("debug").assets.srcDir(generatedDevTextbookAssetsDir)
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty(
                    "sinodrill.publicDir",
                    sharedPublicDir.absolutePath
                )
                it.systemProperty(
                    "robolectric.dependency.repo.id",
                    "gcs"
                )
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2"
                )
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(syncSharedAssets)
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(syncSharedAssets)
}

tasks.matching { it.name == "mergeDebugAssets" || it.name == "preDebugBuild" }.configureEach {
    dependsOn(syncDevTextbookAssets)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

val copyRoomSchemasForCi by tasks.registering(Copy::class) {
    from(file("schemas"))
    into(layout.buildDirectory.dir("reports/tests/testDebugUnitTest/room-schemas"))
    onlyIf { file("schemas").exists() }
}

tasks.matching { it.name == "testDebugUnitTest" }.configureEach {
    finalizedBy(copyRoomSchemasForCi)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.fsrs)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
