import com.android.build.api.dsl.ApplicationExtension

// In-browser VPN extension: merged into Edge's DEX by the "In-browser VPN" patch.
// Plain Java on purpose: the Morphe extension plugin only applies the Android
// application plugin, and the code must run on every Edge-supported API level.
extension {
    name = "extensions/edgevpn.mpe"
}

configure<ApplicationExtension> {
    namespace = "app.morphe.extension"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // Pure-logic tests; Android stubs return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
