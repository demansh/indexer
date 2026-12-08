import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("com.diffplug.spotless") version "8.12.0"
    id("org.jooq.jooq-codegen-gradle") version "3.21.9"
}

group = "com.dem"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-jooq")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    jooqCodegen(platform(SpringBootPlugin.BOM_COORDINATES))
    jooqCodegen("org.postgresql:postgresql")

    testImplementation(platform(SpringBootPlugin.BOM_COORDINATES))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val generatedJavaDir = "src/generated/java"

sourceSets {
    main {
        java {
            srcDir(generatedJavaDir)
        }
    }
}

val dbPort = providers.environmentVariable("DB_PORT").orElse("5432")
val dbName = providers.environmentVariable("DB_NAME").orElse("indexer")

jooq {
    configuration {
        jdbc {
            driver = "org.postgresql.Driver"
            url = "jdbc:postgresql://127.0.0.1:${dbPort.get()}/${dbName.get()}"
            user = providers.environmentVariable("DB_USER").orElse("indexer").get()
            password = providers.environmentVariable("DB_PASSWORD").orElse("").get()
        }
        generator {
            database {
                name = "org.jooq.meta.postgres.PostgresDatabase"
                inputSchema = "public"
                excludes = "flyway_schema_history"
            }
            target {
                packageName = "com.dem.indexer.db"
                directory = generatedJavaDir
            }
        }
    }
}

tasks.bootJar {
    archiveFileName = "indexer.jar"
}

tasks.withType<Test> {
    useJUnitPlatform()
}

spotless {
    java {
        targetExclude("$generatedJavaDir/**")
        palantirJavaFormat("2.103.0")
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
    kotlinGradle {
        ktlint()
    }
}
