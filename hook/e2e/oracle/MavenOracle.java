// Maven oracle for the Kasper hook e2e test.
//
//   java -cp '/usr/share/maven/lib/*' MavenOracle.java <repo dir> <pom.xml path>...
//
// Reads each pom with Maven's own model reader (MavenXpp3Reader, lenient mode)
// and interpolates it with Maven's own model interpolator
// (StringVisitorModelInterpolator) using no system, user or environment
// properties, so only what the pom itself defines can resolve. Parent POMs,
// BOMs and dependencyManagement are deliberately not resolved: the hook reads
// one pom at a time and reports only what that pom states. The groupId and
// version inherited from <parent> are applied first, as Maven does before
// interpolating. Prints what the hook is expected to report, as tab-separated
// records:
//
//   node  package  Maven  <groupId>:<artifactId>  <version>  true  <manifest>
//   node  runtime  runtime  java  <version>  ""  <manifest>
//
// A dependency (from <dependencies>, not from profiles, plugins or
// dependencyManagement) counts when groupId, artifactId and version are set
// and fully resolved. The Java runtime comes from maven.compiler.release, else
// java.version. Skipped dependencies are counted on stderr.
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelProblemCollector;
import org.apache.maven.model.interpolation.DefaultModelVersionProcessor;
import org.apache.maven.model.interpolation.StringVisitorModelInterpolator;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.model.path.DefaultPathTranslator;
import org.apache.maven.model.path.DefaultUrlNormalizer;

public class MavenOracle {
    public static void main(String[] args) throws Exception {
        File repo = new File(args[0]);
        for (int i = 1; i < args.length; i++) {
            scan(repo, args[i]);
        }
    }

    static boolean resolved(String value) {
        return value != null && !value.trim().isEmpty() && !value.contains("${");
    }

    static void scan(File repo, String manifest) throws Exception {
        File pom = new File(repo, manifest);
        Model model;
        try (InputStream in = new FileInputStream(pom)) {
            model = new MavenXpp3Reader().read(in, false);
        }
        if (model.getParent() != null) {
            if (model.getGroupId() == null) model.setGroupId(model.getParent().getGroupId());
            if (model.getVersion() == null) model.setVersion(model.getParent().getVersion());
        }
        StringVisitorModelInterpolator interpolator = new StringVisitorModelInterpolator();
        interpolator.setPathTranslator(new DefaultPathTranslator());
        interpolator.setUrlNormalizer(new DefaultUrlNormalizer());
        interpolator.setVersionPropertiesProcessor(new DefaultModelVersionProcessor());
        ModelBuildingRequest request = new DefaultModelBuildingRequest()
                .setValidationLevel(ModelBuildingRequest.VALIDATION_LEVEL_MAVEN_3_0);
        ModelProblemCollector ignoreProblems = problem -> { };
        Model interpolated = interpolator.interpolateModel(model, pom.getParentFile(), request, ignoreProblems);

        int versionless = 0;
        List<String> unresolved = new ArrayList<>();
        for (Dependency dependency : interpolated.getDependencies()) {
            String group = dependency.getGroupId();
            String artifact = dependency.getArtifactId();
            String version = dependency.getVersion();
            if (version == null || version.trim().isEmpty()) {
                versionless++;
                continue;
            }
            if (!resolved(group) || !resolved(artifact) || !resolved(version)) {
                unresolved.add(group + ":" + artifact + ":" + version);
                continue;
            }
            System.out.printf("node\tpackage\tMaven\t%s:%s\t%s\ttrue\t%s%n", group.trim(), artifact.trim(), version.trim(), manifest);
        }
        for (String property : new String[] {"maven.compiler.release", "java.version"}) {
            String value = interpolated.getProperties().getProperty(property);
            if (resolved(value)) {
                System.out.printf("node\truntime\truntime\tjava\t%s\t\t%s%n", value.trim(), manifest);
                break;
            }
        }
        if (versionless > 0 || !unresolved.isEmpty()) {
            System.err.printf("maven oracle: %s: %d managed (versionless) dependencies, %d unresolvable: %s%n",
                    manifest, versionless, unresolved.size(), String.join(" ", unresolved));
        }
    }
}
