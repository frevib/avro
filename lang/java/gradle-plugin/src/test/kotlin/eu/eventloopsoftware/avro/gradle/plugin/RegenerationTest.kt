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
import kotlin.test.assertTrue
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir

@ExperimentalPathApi
class RegenerationTest {

  @TempDir lateinit var projectDir: Path

  @Test
  fun `changing an option regenerates the classes of unchanged schemas`() {
    // given
    writeBuildFile("")
    writeSchema("User")
    generate()
    assertContains(generatedSource("User"), "public java.lang.String getName()")

    // when
    writeBuildFile(
        """
        avro {
            stringType = "CharSequence"
        }
        """
    )
    val result = generate()

    // then
    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateJavaClasses")?.outcome)
    assertContains(generatedSource("User"), "public java.lang.CharSequence getName()")
  }

  @Test
  fun `removing a schema removes its generated class`() {
    // given
    writeBuildFile("")
    writeSchema("User")
    writeSchema("Pet")
    generate()
    assertTrue(generatedFile("Pet").exists())

    // when
    schemaFile("Pet").deleteExisting()
    val result = generate()

    // then
    assertEquals(TaskOutcome.SUCCESS, result.task(":avroGenerateJavaClasses")?.outcome)
    assertFalse(generatedFile("Pet").exists())
    assertTrue(generatedFile("User").exists())
  }

  private fun writeBuildFile(configuration: String) {
    projectDir.resolve("settings.gradle.kts").writeText("")
    projectDir
        .resolve("build.gradle.kts")
        .writeText(
            """
            plugins {
                id("eu.eventloopsoftware.avro-gradle-plugin")
            }

            """
                .trimIndent() + configuration.trimIndent()
        )
  }

  private fun writeSchema(recordName: String) {
    val schemaFile = schemaFile(recordName)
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

  private fun schemaFile(recordName: String): Path = projectDir.resolve("src/main/avro/$recordName.avsc")

  private fun generate(): BuildResult =
      GradleRunner.create()
          .withProjectDir(projectDir.toFile())
          .withArguments("avroGenerateJavaClasses", "--stacktrace")
          .withPluginClasspath()
          .forwardOutput()
          .build()

  private fun generatedFile(recordName: String): Path =
      projectDir.resolve("build/generated-sources-avro/example/avro/$recordName.java")

  private fun generatedSource(recordName: String): String = generatedFile(recordName).readText()
}
