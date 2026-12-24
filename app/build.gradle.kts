import java.net.URI

plugins {
    alias(libs.plugins.android.application)
}

fun endpoint(key: String, local: Boolean = false): String {
    val value = providers.gradleProperty(key).orElse(providers.environmentVariable(key))
        .getOrElse("").trim()
    if (value.isEmpty()) return "\"\""
    val uri = runCatching { URI(value) }.getOrNull()
    require(uri != null && uri.host != null && uri.rawUserInfo == null &&
        uri.rawQuery == null && uri.rawFragment == null &&
        uri.rawPath in listOf("", "/") && (uri.port == -1 || uri.port in 1..65535) &&
        (uri.scheme == "https" || (local && uri.scheme == "http" &&
            uri.host in listOf("localhost", "127.0.0.1", "10.0.2.2")))) {
        "$key 必须是 HTTPS 网关根地址，不能含凭据、路径、查询或片段"
    }
    return "\"${value.trimEnd('/')}/\""
}

android {
    namespace = "cn.gitstars.app"
    compileSdk { version = release(37) }

    defaultConfig {
        applicationId = "cn.gitstars.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "GATEWAY", endpoint("GITSTARS_TEST_URL", local = true))
        }
        create("staging") {
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            matchingFallbacks += listOf("release")
            buildConfigField("String", "GATEWAY", endpoint("GITSTARS_STAGING_URL"))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            buildConfigField("String", "GATEWAY", endpoint("GITSTARS_RELEASE_URL"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.activity)
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.navigation.fragment)
    implementation(libs.navigation.ui)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.test.core)
}
