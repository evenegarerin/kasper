package de.progeek.kasper.matching

object EolProducts {

    private val RUNTIMES = mapOf(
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

    private val IMAGES = mapOf(
        "node" to "nodejs",
        "bitnami/node" to "nodejs",
        "python" to "python",
        "bitnami/python" to "python",
        "golang" to "go",
        "bitnami/golang" to "go",
        "eclipse-temurin" to "eclipse-temurin",
        "openjdk" to "eclipse-temurin",
        "amazoncorretto" to "amazon-corretto",
        "public.ecr.aws/amazoncorretto/amazoncorretto" to "amazon-corretto",
        "mcr.microsoft.com/openjdk/jdk" to "microsoft-build-of-openjdk",
        "mcr.microsoft.com/dotnet/sdk" to "dotnet",
        "mcr.microsoft.com/dotnet/aspnet" to "dotnet",
        "mcr.microsoft.com/dotnet/runtime" to "dotnet",
        "mcr.microsoft.com/dotnet/runtime-deps" to "dotnet",
        "mcr.microsoft.com/powershell" to "powershell",
        "php" to "php",
        "bitnami/php-fpm" to "php",
        "ruby" to "ruby",
        "bitnami/ruby" to "ruby",
        "rust" to "rust",
        "perl" to "perl",
        "maven" to "apache-maven",
        "gradle" to "gradle",
        "hashicorp/terraform" to "terraform",
        "postgres" to "postgresql",
        "bitnami/postgresql" to "postgresql",
        "mysql" to "mysql",
        "bitnami/mysql" to "mysql",
        "mariadb" to "mariadb",
        "bitnami/mariadb" to "mariadb",
        "mongo" to "mongodb",
        "bitnami/mongodb" to "mongodb",
        "redis" to "redis",
        "bitnami/redis" to "redis",
        "valkey" to "valkey",
        "valkey/valkey" to "valkey",
        "bitnami/valkey" to "valkey",
        "memcached" to "memcached",
        "bitnami/memcached" to "memcached",
        "couchdb" to "apache-couchdb",
        "bitnami/couchdb" to "apache-couchdb",
        "cassandra" to "apache-cassandra",
        "bitnami/cassandra" to "apache-cassandra",
        "couchbase" to "couchbase-server",
        "neo4j" to "neo4j",
        "influxdb" to "influxdb",
        "clickhouse/clickhouse-server" to "clickhouse",
        "cockroachdb/cockroach" to "cockroachdb",
        "elasticsearch" to "elasticsearch",
        "docker.elastic.co/elasticsearch/elasticsearch" to "elasticsearch",
        "bitnami/elasticsearch" to "elasticsearch",
        "kibana" to "kibana",
        "docker.elastic.co/kibana/kibana" to "kibana",
        "bitnami/kibana" to "kibana",
        "opensearchproject/opensearch" to "opensearch",
        "bitnami/opensearch" to "opensearch",
        "solr" to "solr",
        "bitnami/solr" to "solr",
        "rabbitmq" to "rabbitmq",
        "bitnami/rabbitmq" to "rabbitmq",
        "apache/kafka" to "apache-kafka",
        "bitnami/kafka" to "apache-kafka",
        "zookeeper" to "zookeeper",
        "bitnami/zookeeper" to "zookeeper",
        "quay.io/coreos/etcd" to "etcd",
        "gcr.io/etcd-development/etcd" to "etcd",
        "bitnami/etcd" to "etcd",
        "nginx" to "nginx",
        "bitnami/nginx" to "nginx",
        "httpd" to "apache-http-server",
        "bitnami/apache" to "apache-http-server",
        "haproxy" to "haproxy",
        "bitnami/haproxy" to "haproxy",
        "traefik" to "traefik",
        "caddy" to "caddy",
        "envoyproxy/envoy" to "envoy",
        "kong" to "kong-gateway",
        "kong/kong-gateway" to "kong-gateway",
        "tomcat" to "tomcat",
        "bitnami/tomcat" to "tomcat",
        "keycloak/keycloak" to "keycloak",
        "quay.io/keycloak/keycloak" to "keycloak",
        "bitnami/keycloak" to "keycloak",
        "grafana/grafana" to "grafana",
        "grafana/grafana-oss" to "grafana",
        "grafana/grafana-enterprise" to "grafana",
        "bitnami/grafana" to "grafana",
        "prom/prometheus" to "prometheus",
        "bitnami/prometheus" to "prometheus",
        "consul" to "consul",
        "hashicorp/consul" to "consul",
        "bitnami/consul" to "consul",
        "vault" to "hashicorp-vault",
        "hashicorp/vault" to "hashicorp-vault",
        "hashicorp/nomad" to "nomad",
        "gitlab/gitlab-ce" to "gitlab",
        "gitlab/gitlab-ee" to "gitlab",
        "jenkins/jenkins" to "jenkins",
        "bitnami/jenkins" to "jenkins",
        "sonarqube" to "sonarqube-community",
        "sonatype/nexus3" to "nexus",
        "apache/airflow" to "apache-airflow",
        "apache/spark" to "apache-spark",
        "nextcloud" to "nextcloud",
        "wordpress" to "wordpress",
        "bitnami/wordpress" to "wordpress",
        "drupal" to "drupal",
        "bitnami/drupal" to "drupal",
        "joomla" to "joomla",
        "mediawiki" to "mediawiki",
        "matomo" to "matomo",
        "bitnami/matomo" to "matomo",
        "redmine" to "redmine",
        "bitnami/redmine" to "redmine",
        "rocket.chat" to "rocket-chat",
        "mattermost/mattermost-team-edition" to "mattermost",
        "mattermost/mattermost-enterprise-edition" to "mattermost",
        "alpine" to "alpine-linux",
        "debian" to "debian",
        "ubuntu" to "ubuntu",
        "fedora" to "fedora",
        "centos" to "centos",
        "almalinux" to "almalinux",
        "rockylinux" to "rocky-linux",
        "amazonlinux" to "amazon-linux",
    )

    private val DOCKER_HUB_PREFIXES = listOf("docker.io/", "index.docker.io/", "registry-1.docker.io/")
    private const val OFFICIAL_IMAGE_NAMESPACE = "library/"
    private val OFFICIAL_IMAGE_MIRRORS = listOf("public.ecr.aws/docker/library/", "mirror.gcr.io/library/")

    private data class PackageRef(val ecosystem: String, val name: String)

    private fun maven(name: String) = PackageRef("Maven", name)
    private fun npm(name: String) = PackageRef("npm", name)
    private fun pypi(name: String) = PackageRef("PyPI", name)
    private fun gem(name: String) = PackageRef("RubyGems", name)
    private fun composer(name: String) = PackageRef("Packagist", name.lowercase())
    private fun nuget(name: String) = PackageRef("NuGet", name.lowercase())

    private val PACKAGES = mapOf(
        maven("org.springframework.boot:spring-boot-starter-parent") to "spring-boot",
        maven("org.springframework.boot:spring-boot-dependencies") to "spring-boot",
        maven("org.springframework.boot:spring-boot-gradle-plugin") to "spring-boot",
        maven("org.springframework.boot:spring-boot") to "spring-boot",
        maven("org.springframework:spring-core") to "spring-framework",
        maven("org.springframework.security:spring-security-core") to "spring-security",
        maven("org.springframework.cloud:spring-cloud-dependencies") to "spring-cloud",
        maven("io.quarkus:quarkus-core") to "quarkus-framework",
        maven("io.quarkus:quarkus-bom") to "quarkus-framework",
        maven("io.quarkus.platform:quarkus-bom") to "quarkus-framework",
        maven("io.micronaut:micronaut-core") to "micronaut",
        maven("io.micronaut:micronaut-bom") to "micronaut",
        maven("io.micronaut.platform:micronaut-platform") to "micronaut",
        maven("io.micronaut.platform:micronaut-parent") to "micronaut",
        maven("org.hibernate.orm:hibernate-core") to "hibernate-orm",
        maven("org.hibernate:hibernate-core") to "hibernate-orm",
        maven("org.apache.logging.log4j:log4j-core") to "log4j",
        maven("log4j:log4j") to "log4j",
        maven("org.apache.tomcat.embed:tomcat-embed-core") to "tomcat",
        maven("org.eclipse.jetty:jetty-server") to "eclipse-jetty",
        maven("org.apache.struts:struts2-core") to "apache-struts",
        maven("org.apache.camel:camel-core") to "apache-camel",
        npm("@angular/core") to "angular",
        npm("angular") to "angularjs",
        npm("vue") to "vue",
        npm("nuxt") to "nuxt",
        npm("next") to "nextjs",
        npm("react") to "react",
        npm("@nestjs/core") to "nestjs",
        npm("express") to "express",
        npm("electron") to "electron",
        npm("ember-source") to "emberjs",
        npm("jquery") to "jquery",
        npm("bootstrap") to "bootstrap",
        npm("svelte") to "svelte",
        pypi("django") to "django",
        pypi("wagtail") to "wagtail",
        pypi("numpy") to "numpy",
        pypi("ansible-core") to "ansible-core",
        gem("rails") to "rails",
        gem("railties") to "rails",
        gem("jekyll") to "jekyll",
        gem("bootstrap") to "bootstrap",
        composer("laravel/framework") to "laravel",
        composer("symfony/symfony") to "symfony",
        composer("symfony/http-kernel") to "symfony",
        composer("drupal/core") to "drupal",
        composer("magento/community-edition") to "magento",
        composer("magento/product-community-edition") to "magento",
        composer("magento/product-enterprise-edition") to "magento",
        composer("typo3/cms") to "typo3",
        composer("typo3/cms-core") to "typo3",
        composer("concrete5/core") to "concrete-cms",
        composer("craftcms/cms") to "craft-cms",
        composer("contao/core-bundle") to "contao",
        composer("cakephp/cakephp") to "cakephp",
        composer("shopware/core") to "shopware",
        composer("sylius/sylius") to "sylius",
        composer("statamic/cms") to "statamic",
        composer("neos/neos") to "neos",
        composer("silverstripe/framework") to "silverstripe",
        composer("getkirby/cms") to "kirby",
        composer("api-platform/core") to "api-platform",
        composer("livewire/livewire") to "livewire",
        composer("twig/twig") to "twig",
        composer("guzzlehttp/guzzle") to "guzzle",
        composer("drush/drush") to "drush",
        composer("twbs/bootstrap") to "bootstrap",
        nuget("Umbraco.Cms") to "umbraco",
        nuget("UmbracoCms.Core") to "umbraco",
        nuget("jQuery") to "jquery",
        nuget("bootstrap") to "bootstrap",
    )

    fun productFor(kind: String, ecosystem: String, name: String): String? = when (kind) {
        "runtime" -> RUNTIMES[name.trim().lowercase()]
        "container-image" -> imageProduct(name)
        "package" -> PACKAGES[PackageRef(ecosystem, packageKey(ecosystem, name))]
        else -> null
    }

    private fun imageProduct(name: String): String? {
        val image = withoutDockerHubPrefix(name.trim().lowercase())
        val officialName = OFFICIAL_IMAGE_MIRRORS.firstNotNullOfOrNull { mirror ->
            image.removePrefix(mirror).takeIf { image.startsWith(mirror) && '/' !in it }
        }
        return IMAGES[officialName ?: image]
    }

    private fun withoutDockerHubPrefix(image: String): String {
        val hubPrefix = DOCKER_HUB_PREFIXES.firstOrNull { image.startsWith(it) }.orEmpty()
        return image.removePrefix(hubPrefix).removePrefix(OFFICIAL_IMAGE_NAMESPACE)
    }

    private fun packageKey(ecosystem: String, name: String): String = when (ecosystem) {
        "PyPI" -> OsvEcosystems.normalizePypiName(name.trim())
        "Packagist", "NuGet" -> name.trim().lowercase()
        else -> name.trim()
    }
}

/** Picks the endoflife.date release cycle for a version or image tag. */
object EolCycles {

