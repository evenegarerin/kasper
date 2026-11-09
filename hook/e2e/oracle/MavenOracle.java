// Maven oracle for the Kasper hook e2e test.
//
//   java -cp '/usr/share/maven/lib/*' MavenOracle.java <repo dir> <pom.xml path>...
//
// Builds the effective model of every given pom with Maven's own
// DefaultModelBuilder (inheritance, interpolation, dependencyManagement
// injection, BOM imports), with these deviations that mirror what the hook can
// know from the pushed commit alone:
// - the model resolver only knows the given poms (matched by groupId and
//   artifactId, the first in path order wins) and never reads a repository;
//   any other parent or imported BOM resolves to an empty stand-in pom, so
//   what it would manage or define stays unresolved;
// - every profile of every pom counts, but only its dependencies and
//   dependencyManagement are applied;
// - no system, user or environment properties; no model validation.
// It prints what the hook is expected to report, as tab-separated records:
//
//   node  package  Maven  <groupId>:<artifactId>  <version or "">  true  <manifest>
//   node  runtime  runtime  java|kotlin  <version>  ""  <manifest>
//
// Packages: every dependency of the effective model whose groupId and
// artifactId are resolved and are not one of the given poms; the stand-in
// parent at the top of the pom's lineage; every imported BOM that resolved to
// a stand-in. A version that is missing, unresolved, a range, LATEST or
// RELEASE is printed empty. The manifest is the pom that declares the element
// (input location tracking). Runtime java comes from maven.compiler.release,
// java.version, maven.compiler.source or maven.compiler.target (first
// resolved; 1.x becomes x), runtime kotlin from kotlin.version. Errors the
// hook does not check (a parent without pom packaging, a recursive
// expression) are tolerated and listed on stderr; poms Maven cannot build at
// all (unreadable, a fatal error such as a parent cycle) are listed there and
// skipped.
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.InputLocation;
import org.apache.maven.model.InputLocationTracker;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Profile;
import org.apache.maven.model.Repository;
import org.apache.maven.model.building.DefaultModelBuilder;
import org.apache.maven.model.building.DefaultModelBuilderFactory;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.FileModelSource;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingResult;
import org.apache.maven.model.building.ModelProblem;
import org.apache.maven.model.building.ModelProblemCollector;
import org.apache.maven.model.building.ModelSource;
import org.apache.maven.model.building.StringModelSource;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.model.profile.DefaultProfileInjector;
import org.apache.maven.model.profile.ProfileActivationContext;
import org.apache.maven.model.profile.ProfileInjector;
import org.apache.maven.model.profile.ProfileSelector;
import org.apache.maven.model.resolution.ModelResolver;
import org.apache.maven.model.validation.ModelValidator;

public class MavenOracle {
    static final String STAND_IN = "kasper-oracle-stand-in";
    static final String[] JAVA_PROPERTIES = {"maven.compiler.release", "java.version", "maven.compiler.source", "maven.compiler.target"};

    static File repo;
    static final Map<String, File> pomByCoordinates = new LinkedHashMap<>();

    record ExternalImport(String coordinates, String version, String manifest) { }

    static class RepoOnlyResolver implements ModelResolver {
        final List<ExternalImport> externalImports;

        RepoOnlyResolver(List<ExternalImport> externalImports) {
            this.externalImports = externalImports;
        }

        public ModelSource resolveModel(String groupId, String artifactId, String version) {
            String coordinates = trim(groupId) + ":" + trim(artifactId);
            if (externalImports != null && !pomByCoordinates.containsKey(coordinates)) {
                externalImports.add(new ExternalImport(coordinates, version, null));
            }
            return source(groupId, artifactId, version);
        }

        ModelSource source(String groupId, String artifactId, String version) {
            File pom = pomByCoordinates.get(trim(groupId) + ":" + trim(artifactId));
            if (pom != null) return new FileModelSource(pom);
            String text = "<project><modelVersion>4.0.0</modelVersion><groupId>" + xml(groupId) + "</groupId><artifactId>"
                    + xml(artifactId) + "</artifactId><version>" + xml(version) + "</version><packaging>pom</packaging><name>"
                    + STAND_IN + "</name></project>";
            return new StringModelSource(text, "stand-in:" + groupId + ":" + artifactId + ":" + version);
        }

        public ModelSource resolveModel(Parent parent) {
            return source(parent.getGroupId(), parent.getArtifactId(), parent.getVersion());
        }

