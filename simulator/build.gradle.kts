plugins {
    alias(libs.plugins.android.application)
}

// Pretends to be the Pebble app, so the bridge can be tested without a watch. Never install it
// next to the real Pebble app: PebbleKit would have to choose between the two.
android {
    namespace = "io.github.semagess.healthbridge.simulator"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        applicationId = "io.github.semagess.healthbridge.simulator"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.pebblekit.server)
}
