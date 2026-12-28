import java.net.URI
import java.time.LocalDate

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

// Địa chỉ máy chủ mặc định của app (bắt buộc https://). Khi triển khai thật:
//   ./gradlew assembleRelease -Patbm.serverUrl=https://api.ten-mien-cua-ban.vn/
// Mặc định: backend local chạy bằng `./dev.sh run-https`, nhìn từ Android Emulator.
val serverUrl: String = (project.findProperty("atbm.serverUrl") as String?) ?: "https://10.0.2.2:8443/"
require(serverUrl.startsWith("https://")) { "atbm.serverUrl phải bắt đầu bằng https://" }

// Ghim chứng chỉ (certificate pinning) cho bản RELEASE — xem docs/deploy.md mục 6.
// Mặc định ghim khóa công khai (SPKI SHA-256) của 2 CA gốc Let's Encrypt: ISRG Root X1 (RSA) và X2 (ECDSA).
// App chỉ chấp nhận chuỗi chứng chỉ của máy chủ đi qua một trong các khóa này, nên CA khác (bị lừa cấp
// chứng chỉ, hoặc CA do MDM của tổ chức cài vào máy) không chặn đọc được lưu lượng tố giác.
// Ghi đè: -Patbm.pins=<base64>,<base64>   -Patbm.pinExpiry=YYYY-MM-DD (hết hạn -> tự bỏ ghim, không khóa chết app)
val defaultPins = listOf(
  "C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=", // ISRG Root X1
  "diGVwiVYbubAI3RW4hB9xU8e/CH2GnkuvVFZE8zmgzI=", // ISRG Root X2
)
val certPins: List<String> = (project.findProperty("atbm.pins") as String?)
  ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: defaultPins
require(certPins.size >= 2) { "atbm.pins cần ít nhất 2 pin (1 chính + 1 dự phòng)" }
val releasePinExpiry: String = (project.findProperty("atbm.pinExpiry") as String?)
  ?: LocalDate.now().plusYears(1).toString()

/**
 * Sinh res/xml/network_security_config.xml cho bản release = bản trong src/main + một domain-config
 * ghim chứng chỉ cho host của SERVER_URL. Không ghim khi host là địa chỉ dev (10.0.2.2, localhost)
 * hoặc địa chỉ IP (chạy trong mạng nội bộ bằng CA nội bộ, không dùng Let's Encrypt).
 */
abstract class GenerateNetworkSecurityConfig : DefaultTask() {
  @get:Input abstract val serverHost: Property<String>
  @get:Input abstract val pins: ListProperty<String>
  @get:Input abstract val pinExpiry: Property<String>
  @get:InputFile abstract val baseConfig: RegularFileProperty
  @get:OutputDirectory abstract val outputDir: DirectoryProperty

  @TaskAction
  fun generate() {
    val host = serverHost.get()
    val base = baseConfig.get().asFile.readText()
    val isDevHost = host in setOf("10.0.2.2", "localhost", "127.0.0.1")
    val isIpLiteral = host.matches(Regex("^[0-9.]+$")) || host.contains(':')
    val out = if (isDevHost || isIpLiteral) {
      logger.lifecycle("network_security_config (release): không ghim chứng chỉ cho host '$host' (dev/IP)")
      base
    } else {
      val pinXml = pins.get().joinToString("\n") { "            <pin digest=\"SHA-256\">$it</pin>" }
      val domainConfig = """
    <!-- SINH TỰ ĐỘNG khi build release (app/build.gradle.kts): ghim chứng chỉ cho máy chủ thật. -->
    <domain-config cleartextTrafficPermitted="false">
        <domain includeSubdomains="false">$host</domain>
        <trust-anchors>
            <certificates src="system" />
        </trust-anchors>
        <pin-set expiration="${pinExpiry.get()}">
$pinXml
        </pin-set>
    </domain-config>

""".trimStart('\n')
      val anchor = "    <!-- Chỉ bản DEBUG"
      check(anchor in base) { "Không tìm thấy chú thích '<!-- Chỉ bản DEBUG' trước <debug-overrides>" }
      base.replace(anchor, domainConfig + anchor)
    }
    val xmlDir = outputDir.get().asFile.resolve("xml").apply { mkdirs() }
    xmlDir.resolve("network_security_config.xml").writeText(out)
  }
}

android {
  namespace = "com.atbm.app"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.atbm.app"
    buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")
    minSdk = 26
    targetSdk = 36
    versionCode = 2  // 1.1.0: chữ ký mù RFC 9474 (không tương thích bản 1.0), giao diện bàn giao
    versionName = "1.1.0"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  buildTypes {
    // ALLOW_SERVER_EDIT: ô "Cài đặt kết nối" (gõ IP laptop khi thử qua Wi-Fi chung).
    // Chỉ bản debug; bản release (sau khi deploy) ẩn ô này và luôn dùng SERVER_URL.
    debug {
      buildConfigField("boolean", "ALLOW_SERVER_EDIT", "true")
    }
    release {
      buildConfigField("boolean", "ALLOW_SERVER_EDIT", "false")
      isMinifyEnabled = false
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
    buildConfig = true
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
  implementation(libs.androidx.compose.material.icons)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  // Mạng & API
  implementation(libs.retrofit.core)
  implementation(libs.retrofit.converter.gson)
  implementation(libs.okhttp.core)
  implementation(libs.okhttp.logging)

  // Bảo mật & CSDL Mã hóa SQLCipher
  implementation(libs.sqlcipher.android)
  implementation(libs.androidx.sqlite.ktx)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.security.crypto)
}

// Bộ dữ liệu kiểm thử giao thức dùng chung với server (protocol/test_vectors.json, ngoài module):
// khai báo là input để Gradle chạy lại unit test mỗi khi file này thay đổi.
tasks.withType<Test>().configureEach {
  inputs.file(rootProject.file("../protocol/test_vectors.json"))
}

// Bản release dùng network_security_config sinh ra (có ghim chứng chỉ), ghi đè bản trong src/main.
androidComponents {
  onVariants(selector().withBuildType("release")) { variant ->
    val taskName = "generate${variant.name.replaceFirstChar { it.uppercase() }}NetworkSecurityConfig"
    val task = tasks.register<GenerateNetworkSecurityConfig>(taskName) {
      serverHost.set(URI(serverUrl).host)
      pins.set(certPins)
      pinExpiry.set(releasePinExpiry)
      baseConfig.set(layout.projectDirectory.file("src/main/res/xml/network_security_config.xml"))
    }
    variant.sources.res?.addGeneratedSourceDirectory(task, GenerateNetworkSecurityConfig::outputDir)
  }
}
