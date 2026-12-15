// GlassDrive core: pure Kotlin/JVM (wire protocol, design tokens, policies, maths), unit-tested on the PC.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin { jvmToolchain(17) }

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }
