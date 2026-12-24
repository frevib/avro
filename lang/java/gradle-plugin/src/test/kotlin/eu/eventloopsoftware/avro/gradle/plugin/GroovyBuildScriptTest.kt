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

import java.nio.file.Path
import kotlin.io.path.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir

/**
 * Builds written in the Groovy DSL configure the plugin with Groovy assignments and list literals, which Gradle
 * converts differently from the Kotlin DSL that the other tests use.
 */
@ExperimentalPathApi
class GroovyBuildScriptTest {

  @TempDir lateinit var projectDir: Path

  @Test
  fun `options assigned in a Groovy build script are applied to the generated class`() {
    // given
    projectDir.resolve("settings.gradle").writeText("rootProject.name = 'groovy-options-scenario'\n")
    projectDir
        .resolve("build.gradle")
        .writeText(
            """
            plugins {
                id 'eu.eventloopsoftware.avro-gradle-plugin'
            }

            avro {
                stringType = 'CharSequence'
                fieldVisibility = 'public'
                createSetters = false
                enableDecimalLogicalType = true
                excludedSchemaFiles = ['**/Excluded.avsc']
            }
            """
                .trimIndent()
        )
    copyScenario("options/User.avsc", "src/main/avro/User.avsc")
    copyScenario("custom-conversion/Event.avsc", "src/main/avro/Excluded.avsc")

    // when
    val result = runner("avroGenerateJavaClasses").build()

    // then
    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateJavaClasses")?.outcome)

    val user = generatedFile("example/avro/User.java").readText()
    assertContains(user, "public java.lang.CharSequence name;")
    assertContains(user, "public java.math.BigDecimal getSalary()")
    assertFalse(user.contains("public void setName("))
    assertFalse(generatedFile("test/Event.java").exists())
  }

  @Test
  fun `custom conversion and logical type factory listed in a Groovy build script are applied to the generated class`() {
    // given
    projectDir
        .resolve("settings.gradle")
        .writeText(
            """
            rootProject.name = 'groovy-custom-classes-scenario'
            include 'custom-classes'
            """
                .trimIndent()
        )
    SCENARIOS.resolve("custom-classes")
        .copyToRecursively(projectDir.resolve("custom-classes"), overwrite = true, followLinks = false)
    projectDir
        .resolve("custom-classes/build.gradle")
        .writeText(
            """
            plugins {
                id 'java-library'
            }

            repositories {
                mavenCentral()
            }

            dependencies {
                implementation 'org.apache.avro:avro:$AVRO_VERSION'
            }
            """
                .trimIndent()
        )
    projectDir
        .resolve("build.gradle")
        .writeText(
            """
            plugins {
                id 'eu.eventloopsoftware.avro-gradle-plugin'
            }

            repositories {
                mavenCentral()
            }

            dependencies {
                implementation 'org.apache.avro:avro:$AVRO_VERSION'
                implementation project(':custom-classes')
            }

            avro {
                customConversions = ['org.example.custom.TimeZoneConversion']
                customLogicalTypeFactories = ['org.example.custom.TimeZoneLogicalTypeFactory']
            }
            """
                .trimIndent()
        )
    copyScenario("custom-conversion/Event.avsc", "src/main/avro/Event.avsc")

    // when
    val result = runner("compileJava").build()

    // then
    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateJavaClasses")?.outcome)
    assertEquals(TaskOutcome.SUCCESS, result.task(":compileJava")?.outcome)

    val event = generatedFile("test/Event.java").readText()
    assertContains(event, "java.util.TimeZone timezone;")
    assertContains(event, "addLogicalTypeConversion(new org.example.custom.TimeZoneConversion());")
  }

  private fun copyScenario(source: String, target: String) {
    val targetFile = projectDir.resolve(target)
    targetFile.parent.createDirectories()
    SCENARIOS.resolve(source).copyTo(targetFile)
  }

  private fun runner(vararg arguments: String): GradleRunner =
      GradleRunner.create()
          .withProjectDir(projectDir.toFile())
          .withArguments(*arguments, "--stacktrace")
          .withPluginClasspath()
          .forwardOutput()

  private fun generatedFile(relativePath: String): Path =
      projectDir.resolve("build/generated-sources-avro").resolve(relativePath)

  private companion object {
    val SCENARIOS: Path = Path.of("src/test/resources/scenarios")
    const val AVRO_VERSION = "1.12.1"
  }
}
