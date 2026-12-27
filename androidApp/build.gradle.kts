import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun carrierProp(propKey: String, envKey: String): String {
    val raw = localProps.getProperty(propKey) ?: System.getenv(envKey) ?: ""
    val escaped = raw.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

android {
    namespace = "dev.simvane.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.simvane.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "TELKOMSEL_CLIENT_ID", carrierProp("simvane.telkomsel.clientId", "SIMVANE_TELKOMSEL_CLIENT_ID"))
        buildConfigField("String", "TELKOMSEL_CLIENT_SECRET", carrierProp("simvane.telkomsel.clientSecret", "SIMVANE_TELKOMSEL_CLIENT_SECRET"))
        buildConfigField("String", "TELKOMSEL_AES_PASSWORD", carrierProp("simvane.telkomsel.aesPassword", "SIMVANE_TELKOMSEL_AES_PASSWORD"))
        buildConfigField("String", "INDOSAT_DEVICE_ID", carrierProp("simvane.indosat.deviceId", "SIMVANE_INDOSAT_DEVICE_ID"))
        buildConfigField("String", "INDOSAT_BUI", carrierProp("simvane.indosat.bui", "SIMVANE_INDOSAT_BUI"))
        buildConfigField("String", "INDOSAT_SERVICE_KEY", carrierProp("simvane.indosat.serviceKey", "SIMVANE_INDOSAT_SERVICE_KEY"))
        buildConfigField("String", "INDOSAT_AUTH_HEADER", carrierProp("simvane.indosat.authHeader", "SIMVANE_INDOSAT_AUTH_HEADER"))
        buildConfigField("String", "BYU_CONFIG_AES_KEY", carrierProp("simvane.byu.configAesKey", "SIMVANE_BYU_CONFIG_AES_KEY"))
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core:scoring"))
    implementation(project(":core:telco"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
