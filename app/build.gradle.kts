import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.medhat.dhikri"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.medhat.dhikri"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.9.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Download the publisher-verified Tanzil Uthmani 1.1 text at build time.
// The exact publisher file is SHA-256 pinned; the app packages it as an offline asset.
val quranAsset = layout.projectDirectory.file("src/main/assets/quran-uthmani.txt")
val downloadTanzilQuran by tasks.registering {
    outputs.file(quranAsset)
    outputs.upToDateWhen { false }
    doLast {
        val target = quranAsset.asFile
        val expectedSha256 = "ac0724796cbbda0f4801470fbbd11d0f3c5802067bae0493466d0128b0c667af"
        val validExisting = target.exists() && MessageDigest.getInstance("SHA-256")
            .digest(target.readBytes()).joinToString("") { "%02x".format(it) } == expectedSha256
        if (!validExisting) {
            target.parentFile.mkdirs()
            val connection = URL("https://raw.githubusercontent.com/iptvchecker/content-tanzil/main/tanzil-uthmani-1.1.txt").openConnection()
            connection.connectTimeout = 30000
            connection.readTimeout = 60000
            val bytes = connection.getInputStream().use { it.readBytes() }
            val actualSha256 = MessageDigest.getInstance("SHA-256")
                .digest(bytes).joinToString("") { "%02x".format(it) }
            check(bytes.size == 1334737 && actualSha256 == expectedSha256) {
                "Tanzil Quran asset failed integrity verification. Expected SHA-256 " + expectedSha256 + ", got " + actualSha256
            }
            target.writeBytes(bytes)
        }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadTanzilQuran) }
