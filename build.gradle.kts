plugins {
    java
}

group = "me.snuggle"
version = "1.23.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

// this project keeps sources in src/ and plugin.yml + config.yml in res/
sourceSets.main {
    java.setSrcDirs(listOf("src"))
    resources.setSrcDirs(listOf("res"))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}
