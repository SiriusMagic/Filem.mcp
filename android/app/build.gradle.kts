plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// El motor en Rust (android/motor): `cargo ndk` deja libfilem_motor.so en build/motor/jniLibs/<abi>/, y para las pruebas se compila
// además para este ordenador. Necesita `rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android`,
// `cargo install cargo-ndk` y el NDK.
val motorDir = rootProject.file("motor")
val motorOut = layout.buildDirectory.dir("motor/jniLibs")
val motorPc = layout.buildDirectory.file("motor/pc/libfilem_motor.so")
// CARGO_TARGET_DIR, si está puesto, manda también aquí.
val motorTarget = System.getenv("CARGO_TARGET_DIR")?.let(::File) ?: motorDir.resolve("target")

android {
    ndkVersion = "27.3.13750724"
    namespace = "com.zirakusa.filem"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zirakusa.filem"
        minSdk = 26
        targetSdk = 36
        versionCode = 21
        versionName = "1.2.1"
        // Las que lleva el motor; sin esto, en un x86 de 32 bits se instalaría y no podría abrir.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    sourceSets.getByName("main").jniLibs.srcDir(motorOut)
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed like Stone, Luma, Calculadora, Notas and Gateway Hub (the hub recognises the same developer).
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Screenshots of the screens land in app/build/screenshots .
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("java.library.path", motorPc.get().asFile.parent) // el motor, para este ordenador
            // Java solo deja cargar una biblioteca nativa una vez por proceso, y Robolectric hace un cargador por clase de prueba.
            it.environment("LC_ALL", "C.UTF-8") // nombres con «ñ» y emoji, como en el teléfono
            it.setForkEvery(1); it.maxParallelForks = 2
        }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) } }

dependencies {
    // Ajustes compartidos de la familia (de Stone): ver familia/ y FAMILIA.md de Inicio.
    implementation(project(":familia"))
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Thumbnails of photos and videos (same image library as Luma and Notas).
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// The shared module's tests run with the app's (":app:testDebugUnitTest").
tasks.matching { it.name == "testDebugUnitTest" }.configureEach { dependsOn(":familia:testDebugUnitTest") }

fun Exec.fuentes() { workingDir = motorDir; inputs.dir(motorDir.resolve("src")); inputs.files(motorDir.resolve("Cargo.toml"), motorDir.resolve("Cargo.lock")) }
val buildMotor by tasks.registering(Exec::class) {
    description = "Compila el motor en Rust para Android."
    fuentes(); outputs.dir(motorOut)
    val ndk = android.ndkDirectory.absolutePath
    environment("ANDROID_NDK_HOME", ndk)
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "-t", "armeabi-v7a", "-t", "x86_64", "-P", "26",
        "-o", motorOut.get().asFile.absolutePath, "build", "--release", "--locked")
    // cargo-ndk copia también la .so de una biblioteca que ya va dentro; la app solo carga libfilem_motor.so.
    val out = motorOut.get().asFile
    doLast { out.walk().filter { it.isFile && it.name != "libfilem_motor.so" }.forEach { it.delete() } }
}
val testMotor by tasks.registering(Exec::class) {
    description = "Pruebas del motor en Rust."
    fuentes(); inputs.dir(motorDir.resolve("tests"))
    commandLine("cargo", "test", "--release", "--locked")
}
val buildMotorPc by tasks.registering(Exec::class) {
    description = "Compila el motor en Rust para este ordenador: lo usan las pruebas de la app."
    fuentes(); outputs.file(motorPc)
    commandLine("cargo", "build", "--release", "--locked")
    val de = motorTarget.resolve("release/libfilem_motor.so"); val a = motorPc.get().asFile
    doLast { de.copyTo(a, overwrite = true) }
}
tasks.named("preBuild") { dependsOn(buildMotor) }
tasks.matching { it.name.startsWith("test") && it.name.endsWith("UnitTest") }.configureEach { dependsOn(testMotor, buildMotorPc) }
