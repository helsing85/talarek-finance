plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room3) apply false
}

/**
 * Every string needs English and Polish: a module whose `values-pl` lacks a string, or has one
 * English no longer has, fails before it builds. Strings marked translatable="false" need no Polish.
 */
abstract class CheckTranslations : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val english: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val polish: ConfigurableFileCollection

    @get:OutputFile
    abstract val report: RegularFileProperty

    private fun names(files: Set<File>): Set<String> {
        val entry = Regex("""<(string|plurals)\s+name="([^"]+)"([^>]*)>""")
        return files.filter { it.isFile }.flatMap { file ->
            entry.findAll(file.readText()).filterNot { it.groupValues[3].contains("translatable=\"false\"") }.map { it.groupValues[2] }
        }.toSet()
    }

    @TaskAction
    fun check() {
        val english = names(english.files)
        val polish = names(polish.files)
        val missing = english - polish
        val extra = polish - english
        val problems = missing.sorted().map { "no Polish: $it" } + extra.sorted().map { "Polish only: $it" }
        report.get().asFile.writeText(problems.joinToString("\n"))
        if (problems.isNotEmpty()) throw GradleException("Translations are out of step:\n" + problems.joinToString("\n"))
    }
}

subprojects {
    val configure: Plugin<*>.() -> Unit = {
        val check = tasks.register<CheckTranslations>("checkTranslations") {
            english.from("src/main/res/values/strings.xml")
            polish.from("src/main/res/values-pl/strings.xml")
            report.set(layout.buildDirectory.file("translations.txt"))
        }
        tasks.named("preBuild") { dependsOn(check) }
    }
    plugins.withId("com.android.application", configure)
    plugins.withId("com.android.library", configure)
}
