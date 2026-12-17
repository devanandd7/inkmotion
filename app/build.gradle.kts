import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.primadex.drawingandstory"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.primadex.drawingandstory"
        minSdk = 34
        targetSdk = 37
        versionCode = 8
        versionName = "1.0.7"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val envFile = rootProject.file(".env")
        val envMap = if (envFile.exists()) {
            envFile.readLines()
                .mapNotNull { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) null
                    else {
                        val k = trimmed.substringBefore("=").trim()
                        val v = trimmed.substringAfter("=").trim().trim('"', '\'')
                        k to v
                    }
                }.toMap()
        } else emptyMap()

        fun envVal(name: String, vararg aliases: String): String {
            val raw = envMap[name]
                ?: aliases.firstNotNullOfOrNull { envMap[it] }
                ?: System.getenv(name)
                ?: aliases.firstNotNullOfOrNull { System.getenv(it) }
                ?: ""
            return raw.replace("\\", "\\\\").replace("\"", "\\\"")
        }

        buildConfigField("String", "DEEPSEEK_API_KEY", "\"${envVal("DEEPSEEK_API_KEY")}\"")
        buildConfigField("String", "SUPABASE_URL", "\"${envVal("SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${envVal("SUPABASE_ANON_KEY")}\"")
        buildConfigField("String", "INKMOTION_API_BASE_URL", "\"${envVal("INKMOTION_API_BASE_URL")}\"")
        buildConfigField(
            "String",
            "REVENUECAT_ANDROID_API_KEY",
            "\"${envVal("REVENUECAT_ANDROID_API_KEY", "REVENUECAT_INKMOTION_API_KEY")}\""
        )
        buildConfigField("String", "MONGODB_CLUSTER_INKMOTION_LOG_URL", "\"${envVal("MONGODB_CLUSTER_INKMOTION_LOG_URL")}\"")
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties()
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { keystoreProps.load(it) }
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (signingConfigs.findByName("release") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            // Disabled AGP partial packageScope R8 optimization which caused
            // IllegalAccessError between kotlin.text and WorkManagerInitializer in release builds.
            isMinifyEnabled = false

            // Security hardening: never ship server-side credentials inside the release APK/AAB.
            // - Cloud AI calls always go through the Cloudflare Worker proxy in release.
            // - Direct MongoDB Atlas upload is disabled in release (credentials must stay server-side).
            buildConfigField("String", "DEEPSEEK_API_KEY", "\"\"")
            buildConfigField("String", "MONGODB_CLUSTER_INKMOTION_LOG_URL", "\"\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/native-image/**",
                "META-INF/INDEX.LIST"
            )
        }
    }

    androidResources {
        noCompress += listOf("onnx", "ort", "bin")
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    
    // Networking & AI Serialization
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("com.revenuecat.purchases:purchases:11.3.0")
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)
    implementation("ru.noties:jlatexmath-android:0.2.0")

    // On-device Local LLM (Google AI Edge LiteRT-LM for Gemma 4 E2B)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")

    // Monthly Telemetry: Process Lifecycle + WorkManager + MongoDB Driver
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.mongodb:mongodb-driver-sync:5.2.1")
    
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}