        public ModelSource resolveModel(Dependency dependency) {
            String coordinates = trim(dependency.getGroupId()) + ":" + trim(dependency.getArtifactId());
            if (externalImports != null && !pomByCoordinates.containsKey(coordinates)) {
                externalImports.add(new ExternalImport(coordinates, dependency.getVersion(), declaringManifest(dependency, null)));
            }
            return source(dependency.getGroupId(), dependency.getArtifactId(), dependency.getVersion());
        }

        public void addRepository(Repository repository) { }

        public void addRepository(Repository repository, boolean replace) { }

        public ModelResolver newCopy() {
            return new RepoOnlyResolver(null);
        }
    }

    static class NoValidation implements ModelValidator {
        public void validateRawModel(Model model, ModelBuildingRequest request, ModelProblemCollector problems) { }

        public void validateEffectiveModel(Model model, ModelBuildingRequest request, ModelProblemCollector problems) { }
    }

    static class EveryProfile implements ProfileSelector {
        public List<Profile> getActiveProfiles(Collection<Profile> profiles, ProfileActivationContext context, ModelProblemCollector problems) {
            return new ArrayList<>(profiles);
        }
    }

    static class DependenciesOnlyProfileInjector implements ProfileInjector {
        final DefaultProfileInjector delegate = new DefaultProfileInjector();

        public void injectProfile(Model model, Profile profile, ModelBuildingRequest request, ModelProblemCollector problems) {
            if (profile == null) return;
            Profile dependenciesOnly = new Profile();
            dependenciesOnly.setId(profile.getId());
            dependenciesOnly.setDependencies(profile.getDependencies());
            dependenciesOnly.setDependencyManagement(profile.getDependencyManagement());
            delegate.injectProfile(model, dependenciesOnly, request, problems);
        }
    }

    public static void main(String[] args) throws Exception {
        repo = new File(args[0]).getCanonicalFile();
        List<String> manifests = new ArrayList<>();
        for (int i = 1; i < args.length; i++) manifests.add(args[i]);
        Set<String> modules = new HashSet<>();
        for (String manifest : manifests) {
            Model raw = readRaw(new File(repo, manifest));
            if (raw == null) continue;
            String coordinates = trim(declaredGroup(raw)) + ":" + trim(raw.getArtifactId());
            pomByCoordinates.putIfAbsent(coordinates, new File(repo, manifest).getCanonicalFile());
            modules.add(coordinates);
        }
        DefaultModelBuilder builder = new DefaultModelBuilderFactory().newInstance()
                .setModelValidator(new NoValidation())
                .setProfileSelector(new EveryProfile())
                .setProfileInjector(new DependenciesOnlyProfileInjector());
        Map<String, ModelBuildingResult> results = new LinkedHashMap<>();
        Map<String, List<ExternalImport>> imports = new LinkedHashMap<>();
        for (String manifest : manifests) {
            List<ExternalImport> externalImports = new ArrayList<>();
            ModelBuildingRequest request = new DefaultModelBuildingRequest()
                    .setPomFile(new File(repo, manifest))
                    .setModelResolver(new RepoOnlyResolver(externalImports))
                    .setValidationLevel(ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL)
                    .setSystemProperties(new Properties())
                    .setUserProperties(new Properties())
                    .setProcessPlugins(false)
                    .setTwoPhaseBuilding(false)
                    .setLocationTracking(true);
            ModelBuildingResult result;
            try {
                result = builder.build(request);
            } catch (ModelBuildingException error) {
                result = toleratedResult(manifest, error);
            } catch (RuntimeException error) {
                System.err.printf("maven oracle: %s: Maven cannot build it: %s%n", manifest, firstLine(String.valueOf(error)));
                result = null;
            }
            if (result == null) continue;
            results.put(manifest, result);
            imports.put(manifest, externalImports);
            Model effective = result.getEffectiveModel();
            if (resolved(effective.getGroupId()) && resolved(effective.getArtifactId())) {
                modules.add(effective.getGroupId().trim() + ":" + effective.getArtifactId().trim());
            }
        }
        for (Map.Entry<String, ModelBuildingResult> entry : results.entrySet()) {
            report(entry.getKey(), entry.getValue(), imports.get(entry.getKey()), modules);
        }
    }

    static ModelBuildingResult toleratedResult(String manifest, ModelBuildingException error) {
        List<String> problems = new ArrayList<>();
        boolean fatal = false;
        for (ModelProblem problem : error.getProblems()) {
            if (problem.getSeverity() == ModelProblem.Severity.WARNING) continue;
            fatal |= problem.getSeverity() == ModelProblem.Severity.FATAL;
            problems.add(problem.getSeverity() + " " + firstLine(problem.getMessage()));
        }
        ModelBuildingResult result = error.getResult();
        boolean usable = !fatal && result != null && result.getEffectiveModel() != null;
        System.err.printf("maven oracle: %s: %s: %s%n", manifest, usable ? "tolerated" : "Maven cannot build it", String.join("; ", problems));
        return usable ? result : null;
    }

