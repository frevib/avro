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

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.workers.WorkerExecutor

abstract class AbstractCompileTask : DefaultTask() {

  @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

  @get:Input abstract val fieldVisibility: Property<String>

  @get:Input abstract val stringType: Property<String>

  @get:Input abstract val velocityToolsClassesNames: ListProperty<String>

  @get:Input abstract val templateDirectory: Property<String>

  @get:Input abstract val recordSpecificClass: Property<String>

  @get:Input abstract val errorSpecificClass: Property<String>

  @get:Input abstract val createOptionalGetters: Property<Boolean>

  @get:Input abstract val gettersReturnOptional: Property<Boolean>

  @get:Input abstract val optionalGettersForNullableFieldsOnly: Property<Boolean>

  @get:Input abstract val createSetters: Property<Boolean>

  @get:Input abstract val createNullSafeAnnotations: Property<Boolean>

  @get:Input abstract val nullSafeAnnotationNullable: Property<String>

  @get:Input abstract val nullSafeAnnotationNotNull: Property<String>

  @get:Input abstract val customConversions: ListProperty<String>

  @get:Input abstract val customLogicalTypeFactories: ListProperty<String>

  @get:Input abstract val enableDecimalLogicalType: Property<Boolean>

  @get:InputFiles @get:Classpath abstract val runtimeClassPathFileCollection: ConfigurableFileCollection

  @get:Inject abstract val workerExecutor: WorkerExecutor

  @get:Inject abstract val fileSystemOperations: FileSystemOperations

  /**
   * Generates the Java classes in a worker, isolated from the build's own class loader. Custom conversions, logical
   * type factories and Velocity tools are loaded from [runtimeClassPathFileCollection].
   *
   * The output directory is emptied first. Gradle runs this task only when an input changed, and then every class is
   * generated again, so the class of a removed or renamed schema does not stay behind.
   */
  protected fun compileInWorker(schemaFiles: FileCollection, protocolFiles: FileCollection) {
    fileSystemOperations.delete { spec -> spec.delete(outputDirectory) }

    val workQueue = workerExecutor.classLoaderIsolation()

    workQueue.submit(CompileAvroWorkAction::class.java) { parameters ->
      parameters.customClassesClasspath.from(runtimeClassPathFileCollection)
      parameters.schemaFiles.from(schemaFiles)
      parameters.protocolFiles.from(protocolFiles)
      parameters.outputDirectory.set(outputDirectory)
      parameters.fieldVisibility.set(fieldVisibility)
      parameters.stringType.set(stringType)
      parameters.velocityToolsClassesNames.set(velocityToolsClassesNames)
      parameters.templateDirectory.set(templateDirectory)
      parameters.recordSpecificClass.set(recordSpecificClass)
      parameters.errorSpecificClass.set(errorSpecificClass)
      parameters.createOptionalGetters.set(createOptionalGetters)
      parameters.gettersReturnOptional.set(gettersReturnOptional)
      parameters.optionalGettersForNullableFieldsOnly.set(optionalGettersForNullableFieldsOnly)
      parameters.createSetters.set(createSetters)
      parameters.createNullSafeAnnotations.set(createNullSafeAnnotations)
      parameters.nullSafeAnnotationNullable.set(nullSafeAnnotationNullable)
      parameters.nullSafeAnnotationNotNull.set(nullSafeAnnotationNotNull)
      parameters.customConversions.set(customConversions)
      parameters.customLogicalTypeFactories.set(customLogicalTypeFactories)
      parameters.enableDecimalLogicalType.set(enableDecimalLogicalType)
    }
  }
}
