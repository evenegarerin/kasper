package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EolMatchingTest {

    private val node = listOf("22", "20", "18", "16").map { EolCycle(it, null, eolFlag = false, eolDate = null) }
    private val python = listOf("3.13", "3.12", "3", "2.7").map { EolCycle(it, null, eolFlag = false, eolDate = null) }
    private val debian = listOf(
        EolCycle("13", "Trixie", eolFlag = false, eolDate = null),
        EolCycle("12", "Bookworm", eolFlag = false, eolDate = null),
    )
    private val ubuntu = listOf(EolCycle("22.04", "Jammy Jellyfish", eolFlag = false, eolDate = null))

    @Test
    fun `numeric tag uses its leading number`() {
        assertEquals("18", EolCycles.select("18-alpine", node)?.cycle)
        assertEquals("20", EolCycles.select("20.11.1-bookworm-slim", node)?.cycle)
        assertEquals("18", EolCycles.select("v18.19.0", node)?.cycle)
    }

    @Test
    fun `longest dotted prefix wins`() {
        assertEquals("3.12", EolCycles.select("3.12.1", python)?.cycle)
        assertEquals("3.12", EolCycles.select("3.12", python)?.cycle)
        assertEquals("3", EolCycles.select("3.11.2", python)?.cycle)
        // "3.1" must not match "3.12" (prefix only at a dot boundary)
        assertNull(EolCycles.select("31", python))
    }

    @Test
    fun `codename tag matches cycle by codename`() {
        assertEquals("12", EolCycles.select("bookworm", debian)?.cycle)
        assertEquals("12", EolCycles.select("bookworm-slim", debian)?.cycle)
        assertEquals("22.04", EolCycles.select("jammy-20240111", ubuntu)?.cycle)
        assertNull(EolCycles.select("bullseye", debian))
    }

    @Test
    fun `latest, empty and unknown tags are skipped`() {
        assertNull(EolCycles.select("latest", node))
        assertNull(EolCycles.select("", node))
        assertNull(EolCycles.select("lts-alpine", node))
        assertNull(EolCycles.select("14", node))
    }

    private fun cycles(vararg names: String) = names.map { EolCycle(it, null, eolFlag = false, eolDate = null) }

    private fun runtime(name: String) = EolProducts.productFor("runtime", "runtime", name)
    private fun image(name: String) = EolProducts.productFor("container-image", "docker", name)
    private fun pkg(ecosystem: String, name: String) = EolProducts.productFor("package", ecosystem, name)

    @Test
    fun `runtimes map to their endoflife product`() {
        val expected = mapOf(
            "nodejs" to "nodejs",
            "python" to "python",
            "go" to "go",
            "java" to "eclipse-temurin",
            "ruby" to "ruby",
            "terraform" to "terraform",
            "deno" to "deno",
            "bun" to "bun",
            "elixir" to "elixir",
            "erlang" to "erlang",
            "php" to "php",
            "rust" to "rust",
            "kotlin" to "kotlin",
            "dotnet" to "dotnet",
            "dotnetfx" to "dotnetfx",
            "gradle" to "gradle",
            "apache-maven" to "apache-maven",
        )
        expected.forEach { (name, product) -> assertEquals(product, runtime(name), name) }
        assertNull(runtime("perl"))
        assertNull(runtime("swift"))
        assertNull(runtime("dart"))
        assertNull(runtime("flutter"))
        assertNull(runtime("node"))
    }

    @Test
    fun `runtime versions select the release cycle`() {
        assertEquals("1.75", EolCycles.select("1.75.0", cycles("1.76", "1.75", "1.74"))?.cycle)
        assertEquals("2.0", EolCycles.select("2.0.21", cycles("2.1", "2.0", "1.9"))?.cycle)
        assertEquals("1.6", EolCycles.select("1.6.3", cycles("1.7", "1.6", "1.5"))?.cycle)
        assertEquals("8", EolCycles.select("8.0.100", cycles("10", "9", "8", "3.1"))?.cycle)
        assertEquals("8", EolCycles.select("8.5", cycles("9", "8", "7"))?.cycle)
        assertEquals("26", EolCycles.select("26.2.1", cycles("27", "26", "25"))?.cycle)
        assertEquals("1.16", EolCycles.select("1.16.0", cycles("1.17", "1.16", "1.15"))?.cycle)
        assertEquals("3.2", EolCycles.select("3.2.2", cycles("3.3", "3.2", "2.0.0"))?.cycle)
        assertEquals("8.2", EolCycles.select("8.2.15", cycles("8.3", "8.2", "7.4"))?.cycle)
        assertEquals("1", EolCycles.select("1.40.0", cycles("2.1", "2.0", "1"))?.cycle)
        assertEquals("1", EolCycles.select("1.1.3", cycles("1"))?.cycle)
        assertEquals("3.9", EolCycles.select("3.9.6", cycles("3.10", "3.9", "3.8"))?.cycle)
        assertEquals("21", EolCycles.select("21", cycles("25", "21", "17"))?.cycle)
    }

    @Test
    fun `dotnet framework versions select their release cycle`() {
        val dotnetfx = cycles("4.8.1", "4.8", "4.7.2", "4.7.1", "4.7", "4.6.2", "4.6.1", "4.6", "4.5.2", "4.5.1", "4.5", "4.0", "3.5-sp1")
        assertEquals("4.8", EolCycles.select("4.8", dotnetfx)?.cycle)
        assertEquals("4.8.1", EolCycles.select("4.8.1", dotnetfx)?.cycle)
        assertEquals("4.7.2", EolCycles.select("4.7.2", dotnetfx)?.cycle)
        assertEquals("4.7", EolCycles.select("4.7", dotnetfx)?.cycle)
        assertEquals("4.6.2", EolCycles.select("4.6.2", dotnetfx)?.cycle)
        assertEquals("4.6.2", EolCycles.select("v4.6.2", dotnetfx)?.cycle)
        assertEquals("4.0", EolCycles.select("4.0", dotnetfx)?.cycle)
        assertEquals("3.5-sp1", EolCycles.select("3.5", dotnetfx)?.cycle)
        assertNull(EolCycles.select("4", dotnetfx))
        assertNull(EolCycles.select("3.0", dotnetfx))
    }

    @Test
    fun `cycles with a suffix match by their numeric part only when no plain cycle does`() {
        assertEquals("3.5-sp1", EolCycles.select("3.5.30729", cycles("4.0", "3.5-sp1"))?.cycle)
        assertEquals("3.5", EolCycles.select("3.5", cycles("3.5-sp1", "3.5"))?.cycle)
        assertEquals("3", EolCycles.select("3.5", cycles("3.5-sp1", "3"))?.cycle)
        assertNull(EolCycles.select("3.50", cycles("3.5-sp1")))
    }

    @Test
    fun `official images match by their full normalised name`() {
        assertEquals("nodejs", image("node"))
        assertEquals("nodejs", image("library/node"))
        assertEquals("postgresql", image("docker.io/library/postgres"))
        assertEquals("go", image("golang"))
        assertEquals("eclipse-temurin", image("openjdk"))
        assertEquals("apache-http-server", image("httpd"))
        assertEquals("mongodb", image("mongo"))
        assertEquals("apache-maven", image("maven"))
        assertEquals("amazon-corretto", image("amazoncorretto"))
        assertEquals("alpine-linux", image("alpine"))
        assertEquals("kong-gateway", image("kong"))
        assertEquals("sonarqube-community", image("sonarqube"))
        assertEquals("hashicorp-vault", image("vault"))
        assertEquals("nodejs", image("NODE"))
    }

    @Test
    fun `images from other registries or namespaces don't match by their last segment`() {
        assertNull(image("ghcr.io/acme/node"))
        assertNull(image("registry.example.com:5000/node"))
        assertNull(image("acme/postgres"))
        assertNull(image("ghcr.io/acme/app"))
        assertNull(image("localhost/library/node"))
        assertNull(image("public.ecr.aws/docker/library/bitnami/redis"))
        assertNull(image("grafana"))
        assertNull(image("eclipse-mosquitto"))
    }

    @Test
    fun `mirrors of official images and known publisher paths match`() {
        assertEquals("nodejs", image("public.ecr.aws/docker/library/node"))
        assertEquals("postgresql", image("mirror.gcr.io/library/postgres"))
        assertEquals("dotnet", image("mcr.microsoft.com/dotnet/sdk"))
        assertEquals("dotnet", image("mcr.microsoft.com/dotnet/aspnet"))
        assertEquals("dotnet", image("mcr.microsoft.com/dotnet/runtime"))
        assertEquals("microsoft-build-of-openjdk", image("mcr.microsoft.com/openjdk/jdk"))
        assertEquals("keycloak", image("quay.io/keycloak/keycloak"))
        assertEquals("grafana", image("grafana/grafana"))
        assertEquals("postgresql", image("bitnami/postgresql"))
        assertEquals("apache-kafka", image("bitnami/kafka"))
        assertEquals("gitlab", image("gitlab/gitlab-ce"))
        assertEquals("jenkins", image("jenkins/jenkins"))
        assertEquals("hashicorp-vault", image("hashicorp/vault"))
        assertEquals("consul", image("hashicorp/consul"))
        assertEquals("elasticsearch", image("docker.elastic.co/elasticsearch/elasticsearch"))
        assertEquals("amazon-corretto", image("public.ecr.aws/amazoncorretto/amazoncorretto"))
    }

    @Test
    fun `image tags select the release cycle`() {
        assertEquals("3.9", EolCycles.select("3.9-eclipse-temurin-21", cycles("3.10", "3.9", "3.8"))?.cycle)
        assertEquals("20", EolCycles.select("20-alpine", node)?.cycle)
        assertEquals("17", EolCycles.select("17.11-alpine", cycles("18", "17", "16"))?.cycle)
        assertEquals("2.4", EolCycles.select("2.4", cycles("2.4", "2.2"))?.cycle)
        assertEquals("7.0", EolCycles.select("7.0", cycles("7.0", "6.0"))?.cycle)
        assertEquals("8", EolCycles.select("8.0-alpine", cycles("10", "9", "8"))?.cycle)
        assertEquals("10.1", EolCycles.select("10.1-jdk17", cycles("11.0", "10.1", "9.0"))?.cycle)
        assertEquals("3.13", EolCycles.select("3.13-management", cycles("4.0", "3.13", "3.12"))?.cycle)
        assertEquals("16", EolCycles.select("16.1.0-debian-12-r0", cycles("17", "16"))?.cycle)
        assertEquals("16.8", EolCycles.select("16.8.1-ce.0", cycles("16.9", "16.8"))?.cycle)
        assertEquals("2.440", EolCycles.select("2.440.1-lts-jdk17", cycles("2", "2.452", "2.440"))?.cycle)
        assertEquals("3.0", EolCycles.select("v3.0", cycles("3.1", "3.0"))?.cycle)
        assertNull(EolCycles.select("alpine", node))
        assertNull(EolCycles.select("lts-jdk17", cycles("2", "2.440")))
    }

    @Test
    fun `framework packages map by ecosystem and exact name`() {
        assertEquals("spring-boot", pkg("Maven", "org.springframework.boot:spring-boot-starter-parent"))
        assertEquals("spring-boot", pkg("Maven", "org.springframework.boot:spring-boot-dependencies"))
        assertEquals("spring-boot", pkg("Maven", "org.springframework.boot:spring-boot-gradle-plugin"))
        assertEquals("spring-boot", pkg("Maven", "org.springframework.boot:spring-boot"))
        assertEquals("spring-framework", pkg("Maven", "org.springframework:spring-core"))
        assertEquals("quarkus-framework", pkg("Maven", "io.quarkus:quarkus-core"))
        assertEquals("quarkus-framework", pkg("Maven", "io.quarkus.platform:quarkus-bom"))
        assertEquals("micronaut", pkg("Maven", "io.micronaut:micronaut-core"))
        assertEquals("hibernate-orm", pkg("Maven", "org.hibernate.orm:hibernate-core"))
        assertEquals("hibernate-orm", pkg("Maven", "org.hibernate:hibernate-core"))
        assertEquals("log4j", pkg("Maven", "org.apache.logging.log4j:log4j-core"))
        assertEquals("tomcat", pkg("Maven", "org.apache.tomcat.embed:tomcat-embed-core"))
        assertEquals("django", pkg("PyPI", "django"))
        assertEquals("django", pkg("PyPI", "Django"))
        assertEquals("ansible-core", pkg("PyPI", "ansible_core"))
        assertEquals("angular", pkg("npm", "@angular/core"))
        assertEquals("angularjs", pkg("npm", "angular"))
        assertEquals("vue", pkg("npm", "vue"))
        assertEquals("nuxt", pkg("npm", "nuxt"))
        assertEquals("nextjs", pkg("npm", "next"))
        assertEquals("react", pkg("npm", "react"))
        assertEquals("nestjs", pkg("npm", "@nestjs/core"))
    }

    @Test
    fun `PHP, Ruby and dotnet framework packages map by ecosystem and name`() {
        assertEquals("rails", pkg("RubyGems", "rails"))
        assertEquals("rails", pkg("RubyGems", "railties"))
        assertEquals("jekyll", pkg("RubyGems", "jekyll"))
        assertEquals("bootstrap", pkg("RubyGems", "bootstrap"))
        assertEquals("laravel", pkg("Packagist", "laravel/framework"))
        assertEquals("laravel", pkg("Packagist", "Laravel/Framework"))
        assertEquals("symfony", pkg("Packagist", "symfony/symfony"))
        assertEquals("symfony", pkg("Packagist", "symfony/http-kernel"))
        assertEquals("drupal", pkg("Packagist", "drupal/core"))
        assertEquals("magento", pkg("Packagist", "magento/product-community-edition"))
        assertEquals("magento", pkg("Packagist", "magento/community-edition"))
        assertEquals("typo3", pkg("Packagist", "typo3/cms-core"))
        assertEquals("concrete-cms", pkg("Packagist", "concrete5/core"))
        assertEquals("craft-cms", pkg("Packagist", "craftcms/cms"))
        assertEquals("contao", pkg("Packagist", "contao/core-bundle"))
        assertEquals("cakephp", pkg("Packagist", "cakephp/cakephp"))
        assertEquals("shopware", pkg("Packagist", "shopware/core"))
        assertEquals("sylius", pkg("Packagist", "sylius/sylius"))
        assertEquals("kirby", pkg("Packagist", "getkirby/cms"))
        assertEquals("guzzle", pkg("Packagist", "guzzlehttp/guzzle"))
        assertEquals("bootstrap", pkg("Packagist", "twbs/bootstrap"))
        assertEquals("umbraco", pkg("NuGet", "Umbraco.Cms"))
        assertEquals("umbraco", pkg("NuGet", "umbraco.cms"))
        assertEquals("umbraco", pkg("NuGet", "UmbracoCms.Core"))
        assertEquals("jquery", pkg("NuGet", "jQuery"))
        assertEquals("jquery", pkg("NuGet", "JQUERY"))
    }

    @Test
    fun `unmapped or differently cased PHP, Ruby, dotnet and Rust packages are not mapped`() {
        assertNull(pkg("RubyGems", "Rails"))
        assertNull(pkg("RubyGems", "activerecord"))
        assertNull(pkg("Packagist", "laravel/laravel"))
        assertNull(pkg("Packagist", "rails"))
        assertNull(pkg("NuGet", "Microsoft.EntityFrameworkCore"))
        assertNull(pkg("NuGet", "laravel/framework"))
        assertNull(pkg("crates.io", "tokio"))
        assertNull(pkg("crates.io", "rails"))
    }

    @Test
    fun `PHP, Ruby and dotnet package versions select the endoflife cycle`() {
        val rails = cycles("8.1", "8.0", "7.2", "7.1", "7.0", "6.1", "6.0", "5.2", "5.1", "5.0", "4.2")
        val laravel = cycles("13", "12", "11", "10", "9", "8", "7", "6", "5.8", "5.5")
        val symfony = cycles("8.0", "7.4", "7.3", "6.4", "6.3", "5.4", "4.4", "3.4")
        val drupal = cycles("11.1", "11.0", "10.3", "10.2", "9.5", "8.9", "7")
        val magento = cycles("2.4.9", "2.4.8", "2.4.7", "2.4.6", "2.3", "2.2", "1.9")
        val umbraco = cycles("17", "16", "13", "10", "8", "7")
        val kirby = cycles("5", "3.10", "4", "3.9", "3.8")
        assertEquals("7.1", EolCycles.select("7.1.3.4", rails)?.cycle)
        assertEquals("6.1", EolCycles.select("6.1.7.10", rails)?.cycle)
        assertEquals("10", EolCycles.select("10.48.29", laravel)?.cycle)
        assertEquals("5.8", EolCycles.select("5.8.38", laravel)?.cycle)
        assertEquals("10", EolCycles.select("v10.48.29", laravel)?.cycle)
        assertEquals("6.4", EolCycles.select("6.4.3", symfony)?.cycle)
        assertEquals("10.2", EolCycles.select("10.2.5", drupal)?.cycle)
        assertEquals("7", EolCycles.select("7.101.0", drupal)?.cycle)
        assertEquals("2.4.7", EolCycles.select("2.4.7-p3", magento)?.cycle)
        assertEquals("2.3", EolCycles.select("2.3.7-p4", magento)?.cycle)
        assertEquals("13", EolCycles.select("13.5.2", umbraco)?.cycle)
        assertEquals("8", EolCycles.select("8.18.15", umbraco)?.cycle)
        assertEquals("3.9", EolCycles.select("3.9.8.1", kirby)?.cycle)
        assertEquals("3.10", EolCycles.select("3.10.1", kirby)?.cycle)
        assertEquals("5", EolCycles.select("5.0.2", kirby)?.cycle)
    }

    @Test
    fun `other packages and wrong ecosystems are not mapped`() {
        assertNull(pkg("Maven", "org.springframework.boot:spring-boot-starter-web"))
        assertNull(pkg("Maven", "org.springframework:spring-web"))
        assertNull(pkg("npm", "react-dom"))
        assertNull(pkg("npm", "django"))
        assertNull(pkg("PyPI", "react"))
        assertNull(pkg("Go", "github.com/gin-gonic/gin"))
        assertNull(pkg("npm", "node"))
        assertNull(EolProducts.productFor("package", "docker", "node"))
    }

    @Test
    fun `package versions select the release cycle and versionless packages none`() {
        val springBoot = cycles("3.3", "3.2", "3.1", "2.7")
        assertEquals("3.2", EolCycles.select("3.2.4", springBoot)?.cycle)
        assertEquals("6.4", EolCycles.select("6.4.4.Final", cycles("6.5", "6.4", "5.6"))?.cycle)
        assertEquals("5.6", EolCycles.select("5.6.15.Final", cycles("6.0", "5.6"))?.cycle)
        assertEquals("2", EolCycles.select("2.17.1", cycles("2", "2.12", "2.3", "1"))?.cycle)
        assertEquals("2.12", EolCycles.select("2.12.4", cycles("2", "2.12", "2.3", "1"))?.cycle)
        assertEquals("4.2", EolCycles.select("4.2.11", cycles("5.0", "4.2", "4.1"))?.cycle)
        assertEquals("17", EolCycles.select("17.3.0", cycles("18", "17", "16"))?.cycle)
        assertEquals("3.4", EolCycles.select("3.4.21", cycles("3.5", "3.4", "2.7"))?.cycle)
        assertEquals("19", EolCycles.select("19.0.0-rc.1", cycles("19", "18"))?.cycle)
        assertNull(EolCycles.select("", springBoot))
        assertNull(EolCycles.select("  ", springBoot))
    }

    @Test
    fun `cycles without an eol date are not end-of-life`() {
        val json = JsonMapper.builder().build().readTree(
            """[{"cycle":"19","eol":false,"support":true},{"cycle":"18","eol":false,"support":"2024-12-05"},{"cycle":"1","support":"2020-01-01"}]""",
        )
        val today = LocalDate.parse("2026-11-10")
        val cycles = EolClient.parseCycles(json)
        assertEquals(listOf("19", "18", "1"), cycles.map { it.cycle })
        cycles.forEach { assertFalse(it.isEol(today), it.cycle) }
    }

    @Test
    fun `parses eol as date or boolean`() {
        val json = JsonMapper.builder().build().readTree(
            """[{"cycle":"20","eol":"2026-04-30"},{"cycle":"16","eol":true},{"cycle":"22","eol":false},{"cycle":3.12,"eol":"2028-10-31","codename":"x"}]""",
        )
        val cycles = EolClient.parseCycles(json)
        val today = LocalDate.parse("2026-11-05")
        assertEquals(listOf("20", "16", "22", "3.12"), cycles.map { it.cycle })
        assertTrue(cycles[0].isEol(today))
        assertTrue(cycles[1].isEol(today))
        assertFalse(cycles[2].isEol(today))
        assertFalse(cycles[3].isEol(today))
        assertTrue(EolCycle("x", null, eolFlag = false, eolDate = today).isEol(today))
    }
}
