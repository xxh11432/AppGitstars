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

fun mobileId(key: String): String {
    val id = providers.gradleProperty(key).orElse(providers.environmentVariable(key)).getOrElse("").trim()
    require(id.isEmpty() || id.matches(Regex("wx[A-Za-z0-9_-]{6,64}"))) { "Invalid WeChat AppID" }
    return "\"${id}\""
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
        testInstrumentationRunner = "cn.gitstars.app.IsolatedRunner"
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    sourceSets {
        getByName("test").java.srcDir("src/sharedTest/java")
        getByName("androidTest").java.srcDir("src/sharedTest/java")
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "WECHAT_APP_ID", mobileId("GITSTARS_TEST_WECHAT_APP_ID"))
            buildConfigField("String", "GATEWAY", endpoint("GITSTARS_TEST_URL", local = true))
        }
        create("staging") {
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            matchingFallbacks += listOf("release")
            buildConfigField("String", "WECHAT_APP_ID", mobileId("GITSTARS_STAGING_WECHAT_APP_ID"))
            buildConfigField("String", "GATEWAY", endpoint("GITSTARS_STAGING_URL"))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            buildConfigField("String", "WECHAT_APP_ID", mobileId("GITSTARS_RELEASE_WECHAT_APP_ID"))
            buildConfigField("String", "GATEWAY", endpoint("GITSTARS_RELEASE_URL"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.wechat)
    implementation(libs.livedata)
    implementation(libs.viewmodel)
    testImplementation(libs.mockwebserver)
    androidTestImplementation(libs.mockwebserver)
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
