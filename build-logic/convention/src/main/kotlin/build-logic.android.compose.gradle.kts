import com.android.build.api.dsl.CommonExtension
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension

plugins {
    id("org.jetbrains.kotlin.plugin.compose")
}

fun configureCompose() {
    val androidExtension = extensions.findByName("android") as? CommonExtension ?: return
    androidExtension.buildFeatures.compose = true
    val stabilityConfigFile = layout.projectDirectory.file("compose-stability.conf")
    if (stabilityConfigFile.asFile.exists()) {
        extensions.configure<ComposeCompilerGradlePluginExtension> {
            stabilityConfigurationFiles.add(stabilityConfigFile)
        }
    }
}

plugins.withId("com.android.application") { configureCompose() }
plugins.withId("com.android.library") { configureCompose() }
