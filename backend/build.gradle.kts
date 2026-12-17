import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
	id("org.springframework.boot") version "4.1.4" apply false
	id("io.spring.dependency-management") version "1.1.7" apply false
}

val coverageSummary = tasks.register("coverageSummary") {
	group = "verification"
	description = "Summarize JaCoCo report-level counters for every backend module"
	doLast {
		val parser = DocumentBuilderFactory.newInstance().apply {
			setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
			setFeature("http://xml.org/sax/features/external-general-entities", false)
			setFeature("http://xml.org/sax/features/external-parameter-entities", false)
		}.newDocumentBuilder()
		val xpath = XPathFactory.newInstance().newXPath()
		val reports = inputs.files.files.map { parser.parse(it) }
		for (metric in listOf("LINE", "BRANCH")) {
			fun sum(attribute: String) = reports.sumOf {
				xpath.evaluate("/report/counter[@type='$metric']/@$attribute", it).toLong()
			}
			val covered = sum("covered")
			val total = covered + sum("missed")
			check(total > 0) { "Empty $metric coverage report" }
			println("Backend $metric %.2f%% ($covered/$total)".format(Locale.ROOT, 100.0 * covered / total))
		}
	}
}

subprojects {
	group = "ru.veduteam"
	version = "0.0.1-SNAPSHOT"

	repositories {
		mavenCentral()
	}

	plugins.withType<JavaPlugin> {
		pluginManager.apply("jacoco")
		extensions.configure<JavaPluginExtension> {
			toolchain {
				languageVersion = JavaLanguageVersion.of(25)
			}
		}
		extensions.configure<JacocoPluginExtension> {
			toolVersion = "0.8.15"
		}
		val report = tasks.named<JacocoReport>("jacocoTestReport") {
			dependsOn("test")
			reports {
				xml.required.set(true)
				html.required.set(true)
				csv.required.set(true)
			}
		}
		val verify = tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
			dependsOn(report)
			violationRules {
				rule {
					for (metric in listOf("LINE", "BRANCH")) {
						limit {
							counter = metric
							value = "COVEREDRATIO"
							minimum = "0.8000".toBigDecimal()
						}
					}
				}
			}
		}
		coverageSummary.configure {
			inputs.file(report.map { it.reports.xml.outputLocation.get() })
		}
		tasks.named("check") {
			dependsOn(verify)
		}
	}

	tasks.withType<Test> {
		useJUnitPlatform()
	}
}
