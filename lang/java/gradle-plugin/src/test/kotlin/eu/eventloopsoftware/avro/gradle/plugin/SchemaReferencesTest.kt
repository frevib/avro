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
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir

/**
 * Schemas spread over several files reference each other by name. The build does not declare the files in any order, so
 * a file may be read before or after the files it depends on.
 */
@ExperimentalPathApi
class SchemaReferencesTest {

  @TempDir lateinit var projectDir: Path

  @Test
  fun `schema in a file that sorts before the file it references is generated`() {
    // given
    writeProject()
    writeRecord("a-order.avsc", "Order", """{"name": "customer", "type": "example.avro.Customer"}""")
    writeRecord("b-customer.avsc", "Customer", """{"name": "address", "type": "example.avro.Address"}""")
    writeRecord("c-address.avsc", "Address")

    // when
    val outcome = generate()

    // then
    assertEquals(TaskOutcome.SUCCESS, outcome)
    assertEquals(setOf("Address.java", "Customer.java", "Order.java"), generatedFiles())
    assertContains(generatedSource("Order"), "private example.avro.Customer customer;")
    assertContains(generatedSource("Customer"), "private example.avro.Address address;")
  }

  @Test
  fun `schema in a file that sorts after the file it references is generated`() {
    // given
    writeProject()
    writeRecord("a-address.avsc", "Address")
    writeRecord("b-customer.avsc", "Customer", """{"name": "address", "type": "example.avro.Address"}""")
    writeRecord("c-order.avsc", "Order", """{"name": "customer", "type": "example.avro.Customer"}""")

    // when
    val outcome = generate()

    // then
    assertEquals(TaskOutcome.SUCCESS, outcome)
    assertEquals(setOf("Address.java", "Customer.java", "Order.java"), generatedFiles())
    assertContains(generatedSource("Order"), "private example.avro.Customer customer;")
    assertContains(generatedSource("Customer"), "private example.avro.Address address;")
  }

  @Test
  fun `schemas in two files that reference each other are generated`() {
    // given
    writeProject()
    writeRecord(
        "parent.avsc",
        "Parent",
        """{"name": "children", "type": {"type": "array", "items": "example.avro.Child"}}""",
    )
    writeRecord(
        "child.avsc",
        "Child",
        """{"name": "parent", "type": ["null", "example.avro.Parent"], "default": null}""",
    )

    // when
    val outcome = generate()

    // then
    assertEquals(TaskOutcome.SUCCESS, outcome)
    assertEquals(setOf("Child.java", "Parent.java"), generatedFiles())
    assertContains(generatedSource("Parent"), "private java.util.List<example.avro.Child> children;")
    assertContains(generatedSource("Child"), "private example.avro.Parent parent;")
  }

  private fun writeProject() {
    projectDir.resolve("settings.gradle.kts").writeText("")
    projectDir
        .resolve("build.gradle.kts")
        .writeText(
            """
            plugins {
                id("eu.eventloopsoftware.avro-gradle-plugin")
            }
            """
                .trimIndent()
        )
  }

  private fun writeRecord(fileName: String, recordName: String, vararg extraFields: String) {
    val fields = listOf("""{"name": "id", "type": "string"}""", *extraFields)
    val schemaFile = projectDir.resolve("src/main/avro").createDirectories().resolve(fileName)
    schemaFile.writeText(
        """
        {
          "namespace": "example.avro",
          "type": "record",
          "name": "$recordName",
          "fields": [
            ${fields.joinToString(",\n            ")}
          ]
        }
        """
            .trimIndent()
    )
  }

  private fun generate(): TaskOutcome? =
      GradleRunner.create()
          .withProjectDir(projectDir.toFile())
          .withArguments("avroGenerateJavaClasses", "--stacktrace")
          .withPluginClasspath()
          .forwardOutput()
          .build()
          .task(":avroGenerateJavaClasses")
          ?.outcome

  private fun generatedFiles(): Set<String> =
      projectDir.resolve("build/generated-sources-avro/example/avro").listDirectoryEntries().map { it.name }.toSet()

  private fun generatedSource(recordName: String): String =
      projectDir.resolve("build/generated-sources-avro/example/avro/$recordName.java").readText()
}
