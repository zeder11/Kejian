import java.nio.charset.StandardCharsets
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.kapt")
}

val signingPropsFile = rootProject.file("keystore/signing.properties")
val signingProps = Properties().apply {
    if (signingPropsFile.exists()) {
        signingPropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseSigning = signingPropsFile.exists() &&
    !signingProps.getProperty("storeFile").isNullOrBlank()

// 校园卡取码用的 SM4 密钥不写进源码：只从本机 local.properties 读取（该文件已被 .gitignore 排除）。
// 默认所有构建（含普通 assembleRelease / assembleDebug）都不包含密钥，输出安全「分享版」（App 内回退网页版付款码）。
// 仅当显式传 -PincludeSm4Key=true 且本机配置 local.properties 时才注入自定义密钥。
val includeSm4Key = providers.gradleProperty("includeSm4Key").orNull?.toBoolean() == true
val excludeSm4Key = providers.gradleProperty("excludeSm4Key").orNull?.toBoolean() == true
val useSm4Key = includeSm4Key && !excludeSm4Key
val localPropsFile = rootProject.file("local.properties")
val localProps = Properties().apply {
    if (localPropsFile.exists()) {
        localPropsFile.inputStream().use { load(it) }
    }
}
val configuredSm4Key = localProps.getProperty("ecard.sm4Key").orEmpty()
if (useSm4Key) {
    if (configuredSm4Key.isBlank()) {
        throw GradleException("启用 -PincludeSm4Key=true 时，local.properties 必须配置 16 个字符的 ecard.sm4Key")
    }
    if (configuredSm4Key.length != 16) {
        throw GradleException("local.properties 里的 ecard.sm4Key 必须是 16 个字符")
    }
}
val ecardSm4Key = if (useSm4Key) configuredSm4Key else ""

android {
    namespace = "com.zeder11.kejian"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.zeder11.kejian"
        minSdk = 26
        targetSdk = 34
        versionCode = 35
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        buildConfigField("String", "ECARD_SM4_KEY", "\"$ecardSm4Key\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging.resources.excludes += "META-INF/{AL2.0,LGPL2.1}"
}

kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.08.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    // 二维码渲染（纯 Java，无 Android 依赖）：校园卡付款码在本地画，不加载网页
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

fun apkContainsConfiguredSm4Key(apkFile: File, secret: String): Boolean {
    if (secret.isBlank()) return false
    ZipFile(apkFile).use { zip ->
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.name.matches(Regex("classes.*\\.dex")) || entry.name == "resources.arsc") {
                val content = zip.getInputStream(entry).use { it.readBytes().toString(StandardCharsets.ISO_8859_1) }
                if (content.contains(secret)) return true
            }
        }
    }
    return false
}

tasks.register("verifyShareReleaseApk") {
    group = "verification"
    description = "Verifies release APK is built without local SM4 key before sharing."
    dependsOn("assembleRelease")
    val releaseApk = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
    val keyCopy = configuredSm4Key
    val sm4Enabled = useSm4Key
    doLast {
        if (sm4Enabled) {
            throw GradleException("当前为自用构建配置（-PincludeSm4Key=true），禁止作为分享版归档")
        }
        val apkFile = releaseApk.get().asFile
        if (!apkFile.exists()) {
            throw GradleException("未找到分享版 Release APK：${apkFile.absolutePath}")
        }
        if (apkContainsConfiguredSm4Key(apkFile, keyCopy)) {
            throw GradleException("校验失败：分享版 APK 内检测到本机 ecard.sm4Key")
        }
        logger.lifecycle("verifyShareReleaseApk: OK (zero SM4 key bytes found in ${apkFile.name})")
    }
}

tasks.register("verifySelfUseReleaseApk") {
    group = "verification"
    description = "Verifies release APK contains configured SM4 key for personal build."
    dependsOn("assembleRelease")
    val releaseApk = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
    val keyCopy = configuredSm4Key
    val sm4Enabled = useSm4Key
    doLast {
        if (!sm4Enabled) {
            throw GradleException("请传入 -PincludeSm4Key=true 生成自用版 Release APK")
        }
        val apkFile = releaseApk.get().asFile
        if (!apkFile.exists()) {
            throw GradleException("未找到自用版 Release APK：${apkFile.absolutePath}")
        }
        if (!apkContainsConfiguredSm4Key(apkFile, keyCopy)) {
            throw GradleException("校验失败：自用版 APK 未包含配置的 ecard.sm4Key")
        }
        logger.lifecycle("verifySelfUseReleaseApk: OK (SM4 key verified in ${apkFile.name})")
    }
}