    private val LEADING_NUMBER = Regex("^v?(\\d+(?:\\.\\d+)*)")
    private val LEADING_WORD = Regex("^[a-z]+")

    /**
     * - numeric versions/tags use their leading numeric part (`18-alpine` -> `18`, `3.12.1` -> `3.12.1`) and pick
     *   the longest cycle that equals it or is a dotted prefix of it (`3.12` wins over `3`);
     * - word tags (`bookworm`, `jammy-20240101`) match a cycle by codename (case-insensitive, first word);
     * - empty versions and `latest` (or anything else) yield null.
     */
    fun select(version: String, cycles: List<EolCycle>): EolCycle? {
        val value = version.trim().lowercase()
        if (value.isEmpty() || value == "latest") return null
        val numeric = LEADING_NUMBER.find(value)?.groupValues?.get(1)
        if (numeric != null) {
            return longestPrefixCycle(numeric, cycles) { it.cycle }
                ?: longestPrefixCycle(numeric, cycles) { cycle -> LEADING_NUMBER.find(cycle.cycle.lowercase())?.groupValues?.get(1) }
        }
        val word = LEADING_WORD.find(value)?.value ?: return null
        return cycles.firstOrNull { cycle ->
            val codename = cycle.codename?.lowercase() ?: return@firstOrNull false
            codename == word || codename.substringBefore(' ') == word
        }
    }

    private fun longestPrefixCycle(numeric: String, cycles: List<EolCycle>, key: (EolCycle) -> String?): EolCycle? =
        cycles
            .mapNotNull { cycle -> key(cycle)?.let { cycle to it } }
            .filter { (_, prefix) -> numeric == prefix || numeric.startsWith("$prefix.") }
            .maxByOrNull { (_, prefix) -> prefix.length }
            ?.first
}
