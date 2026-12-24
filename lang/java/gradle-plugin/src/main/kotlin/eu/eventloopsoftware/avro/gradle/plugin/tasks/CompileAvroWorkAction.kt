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
package eu.eventloopsoftware.avro.gradle.plugin.tasks

import java.io.File
import java.io.IOException
import java.net.URLClassLoader
import org.apache.avro.LogicalTypes
import org.apache.avro.Protocol
import org.apache.avro.SchemaParseException
import org.apache.avro.SchemaParser
import org.apache.avro.compiler.specific.SpecificCompiler
import org.apache.avro.compiler.specific.SpecificCompiler.FieldVisibility
import org.apache.avro.generic.GenericData
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.Logging
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters

/**
 * Generates the Java classes in a worker, so that what the Avro compiler keeps in static state, such as the registered
 * logical type factories, stays out of the build's own class loader.
 *
 * The classes that the compiler loads by name (conversions, logical type factories and Velocity tools) come from
 * [Parameters.customClassesClasspath], through a class loader that is a child of the compiler's. The compiler's own
 * classes therefore win: an Avro version on that classpath never replaces the one the compiler was built for.
 */
abstract class CompileAvroWorkAction : WorkAction<CompileAvroWorkAction.Parameters> {

  interface Parameters : WorkParameters {
    val customClassesClasspath: ConfigurableFileCollection
    val schemaFiles: ConfigurableFileCollection
    val protocolFiles: ConfigurableFileCollection
    val outputDirectory: DirectoryProperty
    val fieldVisibility: Property<String>
    val stringType: Property<String>
    val velocityToolsClassesNames: ListProperty<String>
    val templateDirectory: Property<String>
    val recordSpecificClass: Property<String>
    val errorSpecificClass: Property<String>
    val createOptionalGetters: Property<Boolean>
    val gettersReturnOptional: Property<Boolean>
    val optionalGettersForNullableFieldsOnly: Property<Boolean>
    val createSetters: Property<Boolean>
    val createNullSafeAnnotations: Property<Boolean>
    val nullSafeAnnotationNullable: Property<String>
    val nullSafeAnnotationNotNull: Property<String>
    val customConversions: ListProperty<String>
    val customLogicalTypeFactories: ListProperty<String>
    val enableDecimalLogicalType: Property<Boolean>
  }

  private val logger = Logging.getLogger(CompileAvroWorkAction::class.java)

  override fun execute() {
    val customClassesUrls = parameters.customClassesClasspath.files.map { it.toURI().toURL() }.toTypedArray()
    try {
      URLClassLoader(customClassesUrls, javaClass.classLoader).use { customClasses -> generate(customClasses) }
    } catch (e: Exception) {
      throw e.withGradleClassesOnly()
    }
  }

  /**
   * Copies a failure and its causes into exceptions of a class that Gradle provides, keeping messages and stack traces.
   *
   * Gradle discards the class loader of the worker when the work ends and inspects the failure only afterwards. An
   * exception of a class from that class loader, such as the ones of Avro and Jackson, can then need a class that is no
   * longer loadable, and the build ends with that error instead of the real one.
   */
  private fun Throwable.withGradleClassesOnly(): GradleException {
    val description = (if (this is GradleException) message else null) ?: toString()
    val copy = GradleException(description, cause?.withGradleClassesOnly())
    copy.stackTrace = stackTrace
    return copy
  }

  /**
   * Generates the classes of all schemas, then of each protocol. The custom logical type factories are registered
   * first, because the parser needs them while it reads the schemas.
   */
  private fun generate(customClasses: ClassLoader) {
    val schemaFiles = parameters.schemaFiles
    val outputDirectory = parameters.outputDirectory.get().asFile

    registerLogicalTypeFactories(customClasses)

    try {
      val parser = SchemaParser()
      for (sourceFile in schemaFiles.files) {
        parser.parse(sourceFile)
      }
      val schemas = parser.parsedNamedSchemas
      compile(SpecificCompiler(schemas), outputDirectory, customClasses)

      for (sourceFile in parameters.protocolFiles.files) {
        val protocol = Protocol.parse(sourceFile)
        compile(SpecificCompiler(protocol), outputDirectory, customClasses)
      }
    } catch (ex: IOException) {
      throw GradleException(
          "IO ex: Error compiling a file in " + schemaFiles.asPath + " to " + outputDirectory,
          ex,
      )
    } catch (ex: SchemaParseException) {
      throw GradleException(
          "SchemaParse ex Error compiling a file in " +
              schemaFiles.asPath +
              " to " +
              outputDirectory +
              ": " +
              ex.message,
          ex,
      )
    }
  }

  /**
   * Writes every class of [compiler] to [outputDirectory]. The compiler gets no source file to compare modification
   * times with, so it never skips a class: Gradle alone decides when the classes are generated.
   */
  private fun compile(compiler: SpecificCompiler, outputDirectory: File, customClasses: ClassLoader) {
    setCompilerProperties(compiler, customClasses)
    for (customConversion in parameters.customConversions.get()) {
      compiler.addCustomConversion(customClasses.load(customConversion, "custom conversion"))
    }
    compiler.compileToDestination(null, outputDirectory)
  }

  private fun setCompilerProperties(compiler: SpecificCompiler, customClasses: ClassLoader) {
    compiler.setTemplateDir(parameters.templateDirectory.get())
    compiler.setStringType(GenericData.StringType.valueOf(parameters.stringType.get()))
    compiler.setFieldVisibility(fieldVisibility())
    compiler.setCreateOptionalGetters(parameters.createOptionalGetters.get())
    compiler.setGettersReturnOptional(parameters.gettersReturnOptional.get())
    compiler.setOptionalGettersForNullableFieldsOnly(parameters.optionalGettersForNullableFieldsOnly.get())
    compiler.setCreateSetters(parameters.createSetters.get())
    compiler.setCreateNullSafeAnnotations(parameters.createNullSafeAnnotations.get())
    compiler.setNullSafeAnnotationNullable(parameters.nullSafeAnnotationNullable.get())
    compiler.setNullSafeAnnotationNotNull(parameters.nullSafeAnnotationNotNull.get())
    compiler.setEnableDecimalLogicalType(parameters.enableDecimalLogicalType.get())
    compiler.setAdditionalVelocityTools(instantiateAdditionalVelocityTools(customClasses))
    compiler.setRecordSpecificClass(parameters.recordSpecificClass.get())
    compiler.setErrorSpecificClass(parameters.errorSpecificClass.get())
  }

  private fun fieldVisibility(): FieldVisibility {
    val configured = parameters.fieldVisibility.get()
    try {
      return FieldVisibility.valueOf(configured.trim().uppercase())
    } catch (_: IllegalArgumentException) {
      logger.warn("Could not parse field visibility: $configured, using PRIVATE")
      return FieldVisibility.PRIVATE
    }
  }

  private fun instantiateAdditionalVelocityTools(customClasses: ClassLoader): List<Any> =
      parameters.velocityToolsClassesNames.get().map { velocityToolClassName ->
        instantiate(customClasses.load(velocityToolClassName, "velocity tool"), "velocity tool")
      }

  private fun registerLogicalTypeFactories(customClasses: ClassLoader) {
    for (factoryClassName in parameters.customLogicalTypeFactories.get()) {
      val factoryClass = customClasses.load(factoryClassName, "logical type factory")
      LogicalTypes.register(instantiate(factoryClass, "logical type factory") as LogicalTypes.LogicalTypeFactory)
    }
  }

  private fun ClassLoader.load(className: String, role: String): Class<*> =
      try {
        loadClass(className)
      } catch (e: ClassNotFoundException) {
        throw GradleException(
            "Could not load $role class '$className'. Provide it through a dependency (another module or a jar) of " +
                "the 'runtimeClasspath' configuration, or of 'testRuntimeClasspath' for test schemas. Classes " +
                "compiled by this same project are not available while its code is being generated.",
            e,
        )
      }

  private fun instantiate(type: Class<*>, role: String): Any =
      try {
        type.getDeclaredConstructor().newInstance()
      } catch (e: ReflectiveOperationException) {
        throw GradleException("Could not instantiate $role class: ${type.name}", e)
      }
}
