import groovy.json.JsonSlurper

plugins { kotlin("multiplatform") version "2.2.10" }
group = "tv.miqat"
kotlin {
    jvmToolchain(17)
    compilerOptions { allWarningsAsErrors.set(true) }
    jvm()
    // Opt-in keeps ordinary Android/ES5 builds independent of Apple toolchains.
    if (providers.gradleProperty("miqatApple").orNull == "true") {
        listOf(macosArm64(), iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "MiqatKit"
                isStatic = true
                export("tv.miqat:core")
            }
        }
    }
    sourceSets.commonMain.dependencies { api("tv.miqat:core") }
    sourceSets.commonTest.dependencies { implementation(kotlin("test")) }
}

tasks.named<Test>("jvmTest") {
    val schema = layout.projectDirectory.file("../../shared/data/phone-ui-contract.json").asFile
    inputs.file(schema)
    doFirst {
        val profile = JsonSlurper().parse(schema) as Map<*, *>
        for (binding in (profile["shared"] as List<*>).filterIsInstance<Map<*, *>>()) {
            if (binding["default"] != null) systemProperty("miqat.test.shared.${binding["id"]}", binding["default"].toString())
        }
        for (group in listOf("controls", "perPrayer")) {
            val rows = (profile[group] as List<*>).filterIsInstance<Map<*, *>>().filter { it["kind"] == "number" }
            for (row in rows) {
                val id = row["id"] ?: "perPrayer.${row["suffix"]}"
                systemProperty("miqat.test.$id", listOf("minimum", "maximum", "step", "default").joinToString(",") { row[it].toString() })
            }
        }
    }
}
