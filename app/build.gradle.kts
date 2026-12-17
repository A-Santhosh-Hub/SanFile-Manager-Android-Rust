import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "sanstudio.sanfile.com"
  compileSdk = 36
  defaultConfig {
    applicationId = "sanstudio.sanfile.com"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0.0"
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfig = signingConfigs.getByName("debug")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation("org.json:json:20240303")

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
}

abstract class BuildRustCoreTask : DefaultTask() {
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val rustSources: ConfigurableFileCollection

  @get:Internal
  abstract val rustProjectDir: DirectoryProperty

  @get:Input
  abstract val sdkPath: Property<String>

  @get:OutputDirectory
  abstract val jniLibsDir: DirectoryProperty

  @get:Inject
  abstract val execOps: ExecOperations

  @TaskAction
  fun buildNative() {
    val isWindows = System.getProperty("os.name").lowercase().contains("win")
    val homeCargo = File(System.getProperty("user.home"), ".cargo/bin")
    val sep = File.pathSeparator
    val existingPath = System.getenv("PATH").orEmpty()
    val fullPath = if (homeCargo.isDirectory) "${homeCargo.absolutePath}$sep$existingPath" else existingPath

    fun findBin(name: String): String? {
      val exe = if (isWindows) "$name.exe" else name
      val inCargo = File(homeCargo, exe)
      if (inCargo.isFile) return inCargo.absolutePath
      for (dir in existingPath.split(File.pathSeparatorChar)) {
        if (dir.isBlank()) continue
        val cand = File(dir, exe)
        if (cand.isFile) return cand.absolutePath
      }
      return null
    }

    var cargoBin = findBin("cargo")
    var rustupBin = findBin("rustup")

    // Auto-install Rust toolchain if missing on first open
    if (cargoBin == null || rustupBin == null) {
      logger.lifecycle("Rust not found on PATH — attempting automatic official rustup installation...")
      val installRes = execOps.exec {
        isIgnoreExitValue = true
        environment("PATH", fullPath)
        if (isWindows) {
          commandLine("cmd", "/c", "winget install --id Rustlang.Rustup -e --silent --accept-package-agreements --accept-source-agreements")
        } else {
          commandLine("sh", "-c", "curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y")
        }
      }
      if (installRes.exitValue == 0) {
        cargoBin = findBin("cargo")
        rustupBin = findBin("rustup")
      }
    }

    val outDir = jniLibsDir.get().asFile
    val hasPrebuilt = File(outDir, "arm64-v8a/libsanfile_core.so").isFile &&
      File(outDir, "armeabi-v7a/libsanfile_core.so").isFile

    if (cargoBin == null || rustupBin == null) {
      if (hasPrebuilt) {
        logger.warn("Rust toolchain unavailable; using existing jniLibs.")
        return
      }
      throw GradleException("Rust (rustup + cargo) is required to build libsanfile_core.so. Install from https://rustup.rs and sync Gradle.")
    }

    // Prefer `stable` toolchain if installed (avoids custom linked toolchains without rustup components)
    val tcOut = ByteArrayOutputStream()
    execOps.exec {
      isIgnoreExitValue = true
      environment("PATH", fullPath)
      standardOutput = tcOut
      commandLine(rustupBin, "toolchain", "list")
    }
    val hasStable = tcOut.toString().lines().any { it.startsWith("stable") }
    if (hasStable) {
      execOps.exec {
        environment("PATH", fullPath)
        commandLine(rustupBin, "target", "add", "--toolchain", "stable", "aarch64-linux-android", "armv7-linux-androideabi")
      }
    } else {
      execOps.exec {
        isIgnoreExitValue = true
        environment("PATH", fullPath)
        commandLine(rustupBin, "target", "add", "aarch64-linux-android", "armv7-linux-androideabi")
      }
    }

    // Locate Android NDK dynamically from local SDK or ANDROID_NDK_HOME
    val ndkEnv = System.getenv("ANDROID_NDK_HOME")?.let(::File)?.takeIf { it.isDirectory }
    val ndkRoot = ndkEnv ?: File(sdkPath.get(), "ndk")
      .listFiles { f -> f.isDirectory }
      ?.maxByOrNull { it.name }
      ?: run {
        if (hasPrebuilt) {
          logger.warn("Android NDK not found; keeping existing jniLibs.")
          return
        }
        throw GradleException("Android NDK not found under ${sdkPath.get()}/ndk. Install 'NDK (Side by side)' in Android Studio SDK Manager.")
      }

    val prebuiltBase = File(ndkRoot, "toolchains/llvm/prebuilt")
    val prebuiltBin = prebuiltBase.listFiles { f -> f.isDirectory }?.firstOrNull()?.let { File(it, "bin") }
      ?: throw GradleException("LLVM toolchain bin not found inside NDK: ${ndkRoot.absolutePath}")

    val ext = if (isWindows) ".cmd" else ""
    val arExe = File(prebuiltBin, if (isWindows) "llvm-ar.exe" else "llvm-ar").absolutePath
    val arm64Clang = File(prebuiltBin, "aarch64-linux-android26-clang$ext").absolutePath
    val arm32Clang = File(prebuiltBin, "armv7a-linux-androideabi26-clang$ext").absolutePath

    val rustDirFile = rustProjectDir.get().asFile
    for (target in listOf("aarch64-linux-android", "armv7-linux-androideabi")) {
      val args = buildList {
        add(cargoBin)
        if (hasStable) add("+stable")
        addAll(listOf("build", "--release", "--target", target))
      }
      execOps.exec {
        workingDir = rustDirFile
        environment("PATH", fullPath)
        environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_AR", arExe)
        environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", arm64Clang)
        environment("CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_AR", arExe)
        environment("CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER", arm32Clang)
        commandLine(args)
      }
    }

    val arm64Out = File(outDir, "arm64-v8a").apply { mkdirs() }
    val arm32Out = File(outDir, "armeabi-v7a").apply { mkdirs() }
    File(rustDirFile, "target/aarch64-linux-android/release/libsanfile_core.so")
      .copyTo(File(arm64Out, "libsanfile_core.so"), overwrite = true)
    File(rustDirFile, "target/armv7-linux-androideabi/release/libsanfile_core.so")
      .copyTo(File(arm32Out, "libsanfile_core.so"), overwrite = true)
  }
}

val rustRootDir = rootProject.layout.projectDirectory.dir("rust")
val buildRustCore = tasks.register<BuildRustCoreTask>("buildRustCore") {
  rustSources.from(
    fileTree(rustRootDir.dir("src")) { include("**/*.rs") },
    rustRootDir.file("Cargo.toml"),
    rustRootDir.file("Cargo.lock")
  )
  rustProjectDir.set(rustRootDir)
  sdkPath.set(
    providers.provider {
      androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath
    }
  )
  jniLibsDir.set(layout.projectDirectory.dir("src/main/jniLibs"))
}

tasks.named("preBuild") {
  dependsOn(buildRustCore)
}
