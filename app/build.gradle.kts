import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Push (FCM): o plugin só entra quando o google-services.json do projeto
// Firebase estiver em app/. Sem ele o app compila e roda sem push.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val uploadStore: File? = localProps.getProperty("VIPDESK_UPLOAD_STORE_FILE")?.let { File(it) }

android {
    namespace = "br.com.vipdesk.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.com.vipdesk.mobile"
        minSdk = 24
        targetSdk = 35
        // versionCode sobe a cada envio para a Play Store
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "API_BASE_URL", "\"https://api.vipdesk.chat/api/v1/\"")
        // Host da API: App Link verificado do retorno do SSO (https://<host>/sso/app)
        manifestPlaceholders["apiHost"] = "api.vipdesk.chat"
        buildConfigField("String", "CDN_URL", "\"https://monitchat.nyc3.cdn.digitaloceanspaces.com\"")
    }

    // Assinatura de release (upload key da Play Store). Os dados ficam em
    // local.properties (fora do git):
    //   VIPDESK_UPLOAD_STORE_FILE, VIPDESK_UPLOAD_STORE_PASSWORD,
    //   VIPDESK_UPLOAD_KEY_ALIAS, VIPDESK_UPLOAD_KEY_PASSWORD
    // Sem eles o release sai sem assinatura.
    signingConfigs {
        if (uploadStore != null && uploadStore.exists()) {
            create("upload") {
                storeFile = uploadStore
                storePassword = localProps.getProperty("VIPDESK_UPLOAD_STORE_PASSWORD")
                keyAlias = localProps.getProperty("VIPDESK_UPLOAD_KEY_ALIAS")
                keyPassword = localProps.getProperty("VIPDESK_UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // Push (Firebase Cloud Messaging)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    // SSO: login do provedor numa Custom Tab
    implementation(libs.androidx.browser)

    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Compose
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Retrofit + OkHttp
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // Coil
    implementation(libs.coil.compose)

    // DataStore
    implementation(libs.androidx.datastore)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Gson
    implementation(libs.gson)

    // Pusher (WebSocket real-time)
    implementation(libs.pusher.client)

    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