    static void report(String manifest, ModelBuildingResult result, List<ExternalImport> externalImports, Set<String> modules) {
        List<String> lineage = result.getModelIds();
        for (int i = 1; i < lineage.size(); i++) {
            Model raw = result.getRawModel(lineage.get(i));
            if (raw == null || !STAND_IN.equals(raw.getName())) continue;
            String coordinates = trim(raw.getGroupId()) + ":" + trim(raw.getArtifactId());
            if (resolved(raw.getGroupId()) && resolved(raw.getArtifactId()) && !modules.contains(coordinates)) {
                Model child = result.getRawModel(lineage.get(i - 1));
                printPackage(coordinates, raw.getVersion(), child.getPomFile() == null ? manifest : relative(child.getPomFile().getPath()));
            }
            break;
        }
        for (ExternalImport external : externalImports) {
            if (!modules.contains(external.coordinates()) && !external.coordinates().contains("${")) {
                printPackage(external.coordinates(), external.version(), external.manifest() == null ? manifest : external.manifest());
            }
        }
        Model effective = result.getEffectiveModel();
        for (Dependency dependency : effective.getDependencies()) {
            if (!resolved(dependency.getGroupId()) || !resolved(dependency.getArtifactId())) continue;
            String coordinates = dependency.getGroupId().trim() + ":" + dependency.getArtifactId().trim();
            if (modules.contains(coordinates)) continue;
            printPackage(coordinates, dependency.getVersion(), declaringManifest(dependency, manifest));
        }
        Properties properties = effective.getProperties();
        InputLocation propertyLocations = effective.getLocation("properties");
        for (String name : JAVA_PROPERTIES) {
            String value = properties.getProperty(name);
            if (resolved(value)) {
                String version = value.trim().matches("1\\.[0-9]+") ? value.trim().substring(2) : value.trim();
                printRuntime("java", version, propertySource(propertyLocations, name, manifest));
                break;
            }
        }
        String kotlin = properties.getProperty("kotlin.version");
        if (resolved(kotlin)) printRuntime("kotlin", kotlin.trim(), propertySource(propertyLocations, "kotlin.version", manifest));
    }

    static void printPackage(String coordinates, String version, String manifest) {
        System.out.printf("node\tpackage\tMaven\t%s\t%s\ttrue\t%s%n", coordinates, exact(version), manifest);
    }

    static void printRuntime(String name, String version, String manifest) {
        System.out.printf("node\truntime\truntime\t%s\t%s\t\t%s%n", name, version, manifest);
    }

    static String exact(String version) {
        if (!resolved(version)) return "";
        String text = version.trim();
        if (text.matches(".*[\\[\\](),].*") || text.equals("LATEST") || text.equals("RELEASE")) return "";
        return text;
    }

    static String declaringManifest(InputLocationTracker element, String fallback) {
        InputLocation location = element.getLocation("artifactId");
        if (location == null || location.getSource() == null || location.getSource().getLocation() == null) return fallback;
        return relative(location.getSource().getLocation());
    }

    static String propertySource(InputLocation properties, String name, String fallback) {
        InputLocation location = properties == null ? null : properties.getLocation(name);
        if (location == null || location.getSource() == null || location.getSource().getLocation() == null) return fallback;
        return relative(location.getSource().getLocation());
    }

    static String relative(String path) {
        String prefix = repo.getPath() + File.separator;
        return path.startsWith(prefix) ? path.substring(prefix.length()) : path;
    }

    static Model readRaw(File pom) {
        try (InputStream in = new FileInputStream(pom)) {
            return new MavenXpp3Reader().read(in, false);
        } catch (Exception error) {
            System.err.printf("maven oracle: %s: unreadable: %s%n", relative(pom.getPath()), firstLine(error.getMessage()));
            return null;
        }
    }

    static String declaredGroup(Model model) {
        if (model.getGroupId() != null) return model.getGroupId();
        return model.getParent() == null ? null : model.getParent().getGroupId();
    }

    static boolean resolved(String value) {
        return value != null && !value.trim().isEmpty() && !value.contains("${");
    }

    static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    static String xml(String value) {
        return trim(value).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String firstLine(String text) {
        if (text == null) return "";
        int newline = text.indexOf('\n');
        return newline < 0 ? text : text.substring(0, newline);
    }
}
