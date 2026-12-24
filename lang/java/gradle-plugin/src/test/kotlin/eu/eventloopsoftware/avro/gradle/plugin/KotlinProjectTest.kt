/*
* Licensed to the Apache Software Foundation (ASF) under one
* or more contributor license agreements.  See the NOTICE file
* distributed with this work for additional information
* regarding copyright ownership.  The ASF licenses this file
* to you under the Apache License, Version 2.0 (the
* "License"); you may not use this file except in compliance
* with the License.  You may obtain a copy of the License at
*
*     https://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS,
* WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
* See the License for the specific language governing permissions and
* limitations under the License.
*/
package eu.eventloopsoftware.avro.gradle.plugin

import java.io.File
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.*
import kotlin.test.Test
import kotlin.test.assertEquals
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir

/**
 * In a project that applies the Kotlin JVM plugin, Kotlin code can use the generated Java classes without the build
 * declaring a dependency between the tasks.
 *
 * The test builds put this plugin and the Kotlin plugin on the same `buildscript` classpath. That is how Gradle loads
 * two plugins of one `plugins` block in a real build. The plugin classpath that TestKit injects is loaded apart from
 * the Kotlin plugin, and this plugin then fails to find the Kotlin extension by its type.
 *
 * The Kotlin libraries this plugin was compiled against are left out of that classpath: the Kotlin plugin brings the
 * ones built for the Gradle version that runs the test build.
 */
@ExperimentalPathApi
class KotlinProjectTest {

  @TempDir lateinit var projectDir: Path

  @Test
  fun `Kotlin source that uses a class generated from a main schema compiles`() {
    // given
    writeProject()
    writeSchema("src/main/avro/User.avsc", "User")
    writeKotlin("src/main/kotlin/example/Greeting.kt", "User")

    // when
    val result = build("compileKotlin")

    // then
    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateJavaClasses")?.outcome)
    assertEquals(TaskOutcome.SUCCESS, result.task(":compileKotlin")?.outcome)
  }

  @Test
  fun `Kotlin test source that uses a class generated from a test schema compiles`() {
    // given
    writeProject()
    writeSchema("src/test/avro/Fixture.avsc", "Fixture")
    writeKotlin("src/test/kotlin/example/FixtureGreeting.kt", "Fixture")

    // when
    val result = build("compileTestKotlin")

    // then
    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateTestJavaClasses")?.outcome)
    assertEquals(TaskOutcome.SUCCESS, result.task(":compileTestKotlin")?.outcome)
  }

  private fun writeProject() {
    val pluginClasspath = pluginUnderTestClasspath().joinToString { "\"${it.invariantSeparatorsPath}\"" }
    projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"kotlin-project-scenario\"\n")
    projectDir
        .resolve("build.gradle.kts")
        .writeText(
            """
            buildscript {
                repositories {
                    mavenCentral()
                }
                dependencies {
                    classpath(files($pluginClasspath))
                    classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${KotlinVersion.CURRENT}")
                }
            }

            apply(plugin = "org.jetbrains.kotlin.jvm")
            apply(plugin = "eu.eventloopsoftware.avro-gradle-plugin")

            repositories {
                mavenCentral()
            }

            dependencies {
                "implementation"("org.apache.avro:avro:$AVRO_VERSION")
            }
            """
                .trimIndent()
        )
  }

  private fun writeSchema(path: String, recordName: String) {
    val schemaFile = projectDir.resolve(path)
    schemaFile.parent.createDirectories()
    schemaFile.writeText(
        """
        {
          "namespace": "example.avro",
          "type": "record",
          "name": "$recordName",
          "fields": [
            {
              "name": "name",
              "type": "string"
            }
          ]
        }
        """
            .trimIndent()
    )
  }

  private fun writeKotlin(path: String, recordName: String) {
    val sourceFile = projectDir.resolve(path)
    sourceFile.parent.createDirectories()
    sourceFile.writeText(
        """
        package example

        import example.avro.$recordName

        fun greeting(record: $recordName): String = "Hello, " + record.name
        """
            .trimIndent()
    )
  }

  private fun build(task: String): BuildResult =
      GradleRunner.create()
          .withProjectDir(projectDir.toFile())
          .withArguments(task, "--stacktrace")
          .forwardOutput()
          .build()

  private fun pluginUnderTestClasspath(): List<File> {
    val metadata = Properties()
    checkNotNull(javaClass.classLoader.getResourceAsStream(PLUGIN_UNDER_TEST_METADATA)).use { metadata.load(it) }
    return metadata
        .getProperty("implementation-classpath")
        .split(File.pathSeparator)
        .map { File(it) }
        .filterNot { it.name.startsWith("kotlin-") }
  }

  private companion object {
    const val AVRO_VERSION = "1.12.1"
    const val PLUGIN_UNDER_TEST_METADATA = "plugin-under-test-metadata.properties"
  }
}
