import java.net.URI
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) load(file.inputStream())
}

/** 读取一个上游接口配置键；未配置时返回空串。 */
fun localProp(key: String): String = localProperties.getProperty(key)?.trim().orEmpty()

/** 转成合法的 Java 字符串字面量。 */
fun String.asBuildConfigLiteral(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val schoolBaseUrl: String = localProp("school.api.base_url")
val schoolApiHost: String = runCatching { URI(schoolBaseUrl).host }.getOrNull().orEmpty()

/** 必须齐备的上游接口键。 */
val requiredUpstreamKeys: List<String> = listOf(
    "coreplus.api.base_url",
    "school.api.base_url",
    "school.api.path.captcha",
    "school.api.path.login",
    "school.api.path.schedule",
    "school.api.login.method",
)

/** 配置期求值的缺键清单。 */
val missingUpstreamKeys: List<String> = requiredUpstreamKeys.filter { localProp(it).isBlank() }

/** 生成 release 网络安全配置；拿不到域名时一律禁止明文。 */
abstract class GenerateReleaseNetworkSecurityConfigTask : DefaultTask() {

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /** 允许 HTTP 明文的教务系统主机名。 */
    @get:Input
    @get:Optional
    abstract val cleartextHost: Property<String>

    /** 非空则任务直接失败。 */
    @get:Input
    abstract val missingKeys: ListProperty<String>

    @TaskAction
    fun generate() {
        val missing = missingKeys.get()
        if (missing.isNotEmpty()) {
            throw GradleException(
                "release 构建缺少 local.properties 配置：$missing\n" +
                    "  → 复制 local.properties.example 并填齐这些键；禁止为图省事把真实地址或路径写回源码。\n" +
                    "  → 单独排查可跑 :app:checkUpstreamApiConfig。"
            )
        }
        val host = cleartextHost.getOrElse("")
        val target = outputDirectory.file("xml/network_security_config.xml").get().asFile
        target.parentFile.mkdirs()
        target.writeText(
            buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                appendLine("<!--")
                appendLine("  本文件由 :app:generateReleaseNetworkSecurityConfig 自动生成于 build/ 下，不入库。")
                appendLine("  域名取自本机 local.properties 的 school.api.base_url，所以仓库文本里不会出现教务系统地址。")
                appendLine("  上游换地址后重新构建即可，无需改动任何入库文件；勿在 src/release/ 下新建同名文件。")
                appendLine("-->")
                appendLine("<network-security-config>")
                if (host.isNotBlank()) {
                    appendLine("    <base-config cleartextTrafficPermitted=\"false\" />")
                    appendLine("    <domain-config cleartextTrafficPermitted=\"true\">")
                    appendLine("        <domain includeSubdomains=\"false\">$host</domain>")
                    appendLine("    </domain-config>")
                } else {
                    appendLine("    <base-config cleartextTrafficPermitted=\"false\" />")
                }
                appendLine("</network-security-config>")
            }
        )
    }
}

android {
    namespace = "com.github.riley.coreplus"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.github.riley.coreplus"
        minSdk = 29
        targetSdk = 37
        versionCode = 6
        versionName = "1.5.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "COREPLUS_API_BASE_URL", localProp("coreplus.api.base_url").asBuildConfigLiteral())
        buildConfigField("String", "SCHOOL_API_BASE_URL", schoolBaseUrl.asBuildConfigLiteral())
        buildConfigField("String", "SCHOOL_PATH_CAPTCHA", localProp("school.api.path.captcha").asBuildConfigLiteral())
        buildConfigField("String", "SCHOOL_PATH_LOGIN", localProp("school.api.path.login").asBuildConfigLiteral())
        buildConfigField("String", "SCHOOL_PATH_SCHEDULE", localProp("school.api.path.schedule").asBuildConfigLiteral())
        buildConfigField("String", "SCHOOL_LOGIN_METHOD", localProp("school.api.login.method").asBuildConfigLiteral())
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // 轻量键值持久化
    implementation(libs.androidx.datastore.preferences)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.compiler)

    // Ktor 客户端
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.logging)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)

    // Jsoup：HTML 解析
    implementation(libs.jsoup)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Robolectric 4.17 在 JDK 21+ 下需要显式打开 Java 内部模块
tasks.withType<Test>().configureEach {
    jvmArgs(
        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
        "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens", "java.base/jdk.internal.access=ALL-UNNAMED",
        "--add-opens", "java.base/java.io=ALL-UNNAMED",
        "--add-opens", "java.base/java.util=ALL-UNNAMED",
    )
}

/** 校验 local.properties 是否齐备全部上游接口键。 */
tasks.register("checkUpstreamApiConfig") {
    group = "verification"
    description = "检查 local.properties 是否含全部上游接口配置（不打印任何真实值）"
    val missing = missingUpstreamKeys
    val total = requiredUpstreamKeys.size
    inputs.property("missingKeys", missing)
    outputs.upToDateWhen { false }
    doLast {
        if (missing.isNotEmpty()) {
            error(
                "local.properties 缺少上游接口配置：$missing\n" +
                    "  → 复制 local.properties.example 到 local.properties 并填齐这些键。\n" +
                    "  → 真实地址与路径禁止写进源码、注释、文档或测试，也禁止为图省事回退成硬编码。"
            )
        }
        logger.lifecycle("上游接口配置齐备（$total 个键）")
    }
}

val generateReleaseNetworkSecurityConfig =
    tasks.register<GenerateReleaseNetworkSecurityConfigTask>("generateReleaseNetworkSecurityConfig") {
        group = "build setup"
        description = "从 local.properties 生成 release 网络安全配置（生成物在 build/ 下，不入库）"
        outputDirectory.set(layout.buildDirectory.dir("generated/res/nsc/release"))
        cleartextHost.set(schoolApiHost)
        missingKeys.set(missingUpstreamKeys)
    }

androidComponents {
    onVariants(selector().withName("release")) { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(
            generateReleaseNetworkSecurityConfig,
            GenerateReleaseNetworkSecurityConfigTask::outputDirectory,
        )
    }
}