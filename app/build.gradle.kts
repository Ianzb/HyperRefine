plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

abstract class BundleChangelog : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun copyChangelog() {
        changelog.get().asFile.copyTo(assets.file("changelog.md").get().asFile, overwrite = true)
    }
}

androidComponents.onVariants { variant ->
    val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
    val bundleChangelog = tasks.register<BundleChangelog>("bundle${variantName}Changelog") {
        changelog.set(rootProject.layout.projectDirectory.file("changelog.md"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(bundleChangelog, BundleChangelog::assets)
    val projectDirectory = rootProject.layout.projectDirectory
    val licenseAssets = layout.buildDirectory.dir("generated/license-assets/${variant.name}")
    val bundleLicenses = tasks.register<BundleLicenses>("bundle${variantName}Licenses") {
        projectLicense.set(projectDirectory.file("LICENSE"))
        notice.set(projectDirectory.file("NOTICE.md"))
        licenseTexts.set(projectDirectory.dir("LICENSES"))
        assets.set(licenseAssets)
    }
    variant.sources.assets?.addGeneratedSourceDirectory(bundleLicenses, BundleLicenses::assets)
}

abstract class BundleLicenses : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val projectLicense: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val notice: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licenseTexts: DirectoryProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:Inject
    protected abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun copyLicenses() {
        fileSystem.sync {
            into(assets.dir("licenses"))
            from(projectLicense, notice)
            from(licenseTexts)
        }
    }
}

android {
    namespace = "cn.ianzb.hyperrefine"
    compileSdk {
        // miuix 0.9.5 的 AAR 要求 compileSdk 至少为 Android 37.2。
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "cn.ianzb.hyperrefine"
        minSdk = 35
        targetSdk = 37
        versionCode = 31
        versionName = "1.18.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../release.keystore")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS") ?: "release"
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }
    compileOptions {
        // miuix-nav 的 inline 路由 API 使用 JVM 21 字节码。
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            merges += listOf("META-INF/xposed/*")
        }
        dex {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(project(":hook"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.miuix.core)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.squircle)
    implementation(libs.miuix.navigation)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.miuix.material)
    implementation(libs.miuix.glass)
    implementation(libs.miuix.icons.symbol)
    implementation(libs.material.icons)
    implementation(libs.commonmark)
}


























