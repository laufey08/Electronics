// Clipper2 for Java 3.0.0, unchanged, from https://github.com/micycle1/Clipper2-java at 1d92e84c59ed. It is not on Maven Central.
plugins { `java-library` }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
tasks.compileJava { options.compilerArgs.add("-nowarn") }
