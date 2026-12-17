plugins {
	java
	id("org.springframework.boot")
	id("io.spring.dependency-management")
}

tasks.test {
	inputs.files(listOf("api", "shared", "worker").map { rootProject.fileTree("$it/src/main/java") })
		.withPropertyName("architectureSources")
		.withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("io.jsonwebtoken:jjwt-api:0.12.6")
	implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.1")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.boot:spring-boot-starter-graphql")
	implementation(platform("software.amazon.awssdk:bom:2.60.4"))
	implementation("software.amazon.awssdk:s3")
	implementation("software.amazon.awssdk:apache5-client")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.springframework.boot:spring-boot-starter-jdbc")
	implementation("org.springframework.boot:spring-boot-starter-data-redis")
	implementation(project(":shared"))
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
	runtimeOnly("org.flywaydb:flyway-database-postgresql")
	runtimeOnly("org.postgresql:postgresql")
	runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
	testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
