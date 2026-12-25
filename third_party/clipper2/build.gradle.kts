// Clipper2 for Java 3.0.0, unchanged, from https://github.com/micycle1/Clipper2-java at 1d92e84c59ed. It is not on Maven Central.
plugins { `java-library`; alias(libs.plugins.animalsniffer) }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
tasks.compileJava { options.compilerArgs.add("-nowarn") }
dependencies { signature(libs.android.api29) { artifact { type = "signature" } } } // checks that Android 10 has every call
