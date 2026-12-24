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
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir

@ExperimentalPathApi
class GenerationOptionsTest {

  @TempDir lateinit var tempDir: Path

  private class Scenario(
      val option: String,
      val generatedFile: String = "example/avro/User.java",
      val expected: List<String> = emptyList(),
      val absent: List<String> = emptyList(),
  )

  @TestFactory
  fun `string type`(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = """stringType = "String"""",
              expected = listOf("public java.lang.String getName()"),
          ),
          Scenario(
              option = """stringType = "CharSequence"""",
              expected = listOf("public java.lang.CharSequence getName()"),
          ),
          Scenario(
              option = """stringType = "Utf8"""",
              expected = listOf("public org.apache.avro.util.Utf8 getName()"),
          ),
      )

  @TestFactory
  fun `field visibility`(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = """fieldVisibility = "PRIVATE"""",
              expected = listOf("private java.lang.String name;"),
          ),
          Scenario(
              option = """fieldVisibility = "public"""",
              expected = listOf("public java.lang.String name;"),
          ),
      )

  @TestFactory
  fun setters(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = "createSetters = true",
              expected = listOf("public void setName(java.lang.String value)"),
          ),
          Scenario(
              option = "createSetters = false",
              absent = listOf("public void setName(java.lang.String value)"),
          ),
      )

  @TestFactory
  fun `optional getters`(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = "createOptionalGetters = true",
              expected =
                  listOf(
                      "public java.lang.Integer getFavoriteNumber()",
                      "public Optional<java.lang.Integer> getOptionalFavoriteNumber()",
                  ),
          ),
          Scenario(
              option = "createOptionalGetters = false",
              expected = listOf("public java.lang.Integer getFavoriteNumber()"),
              absent = listOf("getOptionalFavoriteNumber()"),
          ),
          Scenario(
              option = "gettersReturnOptional = true",
              expected =
                  listOf(
                      "public Optional<java.lang.Integer> getFavoriteNumber()",
                      "public Optional<java.lang.String> getName()",
                  ),
          ),
          Scenario(
              option =
                  """
                  gettersReturnOptional = true
                  optionalGettersForNullableFieldsOnly = true
                  """,
              expected =
                  listOf(
                      "public Optional<java.lang.Integer> getFavoriteNumber()",
                      "public java.lang.String getName()",
                  ),
          ),
      )

  @TestFactory
  fun `decimal logical type`(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = "enableDecimalLogicalType = true",
              expected = listOf("public java.math.BigDecimal getSalary()"),
          ),
          Scenario(
              option = "enableDecimalLogicalType = false",
              expected = listOf("public java.nio.ByteBuffer getSalary()"),
          ),
      )

  @TestFactory
  fun `null safe annotations`(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = "createNullSafeAnnotations = true",
              expected =
                  listOf(
                      "@org.jetbrains.annotations.NotNull java.lang.String name",
                      "@org.jetbrains.annotations.Nullable java.lang.Integer favorite_number",
                  ),
          ),
          Scenario(
              option =
                  """
                  createNullSafeAnnotations = true
                  nullSafeAnnotationNullable = "org.example.Maybe"
                  nullSafeAnnotationNotNull = "org.example.Always"
                  """,
              expected =
                  listOf(
                      "@org.example.Always java.lang.String name",
                      "@org.example.Maybe java.lang.Integer favorite_number",
                  ),
          ),
          Scenario(
              option = "createNullSafeAnnotations = false",
              absent = listOf("@org.jetbrains.annotations"),
          ),
      )

  @TestFactory
  fun `base classes`(): List<DynamicTest> =
      scenarios(
          Scenario(
              option = """recordSpecificClass = "org.example.BaseRecord"""",
              expected = listOf("public class User extends org.example.BaseRecord "),
          ),
          Scenario(
              option = """errorSpecificClass = "org.example.BaseError"""",
              generatedFile = "example/avro/Rejected.java",
              expected = listOf("public class Rejected extends org.example.BaseError "),
          ),
      )

  private fun scenarios(vararg scenarios: Scenario): List<DynamicTest> =
      scenarios.map { scenario ->
        dynamicTest(scenario.option.trimIndent().replace("\n", ", ")) {
          val generated = generate(scenario)

          scenario.expected.forEach { assertContains(generated, it) }
          scenario.absent.forEach {
            assertFalse(generated.contains(it), "Expected the generated code not to contain: $it")
          }
        }
      }

  private fun generate(scenario: Scenario): String {
    val projectDir = createTempDirectory(tempDir, "project")
    val sources = projectDir.resolve("src/main/avro").createDirectories()
    SCENARIO.copyToRecursively(sources, overwrite = true, followLinks = false)

    projectDir.resolve("settings.gradle.kts").writeText("")
    projectDir
        .resolve("build.gradle.kts")
        .writeText(
            """
            plugins {
                id("eu.eventloopsoftware.avro-gradle-plugin")
            }

            avro {
            """
                .trimIndent() + "\n" + scenario.option.trimIndent() + "\n}\n"
        )

    val result =
        GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withArguments("avroGenerateJavaClasses", "--stacktrace")
            .withPluginClasspath()
            .forwardOutput()
            .build()

    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateJavaClasses")?.outcome)
    return projectDir.resolve("build/generated-sources-avro").resolve(scenario.generatedFile).readText()
  }

  private companion object {
    val SCENARIO: Path = Path.of("src/test/resources/scenarios/options")
  }
}
