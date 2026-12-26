plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val commit = (System.getenv("GITHUB_SHA") ?: "local").take(10)
val abis = (project.findProperty("fxAbis") as String? ?: "arm64-v8a").split(",").map { it.trim() }
// Trial builds expire at a moment fixed here, when the APK is compiled (CI passes it; locally: 4 days from now).
val trialExpiresMs: Long = (project.findProperty("trialExpiresMs") as String?)?.toLong() ?: (System.currentTimeMillis() + 4L * 24 * 3600 * 1000)
val keystore: String? = System.getenv("FX_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }

android {
    namespace = "io.github.ibex361.zigzag"
    compileSdk = 34
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "io.github.ibex361.zigzag"
        minSdk = 26
        targetSdk = 34
        versionCode = runNumber
        versionName = "0.1.$runNumber"
        // The engine copy on the phone is refreshed whenever this changes.
        buildConfigField("String", "ENGINE_STAMP", "\"$runNumber-$commit\"")
        buildConfigField("long", "EXPIRES_AT_MS", "0L") // 0 = never expires (the normal build)
        ndk { abis.forEach { abiFilters.add(it) } }
        externalNativeBuild {
            cmake {
                cppFlags += "-fexceptions"
                arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("release") {
            if (keystore != null) {
                storeFile = file(keystore)
                storePassword = System.getenv("FX_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FX_KEY_ALIAS")
                keyPassword = System.getenv("FX_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Without the CI secrets the APK is signed with the debug key; such a build cannot update one signed with your own key.
            signingConfig = if (keystore != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        // Free-trial build: own app id (installs next to the normal app), own name, and a fixed expiry date.
        create("trial") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".trial"
            versionNameSuffix = "-trial"
            buildConfigField("long", "EXPIRES_AT_MS", "${trialExpiresMs}L")
            signingConfig = if (keystore != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        // Compressed in the APK (libnode.so is about 87 MB unpacked), extracted on install.
        jniLibs { useLegacyPackaging = true }
    }
    lint { checkReleaseBuilds = false }
}

// ---- The engine: the web app's own files from ../web (the submodule) plus our overlay, shipped as assets ----
val engineAssets = layout.buildDirectory.dir("generated/engine-assets")

val prepareEngine = tasks.register<Sync>("prepareEngine") {
    from(rootProject.file("web")) {
        exclude(".git", ".git/**", "test/**", "tools/**", "docs/**", "diff.py", "*.md", "package-lock.json", ".env*", ".gitignore", ".npmrc",
            "chart_project_rules_and_context.json", "notify.js", "node_modules/.bin/**", "node_modules/.package-lock.json")
    }
    from(rootProject.file("engine-overlay")) { exclude("test/**") }
    into(engineAssets.map { it.dir("nodejs-project") })
    doFirst {
        require(rootProject.file("web/server.js").exists()) { "web/ is empty: run 'git submodule update --init'" }
        require(rootProject.file("web/node_modules/ws").exists()) { "run 'npm ci --omit=dev' inside web/ first" }
    }
}

android.sourceSets.getByName("main") {
    assets.srcDir(engineAssets)
    jniLibs.srcDir("libnode/bin")
}
tasks.named("preBuild") { dependsOn(prepareEngine) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(prepareEngine) }
