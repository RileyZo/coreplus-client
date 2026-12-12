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

// ---------------------------------------------------------------------------
// 上游接口目录一律只存在于本机 local.properties，仓库文本里不允许出现任何真实值。
// 键清单见 local.properties.example。缺失时 debug 仍可构建（不挡 CI 与单测），
// release 由 syncReleaseNetworkSecurityConfig 在打包前硬失败。
// ---------------------------------------------------------------------------
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) load(file.inputStream())
}

/** 读取一个上游接口配置键；未配置返回空串（由调用方决定是告警还是失败）。 */
fun localProp(key: String): String = localProperties.getProperty(key)?.trim().orEmpty()

/** 转成合法的 Java 字符串字面量，避免值里的反斜杠或引号破坏 BuildConfig 生成。 */
fun String.asBuildConfigLiteral(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// release 的 HTTP 明文例外域名。教务系统只有 HTTP，直连模式必须放行；
// Core++ 后端不在例外之内，必须已上 HTTPS。
//
// 全仓唯一会出现教务系统域名的文件就是这个 network_security_config.xml，
// 因此它不能住在仓库里：下面用带 @OutputDirectory 的任务生成到 build/，
// 再通过 srcDir(Provider) 参加资源合并，Gradle 能从产出属性自动推断任务依赖，
// 无需按名字 wiring，也能配合 configuration cache。
val schoolBaseUrl: String = localProp("school.api.base_url")
val schoolApiHost: String = runCatching { URI(schoolBaseUrl).host }.getOrNull().orEmpty()

/** release 打包前必须齐备的键，缺任何一个都会让直连或中转模式静默失效。 */
val requiredUpstreamKeys: List<String> = listOf(
    "coreplus.api.base_url",
    "school.api.base_url",
    "school.api.path.captcha",
    "school.api.path.login",
    "school.api.path.schedule",
    "school.api.login.method",
)

/**
 * 缺键清单与生成内容均在配置期算成普通值。
 *
 * 任务动作里只能捕获这种普通值：引用本脚本定义的函数（localProp）会把脚本对象
 * 序列化进 configuration cache 并直接报错。
 */
val missingUpstreamKeys: List<String> = requiredUpstreamKeys.filter { localProp(it).isBlank() }

/**
 * 从 local.properties 生成的教务域名生成 release 网络安全配置。
 *
 * 上游切换地址后重新构建即可，不需要改动任何入库文件；
 * 拿不到域名时输出「一律禁止明文」的安全默认，宁可直连不可用也不放开全局明文。
 */
abstract class GenerateReleaseNetworkSecurityConfigTask : DefaultTask() {

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /** 允许 HTTP 明文的教务系统主机名。 */
    @get:Input
    @get:Optional
    abstract val cleartextHost: Property<String>

    /** 非空则直接失败：release 不允许带着上游接口配置缺失出门。 */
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

        // 上游接口配置从 local.properties 读取，仓库内不提交任何真实地址与路径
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
        // 用 BuildConfig.DEBUG 门控「载入示例课表」等开发期入口
        buildConfig = true
    }
    testOptions {
        // Robolectric 测试需要加载 Android 资源（manifest、资源文件等）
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

    // 轻量键值持久化：作息表季节、布局、学期开始日期
    implementation(libs.androidx.datastore.preferences)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.compiler)

    // Ktor 客户端：core + OkHttp 引擎 + 内容协商/序列化
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.logging)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)

    // Jsoup：HTML 解析，用于解析学校教务系统返回的课表 HTML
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

// ---------------------------------------------------------------------------
// 上游接口配置自检与 release 明文例外域名生成
// ---------------------------------------------------------------------------

/**
 * 校验 local.properties 是否齐备全部上游接口键。
 *
 * 之所以要显式检查：这些键缺失时 BuildConfig 会拿到空串，失败点被推到运行期的
 * 「连不上 / 非法 URL」，很难归因到配置。打包 release 前必须先跑本任务。
 */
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

/**
 * 注册生成任务：域名从 local.properties 来，因此这个唯一含明文的配置文件不入库。
 * 同时复用同一处校验，使 assembleRelease 在配置缺失时直接失败，
 * 而不是产出一个「直连模式永远抛 SSLException」的包。
 */
val generateReleaseNetworkSecurityConfig =
    tasks.register<GenerateReleaseNetworkSecurityConfigTask>("generateReleaseNetworkSecurityConfig") {
        group = "build setup"
        description = "从 local.properties 生成 release 网络安全配置（生成物在 build/ 下，不入库）"
        outputDirectory.set(layout.buildDirectory.dir("generated/res/nsc/release"))
        cleartextHost.set(schoolApiHost)
        missingKeys.set(missingUpstreamKeys)
    }

// 把生成目录交给 release 变体。AGP 不允许往 SourceSet API 里塞 Provider（IDE 无法判断
// 该目录是只读生成物还是可编辑源码），必须走 Variant API 的 addGeneratedSourceDirectory；
// 它直接接收任务 Provider + 该任务的 @OutputDirectory 属性，Gradle 因此能推断出
// 全部消费方的任务依赖，不需按名字 wiring，也不会干扰 debug 变体
// （未配置上游时单测与 debug 构建照跑，只有 release 会因缺配置而失败）。
androidComponents {
    onVariants(selector().withName("release")) { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(
            generateReleaseNetworkSecurityConfig,
            GenerateReleaseNetworkSecurityConfigTask::outputDirectory,
        )
    }
}