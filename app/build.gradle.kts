import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// =========================================================================
// shampoore AAR: сборка из исходников Go-сабмодуля core/
// =========================================================================

val shampooreTarget: String =
    (project.findProperty("shampoore.target") as String?)?.trim().takeUnless { it.isNullOrEmpty() }
        ?: "android/arm64"

val overrideAar: File = file("libs/shampoore.aar")
val useOverrideAar: Boolean = overrideAar.exists()

val shampooreCoreDir: File = rootProject.file("core")
val shampooreBuildDir: File = layout.buildDirectory.dir("shampoore-aar").get().asFile
val builtAar: File = File(shampooreBuildDir, "shampoore.aar")
val activeShampooreAar: File = if (useOverrideAar) overrideAar else builtAar

fun findInstalledNdk(): File? {
    val envNdk = System.getenv("ANDROID_NDK_HOME")?.takeIf { it.isNotEmpty() }?.let { File(it) }
    if (envNdk != null && envNdk.exists()) return envNdk

    val localProps = Properties()
    val localPropsFile = rootProject.file("local.properties")
    if (localPropsFile.exists()) {
        localPropsFile.inputStream().use { localProps.load(it) }
    }
    val sdkPath = localProps.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: "${System.getProperty("user.home")}/Android/Sdk"

    val ndkRoot = File(sdkPath, "ndk")
    return ndkRoot.listFiles()
        ?.filter { it.isDirectory && File(it, "source.properties").exists() }
        ?.maxByOrNull { it.name }
}

fun goBinDirs(): List<String> {
    val homeDir = System.getProperty("user.home")
    val goPath = System.getenv("GOPATH") ?: "$homeDir/go"
    val pathDirs = (System.getenv("PATH") ?: "").split(File.pathSeparator)
    return (listOf("$goPath/bin", "/usr/local/go/bin", "$homeDir/.local/bin") + pathDirs)
        .filter { it.isNotEmpty() && File(it).exists() }
        .distinct()
}

fun findGomobile(): String {
    for (dir in goBinDirs()) {
        val candidate = File(dir, "gomobile")
        if (candidate.exists() && candidate.canExecute()) {
            return candidate.absolutePath
        }
    }
    throw GradleException(
        "gomobile binary not found. Searched in: ${goBinDirs().joinToString()}\n" +
                "Install it with: go install golang.org/x/mobile/cmd/gomobile@latest && ~/go/bin/gomobile init"
    )
}

fun goEnvMap(): Map<String, String> {
    val env = mutableMapOf<String, String>()
    env["PATH"] = goBinDirs().joinToString(File.pathSeparator)
    findInstalledNdk()?.let { env["ANDROID_NDK_HOME"] = it.absolutePath }
    return env
}

fun buildAarNow() {
    if (!shampooreCoreDir.exists() || (shampooreCoreDir.list()?.isEmpty() != false)) {
        throw GradleException(
            "Go core sources not found at ${shampooreCoreDir.absolutePath}.\n" +
                    "Run: git submodule update --init --recursive"
        )
    }
    shampooreBuildDir.mkdirs()
    val gomobileBin = findGomobile()
    logger.lifecycle("Building shampoore.aar ($shampooreTarget) using $gomobileBin...")
    providers.exec {
        workingDir = shampooreCoreDir
        environment(goEnvMap())
        commandLine(
            gomobileBin, "bind",
            "-target=$shampooreTarget",
            "-androidapi=26",
            "-ldflags=-s -w -checklinkname=0",
            "-o", builtAar.absolutePath,
            "./mobile"
        )
    }.result.get().assertNormalExitValue()
}

if (!useOverrideAar && !builtAar.exists()) {
    buildAarNow()
}

val buildShampooreAar: TaskProvider<Task> = tasks.register("buildShampooreAar") {
    description = "Builds shampoore.aar from Go sources when core/ files change"
    group = "shampoore"

    if (shampooreCoreDir.exists()) {
        inputs.dir(File(shampooreCoreDir, "mobile"))
        inputs.dir(File(shampooreCoreDir, "internal"))
        inputs.file(File(shampooreCoreDir, "go.mod"))
        inputs.file(File(shampooreCoreDir, "go.sum"))
    }
    outputs.file(builtAar)
    onlyIf { !useOverrideAar }

    doLast {
        buildAarNow()
    }
}

tasks.named("preBuild") {
    dependsOn(buildShampooreAar)
}
// =========================================================================

android {
    namespace = "dev.shampoore.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.shampoore.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        create("release") {
            val storePath = (project.findProperty("SHAMPOORE_STORE_FILE") as String?)?.trim()
            if (!storePath.isNullOrEmpty() && File(storePath).exists()) {
                storeFile = file(storePath)
                storePassword = (project.findProperty("SHAMPOORE_STORE_PASSWORD") as String?)?.trim()
                keyAlias = (project.findProperty("SHAMPOORE_KEY_ALIAS") as String?)?.trim()
                keyPassword = (project.findProperty("SHAMPOORE_KEY_PASSWORD") as String?)?.trim()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val relSign = signingConfigs.getByName("release")
            if (relSign.storeFile != null) {
                signingConfig = relSign
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(
        files(activeShampooreAar) {
            if (!useOverrideAar) builtBy(buildShampooreAar)
        }
    )

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.activity:activity-compose:1.10.1")

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.2")

    implementation(libs.androidx.work.runtime.ktx)

    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
